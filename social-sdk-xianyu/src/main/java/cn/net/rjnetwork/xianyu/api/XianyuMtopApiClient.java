package cn.net.rjnetwork.xianyu.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 闲鱼 MTOP API 客户端
 * 通过 HTTP 直接调用 MTOP API，不需要浏览器。
 *
 * <p>实现要点：</p>
 * <ul>
 *   <li>自动预热 _m_h5_tk cookie（首次调用前打一次空请求让服务端下发该 cookie）</li>
 *   <li>每次请求自动计算 sign = md5(token + "&" + t + "&" + appKey + "&" + data)</li>
 *   <li>统一设置 Referer / Origin / x-sgext 等闲鱼风控必需头</li>
 *   <li>维护当前 cookie，可在登录成功后更新</li>
 * </ul>
 */
public class XianyuMtopApiClient {

    /** IM/滑块验证获取的 cookie（x5sec 等），与登录 cookie 合并使用 */
    private volatile String imCookieHeader;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String APP_KEY = "34839810";
    private static final String REFERER = "https://www.goofish.com/";
    private static final String ORIGIN = "https://www.goofish.com";
    private static final String USER_AGENT = XianyuRuntimeFingerprint.USER_AGENT;

    private volatile String cookie;
    private volatile boolean tokenPrimed = false;
    private final Map<String, String> baseHeaders = new HashMap<>();

    /** 当前使用的 httpClient（代理感知，每次创建时绑定当前代理） */
    private volatile HttpClient httpClient;

    /** 日志（java.util.logging 零依赖） */
    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(XianyuMtopApiClient.class.getName());

    /** 代理池管理器（可选，为 null 时退化为直连） */
    private final cn.net.rjnetwork.xianyu.proxy.core.ProxyPoolManager proxyPoolManager;

    /** 当前请求对应的账号 ID（用于从代理池获取代理） */
    private final Long accountId;

    /** 连接超时（毫秒） */
    private static final long CONNECT_TIMEOUT_MS = 30_000L;

    /**
     * 同一账号两次出站请求之间的最小间隔（毫秒）。
     * <p>闲鱼风控对「短时间内高频调用同一账号接口」非常敏感，多账号批量同步/擦亮时尤其容易踩线。
     * 这里在唯一的出站收口处做按账号节流，把突发请求摊平：</p>
     * <ul>
     *   <li>默认 200ms（≈5 请求/秒/账号），可通过 {@code -Dxianyu.request.min-interval-ms=0} 关闭；</li>
     *   <li>只按账号串行化，不影响不同账号之间的并发。</li>
     * </ul>
     */
    private static final long MIN_INTERVAL_MS = Long.getLong("xianyu.request.min-interval-ms", 200L);

    /** 单次等待上限：防止时钟回拨等异常导致线程被挂死 */
    private static final long MAX_THROTTLE_WAIT_MS = 3_000L;

    /** key = 账号 ID（无 ID 时退化为 cookie 哈希），value = 上一次请求发出的时间戳 */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> LAST_REQUEST_AT =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 失败重试次数 */
    private static final int MAX_RETRY_ON_PROXY_FAILURE = 3;

    public XianyuMtopApiClient(String cookie) {
        this(cookie, null, null);
    }

    /**
     * 代理感知的构造函数。
     *
     * @param cookie           当前账号 cookie
     * @param proxyPoolManager 代理池管理器，为 null 时退化为直连
     * @param accountId        当前请求的闲鱼账号 ID，用于从代理池获取对应的代理 IP
     */
    public XianyuMtopApiClient(String cookie,
                               cn.net.rjnetwork.xianyu.proxy.core.ProxyPoolManager proxyPoolManager,
                               Long accountId) {
        this.cookie = cookie != null ? cookie : "";
        this.proxyPoolManager = proxyPoolManager;
        this.accountId = accountId;
        this.baseHeaders.put("User-Agent", USER_AGENT);
        this.baseHeaders.put("Accept", "application/json");
        this.baseHeaders.put("Accept-Language", XianyuRuntimeFingerprint.ACCEPT_LANGUAGE);
        this.baseHeaders.put("Content-Type", "application/x-www-form-urlencoded");
        this.baseHeaders.put("Referer", REFERER);
        this.baseHeaders.put("Origin", ORIGIN);
        refreshHttpClient();
    }

