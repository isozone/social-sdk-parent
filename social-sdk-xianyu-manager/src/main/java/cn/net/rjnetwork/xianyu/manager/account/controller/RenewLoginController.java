package cn.net.rjnetwork.xianyu.manager.account.controller;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.renew.service.CookieRenewService;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chrome 内扫码登录（登录态人工恢复链路的 human-in-the-loop 交接点）。
 * <ol>
 *   <li>POST chrome-start：启动账号绑定的 Chrome 容器并导航到闲鱼登录页；</li>
 *   <li>用户用闲鱼 App 扫码并确认登录；</li>
 *   <li>GET chrome-status：前端轮询——经 CDP 从容器 cookie jar 提取 cookie，
 *       校验登录态后自动回写账号（ACTIVE），无需人工搬运。</li>
 * </ol>
 * 会话状态保存在本进程内存（单实例部署），账号维度一条。
 */
@RestController
@RequestMapping("/api/accounts/{accountId}/login-renew")
public class RenewLoginController {

    private static final Logger log = LoggerFactory.getLogger(RenewLoginController.class);

    /** 闲鱼扫码登录页（登录成功后停留 goofish，cookie 全量落在容器 jar） */
    /**
     * 闲鱼扫码登录页。
     * <p>此前用的是 {@code https://login.goofish.com/?redirectUrl=...}，实测该地址在
     * 容器仍持有旧 cookie 时不会渲染扫码 UI（页面落到空态插画），用户看不到二维码。
     * 这里改为官方登录组件页本身：CDP 实测其 DOM 含
     * {@code .qrcode-title「手机扫码安全登录」} 与 {@code .keep-login-confirm} 弹窗，
     * 即二维码与「保持登录」确认都在这个页面上。</p>
     */
    public static final String LOGIN_URL =
            "https://passport.goofish.com/mini_login.htm?appName=xianyu&appEntrance=web"
                    + "&fromSite=77&isMobile=false&lang=zh_CN&returnUrl=";

    /**
     * 闲鱼（淘宝账号体系）退出登录地址。
     * <p>实测 {@code login.taobao.com/member/logout.jhtml} 返回 302 跳转到
     * {@code havanaone/login/logout.htm}，是官方退出通道。容器处于登录态时
     * {@code mini_login.htm} 会直接回跳首页而不渲染扫码 UI，因此必须先退出。</p>
     */
    public static final String LOGOUT_URL =
            "https://login.taobao.com/member/logout.jhtml?f=top"
                    + "&redirectURL=https%3A%2F%2Fwww.goofish.com%2F";

    /**
     * 续期成功后 cookieExpiresAt 的重置窗口（小时），与 {@code CookieRenewService#RENEWED_COOKIE_HORIZON_HOURS} 一致。
     * <p>保守值 20h（小于实测 ~24h 硬 TTL，留检测余量）；到期只作为「需要优先续期」信号，不直接判死。</p>
     */
    private static final int RENEWED_COOKIE_HORIZON_HOURS = 20;

    private final AccountMapper accountMapper;
    private final AccountService accountService;
    private final CookieRenewService cookieRenewService;

    private final Map<Long, RenewSession> sessions = new ConcurrentHashMap<>();

    public RenewLoginController(AccountMapper accountMapper, AccountService accountService,
                                CookieRenewService cookieRenewService) {
        this.accountMapper = accountMapper;
        this.accountService = accountService;
        this.cookieRenewService = cookieRenewService;
    }

    /** 会话（内存态）：记录开始时间，用于前端展示与超时提示 */
    public static class RenewSession {
        public final LocalDateTime startedAt = LocalDateTime.now();
        /** 打开登录页时的 cookie2 基线（清空后通常为空）。
         *  只有与它不同才说明本次扫码真的换发了新会话。 */
        public volatile String baselineCookie2;
        /** 上一次轮询看到的 cookie 指纹；未变化就不重复打外网校验 */
        public volatile String lastCookieFingerprint;
        /** 「保持登录」守护线程；登录成功后立即中断，避免残留 CDP 轮询占资源 */
        public volatile Thread keepLoginWatcher;
    }

