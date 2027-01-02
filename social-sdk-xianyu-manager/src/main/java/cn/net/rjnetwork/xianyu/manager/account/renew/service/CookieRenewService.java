package cn.net.rjnetwork.xianyu.manager.account.renew.service;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService;
import cn.net.rjnetwork.xianyu.api.XianyuMtopApiClient;
import cn.net.rjnetwork.xianyu.chrome.cdp.CdpCookieStore;
import cn.net.rjnetwork.xianyu.chrome.cdp.CdpSession;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.CookieRefreshScheduleMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.ScheduledCookiesRefreshLogMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.model.CookieRefreshSchedule;
import cn.net.rjnetwork.xianyu.manager.account.renew.model.ScheduledCookiesRefreshLog;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.batch.service.BatchJobService;
import cn.net.rjnetwork.xianyu.manager.circuit.CircuitBreakerService;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Cookie 浏览器刷新服务 —— A1。
 * <p>核心链路：检测当前 Cookie 是否失效 → 启动/复用账号独占 Chrome 容器 →
 * 导航到 goofish.com → 通过 CDP Network.getCookies 提取新 Cookie → 写回加密 Cookie →
 * 记录批次日志 + 明细（复用 B9 BatchJobService）→ 失败触发熔断/通知。</p>
 *
 * <p>与 A2（API 续期）形成双通道：A2 优先（轻量），失败降级到 A1（浏览器刷新）。
 * 与 A3（登录续期）协作：Cookie 彻底失效时 A1 也失败 → 触发 A3 重新登录流程。</p>
 *
 * <p>刷新策略 onlyOnExpired（默认 0=保活模式）：闲鱼服务端登录 session 存在 ~24h 硬 TTL
 * （实测 A2 只续 _m_h5_tk 不续 session），默认按计划间隔主动保活（浏览器真实会话活动续命），
 * 而非等失效后补救；onlyOnExpired=1 则退回「仅失效才刷」的省资源模式。</p>
 */
@Service
public class CookieRenewService {

    private static final Logger log = LoggerFactory.getLogger(CookieRenewService.class);
    private static final String JOB_TYPE = "cookies_refresh";
    private static final String IM_PAGE_URL = "https://www.goofish.com/";

    /**
     * 默认保活间隔（分钟）。闲鱼登录 session 存在 ~24h 硬 TTL，且 A2 的 MTOP 调用只续
     * _m_h5_tk 不续 session（实测），必须按计划间隔主动做浏览器会话活动续命，
     * 90min 一轮保证 24h 窗口内至少 16 次保活信号。公开常量供扫码登录成功后重置计划使用。
     */
    public static final int DEFAULT_INTERVAL_MINUTES = 90;
    /** 默认强制网页保活：0=定时主动保活；1=仅 Cookie 失效时刷新（省资源模式）。 */
    public static final int DEFAULT_ONLY_ON_EXPIRED = 0;
    /** 默认刷新间隔（分钟）别名，保持既有调用点语义一致。 */
    private static final int DEFAULT_REFRESH_INTERVAL_MINUTES = DEFAULT_INTERVAL_MINUTES;
    /**
     * 历史默认值，用于把旧部署的「12 小时失效兜底」与上一版「3 小时」计划
     * 一并迁移到当前 90 分钟主动保活策略。
     */
    private static final int LEGACY_INTERVAL_MINUTES = 720;
    private static final int LEGACY_INTERVAL_MINUTES_V2 = 180;
    private static final int LEGACY_ONLY_ON_EXPIRED = 1;
    /**
     * 续期成功后 cookieExpiresAt 的重置窗口（小时）。
     * <p>续命成功的 session 按保守值 20h 计（小于实测 ~24h 硬 TTL，留检测余量）；
     * 到期只作为「该账号需要优先续期」的触发信号，不直接判死。</p>
     */
    static final int RENEWED_COOKIE_HORIZON_HOURS = 20;
    /**
     * A1 保活「真实续上」判定：关键 session cookie 集合（cookie2=真正 session token /
     * unb=用户 id / sgcookie、_tb_token_=session 三件套）。导航后这些值全部未换新
     * 说明服务端没有为本次访问重下 session —— 提取到的只是注入的旧值，判「未续上」防假阳性。
     */
    static final List<String> SESSION_COOKIE_NAMES =
            List.of("cookie2", "unb", "sgcookie", "_tb_token_");
    /** A1 连续失败升级阈值：连续 N 次 FAILED 后升级 A3 扫码流程（不再只退避干等）。 */
    static final int MAX_A1_CONSECUTIVE_FAILURES = 3;
    /** goofish/taobao 生态相关域名（提取 cookie 时只保留这些，过滤掉无关站点的 cookie 噪声）。 */
    private static final List<String> RELATED_DOMAINS = List.of(
            "goofish.com", "taobao.com", "tbcdn.cn", "alicdn.com", "aliyun.com", "alipay.com", "aliimg.com");
    private static final OkHttpClient CDP_HTTP = new OkHttpClient();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AccountMapper accountMapper;
    private final CookieRefreshScheduleMapper scheduleMapper;
    private final ScheduledCookiesRefreshLogMapper logMapper;
    private final AccountService accountService;
    private final CircuitBreakerService circuitBreaker;
    private final BatchJobService batchJobService;
    private final ApplicationEventPublisher eventPublisher;
    private final ApiCookieRenewService apiCookieRenewService;
    /** A1 连续失败升级链（A3 扫码）。@Lazy 打破构造循环：LoginRenewService 与 A1 同包互调。 */
    private final cn.net.rjnetwork.xianyu.manager.account.renew.service.LoginRenewService loginRenewService;

    /** 人工扫码控制页对外基址，可通过 xianyu.manager.public-base-url 覆盖；默认指向本机管理端。 */
    @org.springframework.beans.factory.annotation.Value("${xianyu.manager.public-base-url:http://192.168.1.5:8081}")
    private String publicBaseUrl;

    /** 会话级 cookie：重开登录页/免登换票时需要删除，但绝不能删持久票据（unb/sgcookie/tracknick）。 */
    private static final java.util.Set<String> SESSION_COOKIE_NAMES_TO_CLEAR = java.util.Set.of(
            "cookie2", "_tb_token_", "_m_h5_tk", "_m_h5_tk_enc", "XSRF-TOKEN", "csg",
            "_samesite_flag_", "3PcFlag", "3PcFlagTmall", "mtop_partitioned_detect");

    /**
     * A1 连续失败计数（accountId → 次数），进程内存态（单实例部署，与 A3 QR 会话同生命周期假设）。
     * <p>成功或触发升级后清零；超过 {@link #MAX_A1_CONSECUTIVE_FAILURES} 升级 A3 扫码，
     * 升级后冷却 {@link #A1_ESCALATION_COOLDOWN_MINUTES} 分钟，防止每轮失败都重复推码轰炸。</p>
     */
    private final ConcurrentHashMap<Long, Integer> a1ConsecutiveFailures = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> a1EscalationCooldownUntil = new ConcurrentHashMap<>();
    /** 升级 A3 后的冷却时长（分钟）：期间 A1 失败只计数不重复升级。 */
    private static final int A1_ESCALATION_COOLDOWN_MINUTES = 120;

    public CookieRenewService(AccountMapper accountMapper,
                              CookieRefreshScheduleMapper scheduleMapper,
                              ScheduledCookiesRefreshLogMapper logMapper,
                              AccountService accountService,
                              CircuitBreakerService circuitBreaker,
                              BatchJobService batchJobService,
                              ApplicationEventPublisher eventPublisher,
                              ApiCookieRenewService apiCookieRenewService,
                              @org.springframework.context.annotation.Lazy
                              cn.net.rjnetwork.xianyu.manager.account.renew.service.LoginRenewService loginRenewService) {
        this.accountMapper = accountMapper;
        this.scheduleMapper = scheduleMapper;
        this.logMapper = logMapper;
        this.accountService = accountService;
        this.circuitBreaker = circuitBreaker;
        this.batchJobService = batchJobService;
        this.eventPublisher = eventPublisher;
        this.apiCookieRenewService = apiCookieRenewService;
        this.loginRenewService = loginRenewService;
    }

    // ==================== 计划管理 ====================

    /**
     * 为账号创建或更新刷新计划；intervalMinutes 默认 90（保活间隔），onlyOnExpired 默认 0（主动保活）。
     * <p>默认保活而非「仅失效才刷」：闲鱼 session ~24h 硬 TTL 等失效再救已来不及（A1/A2 救不回死 session），
     * 必须按计划间隔主动做浏览器会话活动续命。显式传参仍可切回 onlyOnExpired=1 省资源模式。</p>
     */
    @Transactional
    public CookieRefreshSchedule upsertSchedule(Long accountId, Integer intervalMinutes, Integer onlyOnExpired) {
        CookieRefreshSchedule schedule = scheduleMapper.selectByAccountId(accountId);
        boolean isNew = schedule == null;
        if (isNew) {
            schedule = new CookieRefreshSchedule();
            schedule.setAccountId(accountId);
            schedule.setEnabled(1);
        }
        if (intervalMinutes != null && intervalMinutes > 0) schedule.setIntervalMinutes(intervalMinutes);
        if (schedule.getIntervalMinutes() == null) schedule.setIntervalMinutes(DEFAULT_REFRESH_INTERVAL_MINUTES);
        if (onlyOnExpired != null) schedule.setOnlyOnExpired(onlyOnExpired);
        if (schedule.getOnlyOnExpired() == null) schedule.setOnlyOnExpired(0);
        schedule.setNextRunAt(LocalDateTime.now().plusMinutes(schedule.getIntervalMinutes()));
        if (isNew) scheduleMapper.insert(schedule);
        else scheduleMapper.updateById(schedule);
        return schedule;
    }

    /** 启停账号刷新计划。 */
    @Transactional
    public boolean toggleSchedule(Long accountId, boolean enabled) {
        CookieRefreshSchedule schedule = scheduleMapper.selectByAccountId(accountId);
        if (schedule == null) return false;
        schedule.setEnabled(enabled ? 1 : 0);
        scheduleMapper.updateById(schedule);
        return true;
    }

    // ==================== 批次执行入口 ====================

