package cn.net.rjnetwork.xianyu.manager.account.renew.service;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.renew.service.CookieRenewService;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountSessionGuard;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.LoginRenewScheduleMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.ScheduledLoginRenewLogMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.model.LoginRenewSchedule;
import cn.net.rjnetwork.xianyu.manager.account.renew.model.ScheduledLoginRenewLog;
import cn.net.rjnetwork.xianyu.manager.batch.service.BatchJobService;
import cn.net.rjnetwork.xianyu.manager.circuit.CircuitBreakerService;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 登录续期服务 —— A3。
 * <p>当 A1（浏览器刷新）+ A2（API 续期）双双失效，说明 Cookie 已彻庽失效，
 * 必须走完整登录流程拿全新 Cookie。本服务承载扫码/密码登录续期链路。</p>
 *
 * <p>登录方式优先级：QR（扫码）→ PASSWORD（密码）。</p>
 * <ul>
 *   <li>QR：调 {@link XianyuLoginApiService#createQrLoginSession} 拿二维码，
 *       推 ACCOUNT_QR_LOGIN_REQUIRED 通知把二维码推给用户手机扫码，
 *       后续由用户扫码确认（异步，批次记 waitingQrCount）。
 *       管理端也可轮询 pollQrStatus 拿结果。</li>
 *   <li>PASSWORD：用账号 passwordEncrypted 字段调密码登录流程，
 *       无需人工介入，但需账号预先绑定密码。</li>
 * </ul>
 *
 * <p>A3 也失败则账号标 COOKIE_EXPIRED，推 ACCOUNT_LOGIN_FAILED 通知等人工介入。</p>
 */
@Service
public class LoginRenewService {

    private static final Logger log = LoggerFactory.getLogger(LoginRenewService.class);
    private static final String JOB_TYPE = "login_renew";
    /**
     * 续期成功后 cookieExpiresAt 的重置窗口（小时），与 {@code CookieRenewService#RENEWED_COOKIE_HORIZON_HOURS} 一致。
     * <p>保守值 20h（小于实测 ~24h 硬 TTL，留检测余量）；到期只作为「需要优先续期」信号，不直接判死。</p>
     */
    private static final int RENEWED_COOKIE_HORIZON_HOURS = 20;

    /** 登录页 URL：复用已实测的官方 mini_login 组件页，持久票据齐备时 passport 会自动免登重种 cookie2。 */
    private static final String LOGIN_URL =
            cn.net.rjnetwork.xianyu.manager.account.controller.RenewLoginController.LOGIN_URL;
    /** 保守窗口剩余不足该时长时，主动用持久票据免登换票，把 ~24h 会话 TTL 真正重置。 */
    private static final int PROACTIVE_RENEW_BEFORE_HOURS = 2;

    private final AccountMapper accountMapper;
    private final LoginRenewScheduleMapper scheduleMapper;
    private final ScheduledLoginRenewLogMapper logMapper;
    private final CircuitBreakerService circuitBreaker;
    private final BatchJobService batchJobService;
    private final ApplicationEventPublisher eventPublisher;
    private final CookieRenewService cookieRenewService;

    public LoginRenewService(AccountMapper accountMapper,
                             LoginRenewScheduleMapper scheduleMapper,
                             ScheduledLoginRenewLogMapper logMapper,
                             CircuitBreakerService circuitBreaker,
                             BatchJobService batchJobService,
                             ApplicationEventPublisher eventPublisher,
                             CookieRenewService cookieRenewService) {
        this.accountMapper = accountMapper;
        this.scheduleMapper = scheduleMapper;
        this.logMapper = logMapper;
        this.circuitBreaker = circuitBreaker;
        this.batchJobService = batchJobService;
        this.eventPublisher = eventPublisher;
        this.cookieRenewService = cookieRenewService;
    }

    // ==================== 计划管理 ====================

    /** 为账号创建或更新登录续期计划；loginMethod 默认 QR，maxRetry 默认 3。 */
    @Transactional
    public LoginRenewSchedule upsertSchedule(Long accountId, String loginMethod,
                                             String passwordEncrypted, Integer maxRetry) {
        LoginRenewSchedule schedule = scheduleMapper.selectByAccountId(accountId);
        boolean isNew = schedule == null;
        if (isNew) {
            schedule = new LoginRenewSchedule();
            schedule.setAccountId(accountId);
            schedule.setEnabled(1);
            schedule.setCurrentRetry(0);
        }
        if (loginMethod != null && !loginMethod.isBlank()) schedule.setLoginMethod(loginMethod);
        if (schedule.getLoginMethod() == null) schedule.setLoginMethod("QR");
        if (passwordEncrypted != null && !passwordEncrypted.isBlank()) schedule.setPasswordEncrypted(passwordEncrypted);
        if (maxRetry != null && maxRetry > 0) schedule.setMaxRetry(maxRetry);
        if (schedule.getMaxRetry() == null) schedule.setMaxRetry(3);
        schedule.setNextRunAt(LocalDateTime.now().plusMinutes(60)); // 默认 1 小时后可再试
        if (isNew) scheduleMapper.insert(schedule);
        else scheduleMapper.updateById(schedule);
        return schedule;
    }

    @Transactional
    public boolean toggleSchedule(Long accountId, boolean enabled) {
        LoginRenewSchedule schedule = scheduleMapper.selectByAccountId(accountId);
        if (schedule == null) return false;
        schedule.setEnabled(enabled ? 1 : 0);
        scheduleMapper.updateById(schedule);
        return true;
    }

    // ==================== 批次执行入口 ====================

    /**
     * 执行一次登录续期批次 —— 由 LoginRenewTask 定时调用，也可管理端手动触发。
     * @param triggerSource SCHEDULER / MANUAL / SYSTEM
     * @return 批次日志主键
     */
    public Long runBatch(String triggerSource) {
        List<LoginRenewSchedule> schedules = scheduleMapper.selectList(
                new LambdaQueryWrapper<LoginRenewSchedule>().eq(LoginRenewSchedule::getEnabled, 1));
        // 仅处理 nextRunAt 已到 且 当前重试次数未超上限
        List<LoginRenewSchedule> candidates = schedules.stream()
                .filter(s -> s.getNextRunAt() == null || !s.getNextRunAt().isAfter(LocalDateTime.now()))
                .filter(s -> s.getCurrentRetry() == null || s.getCurrentRetry() < Optional.ofNullable(s.getMaxRetry()).orElse(3))
                .toList();

        ScheduledLoginRenewLog batch = startLog(triggerSource, candidates.size());
        var job = batchJobService.startBatch(JOB_TYPE, triggerSource, triggerSource, candidates.size());
        batch.setBatchJobId(job.getId());
        logMapper.updateById(batch);

        int success = 0, failed = 0, skipped = 0, waitingQr = 0;
        StringBuilder failureSummary = new StringBuilder();
        for (LoginRenewSchedule schedule : candidates) {
            long t0 = System.currentTimeMillis();
            XianyuAccount account = accountMapper.selectById(schedule.getAccountId());
            // Do not turn a failed health check into a login attempt. Only let an
            // active account reach the existing retry-counter reset below.
            if (!AccountSessionGuard.allowsScheduledWork(account)) {
                skipped++;
                batchJobService.recordItem(job.getId(), String.valueOf(schedule.getAccountId()),
                        null, "SKIPPED", System.currentTimeMillis() - t0, "account missing or paused; verification required", null);
                                // 关键修复：跳过也必须推进 next_run_at。
                // 此前该分支只 skipped++ 就 continue，next_run_at 永远停在过去的时刻
                // （实测库里停在一天前、last_run_at 为 NULL），于是每轮批次都会
                // 再捞它、再跳过，攒出几百条「成功但跳过」的空日志。
                schedule.setLastRunAt(LocalDateTime.now());
                schedule.setNextRunAt(LocalDateTime.now().plusMinutes(30));
                scheduleMapper.updateById(schedule);
continue;
            }
            if ("ACTIVE".equals(account.getStatus())) {
                // 登录态已恢复（人工扫码/A1A2 成功）：重置兜底重试计数并跳过 QR 流程，
                // 否则 A3 会在健康账号上空跑直至重试耗尽、发出误导性的"登录续期失败"邮件
                if (schedule.getCurrentRetry() != null && schedule.getCurrentRetry() > 0) {
                    schedule.setCurrentRetry(0);
                    schedule.setNextRunAt(LocalDateTime.now().plusHours(6));
                    scheduleMapper.updateById(schedule);
                    log.info("[A3] account {} already ACTIVE, reset retry counter and skip", account.getId());
                }
                skipped++;
                batchJobService.recordItem(job.getId(), String.valueOf(schedule.getAccountId()),
                        null, "SKIPPED", System.currentTimeMillis() - t0, "account already ACTIVE", null);
                                schedule.setLastRunAt(LocalDateTime.now());
                schedule.setNextRunAt(LocalDateTime.now().plusHours(6));
                scheduleMapper.updateById(schedule);
continue;
            }
            try {
                RenewResult r = renewOne(account, schedule);
                switch (r) {
                    case SUCCESS -> {
                        success++;
                        batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                                account.getAccountName(), "SUCCESS", System.currentTimeMillis() - t0, null, null);
                    }
                    case WAITING_QR -> {
                        waitingQr++;
                        batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                                account.getAccountName(), "SKIPPED", System.currentTimeMillis() - t0, "waiting QR scan", null);
                    }
                    case SKIPPED -> {
                        skipped++;
                        batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                                account.getAccountName(), "SKIPPED", System.currentTimeMillis() - t0, "skip", null);
                    }
                    case FAILED -> {
                        failed++;
                        if (failureSummary.length() > 0) failureSummary.append("; ");
                        failureSummary.append(account.getAccountName()).append(": renew failed");
                        batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                                account.getAccountName(), "FAILED", System.currentTimeMillis() - t0, "renew failed", null);
                    }
                }
                updateScheduleAfterRun(schedule, r);
            } catch (Exception e) {
                failed++;
                String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
                if (failureSummary.length() > 0) failureSummary.append("; ");
                failureSummary.append(account.getAccountName()).append(": ").append(reason);
                batchJobService.recordItem(job.getId(), String.valueOf(account.getId()),
                        account.getAccountName(), "FAILED", System.currentTimeMillis() - t0, reason, null);
                updateScheduleAfterRun(schedule, RenewResult.FAILED);
            }
        }

        endLog(batch, success, failed, skipped, waitingQr, failureSummary.toString());
        boolean partial = failed > 0 || skipped > 0 || waitingQr > 0;
        boolean failedAll = success == 0 && failed > 0;
        batchJobService.endBatch(job.getId(), partial, failedAll,
                String.format("total=%d success=%d failed=%d skipped=%d waitingQr=%d",
                        candidates.size(), success, failed, skipped, waitingQr));
        return batch.getId();
    }

    // ==================== 单账号登录续期 ====================

    /**
     * A1 升级入口：A1 连续失败达阈值后由 {@code CookieRenewService} 调用，立即走一次扫码续期。
     * <p>与定时 A3 批次的区别：不要求账号已标 COOKIE_EXPIRED、不受 nextRunAt/currentRetry 排程限制，
     * 是「A1+A2 救不回」后的主动升级。QR 会话本轮等码 120s，未扫成返回 WAITING_QR/FAILED，
     * 由调用方决定退避（避免每轮 A1 失败都重复推码轰炸用户）。</p>
     */
    public RenewResult escalateFromA1(XianyuAccount account) {
        LoginRenewSchedule schedule = scheduleMapper.selectByAccountId(account.getId());
        if (schedule == null) {
            // 无 A3 计划：补建默认 QR 计划后立即续期（否则升级链断在「无计划」上）
            schedule = upsertSchedule(account.getId(), "QR", null, null);
        }
        if (schedule.getEnabled() == null || schedule.getEnabled() == 0) {
            log.info("[A3] account {} A3 schedule disabled, skip A1 escalation", account.getId());
            return RenewResult.SKIPPED;
        }
        log.info("[A3] account {} escalated from A1 consecutive failures", account.getId());

        // 快路径：若容器 profile 已持有持久登录票据（unb+sgcookie），
        // 直接走「清空容器 cookie → 重开登录页 → passport 自动用持久票据重种 cookie2 → 回写 DB」，
        // 全程无需人工扫码，即可把 cookie2 续到新值，把 24h 硬 TTL 重置。
        // 此前只走 markRenewFailed（软状态 RENEW_FAILED）等人工点「Chrome 登录」，
        // 实测导致账号长期卡在 RENEW_FAILED 无法自愈。
        try {
            boolean persistent = cookieRenewService.containerHasPersistentTicket(account);
            if (persistent) {
                log.info("[A3] account {} 容器内已持有持久票据，走自动 chrome 续命路径（无需扫码）", account.getId());
                autoChromeRenew(account, schedule);
                return RenewResult.SUCCESS;
            }
        } catch (Exception e) {
            log.warn("[A3] account {} 自动 chrome 续命异常，降级到 QR：{}", account.getId(), e.getMessage());
        }

        log.info("[A3] account {} start QR login renew (container lacks persistent ticket)", account.getId());
        return renewOne(account, schedule);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    /**
     * A3 升级不再自己发起 SDK 扫码，改为标记待人工「Chrome 内扫码」并推通知。
     * <p>保证全系统只有一条能拿到持久登录票据（unb/sgcookie/tracknick）的登录链路。</p>
     */
    RenewResult renewViaChromeHandoff(XianyuAccount account) {
        log.warn("[A3] account {} 需要持久票据，SDK 接口扫码已下线，请通过「Chrome 内扫码」完成登录",
                account.getId());
        markRenewFailed(account);
        return RenewResult.FAILED;
    }

    /**
     * 自动 chrome 续命（无需扫码）：容器已持有持久票据时，
     * 清空容器 cookie → 重开登录页 → passport 用 unb/sgcookie 自动重新种 cookie2 → 提取回写 DB。
     * <p>效果与人工点「Chrome 登录」完全一致，但全程自动。失败（重开登录页后仍无持久票据）时
     * 抛 RuntimeException，由调用方降级到 QR 流程。</p>
     */
    private void autoChromeRenew(XianyuAccount account, LoginRenewSchedule schedule) throws Exception {
        cookieRenewService.setReloginGuard(account.getId(), true);
        try {
            // 1) 只清会话级 cookie，保留 unb/sgcookie/tracknick 持久票据
            cookieRenewService.clearContainerCookies(account);
            // 2) 重开登录页，passport 用持久票据自动免登并重种新 cookie2
            cookieRenewService.navigatePageTo(account, LOGIN_URL);
            // 3) 给 passport 自动种 cookie 留时间（实测 3-8s 完成）
            Thread.sleep(8000);
            // 4) 只读提取新 cookie（禁止注入 DB 旧值覆盖新会话）
            java.util.Optional<String> newCookie = cookieRenewService.extractContainerCookiesReadOnly(account);
            boolean newPersistent = newCookie.isPresent() && CookieRenewService.persistentTicketPresent(newCookie.get());
            if (!newPersistent) {
                throw new IllegalStateException("重开登录页后未检测到持久票据");
            }
            // 5) 真实登录态校验：持久票据在但会话没种出来时不得写回
            XianyuLoginApiService.LoginStatusResult verify =
                    new XianyuLoginApiService(newCookie.get()).checkLoginStatus(newCookie.get());
            if (verify == null || !verify.loggedIn) {
                throw new IllegalStateException("免登换票后 MTOP 校验未通过: "
                        + (verify == null ? "null" : verify.message));
            }
            account.setCookieHeader(newCookie.get());
            account.setStatus("ACTIVE");
            account.setLastError(null);
            account.setLastLoginAt(LocalDateTime.now());
            account.setCookieExpiresAt(LocalDateTime.now().plusHours(RENEWED_COOKIE_HORIZON_HOURS));
            account.setUpdatedAt(LocalDateTime.now());
            accountMapper.updateById(account);
            if (schedule != null) {
                updateScheduleAfterRun(schedule, RenewResult.SUCCESS);
            }
            circuitBreaker.recordSuccess(account.getId(), "LOGIN_RENEW");
            circuitBreaker.recordSuccess(account.getId(), "COOKIE_RENEW");
            log.info("[A3] account {} 自动 chrome 免登换票成功，cookie2 已换新，cookie_expires_at 重置 +{}h",
                    account.getId(), RENEWED_COOKIE_HORIZON_HOURS);
        } finally {
            cookieRenewService.setReloginGuard(account.getId(), false);
        }
    }

    /**
     * 临期主动免登换票：A1 保活（MTOP/浏览）只证明当前会话活着，不延长服务端 ~24h 会话 TTL。
     * 在保守窗口剩余不足 {@link #PROACTIVE_RENEW_BEFORE_HOURS} 小时且持久票据齐备时，
     * 用 unb/sgcookie 自动重种新 cookie2，避免每次 24h 到期后才被动补救。
     * @return 是否执行了换票；不满足条件或失败均返回 false，不影响 A1 的健康结果
     */
    public boolean renewBeforeExpiryIfNeeded(XianyuAccount account) {
        if (account == null || account.getId() == null) return false;
        LocalDateTime expiresAt = account.getCookieExpiresAt();
        if (expiresAt != null && expiresAt.isAfter(LocalDateTime.now().plusHours(PROACTIVE_RENEW_BEFORE_HOURS))) {
            return false;
        }
        if (!CookieRenewService.persistentTicketPresent(account.getCookieHeader())) {
            return false;
        }
        try {
            if (!cookieRenewService.containerHasPersistentTicket(account)) {
                log.warn("[A3] account {} 临期但容器无持久票据，跳过免登换票", account.getId());
                return false;
            }
            LoginRenewSchedule schedule = scheduleMapper.selectByAccountId(account.getId());
            autoChromeRenew(account, schedule);
            return true;
        } catch (Exception e) {
            log.warn("[A3] account {} 临期免登换票失败: {}", account.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * 标记账号"续期失败但 cookie 可能还活着"。
     * <p>先做一次真实 {@code checkLoginStatus}：
     * <ul>
     *   <li>登录态仍有效 → 标软状态 RENEW_FAILED（业务任务照跑，仅提示需人工续期）；</li>
     *   <li>平台明确"未登录"（白名单 isRealLoginExpired）→ 才标 COOKIE_EXPIRED。</li>
     * </ul>
     * 治"假过期"：续期管道失败（A1/A2/A3 熔断、SDK 下线）不等于账号 cookie 已死。</p>
     */
    private void markRenewFailed(XianyuAccount account) {
        boolean realExpired = false;
        try {
            String cookie = account.getCookieHeader();
            if (cookie != null && !cookie.isBlank()) {
                var verify = new cn.net.rjnetwork.xianyu.api.XianyuLoginApiService(cookie).checkLoginStatus(cookie);
                if (verify != null) {
                    if (verify.loggedIn) {
                        realExpired = false;
                    } else {
                        realExpired = CookieRenewService.isRealLoginExpiredStatic(verify);
                    }
                }
            }
        } catch (RuntimeException e) {
            // 传输异常不算证据，保持软状态
            log.debug("[A3] account {} checkLoginStatus error, keep RENEW_FAILED: {}", account.getId(), e.getMessage());
        }
        if (realExpired) {
            account.setStatus("COOKIE_EXPIRED");
            account.setLastError("平台确认登录态失效，需通过「Chrome 内扫码」重新登录");
        } else {
            account.setStatus("RENEW_FAILED");
            account.setLastError("自动续期失败（SDK 扫码已下线），cookie 可能仍有效，请通过「Chrome 内扫码」完成续期");
        }
        account.setUpdatedAt(java.time.LocalDateTime.now());
        accountMapper.updateById(account);
        try {
            publishLoginFailed(account);
        } catch (Exception e) {
            log.debug("[A3] account {} handoff notify failed: {}", account.getId(), e.getMessage());
        }
    }

    public RenewResult renewOne(XianyuAccount account, LoginRenewSchedule schedule) {
        if (!circuitBreaker.allowRequest(account.getId(), "LOGIN_RENEW")) {
            return RenewResult.SKIPPED;
        }
        String method = Optional.ofNullable(schedule.getLoginMethod()).orElse("QR");
        try {
            RenewResult r;
            if ("PASSWORD".equalsIgnoreCase(method)) {
                r = renewViaPassword(account, schedule);
            } else {
                // SDK 接口扫码（generate.do / query.do）已下线：实测其 CONFIRMED 响应
                // 不含 keepLoginConfirmPayload，longestCookieMaxAgeSeconds=0，只下发会话级
                // cookie —— 用它"续期"等于写入一个注定 24 小时内死亡的 cookie，
                // 还会污染 A1 的保活判据。登录/换票统一走「Chrome 内扫码」。
                r = renewViaChromeHandoff(account);
            }
            if (r == RenewResult.SUCCESS) {
                circuitBreaker.recordSuccess(account.getId(), "LOGIN_RENEW");
            } else if (r == RenewResult.FAILED) {
                circuitBreaker.recordFailure(account.getId(), "LOGIN_RENEW", "登录续期失败");
                if (Optional.ofNullable(schedule.getCurrentRetry()).orElse(0) + 1
                        >= Optional.ofNullable(schedule.getMaxRetry()).orElse(3)) {
                    // 重试耗尽：走 markRenewFailed 做真实登录态复核，
                    // 只有平台确认未登录才标 COOKIE_EXPIRED，否则标 RENEW_FAILED（软状态）
                    markRenewFailed(account);
                }
            }
            return r;
        } catch (Exception e) {
            log.warn("[A3] account {} login renew failed: {}", account.getId(), e.getMessage());
            return RenewResult.FAILED;
        }
    }

    /** 扫码登录续期：创建二维码会话 → 推通知 → 异步等扫码（本轮记 WAITING_QR，下次批次再收尾）。 */
    private RenewResult renewViaQr(XianyuAccount account) throws Exception {
        XianyuLoginApiService loginApi = new XianyuLoginApiService(account.getCookieHeader());
        XianyuLoginApiService.QrLoginResult qr = loginApi.createQrLoginSession();
        if (qr == null || !qr.success || qr.sessionId == null) {
            return RenewResult.FAILED;
        }
        // 推二维码给用户（管理端日志中心 + 通知通道）
        eventPublisher.publishEvent(new NotifyEvent("ACCOUNT_QR_LOGIN_REQUIRED", account.getId(),
                Optional.ofNullable(account.getDisplayName()).orElse(account.getAccountName()),
                Map.of("qrCodeDataUrl", qr.qrCodeDataUrl == null ? "" : qr.qrCodeDataUrl,
                        "sessionId", qr.sessionId,
                        "accountName", Optional.ofNullable(account.getDisplayName()).orElse(account.getAccountName()))));
        // 阻塞等扫码 120s（QR 会话由 SDK 按实例内存管理，跨批次无法续查，须在本轮等住）
        XianyuLoginApiService.QrLoginResult polled = loginApi.waitForLogin(qr.sessionId, 120);
        // 注意：cookieHeader 只在登录成功后的 polled 结果里填充，qr.cookieHeader 建会话时必为 null
        if (polled != null && "SUCCESS".equals(polled.status) && polled.cookieHeader != null) {
            applyNewCookie(account, polled.cookieHeader);
            return RenewResult.SUCCESS;
        }
        if (polled != null && ("WAITING".equals(polled.status) || "SCANNED".equals(polled.status))) {
            return RenewResult.WAITING_QR;
        }
        return RenewResult.FAILED;
    }

    /** 密码登录续期：用账号绑定密码走密码登录流程，拿新 cookie。 */
    private RenewResult renewViaPassword(XianyuAccount account, LoginRenewSchedule schedule) throws Exception {
        String pwd = schedule.getPasswordEncrypted();
        if (pwd == null || pwd.isBlank()) {
            log.warn("[A3] account {} password missing, fall back to QR", account.getId());
            return renewViaQr(account);
        }
        // SDK 并无真正的密码登录入口（仅 cookieLogin/QR/checkLoginStatus），
        // 若携带旧密码亦仅作 cookieLogin 复登，不影响重试；记录告警后转 QR
        log.warn("[A3] account {} password provided but SDK has no password login, fall back to QR", account.getId());
        return renewViaQr(account);
    }

    /** 写回新 cookie + 恢复 ACTIVE + 重置重试计数。 */
    private void applyNewCookie(XianyuAccount account, String newCookie) {
        account.setCookieHeader(newCookie);
        account.setStatus("ACTIVE");
        account.setLastError(null);
        account.setLastLoginAt(LocalDateTime.now());
        // 全新登录 = session 从零续命：重置保守过期窗口（20h < 实测 ~24h 硬 TTL，留检测余量）。
        // 此前该字段只在登录时拍 90 天假值，无法反映真实 TTL。
        account.setCookieExpiresAt(LocalDateTime.now().plusHours(RENEWED_COOKIE_HORIZON_HOURS));
        account.setUpdatedAt(LocalDateTime.now());
        accountMapper.updateById(account);
        // 重置计划重试计数
        LoginRenewSchedule schedule = scheduleMapper.selectByAccountId(account.getId());
        if (schedule != null) {
            schedule.setCurrentRetry(0);
            schedule.setLastResult("SUCCESS");
            schedule.setLastFailureReason(null);
            schedule.setNextRunAt(LocalDateTime.now().plusHours(24)); // 成功后 24h 不再触发
            scheduleMapper.updateById(schedule);
        }
    }

    // ==================== 辅助 ====================

    private void updateScheduleAfterRun(LoginRenewSchedule schedule, RenewResult result) {
        schedule.setLastRunAt(LocalDateTime.now());
        schedule.setLastResult(result.name());
        schedule.setLastFailureReason(result == RenewResult.FAILED ? "见批次明细" : null);
        if (result == RenewResult.FAILED) {
            schedule.setCurrentRetry(Optional.ofNullable(schedule.getCurrentRetry()).orElse(0) + 1);
            // 失败 30 分钟后可再试（受 maxRetry 上限）
            schedule.setNextRunAt(LocalDateTime.now().plusMinutes(30));
        } else if (result == RenewResult.WAITING_QR) {
            // 等扫码，5 分钟后再轮询收尾
            schedule.setNextRunAt(LocalDateTime.now().plusMinutes(5));
        } else if (result == RenewResult.SUCCESS) {
            schedule.setCurrentRetry(0);
            schedule.setNextRunAt(LocalDateTime.now().plusHours(24));
        } else {
            schedule.setNextRunAt(LocalDateTime.now().plusMinutes(60));
        }
        scheduleMapper.updateById(schedule);
    }

    private ScheduledLoginRenewLog startLog(String triggerSource, int total) {
        ScheduledLoginRenewLog row = new ScheduledLoginRenewLog();
        row.setTriggerSource(triggerSource);
        row.setTotalCount(total);
        row.setSuccessCount(0);
        row.setFailedCount(0);
        row.setSkippedCount(0);
        row.setWaitingQrCount(0);
        row.setStatus("RUNNING");
        row.setStartedAt(LocalDateTime.now());
        logMapper.insert(row);
        return row;
    }

    private void endLog(ScheduledLoginRenewLog batch, int success, int failed, int skipped,
                        int waitingQr, String failureSummary) {
        batch.setSuccessCount(success);
        batch.setFailedCount(failed);
        batch.setSkippedCount(skipped);
        batch.setWaitingQrCount(waitingQr);
        batch.setStatus(failed > 0 ? (success > 0 ? "PARTIAL" : "FAILED") : "SUCCESS");
        batch.setEndedAt(LocalDateTime.now());
        if (failureSummary != null && failureSummary.length() > 2000) failureSummary = failureSummary.substring(0, 2000);
        batch.setFailureSummary(failureSummary);
        logMapper.updateById(batch);
    }

    private void publishLoginFailed(XianyuAccount account) {
        String name = Optional.ofNullable(account.getDisplayName()).orElse(account.getAccountName());
        eventPublisher.publishEvent(new NotifyEvent("ACCOUNT_LOGIN_FAILED", account.getId(), name,
                Map.of("accountName", name, "reason", "login_renew_retry_exhausted")));
    }

    public enum RenewResult { SUCCESS, SKIPPED, FAILED, WAITING_QR }
}