    private void interruptWatcher(RenewSession s) {
        if (s != null && s.keepLoginWatcher != null) {
            s.keepLoginWatcher.interrupt();
            s.keepLoginWatcher = null;
        }
    }

    /** 预检：账号存在性检查（Chrome 可执行文件检测在启动步骤内完成并返回明确错误）。 */
    @PostMapping("/chrome-check")
    public ApiResponse<Map<String, Object>> chromeCheck(@PathVariable Long accountId) {
        XianyuAccount acc = accountMapper.selectById(accountId);
        if (acc == null) {
            return ApiResponse.ok(Map.of("ready", false, "message", "账号不存在"));
        }
        return ApiResponse.ok(Map.of("ready", true, "message", "环境就绪，可打开 Chrome 登录页"));
    }

    /** 启动 Chrome 容器并导航到闲鱼登录页。 */
    @PostMapping("/chrome-start")
    public ApiResponse<Map<String, Object>> chromeStart(@PathVariable Long accountId) {
        XianyuAccount acc = accountMapper.selectById(accountId);
        if (acc == null) {
            return ApiResponse.fail("NOT_FOUND", "账号不存在");
        }
        boolean launched = accountService.launchChromeContainer(acc);
        if (!launched) {
            log.warn("[RENEW] account {} chrome container launch failed", accountId);
            return ApiResponse.fail("CHROME_FAIL", "Chrome 容器启动失败，请查看服务日志（常见原因：chrome.executable-path 未配置或缺少依赖库）");
        }
        // 关键 1：挂续登守卫。A1 保活会把同一标签页导航到 goofish 个人页并回注历史 cookie，
        // 实测导致刚打开的登录页被覆盖成空态，用户无法扫码。
        cookieRenewService.setReloginGuard(accountId, true);
        // 关键 2：先清空容器 cookie。容器会注入历史 cookie，登录页检测到旧登录态
        // 就不渲染扫码 UI。
        // 关键 3：先走官方退出通道。容器若仍是登录态，mini_login.htm 会直接回跳首页，
        // 不渲染扫码 UI（实测容器只剩 www.goofish.com/personal，弹窗里只有空态画面）。
        cookieRenewService.navigatePageTo(acc, LOGOUT_URL);
        sleepQuietly(800);
        cookieRenewService.clearContainerCookies(acc);
        boolean navigated = cookieRenewService.navigatePageTo(acc, LOGIN_URL);
        if (!navigated) {
            return ApiResponse.fail("NAV_FAIL", "打开登录页失败，请重试或查看服务日志");
        }
        RenewSession fresh = new RenewSession();
        // 记录基线：此时容器会话 cookie 已清空，正常应为 null；若仍有值说明清空未生效，
        // 后续必须看到不同值才承认是本次扫码换来的会话。
        fresh.baselineCookie2 = CookieRenewService.cookieValue(
                cookieRenewService.extractCookieHeaderViaCdp(acc).orElse(""), "cookie2");
        interruptWatcher(sessions.put(accountId, fresh));
        // Chrome 为 headless，扫码后出现的「保持登录状态」弹窗人工看不见也点不到，
        // 而页面 8 秒后会自动选「不保持」，导致只拿到会话级 cookie、约 24h 即失效。
        // 因此开启守护线程，在用户扫码期间抢在倒计时前自动点「保持」。
        fresh.keepLoginWatcher = cookieRenewService.startKeepLoginWatcher(acc, 180_000L);
        log.info("[RENEW] account {} chrome login session started, keep-login watcher on", accountId);
        return ApiResponse.ok(Map.of(
                "sessionId", accountId,
                "status", "WAITING_SCAN",
                "message", "登录页已打开，请用闲鱼 App 扫码并确认登录"));
    }

