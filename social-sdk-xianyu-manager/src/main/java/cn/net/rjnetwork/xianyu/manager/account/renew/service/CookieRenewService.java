package cn.net.rjnetwork.xianyu.manager.account.renew.service;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService;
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

/**
 * Cookie 浏览器刷新服务 —— A1。
 * <p>核心链路：检测当前 Cookie 是否失效 → 启动/复用账号独占 Chrome 容器 →
 * 导航到 goofish.com → 通过 CDP Network.getCookies 提取新 Cookie → 写回加密 Cookie →
 * 记录批次日志 + 明细（复用 B9 BatchJobService）→ 失败触发熔断/通知。</p>
 *
 * <p>与 A2（API 续期）形成双通道：A2 优先（轻量），失败降级到 A1（浏览器刷新）。
 * 与 A3（登录续期）协作：Cookie 彻底失效时 A1 也失败 → 触发 A3 重新登录流程。</p>
 *
 * <p>默认刷新策略为每 180 分钟强制访问闲鱼网页端并提取最新 Cookie（onlyOnExpired=0），
 * 用于抵抗闲鱼服务端约 24 小时的 session 硬 TTL；onlyOnExpired=1 仅作为可选的低资源模式，
 * 适合明确只需要失效兜底的账号。</p>
 */
@Service
public class CookieRenewService {

    private static final Logger log = LoggerFactory.getLogger(CookieRenewService.class);
    private static final String JOB_TYPE = "cookies_refresh";
    private static final String IM_PAGE_URL = "https://www.goofish.com/";

    /** 默认每 3 小时访问一次闲鱼网页端，刷新服务端 session 与本地 Cookie。 */
    public static final int DEFAULT_INTERVAL_MINUTES = 180;
    /** 默认强制网页保活：0=定时强制刷新；1=仅 Cookie 失效时刷新。 */
    public static final int DEFAULT_ONLY_ON_EXPIRED = 0;
    /** 历史默认值，用于识别并迁移旧部署的 12 小时失效兜底计划。 */
    private static final int LEGACY_INTERVAL_MINUTES = 720;
    private static final int LEGACY_ONLY_ON_EXPIRED = 1;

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

    public CookieRenewService(AccountMapper accountMapper,
                              CookieRefreshScheduleMapper scheduleMapper,
                              ScheduledCookiesRefreshLogMapper logMapper,
                              AccountService accountService,
                              CircuitBreakerService circuitBreaker,
                              BatchJobService batchJobService,
                              ApplicationEventPublisher eventPublisher,
                              ApiCookieRenewService apiCookieRenewService) {
        this.accountMapper = accountMapper;
        this.scheduleMapper = scheduleMapper;
        this.logMapper = logMapper;
        this.accountService = accountService;
        this.circuitBreaker = circuitBreaker;
        this.batchJobService = batchJobService;
        this.eventPublisher = eventPublisher;
        this.apiCookieRenewService = apiCookieRenewService;
    }

    // ==================== 计划管理 ====================

