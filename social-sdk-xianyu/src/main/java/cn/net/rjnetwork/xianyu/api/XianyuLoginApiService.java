package cn.net.rjnetwork.xianyu.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 闲鱼登录 API 服务
 * 支持三种登录方式：
 * 1. 二维码登录（推荐）— 生成 QR Code，轮询等待扫码确认
 * 2. Cookie 登录 — 传入已获取的 Cookie 直接登录
 * 3. 登录态检测 — 验证当前会话是否有效
 *
 * <p>注意：二维码登录使用独立 HttpClient（不与 MTOP API 共享），
 * 因为登录流程涉及 passport.goofish.com 的多步 Cookie 传递。</p>
 */
public class XianyuLoginApiService {

    // ==================== 常量 ====================
    private static final String PASSPORT_BASE = "https://passport.goofish.com";
    private static final String MINI_LOGIN_URL = "https://passport.goofish.com/mini_login.htm";
    private static final String GENERATE_QR_URL = "https://passport.goofish.com/newlogin/qrcode/generate.do";
    private static final String QUERY_QR_URL = "https://passport.goofish.com/newlogin/qrcode/query.do";
    private static final String H5_TK_API = "https://h5api.m.goofish.com/h5/mtop.gaia.nodejs.gaia.idle.data.gw.v2.index.get/1.0/";
    private static final String APP_KEY = "34839810";
    private static final int QR_EXPIRE_SECONDS = 300;
    private static final int POLL_INTERVAL_MS = 3000;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ==================== 字段 ====================
    private final HttpClient httpClient;
    private volatile String mtCookie;
    private final ConcurrentMap<String, InternalQrSession> qrSessions = new ConcurrentHashMap<>();

    public XianyuLoginApiService(String cookie) {
        this.mtCookie = cookie;
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(java.time.Duration.ofSeconds(15))
                .build();
    }

    /** 更新登录 Cookie（登录成功后调用，避免无参 checkLoginStatus 使用旧 cookie 误判）。 */
    public void updateCookie(String cookie) {
        this.mtCookie = cookie != null ? cookie : "";
    }

    // ==================== 二维码登录 ====================

    /**
     * 创建二维码登录会话
     *
     * @return QR 登录会话信息（包含 base64 二维码图片）
     */
    public QrLoginResult createQrLoginSession() {
        try {
            System.err.println("[SDK] createQrLoginSession START");
            InternalQrSession session = new InternalQrSession();
            session.sessionId = UUID.randomUUID().toString();
            session.status = "WAITING";

            // 第0步：先访问 passport.goofish.com 首页建立基础会话
            System.err.println("[SDK] Step 0: Visiting passport homepage to establish session...");
            visitPassportHomepage(session);

            // 第1步：预热 _m_h5_tk Cookie
            fetchMh5Tk(session);

            // 第2步：获取登录表单参数
            Map<String, String> loginParams = fetchLoginFormData(session);
            session.params.putAll(loginParams);

            // 第3步：生成二维码
            generateQrCode(session);

            // 二维码生成成功后，再设置 createdAt
            session.createdAt = Instant.now();
            System.err.println("[SDK] QR code generated, createdAt=" + session.createdAt);

            qrSessions.put(session.sessionId, session);
            System.err.println("[SDK] Session stored. Total sessions: " + qrSessions.size());
            return toPublicResult(session);
        } catch (Exception e) {
            System.err.println("[SDK] createQrLoginSession FAILED: " + e.getMessage());
            e.printStackTrace(System.err);
            QrLoginResult error = new QrLoginResult();
            error.success = false;
            error.message = "Failed to create QR login session: " + e.getMessage();
            return error;
        }
    }