    /**
     * 执行一次 Cookie 浏览器刷新批次 —— 由 CookiesRefreshTask 定时调用，也可管理端手动触发。
     * @param triggerSource SCHEDULER / MANUAL / SYSTEM
     * @param onlyExpiredOnly true=仅刷新健康检测失效的账号（onlyOnExpired=1 的计划）
     * @return 批次日志主键
     */
    public Long runBatch(String triggerSource, boolean onlyExpiredOnly) {
        // 0. 闭环兜底：为尚无刷新计划的账号自动补建默认计划（90 分钟 / 主动保活）。
        //    否则 QR 登录的账号永远不进 collectCandidates，cookie 失效后无人续期。
        ensureSchedules();
        // 1. 收集待刷新账号：enabled=1 且（nextRunAt 已到 或 已失效/濒死）
        List<XianyuAccount> candidates = collectCandidates(onlyExpiredOnly);
        ScheduledCookiesRefreshLog batch = startLog(triggerSource, candidates.size());
        var job = batchJobService.startBatch(JOB_TYPE, triggerSource, triggerSource, candidates.size());
        batch.setBatchJobId(job.getId());
        logMapper.updateById(batch);

        int success = 0, failed = 0, skipped = 0;
        StringBuilder failureSummary = new StringBuilder();
        for (XianyuAccount account : candidates) {
            long t0 = System.currentTimeMillis();
            try {
                RenewResult r = renewOne(account);
                if (r == RenewResult.SUCCESS) {
                    success++;
                    batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                            account.getAccountName(), "SUCCESS", System.currentTimeMillis() - t0, null, null);
                } else if (r == RenewResult.SKIPPED) {
                    skipped++;
                    batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                            account.getAccountName(), "SKIPPED", System.currentTimeMillis() - t0, "skip: " + r.name(), null);
                } else {
                    failed++;
                    String reason = "renew failed: " + r.name();
                    if (failureSummary.length() > 0) failureSummary.append("; ");
                    failureSummary.append(account.getAccountName()).append(": ").append(reason);
                    batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                            account.getAccountName(), "FAILED", System.currentTimeMillis() - t0, reason, null);
                    // 连续失败升级链：达阈值后升级 A3 扫码（本轮内执行，冷却期内不重复升级）
                    maybeEscalateToA3(account);
                }
                updateScheduleAfterRun(account.getId(), r);
            } catch (Exception e) {
                failed++;
                String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (failureSummary.length() > 0) failureSummary.append("; ");
                failureSummary.append(account.getAccountName()).append(": ").append(reason);
                batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                        account.getAccountName(), "FAILED", System.currentTimeMillis() - t0, reason, null);
                maybeEscalateToA3(account);
                updateScheduleAfterRun(account.getId(), RenewResult.FAILED);
                log.warn("[A1] renew account {} failed: {}", account.getId(), reason);
            }
        }

        // 2. 收尾批次日志 + B9 批次
        endLog(batch, success, failed, skipped, failureSummary.toString());
        boolean partial = failed > 0 || skipped > 0;
        boolean failedAll = success == 0 && failed > 0;
        batchJobService.endBatch(job.getId(), partial, failedAll,
                String.format("total=%d success=%d failed=%d skipped=%d", candidates.size(), success, failed, skipped));
        return batch.getId();
    }

    // ==================== 单账号刷新 ====================

    /**
     * 对单个账号执行浏览器刷新：检测失效 → 启动 Chrome 容器 → 提取新 Cookie → 写回。
     */
    /** 对外暴露：将账号绑定的 Chrome 容器页面导航到指定地址（Chrome 内扫码登录链路用）。 */
    public boolean navigatePageTo(XianyuAccount account, String url) {
        try {
            String endpoint = resolveCdpEndpoint(account);
            if (endpoint == null || endpoint.isBlank()) {
                log.warn("[A1] navigatePageTo: 无可用 CDP 端点");
                return false;
            }
            String wsUrl = resolvePageWsUrl(endpoint);
            try (CdpSession session = CdpSession.connect(wsUrl, CDP_HTTP)) {
                ObjectNode nav = JSON.createObjectNode();
                nav.put("url", url);
                session.send("Page.navigate", nav);
                return true;
            }
        } catch (Exception e) {
            log.warn("[A1] navigatePageTo failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 「保持登录状态」弹窗点击脚本。
     * <p>实测（CDP dump mini_login.htm DOM）：扫码确认后出现
     * {@code div.keep-login-confirm}，footer 内两个 {@code button.keep-login-btn}，
     * 文案分别是「不保持（8 秒后自动选择）」和「保持」。
     * 只匹配严格等于「保持」的按钮，绝不误点「不保持」。</p>
     */
    private static final String KEEP_LOGIN_CLICK_JS = """
            (() => {
              const force = __FORCE__;
              const sel = 'button.keep-login-btn, .keep-login-confirm-footer button, .keep-login button';
              const btns = Array.from(document.querySelectorAll(sel));
              // 弹窗 DOM 在扫码前就已存在但隐藏（实测未扫码 total=4 也命中），
              // 非 force 模式要求可见以防误点；force 模式用于已确认扫码后补点
              // （headless 下 getBoundingClientRect 可能为 0，但 DOM click 仍生效）。
              const visible = (el) => {
                if (!el) return false;
                const r = el.getBoundingClientRect();
                if (r.width <= 0 || r.height <= 0) return false;
                const st = getComputedStyle(el);
                return st.visibility !== 'hidden' && st.display !== 'none' && st.opacity !== '0';
              };
              const dlg = document.querySelector('.keep-login-confirm');
              const dlgShown = visible(dlg) && visible(dlg ? dlg.parentElement : null);
              const hit = btns.filter(b => (b.textContent || '').trim() === '\u4fdd\u6301')
                              .find(b => force || visible(b));
              const canClick = !!hit && (force ? !!dlg : dlgShown);
              if (canClick) { hit.click(); return JSON.stringify({ clicked: true, total: btns.length, dlgShown: dlgShown, force: force }); }
              return JSON.stringify({ clicked: false, total: btns.length, dlgShown: dlgShown, hitVisible: !!hit,
                                      texts: btns.map(b => (b.textContent || '').trim().slice(0, 12)).slice(0, 4) });
            })()
            """;

    /**
     * 经 CDP 点击扫码确认后的「保持登录」→「保持」（仅可见模式，避免未扫码前误点）。
     */
    public boolean clickKeepLoginConfirm(XianyuAccount account) {
        return clickKeepLoginConfirm(account, false);
    }

    /**
     * 经 CDP 点击扫码确认后的「保持登录」→「保持」。
     * <p>官方页面 8 秒倒计时结束会自动选择「不保持」，服务端随即只下发会话级票据，
     * 账号约 24h 被回收；而 Chrome 是 {@code --headless=new} 启动，弹窗不可见、
     * 人工无法点击，因此这一步只能由代码完成。这是 cookie 24 小时过期的直接原因。</p>
     * @param force 已确认用户扫码后为 true：headless 下弹窗不可见也强制 DOM click
     */
    public boolean clickKeepLoginConfirm(XianyuAccount account, boolean force) {
        if (account == null) return false;
        try {
            String endpoint = resolveCdpEndpoint(account);
            if (endpoint == null || endpoint.isBlank()) return false;
            String wsUrl = resolvePageWsUrl(endpoint);
            try (CdpSession session = CdpSession.connect(wsUrl, CDP_HTTP)) {
                ObjectNode script = JSON.createObjectNode();
                script.put("expression", KEEP_LOGIN_CLICK_JS.replace("__FORCE__", String.valueOf(force)));
                script.put("returnByValue", true);
                JsonNode result = session.send("Runtime.evaluate", script);
                String value = result == null ? null : result.path("result").path("value").asText(null);
                if (value == null) return false;
                boolean clicked = value.contains("\"clicked\":true");
                if (clicked) {
                    log.info("[A1] account {} 已自动点击「保持登录」，争取持久票据 unb/sgcookie", account.getId());
                } else if (log.isTraceEnabled()) {
                    log.trace("[A1] account {} 未见「保持」按钮: {}", account.getId(),
                            value.length() > 200 ? value.substring(0, 200) : value);
                }
                return clicked;
            }
        } catch (Exception e) {
            log.debug("[A1] clickKeepLoginConfirm failed for account {}: {}", account.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * 扫码期间守护：轮询点击「保持」，抢在 8 秒自动「不保持」之前。
     * <p>用户何时扫完不可预知，因此在超时窗口内持续轮询；命中后再补点一次以防
     * 弹窗重复渲染，随后退出。线程为 daemon，不阻塞 JVM 退出。</p>
     */
    public Thread startKeepLoginWatcher(XianyuAccount account, long timeoutMs) {
        Thread t = new Thread(() -> {
            long deadline = System.currentTimeMillis() + timeoutMs;
            int hits = 0;
            while (System.currentTimeMillis() < deadline && !Thread.currentThread().isInterrupted()) {
                if (clickKeepLoginConfirm(account)) {
                    hits++;
                    try { Thread.sleep(900); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                    clickKeepLoginConfirm(account);
                    break;
                }
                try { Thread.sleep(1200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            log.info("[A1] account {} 保持登录守护结束，点击命中 {} 次", account.getId(), hits);
        }, "keep-login-watch-" + account.getId());
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** 对外暴露：容器 cookie 是否已含持久登录票据（unb + sgcookie/tracknick）。 */
    public static boolean persistentTicketPresent(String cookieHeader) {
        return hasPersistentTicket(cookieHeader);
    }

    /**
     * 正在人工扫码续登的账号集合。
     * <p>A1 保活会把容器标签页导航到 goofish 个人页并回注历史 cookie。若不做互斥，
     * 用户刚打开的扫码登录页会在下一次保活时被覆盖成个人主页（实测容器只剩
     * {@code www.goofish.com/personal}），表现为「弹窗里只有空态插画、无法扫码」。</p>
     */
    /** 守卫到期时间（毫秒）。必须带 TTL：无过期的守卫会让保活被永久跳过，票据反而再次过期。 */
    private final java.util.Map<Long, Long> reloginGuardUntil = new java.util.concurrent.ConcurrentHashMap<>();
    /** 扫码续登守卫时长：15 分钟（足够完成一次扫码+确认），到期自动放行保活 */
    private static final long RELOGIN_GUARD_TTL_MS = 15 * 60 * 1000L;

    /** 由续登入口调用：扫码期间为 true，A1 保活对该账号直接跳过。 */
    public void setReloginGuard(Long accountId, boolean guarded) {
        if (accountId == null) return;
        if (guarded) {
            reloginGuardUntil.put(accountId, System.currentTimeMillis() + RELOGIN_GUARD_TTL_MS);
        } else {
            reloginGuardUntil.remove(accountId);
        }
    }

    /** 扫码过程中续期守卫，避免用户操作较慢时被保活抢走标签页。 */
    public void touchReloginGuard(Long accountId) {
        if (accountId != null && reloginGuardUntil.containsKey(accountId)) {
            reloginGuardUntil.put(accountId, System.currentTimeMillis() + RELOGIN_GUARD_TTL_MS);
        }
    }

    public boolean isReloginGuarded(Long accountId) {
        if (accountId == null) return false;
        Long until = reloginGuardUntil.get(accountId);
        if (until == null) return false;
        if (until > System.currentTimeMillis()) return true;
        // 到期自动放行：否则保活被永久跳过，账号会重新走向 24h 过期
        reloginGuardUntil.remove(accountId);
        log.info("[A1] account {} 扫码续登守卫到期，恢复保活调度", accountId);
        return false;
    }

    /** 按名从 cookie header 取单值（用于会话换发比对，避免整串比较受顺序影响）。 */
    public static String cookieValue(String header, String name) {
        if (header == null || header.isBlank() || name == null) return null;
        for (String part : header.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).trim().equals(name)) {
                return p.substring(eq + 1).trim();
            }
        }
        return null;
    }

    /** 替换 cookie header 中指定 name 的值；不存在则追加，保持其余 cookie 原样。 */
    public static String replaceCookieHeaderValue(String header, String name, String value) {
        if (header == null || header.isBlank() || name == null || value == null) return header;
        java.util.List<String> parts = new java.util.ArrayList<>();
        boolean found = false;
        for (String part : header.split(";")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int eq = p.indexOf('=');
            String key = eq > 0 ? p.substring(0, eq).trim() : p;
            if (name.equals(key)) {
                parts.add(name + "=" + value);
                found = true;
            } else {
                parts.add(p);
            }
        }
        if (!found) parts.add(name + "=" + value);
        return String.join("; ", parts);
    }

    /**
     * 清空容器内的会话级 cookie，但【保留持久登录票据】unb/sgcookie/tracknick。
     * <p>此前用 Network.clearBrowserCookies 全清，把唯一能免登换发新 cookie2 的
     * unb/sgcookie/tracknick 一并删除，导致 A3 自动续命永久失效、账号每次 24h 到期都要人工扫码。
     * 现在按名精确删除会话 cookie（含 cookie2/_tb_token_ 等），持久票据原样留在 profile 中。</p>
     */
    public boolean clearContainerCookies(XianyuAccount account) {
        if (account == null) return false;
        try {
            String endpoint = resolveCdpEndpoint(account);
            if (endpoint == null || endpoint.isBlank()) return false;
            String wsUrl = resolvePageWsUrl(endpoint);
            try (CdpSession session = CdpSession.connect(wsUrl, CDP_HTTP)) {
                session.send("Network.enable", JSON.createObjectNode());
                CdpCookieStore store = new CdpCookieStore(session);
                List<CdpCookieStore.Cookie> all = store.getCookies(
                        "https://www.goofish.com/", "https://h5api.m.goofish.com/",
                        "https://passport.goofish.com/", "https://login.taobao.com/");
                int removed = 0;
                int kept = 0;
                double nowSec = System.currentTimeMillis() / 1000.0;
                for (CdpCookieStore.Cookie c : all) {
                    if (c == null || c.name == null) continue;
                    if (isSessionCookieToClear(c.name, c.domain, c.session, c.expires, nowSec)) {
                        ObjectNode params = JSON.createObjectNode();
                        params.put("name", c.name);
                        params.put("domain", c.domain);
                        params.put("path", c.path == null || c.path.isBlank() ? "/" : c.path);
                        session.send("Network.deleteCookies", params);
                        removed++;
                    } else {
                        kept++;
                    }
                }
                log.info("[A1] account {} 清理会话 cookie {} 个，保留持久票据 {} 个",
                        account.getId(), removed, kept);
                return true;
            }
        } catch (Exception e) {
            log.warn("[A1] clearContainerCookies 失败 account {}: {}", account.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * 对外暴露：截取账号 Chrome 容器当前页面（base64 jpeg）并附带当前 URL。
     * <p>Chrome 以 --headless=new 运行，没有可视窗口，用户「点了 Chrome 内扫码
     * 却没有任何画面可扫」。因此必须把 CDP 截图回传给前端，让用户在后台页面里
     * 直接看到二维码并扫码。</p>
     *
     * @return Map: { image: base64(jpeg), href: 当前页面 URL }；失败返回 empty
     */
    public java.util.Optional<java.util.Map<String, String>> capturePageShot(XianyuAccount account) {
        if (account == null) return java.util.Optional.empty();
        try {
            String endpoint = resolveCdpEndpoint(account);
            if (endpoint == null || endpoint.isBlank()) return java.util.Optional.empty();
            String wsUrl = resolvePageWsUrl(endpoint);
            try (CdpSession session = CdpSession.connect(wsUrl, CDP_HTTP)) {
                ObjectNode png = JSON.createObjectNode();
                png.put("format", "jpeg");
                png.put("quality", 70);
                JsonNode shot = session.send("Page.captureScreenshot", png);
                String img = shot == null ? null : shot.path("data").asText(null);
                if (img == null || img.isBlank()) return java.util.Optional.empty();
                ObjectNode u = JSON.createObjectNode();
                u.put("expression", "String(location.href || '')");
                u.put("returnByValue", true);
                JsonNode r = session.send("Runtime.evaluate", u);
                String href = r == null ? "" : r.path("result").path("value").asText("");
                return java.util.Optional.of(java.util.Map.of("image", img, "href", href == null ? "" : href));
            }
        } catch (Exception e) {
            log.warn("[A1] capturePageShot 失败 account {}: {}", account.getId(), e.getMessage());
            return java.util.Optional.empty();
        }
    }

    /**
     * 对外暴露：只读提取容器 cookie jar（Chrome 内扫码登录回写链路用）。
     * <p>绝不可走带注入+导航的 extractCookieViaCdp：扫码期间每 2s 轮询一次，
     * 一旦注入 DB 旧 cookie，新扫码换发的 cookie2 会被旧值盖回，表现为「刚点就提示已回写」。</p>
     */
    public Optional<String> extractCookieHeaderViaCdp(XianyuAccount account) {
        return extractContainerCookiesReadOnly(account);
    }

    /**
     * 只读提取容器 cookie header：不注入 DB 旧值、不导航，直接从 Chrome cookie jar 读回当前生态 cookie。
     * <p>A3 自动 chrome 续命路径用它：passport 已把新 cookie2 种进 profile 后，
     * 这里读回来直接写回 DB，避免 {@code extractCookieViaCdp} 的注入步骤把 DB 旧值
     * 重新盖回容器（注入发生在导航前，会污染刚种好的新值）。</p>
     */
    public Optional<String> extractContainerCookiesReadOnly(XianyuAccount account) {
        String endpoint = resolveCdpEndpoint(account);
        if (endpoint == null || endpoint.isBlank()) {
            return Optional.empty();
        }
        String wsUrl;
        try {
            wsUrl = resolvePageWsUrl(endpoint);
        } catch (Exception e) {
            log.warn("[A3] extractContainerCookiesReadOnly: 解析 CDP 页面 WS 端点失败, account {}, err={}",
                    account.getId(), e.getMessage());
            return Optional.empty();
        }
        if (wsUrl == null || wsUrl.isBlank()) {
            return Optional.empty();
        }
        try (CdpSession session = CdpSession.connect(wsUrl, CDP_HTTP)) {
            try {
                session.send("Network.enable", null);
            } catch (Exception enableErr) {
                log.debug("[A3] Network.enable 被拒(继续只读提取): {}", enableErr.getMessage());
            }
            CdpCookieStore store = new CdpCookieStore(session);
            List<CdpCookieStore.Cookie> all = store.getCookies(
                    "https://www.goofish.com/", "https://h5api.m.goofish.com/", "https://login.taobao.com/");
            LinkedHashMap<String, CdpCookieStore.Cookie> dedup = new LinkedHashMap<>();
            for (CdpCookieStore.Cookie c : all) {
                if (c == null || c.name == null || c.name.isEmpty() || c.domain == null) continue;
                if (!isRelatedDomain(c.domain)) continue;
                dedup.put(c.name, c);
            }
            if (dedup.isEmpty()) {
                log.warn("[A3] extractContainerCookiesReadOnly: 容器无生态 cookie, account {}", account.getId());
                return Optional.empty();
            }
            String header = CdpCookieStore.toHeaderValue(new ArrayList<>(dedup.values()));
            if (header.isBlank()) return Optional.empty();
            log.info("[A3] extractContainerCookiesReadOnly: 只读提取到 {} 个生态 cookie, account {}",
                    dedup.size(), account.getId());
            return Optional.of(header);
        } catch (Exception e) {
            log.warn("[A3] extractContainerCookiesReadOnly 异常, account {}, err={}",
                    account.getId(), e.getMessage());
            return Optional.empty();
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RenewResult renewOne(XianyuAccount account) {
        // 扫码续登期间不保活：否则会把登录页导航走并回注旧 cookie
        if (isReloginGuarded(account.getId())) {
            log.info("[A1] account {} 正在人工扫码续登，跳过本次保活以免覆盖登录页", account.getId());
            return RenewResult.SKIPPED;
        }
        // 熔断器检查：账号已在风控冷却中则跳过。
        // 例外：容器 jar 里已存在持久级登录票据（人工扫码刚完成）时必须绕过熔断强制收割，
        // 否则有效登录态躺在浏览器里却永远不写回数据库，账号会一直显示过期（实测发生过）。
        if (!circuitBreaker.allowRequest(account.getId(), "COOKIE_RENEW")) {
            if (!containerHasPersistentTicket(account)) {
                log.debug("[A1] account {} in circuit-break, skip", account.getId());
                return RenewResult.SKIPPED;
            }
            log.warn("[A1] account {} 处于熔断冷却，但容器内存在持久登录票据，绕过熔断强制收割回写",
                    account.getId());
        }

        // 1. 检测当前 Cookie 是否真失效（onlyOnExpired=1 时跳过未失效账号）
        CookieRefreshSchedule schedule = scheduleMapper.selectByAccountId(account.getId());
        boolean onlyOnExpired = schedule == null || schedule.getOnlyOnExpired() == null || schedule.getOnlyOnExpired() == 1;
        if (onlyOnExpired) {
            RenewResult status = checkCookieStatus(account);
            if (status == RenewResult.SUCCESS) {
                // Cookie 仍健康，无需刷新
                return RenewResult.SKIPPED;
            }
            // EXPIRED 与 FAILED（token 过期/签名错误等可恢复错误）都继续走 A2→A1 续期链：
            // FAILED 若在此短路返回，A2 的目标场景（_m_h5_tk 过期）永远不会被续上
        }

        // 2. A2 通道 —— 注意：MTOP 调用只续 _m_h5_tk token，【不会延长服务端 session TTL】
        //    （实测：扫码后 14 轮 A2 SUCCESS，session 照样在 ~24h 硬 TTL 到期死亡）。
        //    因此保活模式（onlyOnExpired=0）下 A2 只作降级兜底，主路径是 A1 浏览器真实会话活动；
        //    仅「失效才刷」模式（onlyOnExpired=1）保持 A2 优先（省资源，失效场景无需保活）。
        if (onlyOnExpired) {
            try {
                ApiCookieRenewService.RenewResult apiResult = apiCookieRenewService.renewViaApi(account);
                if (apiResult == ApiCookieRenewService.RenewResult.SUCCESS) {
                    // 有效性判定：HTTP 续期成功不等于续到了有效会话。只有同时持有持久票据
                    // （unb + sgcookie/tracknick）才算真续上；否则视为假成功，继续走浏览器通道，
                    // 避免"记为成功但 24h 后仍然掉线"。
                    if (hasPersistentTicket(account.getCookieHeader())) {
                        log.info("[A1] account {} A2 纯 HTTP 续期成功且持久票据齐备，本次续期有效",
                                account.getId());
                        return RenewResult.SUCCESS;
                    }
                    log.warn("[A1] account {} A2 报成功但库中无持久票据，按未续上处理，转浏览器通道",
                            account.getId());
                }
                if (apiResult == ApiCookieRenewService.RenewResult.SKIPPED) {
                    return RenewResult.SKIPPED;
                }
                log.info("[A1] A2 API renew failed for account {}, fall back to browser refresh", account.getId());
            } catch (Exception e) {
                log.warn("[A1] A2 API renew threw, fall back to browser refresh: {}", e.getMessage());
            }
        }

        // 3. A1 降级通道：启动/复用账号独占 Chrome 容器
        if (!accountService.launchChromeContainer(account)) {
            circuitBreaker.recordFailure(account.getId(), "COOKIE_RENEW", "Chrome 容器启动失败");
            return RenewResult.FAILED;
        }

        // 4. 通过 CDP Network.getCookies 提取 Cookie（导航到 goofish.com 后）。
        //    cookie2 是否轮换只作观测指标，【不再是失败判据】：
        //    闲鱼正常保活浏览不会每次重发 session token，以「cookie2 未轮换」判 FAILED
        //    会让健康账号 100% 失败并触发熔断（实测 COOKIE_RENEW 连续 48 次失败 / 0 成功，
        //    而同期独立 MTOP 探测 213/214 次 SUCCESS）。真实存活由第 5 步 MTOP 校验给出。
        Map<String, String> oldSessionValues = extractCookieValues(account.getCookieHeader(), SESSION_COOKIE_NAMES);
        Optional<String> newCookieOpt = extractCookieViaCdp(account);
        if (newCookieOpt.isEmpty()) {
            circuitBreaker.recordFailure(account.getId(), "COOKIE_RENEW", "CDP 提取 Cookie 失败");
            return RenewResult.FAILED;
        }
        String newCookie = newCookieOpt.get();
        boolean rotated = !isSessionNotRenewed(newCookie, oldSessionValues);
        if (!rotated) {
            log.info("[A1] account {} cookie2 未轮换（正常保活现象），以 MTOP 登录态校验为准", account.getId());
        }
        if (hasPersistentTicket(newCookie) && !hasPersistentTicket(account.getCookieHeader())) {
            log.info("[A1] account {} 容器已持有持久登录票据但库中缺失，本次一并收割回写", account.getId());
        }

        // 5. 校验新 Cookie 有效性 —— 唯一真实判据（与 mtop_probe.py 同一个 loginuser.get 接口）
        XianyuLoginApiService.LoginStatusResult verify = new XianyuLoginApiService(newCookie).checkLoginStatus(newCookie);
        if ((verify == null || !verify.loggedIn) && !isRealLoginExpired(verify)) {
            // 非「真失效」结果（可恢复签名错误 / 网络抖动）重试一次完整 prime，避免误杀健康会话
            verify = new XianyuLoginApiService(newCookie).checkLoginStatus(newCookie);
        }
        if (verify == null || !verify.loggedIn) {
            // 兜底修复：容器在注入之后导航期间可能自行生成未认证的会话级 cookie2
            // （Chrome 重启、扫码页/退出页都会触发），此时 unb/sgcookie/tracknick 仍有效，
            // 仅 cookie2 与库中已通过 MTOP 校验的会话不同。用库中 cookie2 替换后再验一次，
            // 成功则直接走正常回写，避免把健康账号误判成 RENEW_FAILED / 强制扫码。
            String dbCookie2 = cookieValue(account.getCookieHeader(), "cookie2");
            String containerCookie2 = cookieValue(newCookie, "cookie2");
            String repaired = newCookie;
            boolean repairedCookie2 = false;
            if (dbCookie2 != null && !dbCookie2.isBlank() && !dbCookie2.equals(containerCookie2)) {
                repaired = replaceCookieHeaderValue(repaired, "cookie2", dbCookie2);
                repairedCookie2 = true;
            }
            // 无论 cookie2 是否一致，都剔除容器内残留的 _m_h5_tk/_m_h5_tk_enc，
            // 强制 MTOP 客户端重新预热签名 token（它原本只按过期时间戳判断，会复用错 token）
            String stripped = XianyuMtopApiClient.stripMtopTokenCookies(repaired);
            if (!stripped.equals(repaired) || repairedCookie2) {
                XianyuLoginApiService.LoginStatusResult repairedVerify =
                        new XianyuLoginApiService(stripped).checkLoginStatus(stripped);
                if (repairedVerify != null && repairedVerify.loggedIn) {
                    log.info("[A1] account {} 容器会话 token 未认证(cookie2修复={})，已剔除旧 _m_h5_tk 并重新预热修复",
                            account.getId(), repairedCookie2);
                    newCookie = stripped;
                    verify = repairedVerify;
                }
            }
        }
        if (verify == null || !verify.loggedIn) {
            // 会话真死了，但容器/库中还有持久票据（unb+sgcookie）时，先用免登换票救回，
            // 不要直接推「过期需扫码」通知——24h TTL 到期正是这套自动换票该处理的场景。
            if (containerHasPersistentTicket(account)) {
                try {
                    if (loginRenewService.escalateFromA1(account) == LoginRenewService.RenewResult.SUCCESS) {
                        XianyuAccount refreshed = accountMapper.selectById(account.getId());
                        if (refreshed != null) account.setCookieHeader(refreshed.getCookieHeader());
                        circuitBreaker.recordSuccess(account.getId(), "COOKIE_RENEW");
                        resetA1ConsecutiveFailures(account.getId());
                        log.info("[A1] account {} 会话已失效，A3 持久票据免登换票救回", account.getId());
                        return RenewResult.SUCCESS;
                    }
                } catch (Exception e) {
                    log.warn("[A1] account {} 持久票据免登救回失败: {}", account.getId(), e.getMessage());
                }
            }
            circuitBreaker.recordFailure(account.getId(), "COOKIE_RENEW", "新 Cookie 校验未通过");
            // 仅「真正登录态失效」才推送 ACCOUNT_COOKIE_EXPIRED；
            // 可恢复签名错误（TOKEN_EXOIRED / ILLEGAL_REQUEST / TOKEN_EMPTY 等）只是 _m_h5_tk 抖动，
            // 登录 cookie 本体仍健康，误推送会让用户以为 cookie 过期。
            if (isRealLoginExpired(verify)) {
                publishLoginExpired(account);
            }
            return RenewResult.FAILED;
        }

        // 6. 写回加密 Cookie + 恢复 ACTIVE
        account.setCookieHeader(newCookie);
        account.setStatus("ACTIVE");
        account.setLastError(null);
        account.setLastLoginAt(LocalDateTime.now());
        // 续期成功 = session 已续命：重置保守过期窗口（20h < 实测 ~24h 硬 TTL，留检测余量）。
        // 此前该字段只在登录时拍 90 天假值且续期成功从不刷新，无法反映真实 TTL。
        account.setCookieExpiresAt(LocalDateTime.now().plusHours(RENEWED_COOKIE_HORIZON_HOURS));
        account.setUpdatedAt(LocalDateTime.now());
        accountMapper.updateById(account);
        // updateById 忽略 null 字段：last_error 需显式置空（否则恢复 ACTIVE 后仍显示旧误报）
        accountMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<XianyuAccount>()
                .eq(XianyuAccount::getId, account.getId())
                .set(XianyuAccount::getLastError, null));
        // 边沿通知：此前处于过期态 → 本次续期成功即"已恢复"，让用户安心（不轰炸：仅翻转时发一次）
        XianyuAccount db = accountMapper.selectById(account.getId());
        if (db != null && "COOKIE_EXPIRED".equals(db.getStatus())) {
            String name = Optional.ofNullable(account.getDisplayName()).orElse(account.getAccountName());
            eventPublisher.publishEvent(new NotifyEvent("ACCOUNT_COOKIE_RECOVERED", account.getId(), name,
                    Map.of("accountName", name)));
        }
        circuitBreaker.recordSuccess(account.getId(), "COOKIE_RENEW");
        // 续期成功：重置 A1 连续失败计数（升级链的计数基线）
        resetA1ConsecutiveFailures(account.getId());
        // 临期主动免登换票：MTOP 保活只证明当前会话还活着，不会延长 ~24h 会话 TTL；
        // 若保守窗口剩余不足 2h 且持有持久票据，用 unb/sgcookie 重种新 cookie2，把 TTL 真正重置。
        if (hasPersistentTicket(newCookie)) {
            try {
                loginRenewService.renewBeforeExpiryIfNeeded(account);
            } catch (Exception e) {
                log.warn("[A1] account {} 临期免登换票异常(不影响本次健康结果): {}",
                        account.getId(), e.getMessage());
            }
        }
        return RenewResult.SUCCESS;
    }

    /**
     * 检测账号当前 Cookie 状态：SUCCESS（健康）/ EXPIRED（失效）/ FAILED（连接异常或可恢复错误）。
     *
     * <p>严格区分「真正登录态失效」与「可恢复签名错误」：</p>
     * <ul>
     *   <li>TOKEN_EXOIRED / ILLEGAL_REQUEST / TOKEN_EMPTY 是 _m_h5_tk 签名 token 过期或预热抖动，
     *       登录态 cookie 本体仍健康（闲鱼登录 cookie 可存活几十天），不应判为 EXPIRED 触发整号刷新。
     *       返回 FAILED 让上层按「连接异常」处理，等待下一轮重试。</li>
     *   <li>仅明确的登录失效（login-error / user-validate / session-expired / fail_sys_login）才判 EXPIRED。</li>
     * </ul>
     */
    private RenewResult checkCookieStatus(XianyuAccount account) {
        String cookie = account.getCookieHeader();
        if (cookie == null || cookie.isBlank()) return RenewResult.EXPIRED;
        try {
            XianyuLoginApiService.LoginStatusResult r = new XianyuLoginApiService(cookie).checkLoginStatus(cookie);
            if (r != null && r.loggedIn) return RenewResult.SUCCESS;
            String msg = r == null ? "" : (r.message == null ? "" : r.message.toLowerCase());
            // 可恢复签名错误：不判 EXPIRED，避免误触发整号 cookie 刷新
            if (msg.contains("token_exoired")
                    || msg.contains("illegal_request")
                    || msg.contains("token_empty")
                    || msg.contains("recoverable sign error")) {
                return RenewResult.FAILED;
            }
            // 真正登录态失效：login-error / user-validate / session-expired / fail_sys_login 等
            if (msg.contains("login") || msg.contains("user_validate") || msg.contains("session_expired")) {
                return RenewResult.EXPIRED;
            }
            // 其余 FAIL_SYS_xxx 系统错误：连接异常/限流等，不算 cookie 失效
            return RenewResult.FAILED;
        } catch (Exception e) {
            return RenewResult.FAILED;
        }
    }

    /**
     * 判断 cookie header 是否携带「保持在线」级别的持久登录票据。
     * <p>实测依据（CDP 读取容器 jar）：完成扫码并确认保持在线后，jar 内会出现
     * {@code unb}（约 3 天）+ {@code sgcookie}/{@code tracknick}（约 365 天）；
     * 仅有会话级 {@code cookie2} 而缺持久票据时，账号会在约 24h 内被服务端回收。</p>
     */
    static boolean hasPersistentTicket(String cookieHeader) {
        if (cookieHeader == null || cookieHeader.isBlank()) {
            return false;
        }
        java.util.Set<String> names = new java.util.HashSet<>();
        for (String part : cookieHeader.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0) {
                names.add(p.substring(0, eq));
            }
        }
        return names.contains("unb")
                && (names.contains("sgcookie") || names.contains("tracknick"));
    }

    /**
     * 容器 jar 内当前是否已存在持久登录票据（用于熔断绕过判定 + A3 自动 chrome 续命）。
     * <p>必须只读：此前调用带注入+导航副作用的 extractCookieViaCdp，把 DB 旧 cookie 回注容器，
     * 既污染刚种好的新会话，又让「是否有持久票据」的检查自己制造结果。</p>
     */
    public boolean containerHasPersistentTicket(XianyuAccount account) {
        try {
            return extractContainerCookiesReadOnly(account)
                    .map(CookieRenewService::hasPersistentTicket)
                    .orElse(false);
        } catch (Exception e) {
            log.debug("[A1] containerHasPersistentTicket failed for account {}: {}",
                    account.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * 通过 CDP 从账号独占 Chrome 容器提取 goofish/taobao 生态 Cookie。
     *
     * <p>链路：{@code ChromeProfileManager.getCdpEndpoint(accountId)} 拿到 CDP HTTP 端点
     * （如 {@code http://127.0.0.1:9222}）→ 请求 {@code /json/version} 拿到浏览器级
     * {@code webSocketDebuggerUrl} → 经 {@link CdpSession} 建 WebSocket →
     * {@link CdpCookieStore#getAllCookies()}（即 {@code Network.getAllCookies}）读取整个 cookie jar →
     * 过滤 goofish/taobao 生态域并去重 → 拼成 {@code k1=v1; k2=v2} header 返回。</p>
     *
     * <p>与 {@code XianyuCaptchaSolver.extractCookie} 同思路，但复用更现代的
     * {@link CdpSession}/{@link CdpCookieStore} 客户端栈（自动 id 匹配、事件订阅、超时保护）。
     * 容器已由 {@code renewOne} 启动且 profile 目录持久化登录态，无需再导航到 goofish 页。</p>
     *
     * <p>任何一步失败都返回 {@link Optional#empty()}，让上层链路降级到 A3 重新登录，不抛异常。</p>
     */
    private Optional<String> extractCookieViaCdp(XianyuAccount account) {
        String endpoint = resolveCdpEndpoint(account);
        if (endpoint == null || endpoint.isBlank()) {
            log.warn("[A1] extractCookieViaCdp: 无可用 CDP 端点, account {}", account.getId());
            return Optional.empty();
        }
        String wsUrl;
        try {
            wsUrl = resolvePageWsUrl(endpoint);
        } catch (Exception e) {
            log.warn("[A1] extractCookieViaCdp: 解析 CDP 页面 WS 端点失败, account {}, err={}",
                    account.getId(), e.getMessage());
            return Optional.empty();
        }
        if (wsUrl == null || wsUrl.isBlank()) {
            log.warn("[A1] extractCookieViaCdp: 未获取到页面级 WS 端点, account {}", account.getId());
            return Optional.empty();
        }

        try (CdpSession session = CdpSession.connect(wsUrl, CDP_HTTP)) {
            // Network/Page 域命令只对 page target 有效（浏览器级会话在 Chrome 117+ 拒绝 Network.enable）
            try {
                session.send("Network.enable", null);
            } catch (Exception enableErr) {
                log.warn("[A1] Network.enable 被拒(继续): {}", enableErr.getMessage());
            }
            // 取证：导航前先读一次容器 cookie2 基线及现有 cookie 快照
            String cookie2Before = null;
            java.util.Map<String, CdpCookieStore.Cookie> containerCookies = new java.util.LinkedHashMap<>();
            try {
                for (CdpCookieStore.Cookie c : new CdpCookieStore(session)
                        .getCookies("https://www.goofish.com/", "https://h5api.m.goofish.com/")) {
                    if (c == null || c.name == null) continue;
                    containerCookies.put(c.name, c);
                    if ("cookie2".equals(c.name)) {
                        cookie2Before = c.value;
                    }
                }
            } catch (Exception probeErr) {
                log.debug("[A1] cookie2 基线读取失败(忽略): {}", probeErr.getMessage());
            }
            // 只补容器缺失的 cookie；对仍是 session 级的持久票据补 expires 固化到 profile
            injectAccountCookies(session, account, containerCookies);
            // 导航到登录态页面：主页 + 个人页。仅导航主页可能不触发服务端会话续期，
            // 追加个人页（服务端校验 session 的登录态页面）提高"真实用户活动"信号
            try {
                ObjectNode nav = JSON.createObjectNode();
                nav.put("url", IM_PAGE_URL);
                session.send("Page.navigate", nav);
                Thread.sleep(7000);
                // 导航后登录页检测：被重定向到 login/passport 页 = 服务端已判 session 失效。
                // 此时继续导航/提取只会拿回注入的旧 cookie（假阳性源），直接中止返回 empty，
                // 上层按提取失败处理 → 退避重试，连续失败由升级链（A3 扫码）兜底。
                if (isLoginPageRedirected(session)) {
                    log.warn("[A1] 导航后被重定向到登录页，session 已失效，中止提取, account {}", account.getId());
                    return Optional.empty();
                }
                ObjectNode nav2 = JSON.createObjectNode();
                nav2.put("url", "https://www.goofish.com/personal");
                session.send("Page.navigate", nav2);
                Thread.sleep(6000);
            } catch (Exception navErr) {
                log.warn("[A1] 导航 goofish 失败(继续提取): {}", navErr.getMessage());
            }
            CdpCookieStore store = new CdpCookieStore(session);
            // Network.getAllCookies 已在 Chrome 117+ 移除，改用带 URL 的 Network.getCookies
            List<CdpCookieStore.Cookie> all = store.getCookies(
                    "https://www.goofish.com/", "https://h5api.m.goofish.com/", "https://login.taobao.com/");
            // 过滤生态域 + 按 name 去重（保留最后读到的值，避免同 name 多域副本污染 MTOP 请求）
            LinkedHashMap<String, CdpCookieStore.Cookie> dedup = new LinkedHashMap<>();
            for (CdpCookieStore.Cookie c : all) {
                if (c == null || c.name == null || c.name.isEmpty() || c.domain == null) continue;
                if (!isRelatedDomain(c.domain)) continue;
                dedup.put(c.name, c);
            }
            if (dedup.isEmpty()) {
                log.warn("[A1] extractCookieViaCdp: 容器 cookie jar 中无 goofish/taobao 生态 cookie, account {}",
                        account.getId());
                return Optional.empty();
            }
            String header = CdpCookieStore.toHeaderValue(new ArrayList<>(dedup.values()));
            if (header.isBlank()) {
                return Optional.empty();
            }
            log.info("[A1] extractCookieViaCdp: 提取到 {} 个生态 cookie, account {}",
                    dedup.size(), account.getId());
            // 观测：A1 导航（IM 页 + 个人页）之后 cookie2 是否被服务端换发。
            // 注意：闲鱼正常保活不会每次换发 cookie2，rotated=false 不再作为失败判据；
            // 真实存活判据由 renewOne 第 5 步的 MTOP checkLoginStatus 给出，
            // 而 24h 会话 TTL 的延长由 A3 免登换票（sgcookie）负责。
            CdpCookieStore.Cookie after = dedup.get("cookie2");
            String cookie2After = after == null ? null : after.value;
            log.info("[A1] account {} cookie2 续期对照 before={} after={} rotated={}",
                    account.getId(),
                    cookie2Before == null ? "无" : cookie2Before.substring(0, Math.min(12, cookie2Before.length())),
                    cookie2After == null ? "无" : cookie2After.substring(0, Math.min(12, cookie2After.length())),
                    cookie2Before != null && cookie2After != null && !cookie2After.equals(cookie2Before));
            return Optional.of(header);
        } catch (Exception e) {
            log.warn("[A1] extractCookieViaCdp: CDP 提取异常, account {}, err={}",
                    account.getId(), e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 检测导航后页面是否被重定向到登录页（session 已失效的硬信号）。
     * <p>判定逻辑：经 CDP {@code Runtime.evaluate} 读 {@code location.href} 与扫码页标题
     * {@code .qrcode-title}，只有真正落在 passport/login 登录页才判失效；首页常驻的登录弹窗/
     * iframe 不作为判据（健康会话也会渲染，据此中止会误杀）。检测本身失败（CDP 异常/超时）
     * 返回 false 放行——宁可多试一次，不因检测器故障误杀正常续期。</p>
     *
     * @return true 表示当前页面是登录页，账号登录态已失效
     */
    private boolean isLoginPageRedirected(CdpSession session) {
        try {
            ObjectNode script = JSON.createObjectNode();
            script.put("expression", """
                    (() => {
                      const href = String(location.href || '').toLowerCase();
                      // 只认真正跳到登录页的 URL 或扫码页标题；闲鱼首页常驻登录组件/iframe
                      // 会在健康会话下命中 [class*=login-modal]，据此中止提取会误杀正常账号。
                      const isLoginHref = href.includes('passport.goofish.com')
                        || href.includes('login.taobao.com')
                        || href.includes('/login.htm')
                        || href.includes('qrlogin')
                        || href.includes('mini_login');
                      const hasQrTitle = !!document.querySelector('.qrcode-title');
                      return JSON.stringify({ isLogin: isLoginHref || hasQrTitle, href: href.slice(0, 120) });
                    })()
                    """);
            script.put("returnByValue", true);
            // send 返回响应的 result 节点；Runtime.evaluate 的值在 result.result.value
            JsonNode result = session.send("Runtime.evaluate", script);
            String value = result == null ? null : result.path("result").path("value").asText(null);
            if (value == null || value.isBlank()) return false;
            boolean isLogin = value.toLowerCase().contains("\"islogin\":true");
            if (isLogin) {
                log.warn("[A1] 登录页检测结果: {}", value.length() > 300 ? value.substring(0, 300) : value);
            }
            return isLogin;
        } catch (Exception e) {
            log.warn("[A1] 登录页检测失败(放行继续提取): {}", e.getMessage());
            return false;
        }
    }

    /**
     * 请求 {@code /json/list} 取第一个 page target 的 {@code webSocketDebuggerUrl}。
     * Network/Page 域命令只对 page target 有效（浏览器级会话在 Chrome 117+ 拒绝 Network.enable，
     * 且 Network.getAllCookies 已移除）。无 page target 时用 {@code PUT /json/new} 创建
     * （新版 Chrome 已改为 PUT 语义）。
     */
    private String resolvePageWsUrl(String endpoint) throws Exception {
        Request listReq = new Request.Builder().url(endpoint + "/json/list").get().build();
        try (Response resp = CDP_HTTP.newCall(listReq).execute()) {
            if (resp.isSuccessful()) {
                try (ResponseBody body = resp.body()) {
                    if (body != null) {
                        JsonNode arr = JSON.readTree(body.string());
                        for (JsonNode t : arr) {
                            if ("page".equalsIgnoreCase(t.path("type").asText())) {
                                String ws = t.path("webSocketDebuggerUrl").asText("");
                                if (!ws.isBlank()) return ws;
                            }
                        }
                    }
                }
            }
        }
        Request newReq = new Request.Builder()
                .url(endpoint + "/json/new?about:blank")
                .put(okhttp3.RequestBody.create(null, new byte[0]))
                .build();
        try (Response resp = CDP_HTTP.newCall(newReq).execute()) {
            try (ResponseBody body = resp.body()) {
                if (body == null) throw new IllegalStateException("CDP /json/new 响应体为空");
                JsonNode json = JSON.readTree(body.string());
                String ws = json.path("webSocketDebuggerUrl").asText("");
                if (ws.isBlank()) throw new IllegalStateException("CDP /json/new 无 webSocketDebuggerUrl");
                return ws;
            }
        }
    }

    /**
     * 把账号当前 cookie 补注入 / 固化到 Chrome 容器。
     * <p>规则：</p>
     * <ol>
     *   <li>容器缺失的 cookie 才从 DB 补种，绝不覆盖服务端已换发的新会话 cookie；</li>
     *   <li>会话级 cookie2 是例外：Chrome 重启或打开/放弃扫码页都会生成全新但【未认证】的
     *       cookie2，容器内仍留着持久票据 unb/sgcookie/tracknick，若只补缺失就会放过它，
     *       导致 A1 提取后 MTOP 报 SESSION_EXPIRED、误把健康账号标成 RENEW_FAILED。
     *       因此当容器内 cookie2 为 session 级且与库中已认证值不同时，用库中值对齐；
     *       本步骤发生在导航之前，若导航期间服务端真换发了新 cookie2，Set-Cookie 会覆盖它。</li>
     *   <li>持久票据（unb/sgcookie/tracknick 等）若仍是 session 级，用 DB 值 + expires 重新
     *       {@code Network.setCookie} 固化落盘，否则 Chrome 重启即丢，A3 免登换票永远失效。</li>
     * </ol>
     */
    private void injectAccountCookies(CdpSession session, XianyuAccount account,
                                      java.util.Map<String, CdpCookieStore.Cookie> containerCookies) {
        String header = account.getCookieHeader();
        if (header == null || header.isBlank()) return;
        int injected = 0;
        int pinned = 0;
        int aligned = 0;
        double nowSec = System.currentTimeMillis() / 1000.0;
        for (String pair : header.split(";")) {
            String p = pair.trim();
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            String name = p.substring(0, eq).trim();
            String value = p.substring(eq + 1).trim();
            if (value.isBlank()) continue;
            Long ttlDays = persistentTicketTtlDays(name);
            CdpCookieStore.Cookie existing = containerCookies.get(name);
            boolean missing = existing == null;
            boolean needsPin = ttlDays != null && existing != null
                    && (existing.session || existing.expires == null || existing.expires <= nowSec + 86400);
            boolean staleSessionCookie2 = "cookie2".equals(name) && existing != null
                    && (existing.session || existing.expires == null || existing.expires <= nowSec + 86400)
                    && !java.util.Objects.equals(existing.value, value);
            if (!missing && !needsPin && !staleSessionCookie2) continue;
            try {
                ObjectNode params = JSON.createObjectNode();
                params.put("name", name);
                params.put("value", value);
                // 用 .goofish.com 域注入：host-only 的 www.goofish.com 不会被 h5api.m.goofish.com
                // 的 MTOP 请求携带，导致注入后提取/续期取不到关键登录 cookie
                params.put("domain", ".goofish.com");
                params.put("path", "/");
                if (ttlDays != null) {
                    params.put("expires", nowSec + ttlDays * 86400.0);
                }
                session.send("Network.setCookie", params);
                if (missing) injected++; else if (staleSessionCookie2) aligned++; else pinned++;
            } catch (Exception ignored) {
                // 单条注入失败不影响整体
            }
        }
        if (injected > 0 || pinned > 0 || aligned > 0) {
            log.info("[A1] account {} 补注入缺失 cookie {} 个，固化 session 级持久票据 {} 个，对齐未认证会话 cookie2 {} 个",
                    account.getId(), injected, pinned, aligned);
        }
    }

    /** 持久票据落盘有效期（天）；返回 null 表示会话级 cookie 不设 expires。 */
    private static Long persistentTicketTtlDays(String name) {
        if ("sgcookie".equals(name) || "tracknick".equals(name)) return 365L;
        if ("unb".equals(name)) return 3L;
        if ("cna".equals(name) || "t".equals(name) || "tfstk".equals(name)
                || "xlly_s".equals(name) || "arms_uid".equals(name)) return 180L;
        return null;
    }

    /**
     * 解析账号 Chrome 容器的 CDP HTTP 端点：优先 {@code ChromeProfileManager.getCdpEndpoint}，
     * 失败则回落到账号 {@code cdpPort} 字段拼 {@code http://127.0.0.1:<port>}。
     */
    private String resolveCdpEndpoint(XianyuAccount account) {
        try {
            var cpm = accountService.getChromeProfileManager();
            if (cpm != null) {
                var ep = cpm.getCdpEndpoint(account.getId());
                if (ep.isPresent() && !ep.get().isBlank()) {
                    return normalizeEndpoint(ep.get());
                }
            }
        } catch (Exception ignored) {
            // 容器未就绪或 ChromeProfileManager 不可用，回落到 cdpPort
        }
        Integer port = account.getCdpPort();
        if (port != null && port > 0) {
            return "http://127.0.0.1:" + port;
        }
        return null;
    }

    /** 去掉尾部斜杠，统一成 {@code http://host:port} 形式。 */
    private static String normalizeEndpoint(String endpoint) {
        String s = endpoint.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /**
     * 请求 {@code /json/version} 拿到浏览器级 {@code webSocketDebuggerUrl}。
     * 浏览器级会话支持 {@code Network.getAllCookies}（跨所有 target 读取整个 cookie jar）。
     */
    private String resolveBrowserWsUrl(String endpoint) throws Exception {
        Request req = new Request.Builder()
                .url(endpoint + "/json/version")
                .get()
                .build();
        try (Response resp = CDP_HTTP.newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                throw new IllegalStateException("CDP /json/version HTTP " + resp.code());
            }
            try (ResponseBody body = resp.body()) {
                if (body == null) throw new IllegalStateException("CDP /json/version 响应体为空");
                JsonNode json = JSON.readTree(body.string());
                String ws = json.path("webSocketDebuggerUrl").asText("");
                if (ws.isBlank()) throw new IllegalStateException("CDP /json/version 无 webSocketDebuggerUrl");
                return ws;
            }
        }
    }

    /**
     * 判断某个 cookie 是否应在「打开登录页 / 免登换票」前删除。
     * <p>规则：只删会话级与短期 cookie；unb(3天)/sgcookie(365天)/tracknick(365天) 等
     * 持久票据一律保留，否则 A3 免登换票链路会被自己清掉。</p>
     */
    static boolean isSessionCookieToClear(String name, String domain, boolean session,
                                          Double expires, double nowSec) {
        if (name == null || !isRelatedDomain(domain)) return false;
        boolean persistent = !session && expires != null && expires > nowSec + 86400;
        if (persistent) return false;
        return session || SESSION_COOKIE_NAMES_TO_CLEAR.contains(name)
                || (expires != null && expires <= nowSec + 86400);
    }

    /** 判断域名是否属于 goofish/taobao 生态（含子域）。 */
    private static boolean isRelatedDomain(String domain) {
        if (domain == null) return false;
        String d = domain.toLowerCase();
        for (String related : RELATED_DOMAINS) {
            if (d.equals(related) || d.endsWith("." + related)) return true;
        }
        return false;
    }

    // ==================== 批次日志辅助 ====================

    /**
     * 为所有非 DISABLED 且尚无刷新计划的账号自动补建默认计划（90 分钟 / 主动保活）。
     * <p>此前计划只能通过管理端 /schedule 手工创建，QR 登录的账号没有任何计划，
     * A1 批次永远扫不到它们 —— cookie 失效后无人续期，这是「cookie 总是自己失效」的根因之一。</p>
     * <p>默认计划取保活模式（onlyOnExpired=0）而非「仅失效才刷」：闲鱼 session ~24h 硬 TTL，
     * 等健康检测判失效再续已来不及，必须按计划间隔主动做浏览器会话活动续命。</p>
     */
    private void ensureSchedules() {
        try {
            List<CookieRefreshSchedule> existing = scheduleMapper.selectList(null);
            int migrated = migrateLegacySchedules(existing);
            if (migrated > 0) {
                log.info("[A1] ensureSchedules: migrated {} legacy cookie refresh schedules to {}m/forced-web-keepalive",
                        migrated, DEFAULT_INTERVAL_MINUTES);
            }
            java.util.Set<Long> covered = existing.stream()
                    .map(CookieRefreshSchedule::getAccountId)
                    .collect(java.util.stream.Collectors.toSet());
            List<XianyuAccount> accounts = accountMapper.selectList(
                    new LambdaQueryWrapper<XianyuAccount>().ne(XianyuAccount::getStatus, "DISABLED"));
            int created = 0;
            for (XianyuAccount a : accounts) {
                if (a.getId() == null || covered.contains(a.getId())) continue;
                CookieRefreshSchedule s = new CookieRefreshSchedule();
                s.setAccountId(a.getId());
                s.setEnabled(1);
                s.setIntervalMinutes(DEFAULT_REFRESH_INTERVAL_MINUTES);
                s.setOnlyOnExpired(0);
                s.setNextRunAt(LocalDateTime.now());
                scheduleMapper.insert(s);
                created++;
            }
            if (created > 0) {
                log.info("[A1] ensureSchedules: auto-created {} cookie refresh schedules", created);
            }
        } catch (Exception e) {
            log.warn("[A1] ensureSchedules failed: {}", e.getMessage());
        }
    }

    /**
     * 迁移历史默认计划。仅匹配旧默认值 720/1（或空值），不覆盖用户自定义计划。
     * 包级可见以便单元测试验证迁移规则。
     */
    int migrateLegacySchedules(List<CookieRefreshSchedule> schedules) {
        if (schedules == null || schedules.isEmpty()) {
            return 0;
        }
        int migrated = 0;
        LocalDateTime now = LocalDateTime.now();
        for (CookieRefreshSchedule schedule : schedules) {
            if (schedule == null || schedule.getAccountId() == null) {
                continue;
            }
            Integer interval = schedule.getIntervalMinutes();
            Integer onlyOnExpired = schedule.getOnlyOnExpired();
            // V1 旧默认：720 分钟 + 仅失效才刷（或空值）
            boolean legacyV1 = (interval == null || interval == LEGACY_INTERVAL_MINUTES)
                    && (onlyOnExpired == null || onlyOnExpired == LEGACY_ONLY_ON_EXPIRED);
            // V2 上一版默认：180 分钟主动保活 —— 统一收敛到 90 分钟主动保活
            boolean legacyV2 = interval != null && interval == LEGACY_INTERVAL_MINUTES_V2;
            if (!legacyV1 && !legacyV2) {
                continue;
            }
            schedule.setIntervalMinutes(DEFAULT_INTERVAL_MINUTES);
            schedule.setOnlyOnExpired(DEFAULT_ONLY_ON_EXPIRED);
            // 迁移后立即进入下一轮 10 分钟扫描，尽快建立第一次网页保活，不等旧的下一次 12 小时计划。
            schedule.setNextRunAt(now);
            schedule.setUpdatedAt(now);
            scheduleMapper.updateById(schedule);
            migrated++;
        }
        return migrated;
    }

    private List<XianyuAccount> collectCandidates(boolean onlyExpiredOnly) {
        List<CookieRefreshSchedule> schedules = scheduleMapper.selectList(
                new LambdaQueryWrapper<CookieRefreshSchedule>().eq(CookieRefreshSchedule::getEnabled, 1));
        return schedules.stream()
                .filter(s -> !onlyExpiredOnly || s.getOnlyOnExpired() == null || s.getOnlyOnExpired() == 1)
                // 已失效/濒死账号无条件进候选，不等 nextRunAt：
                // 24h 硬 TTL 到点时 session 已死，若等排程到点（最长一个 interval）才处理，
                // 续命窗口整个错过（曾致 22h 无一次有效续期）。
                // 判据：状态 COOKIE_EXPIRED / 无 cookie / 续期窗口已过（cookieExpiresAt 为续期成功时重置的保守信号）
                .filter(s -> {
                    XianyuAccount a = accountMapper.selectById(s.getAccountId());
                    if (a != null && isRenewalUrgent(a)) {
                        //  urgent 绕过排程是对的（24h 硬 TTL 等不到下一个 interval），
                        //  但对「已经救不回来、必须人工扫码」的账号继续每 10 分钟硬闯，
                        //  只会把 consecutive_failures 堆到上百次并持续撞熔断器。
                        //  因此这类账号改为按失败次数指数退避，并推一次人工处理通知。
                        return !inFailureBackoff(s, a);
                    }
                    return s.getNextRunAt() == null || !s.getNextRunAt().isAfter(LocalDateTime.now());
                })
                .map(s -> accountMapper.selectById(s.getAccountId()))
                .filter(a -> a != null && !"DISABLED".equals(a.getStatus()))
                .toList();
    }

    /**
     * 判断账号是否处于「需要立即续期」状态（绕过 nextRunAt 排程延迟）。
     * <p>三信号任一命中即 urgent：</p>
     * <ul>
     *   <li>状态已是 COOKIE_EXPIRED（健康检测已判死）；</li>
     *   <li>cookieHeader 缺失（无法续命，尽快走续期链）；</li>
     *   <li>cookieExpiresAt 已过——该字段由续期成功路径按 {@link #RENEWED_COOKIE_HORIZON_HOURS}
     *       保守窗口重置（20h &lt; 实测 ~24h 硬 TTL），到期只表示「该账号需要优先续期」，
     *       不直接判死（真实失效由 renewOne 内校验确认）。</li>
     * </ul>
     * <p>存量库中该字段是登录时拍的 90 天假值（未过期，不会触发 urgent），
     * 续期成功一次后即被重置为真实保守窗口，此后信号有效。</p>
     */

    /** 连续失败达到该次数后开始退避（此前每 10 分钟硬闯一次） */
    static final int BACKOFF_START_FAILURES = 6;
    /** 单次退避上限：6 小时 */
    /**
     * 单次退避上限。
     * <p>原为 360 分钟，实测会把保活彻底锁死：判据失败累计到 37 次后退避 6 小时，
     * 期间 collectCandidates 捞不到该账号（连续三批 total_count=0），等于停止续期。
     * 而 cookie2 实测是会轮换的（同一容器两次观测值不同），说明判据本身可满足，
     * 只是需要持续重试的机会，故上限压到与保活间隔同量级的 90 分钟。</p>
     */
    static final long BACKOFF_MAX_MINUTES = 90L;
    /** 已推过人工处理通知的账号，避免每轮重复推送 */
    private final java.util.Set<Long> backoffNotified = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * 判断某计划是否处于失败退避窗口内。
     * <p>退避时长 = (failures - 阈值 + 1) × 30 分钟，上限 {@link #BACKOFF_MAX_MINUTES}；
     * 续期成功后计数归零，自动恢复正常节奏。进入退避的首次会推一条
     * 「需人工扫码并保持登录」通知（同账号只推一次）。</p>
     */
    boolean inFailureBackoff(CookieRefreshSchedule s, XianyuAccount account) {
        Integer f = s.getConsecutiveFailures();
        if (f == null || f < BACKOFF_START_FAILURES) {
            return false;
        }
        long wait = Math.min(BACKOFF_MAX_MINUTES, (long) (f - BACKOFF_START_FAILURES + 1) * 30L);
        java.time.LocalDateTime last = s.getLastRunAt();
        if (last == null) {
            return false;
        }
        boolean cooling = last.plusMinutes(wait).isAfter(java.time.LocalDateTime.now());
        if (cooling) {
            if (backoffNotified.add(account.getId())) {
                log.warn("[A1] account {} 连续失败 {} 次，进入退避 {} 分钟；"
                        + "如持久票据也已失效，需人工在 Chrome 内扫码并确认「保持登录」", account.getId(), f, wait);
                try {
                    publishLoginExpired(account);
                } catch (Exception e) {
                    log.debug("[A1] backoff notify failed for account {}: {}", account.getId(), e.getMessage());
                }
            }
            return true;
        }
        // 退避窗口已过：放行一次重试，并重置通知标记，失败则下一轮按更长窗口退避
        backoffNotified.remove(account.getId());
        return false;
    }

    boolean isRenewalUrgent(XianyuAccount account) {
        if ("COOKIE_EXPIRED".equals(account.getStatus())) return true;
        String cookie = account.getCookieHeader();
        if (cookie == null || cookie.isBlank()) return true;
        LocalDateTime expiresAt = account.getCookieExpiresAt();
        return expiresAt != null && expiresAt.isBefore(LocalDateTime.now());
    }

    /**
     * 从 {@code k1=v1; k2=v2} 形式的 cookie header 中抽取指定 name 的值。
     * <p>仅用于基线对比（值不落日志），解析失败返回空 Map。</p>
     */
    Map<String, String> extractCookieValues(String header, java.util.Collection<String> names) {
        Map<String, String> out = new LinkedHashMap<>();
        if (header == null || header.isBlank()) return out;
        java.util.Set<String> wanted = new java.util.HashSet<>(names);
        for (String pair : header.split(";")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String name = pair.substring(0, eq).trim();
            if (wanted.contains(name)) {
                out.put(name, pair.substring(eq + 1).trim());
            }
        }
        return out;
    }

    /**
     * A1 假阳性判定：导航后关键 session cookie（cookie2/unb/sgcookie/_tb_token_）
     * 与注入前基线<b>全部相同</b> → 服务端没有为本次访问重下 session，
     * 提取到的只是注入的旧值，写回会制造「续期成功但 24h 后突然死亡」的假象。
     * <p>基线为空（旧 cookie 缺关键值，无从对比）或新 cookie 连基线 key 都丢失时
     * 返回 false（放行给后续 checkLoginStatus 校验，不在此误杀）。</p>
     */
    boolean isSessionNotRenewed(String newCookieHeader, Map<String, String> oldSessionValues) {
        if (oldSessionValues == null || oldSessionValues.isEmpty()) return false;
        if (newCookieHeader == null || newCookieHeader.isBlank()) return false;
        Map<String, String> newValues = extractCookieValues(newCookieHeader, oldSessionValues.keySet());
        boolean comparedAny = false;
        for (Map.Entry<String, String> e : oldSessionValues.entrySet()) {
            String newVal = newValues.get(e.getKey());
            if (newVal == null) continue; // 新 cookie 里该值缺失，不参与对比
            comparedAny = true;
            if (!newVal.equals(e.getValue())) return false; // 至少一个换了新值 = 真实续上
        }
        // 有对比项且全部未变 = 未续上；一项都没对比上（新 cookie 全丢）交给校验链处理
        return comparedAny;
    }

    /**
     * A1 连续失败升级链：失败计数 +1，达 {@link #MAX_A1_CONSECUTIVE_FAILURES} 且不在冷却期
     * 则升级 A3 扫码流程（本轮内执行，QR 会话等码 120s）。
     * <p>升级成功 → 计数清零 + 冷却；升级失败/等待扫码 → 仅进冷却，
     * 冷却（{@link #A1_ESCALATION_COOLDOWN_MINUTES} 分钟）内再失败只计数不重复推码，
     * 防止「每轮 A1 失败都轰炸用户扫码」。升级本身异常不抛出（不阻断批次收尾）。</p>
     * <p><b>计数权威在内存表</b>：失败是高频操作，不每轮写库；DB 列 {@code consecutive_failures}
     * 仅在升级触发时同步、成功时清零，作为重启后的恢复基线（{@link #loadPersistedFailureCount}）。</p>
     */
    void maybeEscalateToA3(XianyuAccount account) {
        if (account == null || account.getId() == null) return;
        // 基线：内存空（重启后）时从 DB 恢复累计；内存有累计时以内存为准（基线 0，防双重计数）
        int base = loadPersistedFailureCount(account.getId());
        int failures = a1ConsecutiveFailures.merge(account.getId(), base + 1, Integer::sum);
        // 仅在达升级阈值时同步 DB（失败高频，不每轮写库）；未达阈值时内存累计即权威
        if (failures >= MAX_A1_CONSECUTIVE_FAILURES) {
            persistA1FailureCount(account.getId(), failures);
        }
        if (failures < MAX_A1_CONSECUTIVE_FAILURES) {
            log.debug("[A1] account {} consecutive failures {}/{}", account.getId(), failures, MAX_A1_CONSECUTIVE_FAILURES);
            return;
        }
        Long cooldownUntil = a1EscalationCooldownUntil.get(account.getId());
        long now = System.currentTimeMillis();
        if (cooldownUntil != null && cooldownUntil > now) {
            log.debug("[A1] account {} in A3 escalation cooldown, skip re-escalate", account.getId());
            return;
        }
        // 进入冷却（无论升级成败）：避免本轮升级失败后下一轮（15min 退避）立即再升级
        a1EscalationCooldownUntil.put(account.getId(), now + TimeUnit.MINUTES.toMillis(A1_ESCALATION_COOLDOWN_MINUTES));
        log.info("[A1] account {} 连续失败 {} 次，升级 A3 扫码续期", account.getId(), failures);
        try {
            LoginRenewService.RenewResult escalated = loginRenewService.escalateFromA1(account);
            if (escalated == LoginRenewService.RenewResult.SUCCESS) {
                // A3 扫码成功：A1 计数与失败状态全部清零，cookieExpiresAt 已由 applyNewCookie 重置
                resetA1ConsecutiveFailures(account.getId());
                account.setStatus("ACTIVE");
                account.setUpdatedAt(LocalDateTime.now());
                accountMapper.updateById(account);
                log.info("[A1->A3] account {} escalated renew SUCCESS", account.getId());
            } else {
                log.warn("[A1->A3] account {} escalated renew result={}, 冷却 {}min 后允许再升级",
                        account.getId(), escalated, A1_ESCALATION_COOLDOWN_MINUTES);
            }
        } catch (Exception e) {
            log.warn("[A1->A3] account {} escalation failed: {}", account.getId(), e.getMessage());
        }
    }

    /** 重置 A1 连续失败计数与升级冷却（续期成功 / A3 升级成功时调用），内存 + DB 同步清零。 */
    void resetA1ConsecutiveFailures(Long accountId) {
        if (accountId == null) return;
        a1ConsecutiveFailures.remove(accountId);
        a1EscalationCooldownUntil.remove(accountId);
        persistA1FailureCount(accountId, 0);
    }

    /**
     * 把 A1 连续失败计数写入 {@code cookie_refresh_schedule.consecutive_failures}（持久化，重启不丢）。
     * <p>计划不存在或写库异常时静默降级（内存计数仍生效），不阻断续期主链路。</p>
     */
    private void persistA1FailureCount(Long accountId, int count) {
        try {
            CookieRefreshSchedule schedule = scheduleMapper.selectByAccountId(accountId);
            if (schedule == null) return;
            schedule.setConsecutiveFailures(count);
            scheduleMapper.updateById(schedule);
        } catch (Exception e) {
            log.debug("[A1] persist consecutive_failures for account {} failed: {}", accountId, e.getMessage());
        }
    }

    /**
     * 惰性读取某账号的持久化失败计数，作为内存累计的<b>基线</b>。
     * <p>语义：内存表已有该账号累计 → 以内存为准，基线返回 0（merge 在内存值上 +1，
     * 不会双重计数）；内存表无记录（重启后）→ 返回 DB 值作基线，首次失败从 DB 累计恢复。
     * DB 无记录或读取异常返回 0。</p>
     * <p><b>只读不回填内存</b>：内存与 DB 各自独立累计，回填会导致 merge 与 DB 值叠加。</p>
     */
    int loadPersistedFailureCount(Long accountId) {
        if (a1ConsecutiveFailures.containsKey(accountId)) {
            return 0; // 内存已有累计，merge 在其上 +1，无需 DB 基线（防双重计数）
        }
        Integer persisted = readPersistedFailureCount(accountId);
        return persisted == null ? 0 : Math.max(persisted, 0);
    }

    private Integer readPersistedFailureCount(Long accountId) {
        try {
            CookieRefreshSchedule schedule = scheduleMapper.selectByAccountId(accountId);
            return schedule == null ? null : schedule.getConsecutiveFailures();
        } catch (Exception e) {
            log.debug("[A1] read consecutive_failures for account {} failed: {}", accountId, e.getMessage());
            return null;
        }
    }

    private void updateScheduleAfterRun(Long accountId, RenewResult result) {
        CookieRefreshSchedule schedule = scheduleMapper.selectByAccountId(accountId);
        if (schedule == null) return;
        schedule.setLastRunAt(LocalDateTime.now());
        schedule.setLastResult(result.name());
        schedule.setLastFailureReason(result == RenewResult.FAILED ? "见批次明细" : null);
        // 默认每 180 分钟强制网页保活：闲鱼服务端 session 有约 24h 硬 TTL，12h 一轮撑不过去。
        // 失败退避 15 分钟，避免续命窗口被长退避错过。
        int interval = schedule.getIntervalMinutes() != null && schedule.getIntervalMinutes() > 0
                ? schedule.getIntervalMinutes() : DEFAULT_INTERVAL_MINUTES;
        schedule.setNextRunAt(LocalDateTime.now().plusMinutes(result == RenewResult.FAILED ? 15 : interval));
        scheduleMapper.updateById(schedule);
    }

    private ScheduledCookiesRefreshLog startLog(String triggerSource, int total) {
        ScheduledCookiesRefreshLog row = new ScheduledCookiesRefreshLog();
        row.setTriggerSource(triggerSource);
        row.setTotalCount(total);
        row.setSuccessCount(0);
        row.setFailedCount(0);
        row.setSkippedCount(0);
        row.setStatus("RUNNING");
        row.setStartedAt(LocalDateTime.now());
        logMapper.insert(row);
        return row;
    }

    private void endLog(ScheduledCookiesRefreshLog batch, int success, int failed, int skipped, String failureSummary) {
        batch.setSuccessCount(success);
        batch.setFailedCount(failed);
        batch.setSkippedCount(skipped);
        batch.setStatus(failed > 0 ? (success > 0 ? "PARTIAL" : "FAILED") : "SUCCESS");
        batch.setEndedAt(LocalDateTime.now());
        String summary = failureSummary == null ? "" : failureSummary;
        if (summary.length() > 2000) summary = summary.substring(0, 2000);
        batch.setFailureSummary(summary);
        logMapper.updateById(batch);
    }

    private void publishLoginExpired(XianyuAccount account) {
        // 边沿触发：仅状态翻转（非过期→过期）时发一次，防止退避重试期间每小时轰炸
        XianyuAccount db = accountMapper.selectById(account.getId());
        if (db != null && "COOKIE_EXPIRED".equals(db.getStatus())) {
            return;
        }
        // 自动化恢复准备：Chrome 已常驻，直接导航到登录页待扫——
        // 用户点开邮件里的控制页直链就能扫码，无需任何服务器操作
        try {
            navigatePageTo(account, cn.net.rjnetwork.xianyu.manager.account.controller.RenewLoginController.LOGIN_URL);
        } catch (Exception e) {
            log.warn("[A1] auto-navigate to login page failed: {}", e.getMessage());
        }
        String name = Optional.ofNullable(account.getDisplayName()).orElse(account.getAccountName());
        String base = (publicBaseUrl == null || publicBaseUrl.isBlank())
                ? "http://192.168.1.5:8081" : publicBaseUrl.replaceAll("/+$", "");
        String controlUrl = base + "/captcha-control?accountId=" + account.getId();
        eventPublisher.publishEvent(new NotifyEvent("ACCOUNT_COOKIE_EXPIRED", account.getId(), name,
                Map.of("accountName", name, "reason", "cookie_renew_failed", "controlUrl", controlUrl)));
    }

    /**
     * 判断登录态校验结果是否属于「真正登录态失效」。
     *
     * <p>严格区分两类失败：</p>
     * <ul>
     *   <li><b>可恢复签名错误</b>（TOKEN_EXOIRED / ILLEGAL_REQUEST / TOKEN_EMPTY / recoverable sign error）：
     *       _m_h5_tk 签名 token 过期或预热抖动，登录态 cookie 本体仍健康（闲鱼登录 cookie 可存活几十天），
     *       <b>不算</b> cookie 过期，不应推送 ACCOUNT_COOKIE_EXPIRED。</li>
     *   <li><b>真正登录态失效</b>（login-error / user-validate / session-expired / fail_sys_login）：
     *       登录 cookie 真的失效，需人工重新登录。</li>
     * </ul>
     *
     * <p>实现原则：<b>白名单确认</b>——只有明确的登录失效码才返回 true，
     * 其余（含 null / 空消息 / 系统错误 / 限流 / token 过期等）一律返回 false，
     * 宁可多重试也不误报过期。</p>
     */
    /** 供 LoginRenewService 复用的白名单复核（静态版）。 */
    public static boolean isRealLoginExpiredStatic(XianyuLoginApiService.LoginStatusResult verify) {
        if (verify == null || verify.message == null) return false;
        String msg = verify.message.toLowerCase();
        if (msg.contains("token_exoired")
                || msg.contains("illegal_request")
                || msg.contains("token_empty")
                || msg.contains("recoverable sign error")) {
            return false;
        }
        return msg.contains("not logged in")
                || msg.contains("login error")
                || msg.contains("user_validate")
                || msg.contains("session_expired")
                || msg.contains("fail_sys_login");
    }

    private boolean isRealLoginExpired(XianyuLoginApiService.LoginStatusResult verify) {
        if (verify == null || verify.message == null) return false;
        String msg = verify.message.toLowerCase();
        // 可恢复签名错误：明确排除
        if (msg.contains("token_exoired")
                || msg.contains("illegal_request")
                || msg.contains("token_empty")
                || msg.contains("recoverable sign error")) {
            return false;
        }
        // 真正登录态失效：白名单
        return msg.contains("not logged in")
                || msg.contains("login error")
                || msg.contains("user_validate")
                || msg.contains("session_expired")
                || msg.contains("fail_sys_login");
    }

    /** 单账号刷新结果。 */
    public enum RenewResult {
        SUCCESS,   // 刷新成功
        SKIPPED,   // 跳过（冷却中 / Cookie 仍健康）
        EXPIRED,   // 检测到 Cookie 已失效（需刷新）
        FAILED     // 刷新失败
    }
}