    /**
     * 刷新 HttpClient，绑定当前账号对应的代理 IP。
     */
    private synchronized void refreshHttpClient() {
        java.net.http.HttpClient.Builder builder = java.net.http.HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(CONNECT_TIMEOUT_MS))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL);

        // 绑定代理
        cn.net.rjnetwork.xianyu.proxy.config.ProxyInfo proxy = null;
        if (proxyPoolManager != null && accountId != null) {
            proxy = proxyPoolManager.findBoundProxy(accountId).orElse(null);
        }

        if (proxy != null && proxy.isDirect()) {
            // 直连模式：跳过代理绑定
            log.info("[MTOP] 直连模式，跳过代理绑定, accountId=" + accountId);
        } else if (proxy != null && proxy.getHost() != null && !proxy.getHost().isBlank()) {
            builder.proxy(java.net.ProxySelector.of(
                    new java.net.InetSocketAddress(proxy.getHost(), proxy.getPort())));
            // 使用 final 局部变量捕获，确保匿名内部类可引用
            final cn.net.rjnetwork.xianyu.proxy.config.ProxyInfo p = proxy;
            if (p.getUsername() != null && !p.getUsername().isBlank()) {
                builder.authenticator(new java.net.Authenticator() {
                    @Override
                    protected java.net.PasswordAuthentication getPasswordAuthentication() {
                        return new java.net.PasswordAuthentication(
                                p.getUsername(),
                                (p.getPassword() != null ? p.getPassword() : "").toCharArray()
                        );
                    }
                });
            }
        }

        this.httpClient = builder.build();
    }

    /**
     * 当代理被封/失效时，自动换一个新代理。
     */
    private void switchProxyOnFailure() {
        if (proxyPoolManager == null || accountId == null) return;
        proxyPoolManager.unbind(accountId);
        refreshHttpClient();
    }

    /** 发送 GET 请求 */
    public JsonNode get(String url) {
        return send(url, "GET", null);
    }

    /** 发送 POST 请求（form-encoded body） */
    public JsonNode post(String url, String body) {
        return send(url, "POST", body);
    }

    /** 发送 POST 请求（JSON body） */
    public JsonNode postJson(String url, String jsonBody) {
        return send(url, "POST_JSON", jsonBody);
    }

    /**
     * 上传 multipart/form-data 文件到闲鱼 CDN（stream-upload.goofish.com）。
     * <p>真实抓包验证（XianYuApis upload_media + xianyu-auto-reply image_uploader）：</p>
     * <ul>
     *   <li>URL: https://stream-upload.goofish.com/api/upload.api?floderId=0&appkey=xy_chat&_input_charset=utf-8</li>
     *   <li>method: POST，Content-Type: multipart/form-data; boundary=...</li>
     *   <li>form 字段名: "file"，含 filename + Content-Type（image/png 或 video/mp4）</li>
     *   <li>headers: 同 mtop 调用（origin/referer/sec-* 等），不要 sign（流上传不走 mtop 签名）</li>
     *   <li>返回: {object: {url: "http://img.alicdn.com/...", pix: "WxH"}}（图片有 pix，视频无 pix 但有 url）</li>
     * </ul>
     *
     * @param url        完整上传 URL（含 query params）
     * @param fileBytes  文件二进制内容
     * @param filename   文件名（如 "1.jpg"）
     * @param contentType 文件 Content-Type（如 "image/png" / "video/mp4"）
     * @return 闲鱼返回 JSON，含 object.url（CDN 地址）和 object.pix（"宽x高"，视频可能无）
     */
    public JsonNode uploadMultipart(String url, byte[] fileBytes, String filename, String contentType) {
        throttle();
        try {
            // 拼 multipart body —— boundary + file part + end
            String boundary = "----xianyu-sdk-boundary-" + System.currentTimeMillis();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            String CRLF = "\r\n";

            // file part header
            buf.write(("--" + boundary + CRLF).getBytes(StandardCharsets.UTF_8));
            buf.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"" + CRLF).getBytes(StandardCharsets.UTF_8));
            buf.write(("Content-Type: " + contentType + CRLF).getBytes(StandardCharsets.UTF_8));
            buf.write(CRLF.getBytes(StandardCharsets.UTF_8));
            // file binary
            buf.write(fileBytes);
            buf.write(CRLF.getBytes(StandardCharsets.UTF_8));
            // end
            buf.write(("--" + boundary + "--" + CRLF).getBytes(StandardCharsets.UTF_8));

            byte[] body = buf.toByteArray();

            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .header("Accept", "*/*")
                    .header("Origin", ORIGIN)
                    .header("Referer", REFERER)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", XianyuRuntimeFingerprint.ACCEPT_LANGUAGE)
                    .header("Cookie", getMergedCookie())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            this.cookie = mergeCookieFromResponse(cookie, response);
            return MAPPER.readTree(response.body());
        } catch (Exception e) {
            lastErrorResponse = "Upload Error: " + e.getMessage();
            throw new IllegalStateException("MTOP uploadMultipart failed: " + e.getMessage(), e);
        }
    }

    /**
     * 调用 MTOP 接口的统一方法。
     *
     * @param api      接口名，如 mtop.taobao.idleuser.info.get
     * @param dataJson 业务数据 JSON 字符串
     * @return 响应 JSON
     */
    public JsonNode callMtop(String api, String dataJson) {
        return callMtop(api, "1.0", dataJson);
    }

    /**
     * 调用 MTOP 接口（可指定版本号）。
     * 部分接口要求特定 v，如上下架 mtop.taobao.idle.item.downshelf 要 v="2.0"。
     *
     * @param api      接口名
     * @param version  接口版本号，如 "1.0" / "2.0"；传 null 或空则用默认 "1.0"
     * @param dataJson 业务数据 JSON 字符串
     * @return 响应 JSON
     */
    public JsonNode callMtop(String api, String version, String dataJson) {
        // 预热失败时再试一次；仍失败则直接返回可恢复错误，避免拿旧 token 反复签名
        boolean primed = primeTokenIfNeeded();
        if (!primed) {
            tokenPrimed = false;
            primeTokenIfNeeded();
        }
        String v = (version != null && !version.isBlank()) ? version : "1.0";

        try {
            XianyuMtopRequestBuilder builder = new XianyuMtopRequestBuilder(api)
                    .setCookie(getMergedCookie())
                    .setVersion(v)
                    .setDataJson(dataJson != null ? dataJson : "{}");

            // 一次性构建 URL + body，共用同一 t/sign
            XianyuMtopRequestBuilder.MtopRequest req = builder.buildRequest();
            JsonNode resp = send(req.url, "POST", req.postBody);
            rememberBusinessError(resp);

            // 处理 token 过期 / 会话过期：重新预热（刷新 _m_h5_tk 并回收 Set-Cookie 里的
            // cookie2 等会话 cookie）后重试一次。
            // FAIL_SYS_SESSION_EXPIRED 也走这里：实测 MTOP 在缺少 _m_h5_tk 或 cookie2
            // 时会统一回该错误码，看起来像"登录过期"，但账号其实持有持久票据（sgcookie 365 天），
            // 预热即可恢复，不应直接判定业务失败。
            if (isTokenExpired(resp) || isSessionExpired(resp)) {
                tokenPrimed = false;
                // 关键：服务端返回 TOKEN_EXOIRED / SESSION_EXPIRED 时，必须先剔除旧 _m_h5_tk，
                // 否则 primeTokenIfNeeded() 只检查时间戳是否未过期就会直接复用旧 token，
                // 实测浏览器中残留的 _m_h5_tk（后缀未过期但绑定旧 cookie2）会导致重试
                // 永远用同一把错 token 签名，健康会话被误判 SESSION_EXPIRED 并推扫码。
                // 与独立探测脚本 mtop_probe.py 的 strip_token + prime 保持一致。
                this.cookie = stripMtopTokenCookies(this.cookie);
                this.imCookieHeader = stripMtopTokenCookies(this.imCookieHeader);
                // 预热失败不继续重试，否则拿旧 token 必然再次 TOKEN_EXOIRED
                if (!primeTokenIfNeeded()) {
                    return resp;
                }
                XianyuMtopRequestBuilder retry = new XianyuMtopRequestBuilder(api)
                        .setCookie(getMergedCookie())
                        .setVersion(v)
                        .setDataJson(dataJson != null ? dataJson : "{}");
                XianyuMtopRequestBuilder.MtopRequest retryReq = retry.buildRequest();
                JsonNode retryResp = send(retryReq.url, "POST", retryReq.postBody);
                rememberBusinessError(retryResp);
                if (isSessionExpired(retryResp)) {
                    // 仍失败：打印本次签名实际用到的关键 cookie 是否存在，避免继续靠猜排查
                    log.warning("[MTOP] api=" + api + " 重试后仍 SESSION_EXPIRED，"
                            + "关键 cookie 存在性: " + keyCookiePresence());
                }
                return retryResp;
            }
            return resp;
        } catch (Exception e) {
            lastErrorResponse = "CallMtop Error: api=" + api + ", err=" + e.getMessage();
            throw new IllegalStateException("MTOP call failed: api=" + api + ", err=" + e.getMessage(), e);
        }
    }

    /** ret 中是否含 FAIL_SYS_SESSION_EXPIRED。 */
    static boolean isSessionExpired(JsonNode resp) {
        if (resp == null) return false;
        JsonNode ret = resp.path("ret");
        if (!ret.isArray()) return false;
        for (JsonNode r : ret) {
            String v = r.asText("");
            if (v.toUpperCase(java.util.Locale.ROOT).contains("SESSION_EXPIRED")) return true;
        }
        return false;
    }

    /** 诊断用：返回 MTOP 签名所依赖的关键 cookie 是否存在（不含取值，避免泄漏）。 */
    String keyCookiePresence() {
        String cookie;
        try {
            cookie = getMergedCookie();
        } catch (Exception e) {
            return "获取合并 cookie 失败: " + e.getMessage();
        }
        if (cookie == null || cookie.isBlank()) {
            return "cookie 为空";
        }
        java.util.Set<String> names = new java.util.HashSet<>();
        for (String part : cookie.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0) names.add(p.substring(0, eq));
        }
        StringBuilder sb = new StringBuilder();
        for (String k : new String[]{"_m_h5_tk", "_m_h5_tk_enc", "cookie2", "unb", "sgcookie", "cna"}) {
            sb.append(k).append('=').append(names.contains(k) ? "有" : "缺失").append(' ');
        }
        return sb.toString().trim();
    }

    private JsonNode send(String url, String method, String body) {
        return sendWithRetry(url, method, body, MAX_RETRY_ON_PROXY_FAILURE);
    }

    /**
     * 按账号节流：保证同一账号两次出站请求至少间隔 {@link #MIN_INTERVAL_MS}。
     *
     * <p>用 {@code ConcurrentHashMap#compute} 对该 key 加桶锁，等待发生在锁内，
     * 因此同一账号天然串行、不同账号互不阻塞。等待上限 {@link #MAX_THROTTLE_WAIT_MS}。</p>
     */
    private void throttle() {
        if (MIN_INTERVAL_MS <= 0) {
            return;
        }
        String key = accountId != null
                ? "acc:" + accountId
                : "cookie:" + Integer.toHexString(String.valueOf(cookie).hashCode());
        try {
            LAST_REQUEST_AT.compute(key, (k, lastAt) -> {
                long now = System.currentTimeMillis();
                if (lastAt != null) {
                    long wait = Math.min(MIN_INTERVAL_MS - (now - lastAt), MAX_THROTTLE_WAIT_MS);
                    if (wait > 0) {
                        try {
                            Thread.sleep(wait);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return System.currentTimeMillis();
                        }
                        now = System.currentTimeMillis();
                    }
                }
                return now;
            });
        } catch (Exception e) {
            // 节流本身失败绝不能影响请求发出
            log.fine("[MTOP] throttle skipped: " + e.getMessage());
        }
    }

    /**
     * 带代理失败重试的 send。
     *
     * <p>重试策略：</p>
     * <ul>
     *   <li>连接超时 / IO 异常 → 换代理重试（最多 {@link #MAX_RETRY_ON_PROXY_FAILURE} 次）</li>
     *   <li>HTTP 5xx → 直接返回，由上层处理</li>
     *   <li>风控拦截 / 4xx → 直接返回，由上层 {@link #isRiskControlTriggered(JsonNode)} 识别</li>
     * </ul>
     */
    private JsonNode sendWithRetry(String url, String method, String body, int remainRetry) {
        throttle();
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30));

            for (Map.Entry<String, String> e : baseHeaders.entrySet()) {
                builder.header(e.getKey(), e.getValue());
            }
            builder.header("Cookie", getMergedCookie());

            if ("GET".equals(method)) {
                builder.GET();
            } else if ("POST".equals(method)) {
                builder.header("Content-Type", "application/x-www-form-urlencoded");
                builder.POST(HttpRequest.BodyPublishers.ofString(body != null ? body : ""));
            } else if ("POST_JSON".equals(method)) {
                builder.header("Content-Type", "application/json");
                builder.POST(HttpRequest.BodyPublishers.ofString(body != null ? body : "{}"));
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            // 更新 cookie（吸收 Set-Cookie）
            this.cookie = mergeCookieFromResponse(cookie, response);
            return MAPPER.readTree(response.body());
        } catch (Exception e) {
            // 代理连接失败（超时/拒绝/重置），且还有重试次数
            boolean isProxyError = e instanceof java.net.ConnectException
                    || e instanceof java.net.SocketTimeoutException
                    || e instanceof java.io.IOException;
            if (isProxyError && remainRetry > 0) {
                System.err.println("[MTOP] 代理连接失败，换代理重试, remainRetry=" + (remainRetry - 1) + ", err=" + e.getMessage());
                switchProxyOnFailure();
                return sendWithRetry(url, method, body, remainRetry - 1);
            }

            lastErrorResponse = "Error: " + e.getMessage();
            throw new IllegalStateException("MTOP " + method + " failed: " + e.getMessage(), e);
        }
    }

    private void rememberBusinessError(JsonNode resp) {
        if (resp == null) return;
        JsonNode ret = resp.path("ret");
        if (ret.isArray() && ret.size() > 0) {
            String r0 = ret.get(0).asText("");
            if (r0.startsWith("FAIL_") || r0.contains("RGV587") || r0.contains("punish") || r0.contains("captcha")) {
                lastErrorResponse = resp.toString();
            }
        }
    }

    /** 获取最后错误响应内容 */
    public String getLastErrorResponse() {
        return lastErrorResponse != null ? lastErrorResponse : "";
    }

    private String lastErrorResponse;

    /**
     * 预热 _m_h5_tk cookie：调用一次轻量接口让服务端下发该 cookie。
     * 闲鱼所有 MTOP 接口都需要 _m_h5_tk 中的 token 来计算 sign。
     *
     * @return {@code true} 预热成功（cookie 中已有未过期 _m_h5_tk）；
     *         {@code false} 预热失败（网络抖动 / 代理失败 / 服务端未下发），
     *         此时调用方不应继续签名请求，否则会反复得到 FAIL_SYS_TOKEN_EXOIRED。
     */
    public synchronized boolean primeTokenIfNeeded() {
        if (tokenPrimed && hasValidMtopToken(getMergedCookie())) return true;
        if (hasValidMtopToken(getMergedCookie())) {
            tokenPrimed = true;
            return true;
        }
        // _m_h5_tk 的后缀是过期时间戳。过期 token 继续带着请求会反复得到
        // FAIL_SYS_TOKEN_EXOIRED，必须先从登录 cookie 和 IM cookie 中剔除，让 MTOP 重新下发。
        this.cookie = stripMtopTokenCookies(this.cookie);
        this.imCookieHeader = stripMtopTokenCookies(this.imCookieHeader);
        try {
            // 用一个通用的 Gaia 接口做预热，不依赖登录态
            String dataJson = "{\"bizScene\":\"home\"}";
            XianyuMtopRequestBuilder builder = new XianyuMtopRequestBuilder(
                    "mtop.gaia.nodejs.gaia.idle.data.gw.v2.index.get")
                    .setCookie(getMergedCookie())
                    .setDataJson(dataJson);
            XianyuMtopRequestBuilder.MtopRequest req = builder.buildRequest();
            String url = req.url;
            String body = req.postBody;

            HttpRequest.Builder rb = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30));
            for (Map.Entry<String, String> e : baseHeaders.entrySet()) {
                rb.header(e.getKey(), e.getValue());
            }
            rb.header("Cookie", getMergedCookie())
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body));

            HttpResponse<String> response = httpClient.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            this.cookie = mergeCookieFromResponse(cookie, response);
            // 真正判定预热是否成功：新 cookie 中必须含未过期 _m_h5_tk
            boolean primed = hasValidMtopToken(getMergedCookie());
            if (primed) {
                tokenPrimed = true;
                return true;
            }
            // 预热未拿到合法 token，不置 tokenPrimed，允许下次重试
            return false;
        } catch (Exception e) {
            System.err.println("[MTOP primeTokenIfNeeded Error] " + e.getMessage());
            return false;
        }
    }

    /** 当前 cookie 中是否有未过期的 MTOP token。 */
    private boolean hasValidMtopToken(String cookieHeader) {
        String h5tk = XianyuMtopRequestBuilder.getCookieValue(cookieHeader, "_m_h5_tk");
        if (h5tk == null || h5tk.isBlank()) {
            h5tk = XianyuMtopRequestBuilder.getCookieValue(cookieHeader, "m_h5_tk");
        }
        if (h5tk == null || h5tk.isBlank()) return false;
        int idx = h5tk.indexOf('_');
        if (idx <= 0 || idx >= h5tk.length() - 1) return false;
        try {
            long expiresAt = Long.parseLong(h5tk.substring(idx + 1));
            return expiresAt > System.currentTimeMillis() + 60_000L;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 移除过期 MTOP token cookie，让下一次预热能拿到新的 _m_h5_tk。 */
    public static String stripMtopTokenCookies(String cookieHeader) {
        if (cookieHeader == null || cookieHeader.isBlank()) return cookieHeader;
        StringBuilder sb = new StringBuilder();
        for (String pair : cookieHeader.split(";")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String name = pair.substring(0, eq).trim();
            if ("_m_h5_tk".equals(name) || "_m_h5_tk_enc".equals(name) || "m_h5_tk".equals(name)) {
                continue;
            }
            if (sb.length() > 0) sb.append("; ");
            sb.append(name).append("=").append(pair.substring(eq + 1).trim());
        }
        return sb.toString();
    }

    /** 检查响应是否为 token 过期 */
    private boolean isTokenExpired(JsonNode resp) {
        if (resp == null) return false;
        JsonNode ret = resp.path("ret");
        if (!ret.isArray() || ret.size() == 0) return false;
        String r0 = ret.get(0).asText("");
        return r0.contains("FAIL_SYS_TOKEN_EXOIRED")
                || r0.contains("FAIL_SYS_ILLEGAL_REQUEST")
                || r0.contains("FAIL_SYS_TOKEN_EMPTY");
    }

    /** 检查是否触发风控（验证码/滑块/挤爆） */
    public boolean isRiskControlTriggered(JsonNode resp) {
        if (resp == null) return false;
        JsonNode ret = resp.path("ret");
        if (!ret.isArray() || ret.size() == 0) return false;
        String r0 = ret.get(0).asText("");
        return r0.contains("FAIL_SYS_USER_VALIDATE")
                || r0.contains("RGV587")
                || r0.contains("FAIL_SYS_ILLEGAL_ACCESS")
                || r0.contains("FAIL_BIZ_WUA_IS_MACHINE")
                || r0.contains("WUA_IS_MACHINE")
                || r0.contains("哎哟喂")
                || r0.contains("挤爆")
                || r0.contains("punish")
                || r0.contains("captcha")
                || r0.contains("validate");
    }

    /** 从 Set-Cookie 头合并到当前 cookie 字符串 */
    private static String mergeCookieFromResponse(String currentCookie, HttpResponse<?> response) {
        Map<String, String> cookies = new HashMap<>();
        if (currentCookie != null) {
            for (String pair : currentCookie.split(";")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
                }
            }
        }
        for (String sc : response.headers().allValues("set-cookie")) {
            if (sc == null || sc.isEmpty()) continue;
            int semi = sc.indexOf(';');
            String pair = semi > 0 ? sc.substring(0, semi) : sc;
            int eq = pair.indexOf('=');
            if (eq > 0) {
                cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    public String getCookie() {
        return cookie;
    }

    public cn.net.rjnetwork.xianyu.proxy.core.ProxyPoolManager getProxyPoolManager() {
        return proxyPoolManager;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getUserAgent() {
        return USER_AGENT;
    }

    public void updateCookie(String newCookie) {
        this.cookie = newCookie != null ? newCookie : "";
        this.tokenPrimed = false;
    }

    public String getImCookieHeader() {
        return imCookieHeader;
    }

    public void setImCookieHeader(String imCookieHeader) {
        this.imCookieHeader = imCookieHeader;
    }

    /**
     * 登录态权威 cookie：只能由 cookie_header 提供。
     * im_cookie_header 存在的意义是补充 x5sec 等风控 cookie；A1/A3 扫码续期只会更新
     * cookie_header，若允许 im_cookie_header 覆盖这些字段，旧的 cookie2 会让所有请求
     * 持续 FAIL_SYS_SESSION_EXPIRED（2027-01-02 扫码后实测复现）。
     */
    private static final Set<String> LOGIN_AUTHORITATIVE_COOKIES = Set.of(
            "cookie2", "unb", "sgcookie", "tracknick", "_tb_token_",
            "_m_h5_tk", "_m_h5_tk_enc", "m_h5_tk");

    /**
     * 获取合并后的 cookie：登录 cookie + IM/滑块验证 cookie（x5sec 等）。
     * 用于 WebSocket Upgrade 请求的 Cookie 头，确保风控 cookie 一并发送。
     */
    public String getMergedCookie() {
        if (imCookieHeader == null || imCookieHeader.isBlank()) {
            return cookie;
        }
        if (cookie == null || cookie.isBlank()) {
            return imCookieHeader;
        }
        // 合并：imCookieHeader 覆盖普通字段（x5sec 等），但登录态权威字段始终以 cookie 为准
        Map<String, String> merged = new HashMap<>();
        for (String pair : cookie.split(";")) {
            int eq = pair.indexOf('=');
            if (eq > 0) merged.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
        }
        for (String pair : imCookieHeader.split(";")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String name = pair.substring(0, eq).trim();
                if (!LOGIN_AUTHORITATIVE_COOKIES.contains(name)) {
                    merged.put(name, pair.substring(eq + 1).trim());
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : merged.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }
}
