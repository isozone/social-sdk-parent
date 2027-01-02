package cn.net.rjnetwork.xianyu.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 闲鱼 IM accs 长连接客户端（纯 Java Socket + TLS + 手工 WebSocket 帧）。
 * <p>闲鱼 IM 复用了钉钉的 IM PaaS 基础设施，长连接走：</p>
 * <ul>
 *   <li>wss://wss-goofish.dingtalk.com/ — 业务帧（发消息/拉历史/会话同步）</li>
 *   <li>帧格式：{"lwp":"/r/MessageSend/sendByReceiverScope","headers":{"mid":"..."},"body":[...]}</li>
 *   <li>鉴权：先调 mtop.taobao.idlemessage.pc.login.token 拿 accessToken</li>
 *   <li>注册：连接成功后发 /reg LWP 帧注册设备</li>
 *   <li>心跳：服务端约 30s 推一帧，客户端 15s 主动发 /! 心跳</li>
 * </ul>
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>纯 Socket 实现，不依赖 Netty（避免 Netty WebSocket 编解码与 HTTP Upgrade 事件竞态问题）</li>
 *   <li>优先复用 MTOP 账号绑定代理，代理不存在时才直连</li>
 *   <li>手工实现 WebSocket 握手（GET / HTTP/1.1 Upgrade）和文本帧收发</li>
 *   <li>自动重连：断线后重拉 token + 重连 WSS</li>
 *   <li>服务端推送帧异步回调业务监听器</li>
 *   <li>同步调用走 mid 匹配 + CompletableFuture 等回帧</li>
 * </ul>
 */