    /**
     * 访问 passport 首页建立基础 Cookie 会话
     */
    private void visitPassportHomepage(InternalQrSession session) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(PASSPORT_BASE + "/"))
                .GET()
                .header("User-Agent", userAgent())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9")
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, response);
        System.err.println("[SDK] visitPassportHomepage - status: " + response.statusCode() + ", cookies: " + session.cookies);
    }

    /**
     * 轮询二维码状态
     *
     * @param sessionId 会话 ID
     * @return 二维码状态结果
     */
    public QrLoginResult pollQrStatus(String sessionId) {
        System.err.println("[SDK] pollQrStatus called, sessionId=" + sessionId);
        InternalQrSession session = qrSessions.get(sessionId);
        if (session == null) {
            System.err.println("[SDK] Session NOT FOUND in qrSessions map. Available keys: " + qrSessions.keySet());
            QrLoginResult result = new QrLoginResult();
            result.success = false;
            result.status = "NOT_FOUND";
            result.message = "QR login session not found";
            return result;
        }
        System.err.println("[SDK] Session found, current status=" + session.status + ", t=" + session.t + ", ck=" + session.ck);

        // 终态短路：SUCCESS / EXPIRED / CANCELLED / ERROR / VERIFICATION_REQUIRED 不再发请求
        // 避免对已确认的会话重复轮询，被服务端当作非法请求返回 EXPIRED
        if ("SUCCESS".equals(session.status)
                || "EXPIRED".equals(session.status)
                || "CANCELLED".equals(session.status)
                || "ERROR".equals(session.status)
                || "VERIFICATION_REQUIRED".equals(session.status)) {
            System.err.println("[SDK] Terminal status " + session.status + " — skip polling, return cached result");
            return toPublicResult(session);
        }

        // 检查过期
        if (isExpired(session) && !"SUCCESS".equals(session.status)
                && !"CANCELLED".equals(session.status) && !"EXPIRED".equals(session.status)) {
            session.status = "EXPIRED";
            return toPublicResult(session);
        }

        // 轮询状态
        try {
            pollQrStatusInternal(session);
        } catch (Exception e) {
            session.status = "ERROR";
            session.message = "Poll failed: " + e.getMessage();
        }

        return toPublicResult(session);
    }

    /**
     * 等待二维码登录完成（阻塞直到扫码成功/过期/取消）
     *
     * @param sessionId 会话 ID
     * @param timeoutSeconds 超时秒数
     * @return 登录结果（包含 Cookie）
     */
    public QrLoginResult waitForLogin(String sessionId, long timeoutSeconds) {
        InternalQrSession session = qrSessions.get(sessionId);
        if (session == null) {
            QrLoginResult result = new QrLoginResult();
            result.success = false;
            result.message = "Session not found";
            return result;
        }

        long startTime = System.currentTimeMillis();
        long timeoutMs = timeoutSeconds * 1000;

        while (System.currentTimeMillis() - startTime < timeoutMs) {
            QrLoginResult status = pollQrStatus(sessionId);

            if ("SUCCESS".equals(status.status)) {
                return status;
            }
            if ("EXPIRED".equals(status.status) || "CANCELLED".equals(status.status)
                    || "ERROR".equals(status.status) || "VERIFICATION_REQUIRED".equals(status.status)) {
                return status;
            }

            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        session.status = "EXPIRED";
        QrLoginResult result = toPublicResult(session);
        result.message = "Login timed out after " + timeoutSeconds + " seconds";
        return result;
    }

    /**
     * 取消二维码登录会话
     */
    public boolean cancelQrLogin(String sessionId) {
        InternalQrSession session = qrSessions.get(sessionId);
        if (session != null) {
            session.status = "CANCELLED";
            qrSessions.remove(sessionId);
            return true;
        }
        return false;
    }

    /**
     * 清理过期的二维码会话
     */
    public void cleanupExpiredSessions() {
        Iterator<Map.Entry<String, InternalQrSession>> it = qrSessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, InternalQrSession> entry = it.next();
            if (isExpired(entry.getValue())) {
                entry.getValue().status = "EXPIRED";
                it.remove();
            }
        }
    }

    // ==================== Cookie 登录 ====================

    /**
     * Cookie 登录 — 将传入的 Cookie 设置到 MTOP API 客户端
     *
     * @param cookieHeader Cookie 字符串
     * @return 登录结果
     */
    public LoginResult cookieLogin(String cookieHeader) {
        if (cookieHeader == null || cookieHeader.trim().isEmpty()) {
            LoginResult result = new LoginResult();
            result.success = false;
            result.message = "Cookie cannot be empty";
            return result;
        }

        LoginResult result = new LoginResult();
        result.success = true;
        result.cookieHeader = cookieHeader;
        result.message = "Cookie login successful";

        // 立即验证登录态
        boolean verified = verifyLoginWithCookie(cookieHeader);
        if (!verified) {
            result.message = "Cookie login succeeded but login verification failed";
        }

        return result;
    }

    /**
     * 用指定 Cookie 验证登录态
     */
    public boolean verifyLoginWithCookie(String cookieHeader) {
        return checkLoginStatus(cookieHeader).loggedIn;
    }

    // ==================== 登录态检测 ====================

    /**
     * 检测当前会话是否已登录
     *
     * @return 登录检测结果
     */
    public LoginStatusResult checkLoginStatus() {
        return checkLoginStatus(mtCookie);
    }

    /**
     * 检测指定 Cookie 的登录状态
     *
     * <p>通过 MTOP 接口 mtop.taobao.idlemessage.pc.loginuser.get 验证登录态
     * （真实抓包验证，返回 data.userId；旧接口名 mtop.alibaba.xianyu.user.userInfo.get
     * 已失效，返回 FAIL_SYS_API_NOT_FOUNDED 被误判为未登录）。
     * 新版 XianyuMtopApiClient 会自动预热 _m_h5_tk、计算 sign、设置 Referer/Origin，
     * 不再需要手动拼 URL 和签名。</p>
     */
    public LoginStatusResult checkLoginStatus(String cookieHeader) {
        LoginStatusResult result = new LoginStatusResult();

        if (cookieHeader == null || cookieHeader.trim().isEmpty()) {
            result.loggedIn = false;
            result.message = "Empty cookie";
            return result;
        }

        try {
            XianyuMtopApiClient client = new XianyuMtopApiClient(cookieHeader);
            JsonNode root = client.callMtop(
                    "mtop.taobao.idlemessage.pc.loginuser.get",
                    "{}");

            if (root == null) {
                result.loggedIn = false;
                result.message = "Check failed: no response";
                return result;
            }

            // 失败码：ret[0] 形如 "FAIL_SYS_xxx::描述"
            JsonNode ret = root.path("ret");
            if (ret.isArray() && ret.size() > 0) {
                String r0 = ret.get(0).asText("");
                // 仅登录态相关失败码判为未登录；接口不存在/系统错误等不属于 Cookie 失效
                if (isLoginFailureCode(r0)) {
                    result.loggedIn = false;
                    result.message = "Not logged in: " + r0;
                    return result;
                }
                if (r0.startsWith("FAIL_")) {
                    // FAIL_ 兜底前先排除可恢复的签名错误（token 过期/非法请求/token 缺失）。
                    // 这些是 _m_h5_tk 预热或网络抖动导致，登录态 cookie 本体仍然健康，
                    // 不应判成未登录触发整号刷新。返回 unknown 让上层走续期重试。
                    String upper = r0.toUpperCase();
                    if (upper.contains("TOKEN_EXOIRED")
                            || upper.contains("ILLEGAL_REQUEST")
                            || upper.contains("TOKEN_EMPTY")) {
                        result.loggedIn = false;
                        result.message = "Recoverable sign error: " + r0;
                        return result;
                    }
                    result.loggedIn = false;
                    result.message = "MTOP call failed: " + r0;
                    return result;
                }
            }

            JsonNode errorCode = root.path("errorCode");
            if (errorCode.isTextual() && errorCode.asText().contains("login")) {
                result.loggedIn = false;
                result.message = "Not logged in (login error detected)";
                return result;
            }

            JsonNode data = root.path("data");
            // 必须包含有效 userId 才视为已登录，避免空对象 {} 误判
            String userId = data.path("userId").asText("");
            if (data.isObject() && !userId.isEmpty()) {
                result.loggedIn = true;
                result.userId = data.path("userId").asText("");
                String nick = data.path("nickName").asText("");
                if (nick.isEmpty()) {
                    nick = data.path("nickname").asText("");
                }
                result.nickname = nick;
                result.avatar = data.path("avatar").asText("");
                result.message = "Logged in";
                result.rawData = root;
            } else {
                result.loggedIn = false;
                result.message = "Login status unknown";
            }
        } catch (Exception e) {
            result.loggedIn = false;
            result.message = "Check failed: " + e.getMessage();
        }

        return result;
    }

    /**
     * 判断 MTOP 失败码是否属于登录态失效（而非接口不存在/系统错误/限流等临时错误）。
     * <p>FAIL_SYS_API_NOT_FOUNDED（接口名不存在）不属于 Cookie 失效——它是接口命名/版本问题；
     * 限流（FAIL_SYS_RATE_LIMIT 等）与系统错误也不是登录问题，误判会让用户反复刷新 Cookie。</p>
     *
     * <p>特别注意：<b>token 过期（FAIL_SYS_TOKEN_EXOIRED）不是登录态失效</b>。
     * `_m_h5_tk` 是 MTOP 签名 token，寿命通常只有数小时到一天，过期后只需重新预热
     * 即可重新下发；而闲鱼真正的登录态 cookie（cookie2/unb/sgcookie 等）能存活几十天。
     * 若把 token 过期当成整号 cookie 失效，会出现"一天就报过期、但 cookie 实际还能活几十天"
     * 的误判。故 TOKEN_EXOIRED / ILLEGAL_REQUEST / TOKEN_EMPTY 等可恢复签名错误不在此列。</p>
     */
    private boolean isLoginFailureCode(String code) {
        if (code == null || code.isEmpty()) return false;
        String upper = code.toUpperCase();
        // 接口不存在 / API 名错误：不属于登录态失效
        if (upper.contains("API_NOT_FOUNDED") || upper.contains("API NOT FOUND")) {
            return false;
        }
        // token 过期 / 签名非法 / token 缺失：可恢复的签名错误，不是登录态失效
        if (upper.contains("TOKEN_EXOIRED")
                || upper.contains("ILLEGAL_REQUEST")
                || upper.contains("TOKEN_EMPTY")) {
            return false;
        }
        // 仅明确的登录态失效码才判为未登录：用户校验失败、会话过期、登录错误等
        return code.contains("mtop.permission.login-error")
                || upper.contains("USER_VALIDATE")
                || upper.contains("SESSION_EXPIRED")
                || upper.contains("_LOGIN")
                || upper.equals("FAIL_SYS_LOGIN");
    }

    // ==================== 私有方法 ====================

    private void fetchMh5Tk(InternalQrSession session) throws Exception {
        String dataJson = "{\"bizScene\":\"home\"}";
        primeMh5TokenCookies(session, dataJson);

        String tokenCookie = resolveMh5TokenCookie(session.cookies);
        if (tokenCookie == null || tokenCookie.trim().isEmpty()) {
            throw new RuntimeException("Missing _m_h5_tk cookie after warmup");
        }

        String token = extractTokenFromCookie(tokenCookie);
        String timestamp = String.valueOf(System.currentTimeMillis());
        String sign = md5Hex(token + "&" + timestamp + "&" + APP_KEY + "&" + dataJson);

        Map<String, String> params = buildMtopParams(dataJson, APP_KEY, timestamp, sign);

        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(H5_TK_API + "?" + buildQuery(params)))
                .POST(HttpRequest.BodyPublishers.noBody())
                .header("User-Agent", userAgent())
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", PASSPORT_BASE)
                .header("Referer", PASSPORT_BASE + "/")
                .header("Cookie", buildCookieHeader(session.cookies))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, response);
    }

    private void primeMh5TokenCookies(InternalQrSession session, String dataJson) throws Exception {
        String warmupTs = String.valueOf(System.currentTimeMillis());
        String warmupSign = md5Hex("&" + warmupTs + "&" + APP_KEY + "&" + dataJson);
        Map<String, String> warmupParams = buildMtopParams(dataJson, APP_KEY, warmupTs, warmupSign);

        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(H5_TK_API + "?" + buildQuery(warmupParams)))
                .GET()
                .header("User-Agent", userAgent())
                .header("Origin", PASSPORT_BASE)
                .header("Referer", PASSPORT_BASE + "/")
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, response);

        if (!resolveMh5TokenCookie(session.cookies).isBlank()) {
            return;
        }

        // 备用方案
        HttpRequest legacyRequest = HttpRequest.newBuilder(URI.create(H5_TK_API))
                .GET()
                .header("User-Agent", userAgent())
                .header("Origin", PASSPORT_BASE)
                .header("Referer", PASSPORT_BASE + "/")
                .header("Cookie", buildCookieHeader(session.cookies))
                .build();

        HttpResponse<String> legacyResponse = httpClient.send(legacyRequest, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, legacyResponse);
    }

    private Map<String, String> fetchLoginFormData(InternalQrSession session) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("lang", "zh_cn");
        params.put("appName", "xianyu");
        params.put("appEntrance", "web");
        params.put("styleType", "vertical");
        params.put("bizParams", "");
        params.put("notLoadSsoView", "false");
        params.put("notKeepLogin", "false");
        params.put("isMobile", "false");
        params.put("qrCodeFirst", "false");
        params.put("stie", "77");
        params.put("rnd", String.valueOf(Math.random()));

        String loginUrl = MINI_LOGIN_URL + "?" + buildQuery(params);
        System.err.println("[SDK] fetchLoginFormData - URL: " + loginUrl);
        System.err.println("[SDK] fetchLoginFormData - cookies before: " + session.cookies);

        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(loginUrl))
                .GET()
                .header("User-Agent", userAgent())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9")
                .header("Origin", PASSPORT_BASE)
                .header("Referer", PASSPORT_BASE + "/")
                .header("Cookie", buildCookieHeader(session.cookies))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, response);

        System.err.println("[SDK] fetchLoginFormData - response status: " + response.statusCode());
        System.err.println("[SDK] fetchLoginFormData - response body length: " + response.body().length());
        System.err.println("[SDK] fetchLoginFormData - cookies after: " + session.cookies);

        String html = response.body();

        // 从 mini_login.htm 页面提取风控参数（与浏览器 JS 行为一致）
        session.csrfToken = extractHtmlValue(html, "_csrf_token");
        session.umidToken = extractHtmlValue(html, "umidToken");
        session.hsiz = extractHtmlValue(html, "hsiz");
        session.bizParams = extractHtmlValue(html, "bizParams");
        if (session.bizParams == null || session.bizParams.isEmpty()) {
            session.bizParams = "taobaoBizLoginFrom=web";
        }
        System.err.println("[SDK] fetchLoginFormData - csrf=" + session.csrfToken
                + ", umid=" + session.umidToken + ", hsiz=" + session.hsiz
                + ", bizParams=" + session.bizParams);

        String viewDataJson = extractViewDataJson(html);
        if (viewDataJson.isBlank()) {
            throw new RuntimeException("Parse mini_login viewData failed");
        }

        System.err.println("[SDK] fetchLoginFormData - viewDataJson: " + viewDataJson);

        JsonNode root = MAPPER.readTree(viewDataJson);
        JsonNode loginFormData = root.path("loginFormData");
        if (!loginFormData.isObject()) {
            throw new RuntimeException("Missing loginFormData in viewData");
        }

        Map<String, Object> raw = MAPPER.convertValue(loginFormData,
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        Map<String, String> out = new LinkedHashMap<>();
        raw.forEach((k, v) -> {
            if (k != null && v != null) {
                out.put(k, v.toString());
            }
        });
        out.put("umidTag", "SERVER");

        System.err.println("[SDK] fetchLoginFormData - extracted loginFormData params: " + out);
        return out;
    }

    /**
     * 从 HTML 中提取 name="xxx" value="yyy" 或 JS 中 var xxx = "yyy" 形式的值。
     * 优先匹配隐藏 input，其次匹配 JS 赋值。
     */
    private String extractHtmlValue(String html, String name) {
        if (html == null || name == null) return "";
        // 匹配 name="xxx" value="yyy"（任意顺序）
        java.util.regex.Pattern p1 = java.util.regex.Pattern.compile(
                "name\\s*=\\s*\"" + java.util.regex.Pattern.quote(name) + "\"[^>]*value\\s*=\\s*\"([^\"]*)\"",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher m1 = p1.matcher(html);
        if (m1.find()) return m1.group(1);

        // 匹配 value="yyy" name="xxx"
        java.util.regex.Pattern p2 = java.util.regex.Pattern.compile(
                "value\\s*=\\s*\"([^\"]*)\"[^>]*name\\s*=\\s*\"" + java.util.regex.Pattern.quote(name) + "\"",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher m2 = p2.matcher(html);
        if (m2.find()) return m2.group(1);

        // 匹配 JS: xxx = "yyy" 或 xxx: "yyy"
        java.util.regex.Pattern p3 = java.util.regex.Pattern.compile(
                "[\"'']" + java.util.regex.Pattern.quote(name) + "[\"'']\\s*[:=]\\s*[\"'']([^\"'']*)[\"'']");
        java.util.regex.Matcher m3 = p3.matcher(html);
        if (m3.find()) return m3.group(1);

        // 兜底：input name="xxx" ... value='yyy'（单引号）
        java.util.regex.Pattern p4 = java.util.regex.Pattern.compile(
                "name\\s*=\\s*['\"]" + java.util.regex.Pattern.quote(name) + "['\"][^>]*value\\s*=\\s*['\"]([^'\"]*)['\"]",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher m4 = p4.matcher(html);
        if (m4.find()) return m4.group(1);

        return "";
    }

    private void generateQrCode(InternalQrSession session) throws Exception {
        // 与浏览器 CDP 抓包一致的 query 参数
        Map<String, String> qs = new LinkedHashMap<>();
        qs.put("appName", "xianyu");
        qs.put("fromSite", "77");
        qs.put("appEntrance", "web");
        if (session.csrfToken != null) qs.put("_csrf_token", session.csrfToken);
        if (session.umidToken != null) qs.put("umidToken", session.umidToken);
        if (session.hsiz != null) qs.put("hsiz", session.hsiz);
        qs.put("bizParams", session.bizParams != null ? session.bizParams : "taobaoBizLoginFrom=web");
        qs.put("mainPage", "false");
        qs.put("isMobile", "false");
        qs.put("lang", "zh_CN");
        qs.put("returnUrl", "");
        qs.put("umidTag", "SERVER");

        String url = GENERATE_QR_URL + "?" + buildQuery(qs);
        System.err.println("[SDK] generateQrCode - URL: " + url);
        System.err.println("[SDK] generateQrCode - cookies: " + session.cookies);

        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .GET()
                .header("User-Agent", userAgent())
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", PASSPORT_BASE)
                .header("Referer", MINI_LOGIN_URL + "?appName=xianyu&appEntrance=web&styleType=vertical&bizParams=&notLoadSsoView=false&notKeepLogin=false&isMobile=false&qrCodeFirst=false")
                .header("Cookie", buildCookieHeader(session.cookies))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, response);

        System.err.println("[SDK] generateQrCode - response status: " + response.statusCode());
        System.err.println("[SDK] generateQrCode - response body: " + response.body());

        JsonNode root = MAPPER.readTree(response.body());
        JsonNode content = root.path("content");
        if (!content.path("success").asBoolean(false)) {
            throw new RuntimeException("Generate QR failed: " + response.body());
        }

        JsonNode data = content.path("data");
        session.t = data.path("t").asText(null);
        session.ck = data.path("ck").asText(null);
        session.qrContent = data.path("codeContent").asText(null);

        // 提取 lgToken（从 codeContent URL 中）
        String lgToken = null;
        if (session.qrContent != null && session.qrContent.contains("lgToken=")) {
            int start = session.qrContent.indexOf("lgToken=") + 8;
            int end = session.qrContent.indexOf("&", start);
            if (end > 0) {
                lgToken = session.qrContent.substring(start, end);
            } else {
                lgToken = session.qrContent.substring(start);
            }
        }
        session.lgToken = lgToken;
        System.err.println("[SDK] Extracted lgToken: " + lgToken);

        if (session.qrContent == null) {
            throw new RuntimeException("QR codeContent is null");
        }

        // 生成 base64 二维码图片
        session.qrCodeDataUrl = generateBase64QrImage(session.qrContent);
    }

    /**
     * 跟发扫码确认后服务端下发的「保持在线」确认链接。
     * <p>官方登录页（havana-nlogin）在 CONFIRMED 后读取
     * {@code keepLoginConfirmPayload.dynamicUrl} 并请求它，以此换取持久级登录票据；
     * 请求必须携带当前登录 cookie，响应 Set-Cookie 需合并回 jar。</p>
     * 任何失败都只降级为「拿不到持久票据」，不影响登录本身成功。
     */
    private void followKeepLoginConfirm(InternalQrSession session, JsonNode data) {
        if (session == null || data == null) return;
        JsonNode payload = data.path("keepLoginConfirmPayload");
        if (!payload.isObject()) payload = data.path("keepLoginConfirmDialogPayload");
        if (!payload.isObject()) payload = data.path("keepLoginConfirmSilentDialogPayload");
        if (!payload.isObject()) {
            System.err.println("[QR LOGIN] no keepLoginConfirmPayload in CONFIRMED response");
            return;
        }
        JsonNode dyn = payload.path("dynamicUrl");
        if (!dyn.isObject() || dyn.isEmpty()) {
            System.err.println("[QR LOGIN] keepLoginConfirmPayload has no dynamicUrl map");
            return;
        }
        java.util.Iterator<String> names = dyn.fieldNames();
        while (names.hasNext()) {
            String code = names.next();
            String url = dyn.path(code).asText(null);
            if (url == null || url.isBlank()) continue;
            if (url.startsWith("//")) url = "https:" + url;
            try {
                // 官方前端点「保持」的实现是 location.href = dynamicUrl[code]
                // （已在 havana-nlogin/0.10.39/index.js 中确认 OPEN_URL_BY_REDIRECT:location.href=t），
                // 即一次普通 GET 导航。持久票据（unb/sgcookie/tracknick）可能出现在
                // 后续 302 的响应里，因此必须手动逐跳跟随并在每一跳合并 Set-Cookie：
                // 交给 HttpClient 自动重定向不会把中间跳的 cookie 合并回我们的 jar。
                String cur = url;
                long best = 0L;
                for (int hop = 0; hop < 8 && cur != null; hop++) {
                    HttpRequest req = HttpRequest.newBuilder(URI.create(cur))
                            .GET()
                            .header("User-Agent", userAgent())
                            .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                            .header("Origin", PASSPORT_BASE)
                            .header("Referer", MINI_LOGIN_URL)
                            .header("Cookie", buildCookieHeader(session.cookies))
                            .build();
                    HttpResponse<String> r = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                    mergeSetCookies(session.cookies, r);
                    long ma = scanLongestMaxAge(r);
                    if (ma > best) {
                        best = ma;
                    }
                    int sc = r.statusCode();
                    String loc = r.headers().firstValue("location").orElse(null);
                    System.err.println("[QR LOGIN] keepLoginConfirm code=" + code + " hop=" + hop
                            + " status=" + sc + " maxAgeSec=" + ma
                            + " cookieNames=" + new java.util.TreeSet<>(session.cookies.keySet())
                            + " url=" + (cur.length() > 140 ? cur.substring(0, 140) : cur));
                    if (sc >= 300 && sc < 400 && loc != null && !loc.isBlank()) {
                        cur = loc.startsWith("http") ? loc : URI.create(cur).resolve(loc).toString();
                    } else {
                        cur = null;
                    }
                }
                if (best > session.longestCookieMaxAgeSeconds) {
                    session.longestCookieMaxAgeSeconds = best;
                }
                boolean ticket = session.cookies.containsKey("unb")
                        && (session.cookies.containsKey("sgcookie") || session.cookies.containsKey("tracknick"));
                System.err.println("[QR LOGIN] keepLoginConfirm code=" + code
                        + " 最终持久票据=" + (ticket ? "LONG_TERM" : "SHORT_OR_SESSION_ONLY"));
            } catch (Exception e) {
                System.err.println("[QR LOGIN] keepLoginConfirm follow failed code=" + code
                        + " err=" + e.getMessage());
            }
        }
    }

    private void pollQrStatusInternal(InternalQrSession session) throws Exception {
        // 与浏览器 CDP 抓包一致的轮询参数
        // 真实 PostData: t=&ck=&ua=&appName=xianyu&appEntrance=web&_csrf_token=&umidToken=&hsiz=&
        //               bizParams=taobaoBizLoginFrom=web&mainPage=false&isMobile=false&lang=zh_CN&
        //               returnUrl=&fromSite=77&umidTag=SERVER&navlanguage=zh-CN&navUserAgent=...
        Map<String, String> body = new LinkedHashMap<>();
        body.put("t", session.t != null ? session.t : "");
        body.put("ck", session.ck != null ? session.ck : "");
        // ua 字段在浏览器中由前端 JS 风控 SDK 生成；服务端允许为空，但不能缺该字段
        body.put("ua", "");
        body.put("appName", "xianyu");
        body.put("appEntrance", "web");
        body.put("_csrf_token", session.csrfToken != null ? session.csrfToken : "");
        body.put("umidToken", session.umidToken != null ? session.umidToken : "");
        body.put("hsiz", session.hsiz != null ? session.hsiz : "");
        body.put("bizParams", session.bizParams != null ? session.bizParams : "taobaoBizLoginFrom=web");
        body.put("mainPage", "false");
        body.put("isMobile", "false");
        body.put("lang", "zh_CN");
        body.put("returnUrl", "");
        body.put("fromSite", "77");
        body.put("umidTag", "SERVER");
        body.put("navlanguage", session.navlanguage != null ? session.navlanguage : "zh-CN");
        body.put("navUserAgent", userAgent());
        // 2026-12-29 CDP 活体抓包（官方登录页真实发出的 generate.do / query.do）确认：
        // 扫码流【不存在 keepLogin / notKeepLogin 字段】。「保持在线」只出现在密码/短信登录
        // （havana-nlogin index.js: getCommonLoginData({..., keepLogin})）与手机端确认页，
        // 因此 web 侧无法通过加参数申请长期票据；此处不得私自添加官方未发送的字段，
        // 否则请求指纹与真实浏览器不一致，反而增加风控判定风险。

        String pollUrl = QUERY_QR_URL + "?appName=xianyu&fromSite=77";
        System.err.println("[SDK] pollQrStatusInternal - URL: " + pollUrl);
        System.err.println("[SDK] pollQrStatusInternal - body: " + buildQuery(body));

        HttpRequest request = HttpRequest.newBuilder(URI.create(pollUrl))
                .POST(HttpRequest.BodyPublishers.ofString(buildQuery(body)))
                .header("User-Agent", userAgent())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", PASSPORT_BASE)
                .header("Referer", MINI_LOGIN_URL + "?appName=xianyu&appEntrance=web&styleType=vertical&bizParams=&notLoadSsoView=false&notKeepLogin=false&isMobile=false&qrCodeFirst=false")
                .header("Cookie", buildCookieHeader(session.cookies))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        mergeSetCookies(session.cookies, response);

        System.err.println("[QR POLL] Status=" + response.statusCode() + " Body=" + response.body());

        JsonNode root = MAPPER.readTree(response.body());
        JsonNode data = root.path("content").path("data");
        String qrStatus = data.path("qrCodeStatus").asText(null);

        if (qrStatus == null) {
            session.status = "ERROR";
            session.message = "Missing qrCodeStatus: " + response.body();
            return;
        }

        switch (qrStatus) {
            case "NEW":
                session.status = "WAITING";
                break;
            case "SCANED":
                session.status = "SCANNED";
                break;
            case "EXPIRED":
                session.status = "EXPIRED";
                break;
            case "CONFIRMED":
                boolean iframeRedirect = data.path("iframeRedirect").asBoolean(false);
                if (iframeRedirect) {
                    session.status = "VERIFICATION_REQUIRED";
                    session.verificationUrl = data.path("iframeRedirectUrl").asText(null);
                } else {
                    session.status = "SUCCESS";
                    // 服务端在扫码确认后可能下发「保持在线」确认链接（keepLoginConfirmPayload.dynamicUrl）。
                    // 官方登录页会去请求它，从而换取持久票据（实测容器 jar：unb≈3天、
                    // sgcookie/tracknick≈365天）；此前 SDK 直接跳过该步，只拿到会话级票据，
                    // 于是账号约 24h 即被服务端回收。
                    followKeepLoginConfirm(session, data);
                    session.unb = session.cookies.get("unb");
                    session.cookieHeader = buildCookieHeader(session.cookies);
                    // 客观判定服务端到底发的是长期票据还是会话级票据：
                    // 只看 Set-Cookie 的 Max-Age / Expires，不猜字段名。
                    session.longestCookieMaxAgeSeconds = scanLongestMaxAge(response);
                    session.loginTicketType = session.longestCookieMaxAgeSeconds >= 7L * 24 * 3600
                            ? "LONG_TERM" : "SHORT_OR_SESSION_ONLY";
                    System.err.println("[QR LOGIN] ticketType=" + session.loginTicketType
                            + " longestCookieMaxAgeSeconds=" + session.longestCookieMaxAgeSeconds);
                }
                break;
            default:
                session.status = "CANCELLED";
                break;
        }
    }

    // ==================== 工具方法 ====================

    private boolean isExpired(InternalQrSession session) {
        return session == null || session.createdAt == null
                || Instant.now().isAfter(session.createdAt.plusSeconds(QR_EXPIRE_SECONDS));
    }

    private void mergeSetCookies(Map<String, String> target, HttpResponse<?> response) {
        if (target == null || response == null) return;
        try {
            for (String setCookie : response.headers().allValues("set-cookie")) {
                if (setCookie == null || setCookie.trim().isEmpty()) continue;
                int semi = setCookie.indexOf(';');
                String pair = semi > 0 ? setCookie.substring(0, semi) : setCookie;
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String key = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                if (!key.isEmpty() && value != null) {
                    target.put(key, value);
                }
            }
        } catch (Exception ignore) {}
    }

    /** 扫描响应 Set-Cookie 中最长的 Max-Age / Expires 存活秒数（判定票据持久性用）。 */
    private static long scanLongestMaxAge(HttpResponse<?> response) {
        long best = 0;
        if (response == null) return 0;
        java.time.OffsetDateTime now = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter
                .ofPattern("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
                .withZone(java.time.ZoneOffset.UTC);
        for (String sc : response.headers().allValues("set-cookie")) {
            if (sc == null || sc.isEmpty()) continue;
            String lower = sc.toLowerCase(java.util.Locale.ROOT);
            int ma = lower.indexOf("max-age=");
            if (ma > 0) {
                try {
                    long v = Long.parseLong(lower.substring(ma + 8).split(";")[0].trim());
                    if (v > best) best = v;
                } catch (Exception ignore) { }
            }
            int ex = lower.indexOf("expires=");
            if (ex > 0) {
                try {
                    String raw = sc.substring(ex + 8).split(";")[0].trim();
                    java.time.OffsetDateTime t = java.time.OffsetDateTime.parse(raw, fmt);
                    long secs = java.time.Duration.between(now, t).getSeconds();
                    if (secs > best) best = secs;
                } catch (Exception ignore) { }
            }
        }
        return best;
    }

    private String resolveMh5TokenCookie(Map<String, String> cookies) {
        if (cookies == null) return "";
        return firstNonBlank(cookies.get("m_h5_tk"), cookies.get("_m_h5_tk"));
    }

    private String extractTokenFromCookie(String tokenCookie) {
        if (tokenCookie == null) return "";
        int idx = tokenCookie.indexOf('_');
        return idx > 0 ? tokenCookie.substring(0, idx) : tokenCookie;
    }

    private String buildCookieHeader(Map<String, String> cookies) {
        if (cookies == null || cookies.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (e.getKey() != null && !e.getKey().isEmpty() && e.getValue() != null) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(e.getKey()).append("=").append(e.getValue());
            }
        }
        return sb.toString();
    }

    private String buildQuery(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() == null) continue;
            if (sb.length() > 0) sb.append("&");
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
                    .append("=").append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private Map<String, String> buildMtopParams(String dataJson, String appKey, String timestamp, String sign) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("jsv", "2.7.2");
        params.put("appKey", appKey);
        params.put("t", timestamp);
        params.put("sign", sign);
        params.put("v", "1.0");
        params.put("type", "originaljson");
        params.put("dataType", "json");
        params.put("timeout", "20000");
        params.put("api", "mtop.gaia.nodejs.gaia.idle.data.gw.v2.index.get");
        params.put("data", dataJson);
        return params;
    }

    private String md5Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("MD5 failed", e);
        }
    }

    private String extractViewDataJson(String html) {
        if (html == null) return "";
        int markerIdx = html.indexOf("window.viewData");
        if (markerIdx < 0) return "";
        int eqIdx = html.indexOf("=", markerIdx);
        if (eqIdx < 0) return "";
        int startBrace = html.indexOf('{', eqIdx);
        if (startBrace < 0) return "";

        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = startBrace; i < html.length(); i++) {
            char c = html.charAt(i);
            if (inString) {
                if (escape) { escape = false; }
                else if (c == '\\') { escape = true; }
                else if (c == '"') { inString = false; }
                continue;
            }
            if (c == '"') { inString = true; continue; }
            if (c == '{') { depth++; continue; }
            if (c == '}') {
                depth--;
                if (depth == 0) return html.substring(startBrace, i + 1);
            }
        }
        return "";
    }

    private String generateBase64QrImage(String content) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L);
            hints.put(EncodeHintType.MARGIN, 1);

            BitMatrix matrix = new MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, 300, 300, hints);
            BufferedImage image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < matrix.getWidth(); x++) {
                for (int y = 0; y < matrix.getHeight(); y++) {
                    image.setRGB(x, y, matrix.get(x, y) ? 0x000000 : 0xFFFFFF);
                }
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "PNG", baos);
            String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());
            return "data:image/png;base64," + base64;
        } catch (Exception e) {
            return "";
        }
    }

    private String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return "";
    }

    private String userAgent() {
        return XianyuRuntimeFingerprint.USER_AGENT;
    }

    private QrLoginResult toPublicResult(InternalQrSession src) {
        QrLoginResult dst = new QrLoginResult();
        dst.success = "SUCCESS".equals(src.status);
        dst.sessionId = src.sessionId;
        dst.status = src.status;
        dst.qrContent = src.qrContent;
        dst.qrCodeDataUrl = src.qrCodeDataUrl;
        dst.cookieHeader = src.cookieHeader;
        dst.unb = src.unb;
        dst.verificationUrl = src.verificationUrl;
        dst.message = src.message;
        dst.createdAt = src.createdAt != null ? src.createdAt.toEpochMilli() : null;
        return dst;
    }

    // ==================== 内部会话 ====================

    private static class InternalQrSession {
        String sessionId;
        String status = "WAITING";
        String qrContent;
        String qrCodeDataUrl;
        String verificationUrl;
        String cookieHeader;
        String unb;
        String t;
        String ck;
        String lgToken;
        // 从 mini_login.htm 页面提取的风控参数
        String csrfToken;
        String umidToken;
        String hsiz;
        String bizParams;
        String navlanguage = "zh-CN";
        /** 登录成功响应里最长的 cookie 存活秒数（判定长期票据 vs 会话票据）。 */
        long longestCookieMaxAgeSeconds;
        /** LONG_TERM / SHORT_OR_SESSION_ONLY。 */
        String loginTicketType;
        String message;
        Instant createdAt;
        final Map<String, String> cookies = new LinkedHashMap<>();
        final Map<String, String> params = new LinkedHashMap<>();
    }

    // ==================== 公开结果 ====================

    /**
     * 二维码登录结果
     */
    public static class QrLoginResult {
        public boolean success;
        public String sessionId;
        public String status;       // WAITING / SCANNED / SUCCESS / EXPIRED / CANCELLED / ERROR / VERIFICATION_REQUIRED
        public String qrContent;    // 二维码原始内容
        public String qrCodeDataUrl; // base64 PNG 二维码图片
        public String cookieHeader;  // 登录成功后 Cookie
        public String unb;           // 登录成功后 unb cookie
        public String verificationUrl; // 需要验证时的跳转 URL
        /** LONG_TERM / SHORT_OR_SESSION_ONLY：服务端是否真的给了长期票据。 */
        public String loginTicketType;
        /** 登录响应中最长 cookie 存活秒数，用于判断「保持在线」是否生效。 */
        public long loginTicketMaxAgeSeconds;
        public String message;
        public Long createdAt;

        public QrLoginResult() {}
    }

    /**
     * 登录检测结果
     */
    public static class LoginStatusResult {
        public boolean loggedIn;
        public String userId;
        public String nickname;
        public String avatar;
        public String message;
        public JsonNode rawData;

        public LoginStatusResult() {}
    }

    /**
     * Cookie 登录结果
     */
    public static class LoginResult {
        public boolean success;
        public String cookieHeader;
        public String message;

        public LoginResult() {}
    }
}