    /** 退出容器内的登录态并重新打开扫码页（容器已登录时不出二维码）。 */
    @PostMapping("/chrome-logout")
    public ApiResponse<Map<String, Object>> chromeLogout(@PathVariable Long accountId) {
        XianyuAccount acc = accountMapper.selectById(accountId);
        if (acc == null) {
            return ApiResponse.fail("NOT_FOUND", "账号不存在");
        }
        cookieRenewService.setReloginGuard(accountId, true);
        boolean out = cookieRenewService.navigatePageTo(acc, LOGOUT_URL);
        sleepQuietly(800);
        cookieRenewService.clearContainerCookies(acc);
        boolean reopened = cookieRenewService.navigatePageTo(acc, LOGIN_URL);
        sessions.putIfAbsent(accountId, new RenewSession());
        log.info("[RENEW] account {} chrome logout out={} reopened={}", accountId, out, reopened);
        return ApiResponse.ok(Map.of(
                "loggedOut", out,
                "reopened", reopened,
                "message", out && reopened
                        ? "已退出登录并重新打开扫码页，请点「刷新画面」查看二维码"
                        : "退出或重开登录页失败，请重试"));
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 回显容器当前画面：headless 无窗口，用户必须靠这张图扫码。 */
    @GetMapping("/chrome-shot")
    public ApiResponse<Map<String, Object>> chromeShot(@PathVariable Long accountId) {
        XianyuAccount acc = accountMapper.selectById(accountId);
        if (acc == null) {
            return ApiResponse.fail("NOT_FOUND", "账号不存在");
        }
        if (sessions.get(accountId) == null) {
            return ApiResponse.fail("NOT_STARTED", "请先点击「Chrome 内扫码」打开登录页");
        }
        // 用户正在看画面 = 扫码进行中，续期守卫，避免保活把登录页抢走
        cookieRenewService.touchReloginGuard(accountId);
        // 「保持」点击只在 chrome-status 里做：截图接口每 5 秒被轮询一次，
        // 再叠加一次 CDP 往返会让单次耗时翻倍，前端表现为请求堆积与「网络错误」。
        return cookieRenewService.capturePageShot(acc)
                .map(m -> ApiResponse.<Map<String, Object>>ok(Map.of(
                        "image", m.get("image"),
                        "href", m.get("href"),
                        "message", m.get("href") != null && m.get("href").contains("login")
                                ? "请用闲鱼 App 扫描画面中的二维码"
                                : "当前页面已离开登录页，可能已登录完成")))
                .orElseGet(() -> ApiResponse.fail("SHOT_FAILED",
                        "截图失败：容器未就绪或页面不可用（请重试或重新点击「Chrome 内扫码」）"));
    }

    /** 轮询：提取容器 cookie → 校验登录态 → 自动回写账号。 */
    @GetMapping("/chrome-status")
    public ApiResponse<Map<String, Object>> chromeStatus(@PathVariable Long accountId) {
        if (sessions.get(accountId) == null) {
            return ApiResponse.ok(Map.of("status", "NOT_STARTED", "message", "请先点击「打开 Chrome 登录页」"));
        }
        XianyuAccount acc = accountMapper.selectById(accountId);
        if (acc == null) {
            sessions.remove(accountId);
            cookieRenewService.setReloginGuard(accountId, false);
            return ApiResponse.ok(Map.of("status", "NOT_STARTED", "message", "账号不存在"));
        }
        // 弹窗可能在守护线程结束后才出现，轮询时再补一次点击尝试（幂等）
        cookieRenewService.clickKeepLoginConfirm(acc);
        Optional<String> cookie = cookieRenewService.extractCookieHeaderViaCdp(acc);
        if (cookie.isEmpty()) {
            return ApiResponse.ok(Map.of("status", "WAITING_SCAN",
                    "message", "尚未检测到登录 Cookie，请完成扫码并确认登录"));
        }
        // 关键修复：轮询阶段不再每次都打外网 MTOP 校验。
        // 该接口此前每次轮询都同步调用 goofish 校验，而服务器出网 HTTPS 抖动时
        // 单次可挂数十秒，前端 2s 轮询会不断堆积并占满 Tomcat 线程，
        // 表现为接口「网络错误」。只有 cookie 发生变化时才校验一次。
        String fp = cookie.get().hashCode() + ":" + cookie.get().length();
        RenewSession rs = sessions.get(accountId);
        if (rs != null && !fp.equals(rs.lastCookieFingerprint)) {
            // 容器 cookie 刚变化 = 用户已扫码确认，8 秒「保持登录」倒计时已启动。
            // headless 下弹窗 getBoundingClientRect 为 0，普通可见性判定永远点不到，
            // 这里强制 DOM click「保持」抢在自动选「不保持」之前拿到持久票据。
            cookieRenewService.clickKeepLoginConfirm(acc, true);
        }
        boolean loggedIn;
        if (rs != null && fp.equals(rs.lastCookieFingerprint)) {
            return ApiResponse.ok(Map.of("status", "WAITING_SCAN",
                    "message", "等待扫码确认中（cookie 尚未更新）"));
        }
        try {
            loggedIn = new XianyuLoginApiService(cookie.get()).checkLoginStatus(cookie.get()).loggedIn;
        } catch (Exception e) {
            log.warn("[RENEW] account {} checkLoginStatus error: {}", accountId, e.getMessage());
            loggedIn = false;
        }
        if (rs != null) {
            rs.lastCookieFingerprint = fp;
        }
        if (!loggedIn) {
            return ApiResponse.ok(Map.of("status", "WAITING_SCAN",
                    "message", "已取到 Cookie 但登录态未生效，请确认已在页面完成扫码并登录"));
        }
        // 自动回写：cookie + 状态恢复 + 清错误 + 刷新登录时间
        // 客观断言票据级别：没有 unb/sgcookie 就说明「保持」没点上，
        // 账号仍会在约 24h 被回收，必须让运维看得见，而不是等下次保活失败才发现。
        boolean persistent = CookieRenewService.persistentTicketPresent(cookie.get());
        if (!persistent) {
            log.warn("[RENEW] account {} 已登录但容器 cookie 缺少持久票据（unb+sgcookie/tracknick），"
                    + "预计仍会在约 24h 失效", accountId);
        }
        // 关键修复：必须证明本次扫码换发了新会话才回写。
        // 此前只要容器能取到 cookie 且 MTOP 说已登录就回写，而容器常残留上一次旧会话，
        // 表现为「刚点 Chrome 内扫码就提示已回写」——用户根本没扫码却被记成登录成功。
        String nowCookie2 = CookieRenewService.cookieValue(cookie.get(), "cookie2");
        RenewSession cur = sessions.get(accountId);
        String baseline = cur == null ? null : cur.baselineCookie2;
        if (nowCookie2 == null || nowCookie2.isBlank()) {
            return ApiResponse.ok(Map.of("status", "WAITING_SCAN",
                    "message", "尚未检测到会话 cookie（cookie2），请在手机上完成扫码确认"));
        }
        if (baseline != null && !baseline.isBlank() && baseline.equals(nowCookie2)) {
            return ApiResponse.ok(Map.of("status", "WAITING_SCAN",
                    "message", "容器内仍是打开登录页之前的旧会话，请完成扫码确认（未检测到新会话）"));
        }
        acc.setCookieHeader(cookie.get());
        acc.setStatus("ACTIVE");
        acc.setLastError(null);
        acc.setLastLoginAt(LocalDateTime.now());
        // 扫码登录成功 = session 从零续命：重置保守过期窗口（20h < 实测 ~24h 硬 TTL）。
        // 此前该字段只在登录时拍 90 天假值，无法反映真实 TTL。
        acc.setCookieExpiresAt(LocalDateTime.now().plusHours(RENEWED_COOKIE_HORIZON_HOURS));
        acc.setUpdatedAt(LocalDateTime.now());
        accountMapper.updateById(acc);
        interruptWatcher(cur != null ? cur : rs);
        sessions.remove(accountId);
        cookieRenewService.setReloginGuard(accountId, false);
        log.info("[RENEW] account {} login cookie applied, account restored to ACTIVE", accountId);
        return ApiResponse.ok(Map.of("status", "SUCCESS",
                "message", persistent
                        ? "登录态已回写，账号恢复 ACTIVE；已确认拿到持久登录票据（unb+sgcookie），续期链路可用"
                        : "登录态已回写，但容器内未见持久登录票据，账号预计仍会在约 24h 失效，请重新扫码",
                "ticketType", persistent ? "LONG_TERM" : "SESSION_ONLY"));
    }
}