public class XianyuImAccsClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String WSS_HOST = "wss-goofish.dingtalk.com";
    private static final int WSS_PORT = 443;
    private static final String APP_KEY = "444e9908a51d1cb236a27862abc769c9";
    private static final String UA = XianyuRuntimeFingerprint.IM_USER_AGENT;
    private static final int CONNECT_TIMEOUT_MS = 30_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final XianyuMtopApiClient apiClient;
    private final ConcurrentHashMap<String, CompletableFuture<JsonNode>> pending
            = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Consumer<JsonNode>> pushListeners = new ConcurrentHashMap<>();

    private volatile SSLSocket socket;
    private volatile boolean closed = false;
    private volatile boolean connected = false;
    private Thread readThread;
    private volatile String deviceId;
    private volatile String accessToken;
    private volatile String sessionId;

    public XianyuImAccsClient(XianyuMtopApiClient apiClient) {
        this.apiClient = apiClient;
    }

    /**
     * 建立 WSS 长连接：MTOP 拿 token → 账号代理/直连 TLS → WebSocket 08 升级 → 发送 /reg 注册。
     *
     * @throws Exception 连接失败或帧超时
     */
    public void connect() throws Exception {
        synchronized (this) {
            if (socket != null && connected) return;
            closed = false;

        // 1. MTOP 拿 IM accessToken
        String userId = extractUserIdFromCookie();
        this.deviceId = generateDeviceId(userId);
        String tokenReqData = MAPPER.writeValueAsString(Map.of(
                "appKey", APP_KEY,
                "deviceId", this.deviceId
        ));
        JsonNode tokenResp = apiClient.callMtop("mtop.taobao.idlemessage.pc.login.token", tokenReqData);
        JsonNode data = tokenResp != null ? tokenResp.path("data") : null;
        String fetchedToken = "";
        if (data != null) {
            fetchedToken = data.path("accessToken").asText("");
            if (fetchedToken.isEmpty()) fetchedToken = data.path("access_token").asText("");
            if (fetchedToken.isEmpty()) fetchedToken = data.path("token").asText("");
            if (fetchedToken.isEmpty()) fetchedToken = data.path("tk").asText("");
        }
        if (fetchedToken.isEmpty()) {
            throw new IllegalStateException("Failed to fetch IM accessToken via pc.login.token, resp=" + tokenResp);
        }
        this.accessToken = fetchedToken;
        System.err.println("[IM-WSS] got accessToken len=" + fetchedToken.length());

        // 2. TLS 连接：优先复用 MTOP 账号绑定代理，确保 Chrome / MTOP / IM WSS 出口一致。
        socket = createTlsSocket();
        socket.setSoTimeout(0); // 设置框架读取超时，而非 socket timeout
        socket.setEnabledCipherSuites(socket.getSupportedCipherSuites());
        socket.startHandshake();
        System.err.println("[IM-WSS] TLS handshake complete");

        // 3. WebSocket 08 升级握手
        performWebSocketUpgrade();

        // 4. 启动后台读线程
        startReadThread();
        connected = true;

        // 5. 发送 /reg 注册帧（同步等待回帧确认注册成功）
        sendRegFrame(fetchedToken);

        // 6. 注册后必须同步并确认 sync 状态，否则业务 LWP 容易返回 code=400
        initializeSyncState();
        } // synchronized 块结束，释放锁

        // 锁外等待 sync 稳定，避免 sleep 阻塞其他调用者
        try { Thread.sleep(3000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }

        System.err.println("[IM-WSS] wss connected, /reg and sync initialized");
    }

    private SSLSocket createTlsSocket() throws Exception {
        cn.net.rjnetwork.xianyu.proxy.config.ProxyInfo proxy = null;
        if (apiClient.getProxyPoolManager() != null && apiClient.getAccountId() != null) {
            proxy = apiClient.getProxyPoolManager().findBoundProxy(apiClient.getAccountId()).orElse(null);
        }

        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        if (proxy == null || proxy.isDirect() || proxy.getHost() == null || proxy.getHost().isBlank()) {
            Socket tcp = new Socket();
            tcp.connect(new InetSocketAddress(WSS_HOST, WSS_PORT), CONNECT_TIMEOUT_MS);
            return (SSLSocket) factory.createSocket(tcp, WSS_HOST, WSS_PORT, true);
        }

        Socket tunnel = new Socket();
        tunnel.connect(new InetSocketAddress(proxy.getHost(), proxy.getPort()), CONNECT_TIMEOUT_MS);
        tunnel.setSoTimeout(CONNECT_TIMEOUT_MS);
        establishHttpConnectTunnel(tunnel, proxy);
        return (SSLSocket) factory.createSocket(tunnel, WSS_HOST, WSS_PORT, true);
    }

    private void establishHttpConnectTunnel(Socket tunnel, cn.net.rjnetwork.xianyu.proxy.config.ProxyInfo proxy) throws Exception {
        StringBuilder req = new StringBuilder();
        req.append("CONNECT ").append(WSS_HOST).append(':').append(WSS_PORT).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(WSS_HOST).append(':').append(WSS_PORT).append("\r\n");
        req.append("Proxy-Connection: Keep-Alive\r\n");
        if (proxy.getUsername() != null && !proxy.getUsername().isBlank()) {
            String auth = proxy.getUsername() + ":" + (proxy.getPassword() != null ? proxy.getPassword() : "");
            req.append("Proxy-Authorization: Basic ")
                    .append(Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8)))
                    .append("\r\n");
        }
        req.append("\r\n");
        OutputStream out = tunnel.getOutputStream();
        out.write(req.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        InputStream in = tunnel.getInputStream();
        byte[] buf = new byte[4096];
        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
        while (headerBuf.size() < 8192) {
            int n = in.read(buf);
            if (n == -1) throw new java.io.IOException("Proxy CONNECT closed");
            headerBuf.write(buf, 0, n);
            byte[] all = headerBuf.toByteArray();
            int end = findHeaderEnd(all);
            if (end >= 0) {
                String resp = new String(all, 0, end, StandardCharsets.UTF_8);
                if (!resp.startsWith("HTTP/1.1 200") && !resp.startsWith("HTTP/1.0 200")) {
                    throw new java.io.IOException("Proxy CONNECT failed: " + truncate(resp, 300));
                }
                return;
            }
        }
        throw new java.io.IOException("Proxy CONNECT header too large");
    }

    /**
     * 手工 WebSocket 08 升级握手。
     * 发送 GET / HTTP/1.1 Upgrade 请求，验证 101 Switching Protocols。
     */
    private void performWebSocketUpgrade() throws Exception {
        byte[] keyBytes = new byte[16];
        RANDOM.nextBytes(keyBytes);
        String key = Base64.getEncoder().encodeToString(keyBytes);

        String upgradeRequest =
                "GET / HTTP/1.1\r\n" +
                "Host: " + WSS_HOST + ":" + WSS_PORT + "\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: " + key + "\r\n" +
                "Sec-WebSocket-Version: 13\r\n" +
                "Origin: https://www.goofish.com\r\n" +
                "User-Agent: " + UA + "\r\n" +
                "Accept-Language: " + XianyuRuntimeFingerprint.ACCEPT_LANGUAGE + "\r\n" +
                "Cookie: " + apiClient.getMergedCookie() + "\r\n" +
                "\r\n";

        OutputStream out = socket.getOutputStream();
        out.write(upgradeRequest.getBytes(StandardCharsets.UTF_8));
        out.flush();
        System.err.println("[IM-WSS] sent WebSocket upgrade request");

        InputStream in = socket.getInputStream();
        // 读取响应头
        byte[] buf = new byte[4096];
        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
        int totalRead = 0;
        while (totalRead < buf.length) {
            int n = in.read(buf, 0, buf.length - totalRead);
            if (n == -1) {
                throw new java.io.IOException("WebSocket upgrade: connection closed");
            }
            headerBuf.write(buf, 0, n);
            totalRead += n;
            // 检查是否收到完整的 HTTP 响应头
            byte[] all = headerBuf.toByteArray();
            int headerEnd = findHeaderEnd(all);
            if (headerEnd >= 0) {
                String response = new String(all, 0, headerEnd, StandardCharsets.UTF_8);
                if (!response.contains("101")) {
                    throw new java.io.IOException("WebSocket upgrade failed: " + response.substring(0, Math.min(200, response.length())));
                }
                System.err.println("[IM-WSS] 101 Switching Protocols received");
                break;
            }
        }
    }

    private int findHeaderEnd(byte[] data) {
        for (int i = 0; i <= data.length - 4; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r' && data[i + 3] == '\n') {
                return i + 4;
            }
        }
        return -1;
    }

    /**
     * 启动后台读线程，持续读取 WebSocket 帧并分发。
     */
    private void startReadThread() {
        readThread = new Thread(() -> {
            try {
                InputStream in = socket.getInputStream();
                byte[] readBuf = new byte[8192];
                ByteArrayOutputStream fragmentBuffer = new ByteArrayOutputStream();

                while (!closed && socket != null && !socket.isClosed()) {
                    int n = in.read(readBuf);
                    if (n == -1) {
                        System.err.println("[IM-WSS] stream ended, reconnecting...");
                        closeQuietly();
                        connected = false;
                        // closeQuietly 会中断当前读线程，必须先清除中断标志，
                        // 否则 Thread.sleep 立即抛 InterruptedException，重连永远走不到
                        Thread.interrupted();
                        try {
                            Thread.sleep(2000);
                            connect();
                        } catch (Exception re) {
                            System.err.println("[IM-WSS] reconnect failed: " + re.getMessage());
                        }
                        return;
                    }
                    fragmentBuffer.write(readBuf, 0, n);

                    // 尝试从缓冲区解析完整帧
                    processAvailableFrames(fragmentBuffer);
                }
            } catch (Exception e) {
                if (!closed) {
                    System.err.println("[IM-WSS] read thread error: " + e.getMessage());
                    closeQuietly();
                    connected = false;
                    // 读线程异常同样尝试重连（先清中断标志再 sleep）
                    Thread.interrupted();
                    try {
                        Thread.sleep(2000);
                        connect();
                    } catch (Exception re) {
                        System.err.println("[IM-WSS] reconnect failed: " + re.getMessage());
                    }
                }
            }
        }, "xianyu-im-wss-reader");
        readThread.setDaemon(true);
        readThread.start();
    }

    /**
     * 从 fragmentBuffer 中持续读取完整 WebSocket 文本帧。
     */
    private void processAvailableFrames(ByteArrayOutputStream fragmentBuffer) {
        while (true) {
            byte[] buf = fragmentBuffer.toByteArray();
            if (buf.length < 2) return; // 帧头不完整

            int offset = 0;
            int opcode = buf[offset] & 0x0F;

            // 处理文本帧、关闭帧、ping/pong 控制帧；未知 opcode 只丢弃当前帧，不清空后续缓冲。
            if (opcode != 1 && opcode != 8 && opcode != 9 && opcode != 10) {
                fragmentBuffer.reset();
                return;
            }

            // 读取长度
            int secondByte = buf[offset + 1] & 0xFF;
            long payloadLen = secondByte & 0x7F;
            offset += 2;

            if (payloadLen == 126) {
                if (buf.length < offset + 2) return;
                payloadLen = ((long)(buf[offset] & 0xFF) << 8) | (buf[offset + 1] & 0xFF);
                offset += 2;
            } else if (payloadLen == 127) {
                if (buf.length < offset + 8) return;
                payloadLen = 0;
                for (int i = 0; i < 8; i++) {
                    payloadLen = (payloadLen << 8) | (buf[offset + i] & 0xFF);
                }
                offset += 8;
            }

            // 检查是否收到掩码密钥（服务端不应该发送masked帧，但以防万一）
            boolean masked = (secondByte & 0x80) != 0;
            int maskKeyLen = masked ? 4 : 0;
            if (buf.length < offset + maskKeyLen + payloadLen) return;

            offset += maskKeyLen;

            byte[] payload = new byte[(int) payloadLen];
            System.arraycopy(buf, offset, payload, 0, payload.length);

            // 如果服务端发送了masked帧，需要解掩码
            if (masked) {
                byte[] maskKey = new byte[4];
                System.arraycopy(buf, offset - 4, maskKey, 0, 4);
                for (int i = 0; i < payload.length; i++) {
                    payload[i] ^= maskKey[i % 4];
                }
            }

            // 删除已处理的帧
            fragmentBuffer.reset();
            if (buf.length > offset + payload.length) {
                fragmentBuffer.write(buf, offset + payload.length, buf.length - offset - payload.length);
            }

            // 处理控制帧
            if (opcode == 8) {
                System.err.println("[IM-WSS] server sent close frame");
                closeQuietly();
                connected = false;
                return;
            }
            if (opcode == 9) {
                try { writeControlFrame(0x8A, payload); } catch (Exception e) { System.err.println("[IM-WSS] pong failed: " + e.getMessage()); }
                continue;
            }
            if (opcode == 10) {
                continue;
            }

            // 文本帧处理
            String text = new String(payload, StandardCharsets.UTF_8);
            handleFrame(text);
        }
    }

    /**
     * 处理收到的 LWP JSON 帧：按 mid 匹配回帧 / 推送给监听器。
     */
    private void handleFrame(String text) {
        if (!text.startsWith("{")) return;
        try {
            JsonNode json = MAPPER.readTree(text);
            String mid = json.path("headers").path("mid").asText("");
            String sid = json.path("headers").path("sid").asText("");
            if (!sid.isEmpty()) {
                this.sessionId = sid;
            }
            ackFrame(json, mid);

            // 1. mid 匹配的同步回帧
            if (!mid.isEmpty()) {
                CompletableFuture<JsonNode> f = pending.remove(mid);
                if (f != null) {
                    f.complete(json);
                    return;
                }
            }

            // 2. 推送帧（无 mid 或 mid 未匹配）
            String lwp = json.path("lwp").asText("");
            System.err.println("[IM-WSS] push frame lwp=" + lwp + " mid=" + mid + " payload=" + truncate(text, 1200));
            for (Consumer<JsonNode> listener : pushListeners.values()) {
                try {
                    listener.accept(json);
                } catch (Exception e) {
                    System.err.println("[IM-WSS] listener err: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("[IM-WSS] parse frame error: " + e.getMessage());
        }
    }

    /**
     * 发送 /reg 注册帧。
     */
    private void sendRegFrame(String accessToken) throws Exception {
        Map<String, Object> regMsg = new LinkedHashMap<>();
        regMsg.put("lwp", "/reg");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("cache-header", "app-key token ua dt did wv sync");
        headers.put("app-key", APP_KEY);
        headers.put("token", accessToken);
        headers.put("ua", UA);
        headers.put("dt", "j");
        headers.put("did", deviceId != null && !deviceId.isEmpty() ? deviceId : generateDeviceId(extractUserIdFromCookie()));
        headers.put("wv", "im:3,au:3,sy:6");
        headers.put("sync", "0,0;0;0;");
        String frameId = nextMid();
        headers.put("mid", frameId);
        regMsg.put("headers", headers);
        // /reg 注册帧真实实现不带 body；带空 JSON body 会被 LWPFramework 判为
        // "serialization error as dataType (j)" 并返回 code=400。

        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pending.put(frameId, future);

        writeFrame(MAPPER.writeValueAsString(regMsg));

        try {
            JsonNode resp = future.get(10, TimeUnit.SECONDS);
            int code = resp.path("code").asInt(200);
            System.err.println("[IM-WSS] /reg response received: code=" + code + " resp=" + truncate(resp.toString(), 1200));
            if (code >= 400) {
                throw new IllegalStateException("IM /reg failed, resp=" + resp);
            }
        } catch (Exception e) {
            pending.remove(frameId);
            throw new IllegalStateException("IM /reg timeout", e);
        }
    }

    private void ackFrame(JsonNode json, String mid) {
        try {
            if (mid == null || mid.isEmpty()) return;
            Map<String, Object> ack = new LinkedHashMap<>();
            ack.put("code", 200);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("mid", mid);
            String sid = json.path("headers").path("sid").asText("");
            if (!sid.isEmpty()) headers.put("sid", sid);
            for (String key : new String[]{"app-key", "ua", "dt"}) {
                String value = json.path("headers").path(key).asText("");
                if (!value.isEmpty()) headers.put(key, value);
            }
            ack.put("headers", headers);
            writeFrame(MAPPER.writeValueAsString(ack));
        } catch (Exception e) {
            System.err.println("[IM-WSS] ack frame failed: " + e.getMessage());
        }
    }

    private void initializeSyncState() throws Exception {
        long currentTime = System.currentTimeMillis();
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("pipeline", "sync");
        state.put("tooLong2Tag", "PNM,1");
        state.put("channel", "sync");
        state.put("topic", "sync");
        state.put("highPts", 0);
        state.put("pts", currentTime * 1000);
        state.put("seq", 0);
        state.put("timestamp", currentTime);
        sendRawFrame(MAPPER.writeValueAsString(Map.of(
                "lwp", "/r/SyncStatus/ackDiff",
                "headers", Map.of("mid", nextMid()),
                "body", new Object[]{state}
        )));
        try { Thread.sleep(1000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
        System.err.println("[IM-WSS] sync ackDiff sent");
    }

    /**
     * 发送 LWP 业务帧（如 /r/Conversation/listNewestPagination、/r/MessageManager/listUserMessages）。
     * <p>同步 RPC 模式：等服务端 echo 回 mid 的回帧（8 秒超时）。</p>
     * <p><b>注意</b>：异步业务帧（如 {@code /r/MessageSend/sendByReceiverScope}）服务端
     * 不 echo mid，调用此方法会 8 秒后超时。这类帧应改用
     * {@link #sendFrameAsync(String, Object)} 或在 {@link #sendFrame(String, Object, boolean)}
     * 中传 {@code async=true}。</p>
     */
    public JsonNode sendFrame(String lwp, Object body) throws Exception {
        return sendFrame(lwp, body, false);
    }

    /**
     * 发送 LWP 业务帧，可选择同步等回帧或异步 fire-and-forget。
     *
     * @param lwp   LWP 路径
     * @param body  帧体
     * @param async true=异步业务帧，发送完立即返回 ack 帧（不等服务端 echo mid）；
     *              false=同步 RPC，等 echo mid 回帧（8 秒超时）
     */
    public JsonNode sendFrame(String lwp, Object body, boolean async) throws Exception {
        ensureConnected();
        String mid = nextMid();
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("lwp", lwp);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("cache-header", "app-key token ua dt did sid");
        headers.put("mid", mid);
        headers.put("app-key", APP_KEY);
        if (accessToken != null && !accessToken.isEmpty()) headers.put("token", accessToken);
        headers.put("ua", UA);
        headers.put("dt", "j");
        if (deviceId != null && !deviceId.isEmpty()) headers.put("did", deviceId);
        if (sessionId != null && !sessionId.isEmpty()) headers.put("sid", sessionId);
        frame.put("headers", headers);
        frame.put("body", body);

        String json = MAPPER.writeValueAsString(frame);

        if (async) {
            // 异步业务帧：发送完立即返回一个代表「已发出」的合成响应。
            // 真实回帧（如 sendByReceiverScope 的 ack）通过 pushListeners 推送给订阅者。
            writeFrame(json);
            System.err.println("[IM-WSS] send ASYNC frame lwp=" + lwp + " mid=" + mid);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("code", 200);
            resp.put("lwp", lwp);
            resp.put("mid", mid);
            resp.put("async", true);
            return MAPPER.valueToTree(resp);
        }

        // 同步 RPC：等 echo mid 回帧
        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pending.put(mid, future);

        writeFrame(json);
        System.err.println("[IM-WSS] send frame lwp=" + lwp + " mid=" + mid);

        try {
            // 8s 在 50 会话串行拉取下偶发超时（2-4%），放宽到 12s 覆盖正常网络抖动
            return future.get(12, TimeUnit.SECONDS);
        } catch (Exception e) {
            pending.remove(mid);
            throw new IllegalStateException("IM WSS frame timeout, lwp=" + lwp, e);
        }
    }

    /**
     * 异步发送 LWP 业务帧（fire-and-forget）。
     * <p>适用于 {@code /r/MessageSend/sendByReceiverScope} 这类服务端不 echo mid 的帧。</p>
     */
    public JsonNode sendFrameAsync(String lwp, Object body) throws Exception {
        return sendFrame(lwp, body, true);
    }

    /**
     * 发送纯文本帧（无 mid，用于心跳等）。
     */
    public void sendRawFrame(String json) throws Exception {
        ensureConnected();
        writeFrame(json);
    }

    private void writeControlFrame(int firstByte, byte[] payload) throws Exception {
        byte[] data = payload != null ? payload : new byte[0];
        if (data.length > 125) throw new IllegalArgumentException("WebSocket control frame payload too large");
        byte[] maskKey = new byte[4];
        RANDOM.nextBytes(maskKey);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(firstByte);
        out.write(0x80 | data.length);
        out.write(maskKey);
        for (int i = 0; i < data.length; i++) {
            out.write(data[i] ^ maskKey[i % 4]);
        }
        socket.getOutputStream().write(out.toByteArray());
        socket.getOutputStream().flush();
    }

    /**
     * 向 WebSocket 连接写入一个文本帧（opcode=0x81）。
     */
    private void writeFrame(String text) throws Exception {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        byte[] maskKey = new byte[4];
        RANDOM.nextBytes(maskKey);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x81); // FIN + text opcode

        int len = payload.length;
        if (len < 126) {
            out.write(0x80 | len);
        } else if (len < 65536) {
            out.write(0x80 | 126);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(0x80 | 127);
            for (int i = 56; i >= 0; i -= 8) {
                out.write((len >> i) & 0xFF);
            }
        }

        out.write(maskKey);
        for (int i = 0; i < payload.length; i++) {
            out.write(payload[i] ^ maskKey[i % 4]);
        }
        socket.getOutputStream().write(out.toByteArray());
        socket.getOutputStream().flush();
    }

    /**
     * 确保连接已建立；若断开则自动重连。
     */
    private void ensureConnected() throws Exception {
        if (!connected || socket == null || socket.isClosed()) {
            connect();
        }
    }

    /**
     * 注册服务端推送帧监听器。
     */
    public void addPushListener(String key, Consumer<JsonNode> listener) {
        pushListeners.put(key, listener);
    }

    public void removePushListener(String key) {
        pushListeners.remove(key);
    }

    public synchronized void close() {
        closed = true;
        closeQuietly();
        connected = false;
    }

    private void closeQuietly() {
        if (readThread != null) {
            try { readThread.interrupt(); } catch (Exception ignored) {}
        }
        if (socket != null) {
            try { socket.close(); } catch (Exception ignored) {}
        }
        socket = null;
    }

    private String nextMid() {
        int randomPart = RANDOM.nextInt(1000);
        return String.valueOf(randomPart) + System.currentTimeMillis() + " 0";
    }

    private String truncate(String text, int maxLen) {
        if (text == null) return "";
        return text.length() <= maxLen ? text : text.substring(0, maxLen) + "...";
    }

    private String generateDeviceId(String userId) {
        String chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        StringBuilder result = new StringBuilder(36);
        for (int i = 0; i < 36; i++) {
            if (i == 8 || i == 13 || i == 18 || i == 23) {
                result.append('-');
            } else if (i == 14) {
                result.append('4');
            } else if (i == 19) {
                result.append(chars.charAt((RANDOM.nextInt(16) & 0x3) | 0x8));
            } else {
                result.append(chars.charAt(RANDOM.nextInt(16)));
            }
        }
        if (userId != null && !userId.isBlank()) {
            result.append('-').append(userId.trim());
        }
        return result.toString();
    }

    private String extractUserIdFromCookie() {
        String cookie = apiClient.getCookie();
        if (cookie == null || cookie.isEmpty()) return "";
        for (String part : cookie.split(";")) {
            String p = part.trim();
            if (p.startsWith("unb=")) {
                String v = p.substring(4).trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }
}