    /** 为账号创建或更新刷新计划；默认每 180 分钟强制网页保活（onlyOnExpired=0）。 */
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
        if (schedule.getIntervalMinutes() == null) schedule.setIntervalMinutes(DEFAULT_INTERVAL_MINUTES);
        if (onlyOnExpired != null) schedule.setOnlyOnExpired(onlyOnExpired);
        if (schedule.getOnlyOnExpired() == null) schedule.setOnlyOnExpired(DEFAULT_ONLY_ON_EXPIRED);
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
        // 0. 闭环兜底：为尚无刷新计划的账号自动补建默认计划（180 分钟 / 强制网页保活）。
        //    否则 QR 登录的账号永远不进 collectCandidates，cookie 失效后无人续期。
        ensureSchedules();
        // 1. 收集待刷新账号：enabled=1 且（nextRunAt 已到 或 onlyOnExpired=1 且已失效）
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
                }
                updateScheduleAfterRun(account.getId(), r);
            } catch (Exception e) {
                failed++;
                String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (failureSummary.length() > 0) failureSummary.append("; ");
                failureSummary.append(account.getAccountName()).append(": ").append(reason);
                batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                        account.getAccountName(), "FAILED", System.currentTimeMillis() - t0, reason, null);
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

    /** 对外暴露：经 CDP 从容器 cookie jar 提取生态 cookie（Chrome 内扫码登录回写链路用）。 */
    public Optional<String> extractCookieHeaderViaCdp(XianyuAccount account) {
        return extractCookieViaCdp(account);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RenewResult renewOne(XianyuAccount account) {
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
                    return RenewResult.SUCCESS;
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

        // 4. 通过 CDP Network.getCookies 提取新 Cookie（导航到 goofish.com 后）
        Optional<String> newCookieOpt = extractCookieViaCdp(account);
        if (newCookieOpt.isEmpty()) {
            circuitBreaker.recordFailure(account.getId(), "COOKIE_RENEW", "CDP 提取 Cookie 失败");
            return RenewResult.FAILED;
        }
        String newCookie = newCookieOpt.get();

        // 5. 校验新 Cookie 有效性
        XianyuLoginApiService.LoginStatusResult verify = new XianyuLoginApiService(newCookie).checkLoginStatus(newCookie);
        if (verify == null || !verify.loggedIn) {
            // 关键补丁：MTOP 探测可能因 _m_h5_tk 抖动/限流误判未登录，但浏览器 jar 里
            // 已拿到 unb + sgcookie/tracknick 这类持久登录票据（人工扫码「保持在线」的结果）。
            // 此时必须收割回写，而不是累计失败把恢复路径熔断掉。
            if (hasPersistentTicket(newCookie)) {
                log.warn("[A1] account {} MTOP 探测判定未登录，但容器 cookie 含持久登录票据，按有效票据收割回写",
                        account.getId());
            } else {
                circuitBreaker.recordFailure(account.getId(), "COOKIE_RENEW", "新 Cookie 校验未通过");
                // 仅「真正登录态失效」才推送 ACCOUNT_COOKIE_EXPIRED；
                // 可恢复签名错误（TOKEN_EXOIRED / ILLEGAL_REQUEST / TOKEN_EMPTY 等）只是 _m_h5_tk 抖动，
                // 登录 cookie 本体仍健康，误推送会让用户以为 cookie 过期。
                if (isRealLoginExpired(verify)) {
                    publishLoginExpired(account);
                }
                return RenewResult.FAILED;
            }
        }

        // 6. 写回加密 Cookie + 恢复 ACTIVE
        account.setCookieHeader(newCookie);
        account.setStatus("ACTIVE");
        account.setLastError(null);
        account.setLastLoginAt(LocalDateTime.now());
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

    /** 容器 jar 内当前是否已存在持久登录票据（用于熔断绕过判定）。 */
    private boolean containerHasPersistentTicket(XianyuAccount account) {
        try {
            return extractCookieViaCdp(account)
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
            // 把账号当前 cookie 注入容器：会话仍有效时导航即续期，同时把登录态固化进 profile
            injectAccountCookies(session, account);
            // 导航到登录态页面：主页 + 个人页。仅导航主页可能不触发服务端会话续期，
            // 追加个人页（服务端校验 session 的登录态页面）提高"真实用户活动"信号
            try {
                ObjectNode nav = JSON.createObjectNode();
                nav.put("url", IM_PAGE_URL);
                session.send("Page.navigate", nav);
                Thread.sleep(7000);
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
            return Optional.of(header);
        } catch (Exception e) {
            log.warn("[A1] extractCookieViaCdp: CDP 提取异常, account {}, err={}",
                    account.getId(), e.getMessage());
            return Optional.empty();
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

    /** 把账号当前 cookie 注入 Chrome 容器（host 域 www.goofish.com），用于浏览器侧会话激活/续期。 */
    private void injectAccountCookies(CdpSession session, XianyuAccount account) {
        String header = account.getCookieHeader();
        if (header == null || header.isBlank()) return;
        int injected = 0;
        for (String pair : header.split(";")) {
            String p = pair.trim();
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            try {
                ObjectNode params = JSON.createObjectNode();
                params.put("name", p.substring(0, eq).trim());
                params.put("value", p.substring(eq + 1).trim());
                // 用 .goofish.com 域注入：host-only 的 www.goofish.com 不会被 h5api.m.goofish.com
                // 的 MTOP 请求携带，导致注入后提取/续期取不到关键登录 cookie
                params.put("domain", ".goofish.com");
                params.put("path", "/");
                session.send("Network.setCookie", params);
                injected++;
            } catch (Exception ignored) {
                // 单条注入失败不影响整体
            }
        }
        if (injected > 0) {
            log.info("[A1] 已注入 {} 个账号 cookie 到 Chrome 容器, account {}", injected, account.getId());
        }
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
     * 为所有非 DISABLED 且尚无刷新计划的账号自动补建默认计划（180 分钟 / 强制网页保活）。
     * <p>同时把历史默认计划（720 分钟 / onlyOnExpired=1）迁移为新的 3 小时网页保活策略；
     * 用户显式自定义的非默认计划保持不变。</p>
     */
    private void ensureSchedules() {
        try {
            List<CookieRefreshSchedule> existing = scheduleMapper.selectList(null);
            int migrated = migrateLegacySchedules(existing);
            if (migrated > 0) {
                log.info("[A1] ensureSchedules: migrated {} legacy cookie refresh schedules to 180m/forced-web", migrated);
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
                s.setIntervalMinutes(DEFAULT_INTERVAL_MINUTES);
                s.setOnlyOnExpired(DEFAULT_ONLY_ON_EXPIRED);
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
            boolean legacyInterval = schedule.getIntervalMinutes() == null
                    || schedule.getIntervalMinutes() == LEGACY_INTERVAL_MINUTES;
            boolean legacyOnlyOnExpired = schedule.getOnlyOnExpired() == null
                    || schedule.getOnlyOnExpired() == LEGACY_ONLY_ON_EXPIRED;
            if (!legacyInterval || !legacyOnlyOnExpired) {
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
                .filter(s -> s.getNextRunAt() == null || !s.getNextRunAt().isAfter(LocalDateTime.now()))
                .map(s -> accountMapper.selectById(s.getAccountId()))
                .filter(a -> a != null && !"DISABLED".equals(a.getStatus()))
                .toList();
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
        String controlUrl = "http://192.168.1.252:40000/captcha-control?accountId=" + account.getId();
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
