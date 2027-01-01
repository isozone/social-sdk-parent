package cn.net.rjnetwork.xianyu.manager.task;

import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountSessionGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.task.AccountHealthTask;
import cn.net.rjnetwork.xianyu.manager.account.task.SessionKeepaliveTask;
import cn.net.rjnetwork.xianyu.manager.account.renew.task.CookiesRefreshTask;
import cn.net.rjnetwork.xianyu.manager.account.renew.task.LoginRenewTask;
import cn.net.rjnetwork.xianyu.manager.account.renew.task.TokenRenewalTask;
import cn.net.rjnetwork.xianyu.manager.message.service.ImMessageWatcherService;
import cn.net.rjnetwork.xianyu.manager.virtual.task.ConfirmReceiptTask;
import cn.net.rjnetwork.xianyu.manager.virtual.task.RedeliveryTask;
import cn.net.rjnetwork.xianyu.manager.virtual.task.ShipAckTimeoutTask;
import cn.net.rjnetwork.xianyu.manager.task.service.ScheduledTaskService;
import cn.net.rjnetwork.xianyu.manager.order.rate.task.AutoRateTask;
import cn.net.rjnetwork.xianyu.manager.wallet.service.WalletSyncService;
import cn.net.rjnetwork.xianyu.manager.notify.service.DigestService;
import cn.net.rjnetwork.xianyu.manager.circuit.service.LogCleanupService;
import cn.net.rjnetwork.xianyu.manager.message.service.MessageRetentionService;
import cn.net.rjnetwork.xianyu.manager.ai.ops.AiOpsService;
import cn.net.rjnetwork.xianyu.manager.market.task.MarketKeywordCrawlTask;
import cn.net.rjnetwork.xianyu.manager.market.task.MarketDailyComputeTask;
import cn.net.rjnetwork.xianyu.manager.order.rate.task.RedFlowerTask;
import cn.net.rjnetwork.xianyu.manager.product.polish.task.PolishTask;
import cn.net.rjnetwork.xianyu.manager.message.closenotice.task.CloseNoticeTask;
import cn.net.rjnetwork.xianyu.manager.monitor.service.MonitorService;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import cn.net.rjnetwork.xianyu.manager.product.service.ProductService;
import cn.net.rjnetwork.xianyu.manager.virtual.service.VirtualShipService;
import cn.net.rjnetwork.xianyu.manager.order.service.OrderSyncService;
import cn.net.rjnetwork.xianyu.manager.order.service.RefundMonitorService;
import cn.net.rjnetwork.xianyu.manager.monitor.service.MonitorTaskService;
import cn.net.rjnetwork.xianyu.manager.monitor.service.MonitorTaskRunner;
import cn.net.rjnetwork.xianyu.manager.monitor.model.MonitorTask;
import cn.net.rjnetwork.xianyu.manager.collect.service.CollectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class ScheduledTasks {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTasks.class);

    private final AccountMapper accountMapper;
    private final ProductService productService;
    private final MonitorService monitorService;
    private final AccountHealthTask healthTask;
    private final SessionKeepaliveTask sessionKeepaliveTask;
    private final ImMessageWatcherService watcherService;
    private final VirtualShipService virtualShipService;
    private final OrderSyncService orderSyncService;
    private final MonitorTaskService monitorTaskService;
    private final MonitorTaskRunner monitorTaskRunner;
    private final CollectService collectService;
    private final CookiesRefreshTask cookiesRefreshTask;
    private final LoginRenewTask loginRenewTask;
    private final TokenRenewalTask tokenRenewalTask;
    private final RedeliveryTask redeliveryTask;
    private final ConfirmReceiptTask confirmReceiptTask;
    private final ShipAckTimeoutTask shipAckTimeoutTask;
    private final ScheduledTaskService scheduledTaskService;
    private final AutoRateTask autoRateTask;
    private final RedFlowerTask redFlowerTask;
    private final PolishTask polishTask;
    private final CloseNoticeTask closeNoticeTask;
    private final RefundMonitorService refundMonitorService;
    private final WalletSyncService walletSyncService;
    private final DigestService digestService;
    private final LogCleanupService logCleanupService;
    private final MessageRetentionService messageRetentionService;
    private final AiOpsService aiOpsService;
    private final MarketKeywordCrawlTask marketKeywordCrawlTask;
    private final MarketDailyComputeTask marketDailyComputeTask;

    public ScheduledTasks(AccountMapper accountMapper, ProductService productService,
                          MonitorService monitorService, AccountHealthTask healthTask,
                          SessionKeepaliveTask sessionKeepaliveTask,
                          ImMessageWatcherService watcherService,
                          VirtualShipService virtualShipService,
                          OrderSyncService orderSyncService,
                          MonitorTaskService monitorTaskService,
                          MonitorTaskRunner monitorTaskRunner,
                          CollectService collectService,
                          CookiesRefreshTask cookiesRefreshTask,
                          LoginRenewTask loginRenewTask,
                          TokenRenewalTask tokenRenewalTask,
                          RedeliveryTask redeliveryTask,
                          ConfirmReceiptTask confirmReceiptTask,
                          ShipAckTimeoutTask shipAckTimeoutTask,
                          ScheduledTaskService scheduledTaskService,
                          AutoRateTask autoRateTask,
                          RedFlowerTask redFlowerTask,
                          PolishTask polishTask,
                          CloseNoticeTask closeNoticeTask,
                          RefundMonitorService refundMonitorService,
                          WalletSyncService walletSyncService,
                          DigestService digestService,
                          LogCleanupService logCleanupService,
                          MessageRetentionService messageRetentionService,
                          AiOpsService aiOpsService,
                          MarketKeywordCrawlTask marketKeywordCrawlTask,
                          MarketDailyComputeTask marketDailyComputeTask) {
        this.accountMapper = accountMapper;
        this.productService = productService;
        this.monitorService = monitorService;
        this.healthTask = healthTask;
        this.sessionKeepaliveTask = sessionKeepaliveTask;
        this.watcherService = watcherService;
        this.virtualShipService = virtualShipService;
        this.orderSyncService = orderSyncService;
        this.monitorTaskService = monitorTaskService;
        this.monitorTaskRunner = monitorTaskRunner;
        this.collectService = collectService;
        this.cookiesRefreshTask = cookiesRefreshTask;
        this.loginRenewTask = loginRenewTask;
        this.tokenRenewalTask = tokenRenewalTask;
        this.redeliveryTask = redeliveryTask;
        this.confirmReceiptTask = confirmReceiptTask;
        this.shipAckTimeoutTask = shipAckTimeoutTask;
        this.scheduledTaskService = scheduledTaskService;
        this.autoRateTask = autoRateTask;
        this.redFlowerTask = redFlowerTask;
        this.polishTask = polishTask;
        this.closeNoticeTask = closeNoticeTask;
        this.refundMonitorService = refundMonitorService;
        this.walletSyncService = walletSyncService;
        this.digestService = digestService;
        this.logCleanupService = logCleanupService;
        this.messageRetentionService = messageRetentionService;
        this.aiOpsService = aiOpsService;
        this.marketKeywordCrawlTask = marketKeywordCrawlTask;
        this.marketDailyComputeTask = marketDailyComputeTask;
        // B1：启动时把现有 cron 任务幂等注册到 scheduled_task 表，便于管理端启停/改 cron/查最近执行
        try { scheduledTaskService.registerDefaults(); }
        catch (Exception e) { log.warn("[B1] registerDefaults failed (non-fatal): {}", e.getMessage()); }
    }

    // ======================== Cookie 浏览器刷新定时链路（A1） ========================

    /** 每 10 分钟扫描刷新计划到期 / Cookie 失效的账号，启动 Chrome 容器刷新 Cookie。
     *  默认计划为每 180 分钟强制网页保活；onlyOnExpired=1 的自定义计划仍只刷失效账号。
     */
    public void runCookieRefresh() {
        cookiesRefreshTask.runScheduled();
    }

    // ======================== 退款分级处理定时链路 ========================

    /** 每 15 分钟轮询退款中列表，按订单发货状态分级：
     *  已发货虚拟订单自动发拒绝沟通话术 + 通知卖家点拒绝；未发货通知人工处理（拒绝会被平台判败）。 */
    public void runRefundMonitor() {
        try {
            int handled = refundMonitorService.runMonitor();
            if (handled > 0) {
                log.info("[REFUND] refund monitor done, handled={}", handled);
            }
        } catch (Exception e) {
            log.warn("[REFUND] refund monitor failed: {}", e.getMessage());
        }
    }

    // ======================== 登录续期定时链路（A3） ========================

    /** 每 15 分钟扫描登录续期计划到期 / 重试次数未耗尽的账号，走扫码/密码登录流程拿新 Cookie。
     *  触发条件：A1（浏览器刷新）+ A2（API 续期）双双失效 → 熔断器 OPEN → 启动 A3。
     */
    public void runLoginRenew() {
        loginRenewTask.runScheduled();
    }

    // ======================== Token/IM 续期定时链路（A4） ========================

    /** 每 20 分钟扫描 im_token_cache 续期到期 / 失效的账号，调 MTOP pc.login.token 拿新 token；
     *  被风控 punish 则联动滑块（captchaSolver.solve）刷新 x5sec，写回缓存 + 账号 imCookieHeader。
     */
    public void runTokenRenewal() {
        tokenRenewalTask.runScheduled();
    }

    // ======================== 自动补发货定时链路（A9） ========================

    /** 每 5 分钟扫 FAILED/SKIPPED 但未超重试上限的 virtual_ship_task，按指数退避重跑 A8 主链路。
     *  重试耗尽（retryCount >= maxRetry）则标 RETRY_EXHAUSTED 转人工介入。
     */
    public void runRedelivery() {
        redeliveryTask.runScheduled();
    }

    // ======================== 自动确认收货定时链路（A10） ========================

    /** 每天 10:00 扫已发货 N 天（autoConfirmDays）但买家未确认的订单，按 confirmReceiptMessage 模板发话术催确认。
     *  闲鱼侧 SDK 无专门「确认收货」MTOP API，走消息话术催确认（轻量可行）。
     */
    public void runConfirmReceipt() {
        confirmReceiptTask.runScheduled();
    }

    // ======================== 自动评价定时链路（B2） ========================

    /** 每天 11:00 扫已收货 N 天（delayDays）且卖家未评的订单，按 AutoRateConfig 调 reviewOrder 评好评。
     *  话术模板支持 {itemTitle}/{buyerNick}/{accountName} 占位符替换。
     */
    public void runAutoRate() {
        autoRateTask.runScheduled();
    }

    // ======================== 求小红花定时链路（B3） ========================

    /** 每天 09:00 给已成交订单买家送红花提信誉，每日送花上限（dailyLimit）防风控盯上。
     *  闲鱼侧送红花走 XianyuApiFacade.sendRedFlower（mtop.taobao.idlemessage.red.flower）。
     */
    public void runRedFlower() {
        redFlowerTask.runScheduled();
    }

    // ======================== 定时擦亮定时链路（B4） ========================

    /** 每天擦亮一次（闲鱼限制每商品一天只能擦亮一次，跑多次全是无效调用）。
     *  服务器时区为 UTC，17:00 UTC = 北京时间次日 01:00，落在闲鱼"一天"窗口刚开始的时段。
     *  由 ScheduledTasks 统一调度，扫账号在售商品调 editItem 触发擦亮，提升搜索排序。
     */
    public void runPolish() {
        polishTask.runScheduled();
    }

    // ======================== 定时关闭平台通知定时链路（B5） ========================

    /** 每小时扫账号未关闭的平台通知，调 closeNotice 逐个关闭。 */
    public void runCloseNotice() {
        closeNoticeTask.runScheduled();
    }

    private LambdaQueryWrapper<XianyuAccount> scheduledIdentities() {
        return new LambdaQueryWrapper<XianyuAccount>()
                .select(XianyuAccount::getId, XianyuAccount::getStatus, XianyuAccount::getUserId,
                        XianyuAccount::getLastLoginAt, XianyuAccount::getUpdatedAt)
                .in(XianyuAccount::getStatus, "ACTIVE", "RENEW_FAILED");
    }

    private boolean readyAtDispatch(XianyuAccount queued) {
        if (!AccountSessionGuard.allowsScheduledWork(queued) || queued.getId() == null) return false;
        return AccountSessionGuard.stillCurrent(queued, accountMapper.selectOne(
                scheduledIdentities().eq(XianyuAccount::getId, queued.getId())));
    }

    /** 每 30 分钟同步商品，错峰到第 5/35 分钟：避开第 0 分钟 Token 续期把 OFFLINE 恢复为 ACTIVE 的竞态。 */
    public void autoSyncProducts() {
        log.info("[Schedule] auto-sync products start");
        List<XianyuAccount> accounts = accountMapper.selectList(scheduledIdentities());
        for (XianyuAccount acc : accounts) {
            try {
                if (!readyAtDispatch(acc)) continue;
                ProductService.SyncResult r = productService.syncFromXianyu(acc.getId());
                log.info("[Schedule] sync account {}: synced={} ins={} upd={} down={}",
                        acc.getId(), r.synced, r.inserted, r.updated, r.takenDown);
            } catch (Exception e) {
                log.warn("[Schedule] sync failed account {}: {}", acc.getId(), e.getMessage());
            }
        }
    }

    public void runHealthCheck() {
        healthTask.checkAccountHealth();
    }

    // ======================== Session Keepalive 定时链路（BOT-A1） ========================

    /** 每 60 分钟错峰探测所有账号会话存活；频率与 token 续期（110 分钟）形成阶梯，
     *  且内部按需跳过 + 随机抖动，避免高频规律探活触发闲鱼风控。
     */
    public void runSessionKeepalive() {
        try {
            sessionKeepaliveTask.runScheduled();
        } catch (Exception e) {
            log.warn("[BOT-A1] session keepalive failed: {}", e.getMessage());
        }
    }

    public void hourlyStats() {
        try {
            monitorService.invalidateCache();
            log.info("[Schedule] stats cache refreshed");
        } catch (Exception e) {
            log.warn("[Schedule] stats failed: {}", e.getMessage());
        }
    }

    // ======================== 虚拟发货定时链路 ========================

    /** 每分钟扫描待发货的虚拟订单：先为已付款订单补建任务，再调 VirtualShipService.scanAndShip 自动发货 */
    public void autoScanVirtualShip() {
        try {
            // 兜底：订单同步解析漏建任务时，这里扫描已付款未发货的虚拟订单补建
            virtualShipService.scanPaidOrdersAndCreateTasks();
            virtualShipService.scanAndShip();
        } catch (Exception e) {
            log.warn("[Schedule] virtual scanAndShip failed: {}", e.getMessage());
        }
    }

    /** 每 5 分钟重试 FAILED 的发货任务（最多 retry_count 上限由 service 控制） */
    public void retryFailedShipTasks() {
        try {
            virtualShipService.retryFailedShipTasks();
        } catch (Exception e) {
            log.warn("[Schedule] virtual retryFailed failed: {}", e.getMessage());
        }
    }

    /**
     * 每 2 分钟扫超期未收服务端送达 ack 的 SENT_PENDING_ACK task，转 FAILED + 推通知。
     * 转出的 FAILED task 会被 retryFailedShipTasks（每 5 分钟）按指数退避重发。
     * 默认 staleSeconds=300（由 xianyu.virtual-ship.ack-stale-seconds 配置）。
     */
    public void runShipAckTimeout() {
        try {
            shipAckTimeoutTask.runScheduled();
        } catch (Exception e) {
            log.warn("[Schedule] shipAckTimeout failed: {}", e.getMessage());
        }
    }

    /** 每天凌晨 3 点扫描超期未确认收货的订单，自动确认（auto_confirm_days 由配置控制） */
    public void autoConfirmReceipt() {
        try {
            virtualShipService.autoConfirmReceipt();
            log.info("[Schedule] virtual autoConfirmReceipt done");
        } catch (Exception e) {
            log.warn("[Schedule] virtual autoConfirmReceipt failed: {}", e.getMessage());
        }
    }

    // ======================== 订单同步定时链路 ========================

    /** 每 2 分钟拉一次闲鱼订单（BOUGHT+SOLD），同步入库并触发 NEW_ORDER 通知 */
    public void autoSyncOrders() {
        List<XianyuAccount> accounts = accountMapper.selectList(scheduledIdentities());
        for (XianyuAccount acc : accounts) {
            try {
                if (!readyAtDispatch(acc)) continue;
                OrderSyncService.SyncResult r = orderSyncService.syncOrders(acc.getId());
                if (r.success) {
                    log.info("[Schedule] sync orders account {}: bought={}, sold={}",
                            acc.getId(), r.boughtCount, r.soldCount);
                } else {
                    log.warn("[Schedule] sync orders account {} failed: {}", acc.getId(), r.message);
                }
            } catch (Exception e) {
                log.warn("[Schedule] sync orders account {} error: {}", acc.getId(), e.getMessage());
            }
        }
    }

    // ======================== 收藏同步定时链路 ========================

    /** 每 30 分钟同步所有账号的收藏列表 */
    public void autoSyncCollects() {
        try {
            int count = collectService.syncAllAccounts();
            log.info("[Schedule] auto-sync collects done, synced={}", count);
        } catch (Exception e) {
            log.warn("[Schedule] auto-sync collects failed: {}", e.getMessage());
        }
    }

    /** 每小时:15 检查收藏/关注目标的降价与下架（收藏关注改造 2026-12） */
    public void autoTrackCollects() {
        try {
            Map<String, Object> r = collectService.trackAllAccounts();
            log.info("[Schedule] auto-track collects done, {}", r);
        } catch (Exception e) {
            log.warn("[Schedule] auto-track collects failed: {}", e.getMessage());
        }
    }

    // ======================== 其他散落的 @Scheduled 任务接入任务中心（P2） ========================

    /** 通知日报（原 DigestService @Scheduled cron 0 0 9 * * ?） */
    public void runNotifyDigest() {
        try { digestService.scheduledRun(); } catch (Exception e) { log.warn("[Schedule] runNotifyDigest failed: {}", e.getMessage()); }
    }

    /** 日志清理（原 LogCleanupService @Scheduled cron 0 0 3 * * ?） */
    public void runLogCleanup() {
        try { logCleanupService.scheduledCleanup(); } catch (Exception e) { log.warn("[Schedule] runLogCleanup failed: {}", e.getMessage()); }
    }

    /** 消息保留清理（原 MessageRetentionService @Scheduled cron 0 30 4 * * ?） */
    public void runMessageRetention() {
        try { messageRetentionService.scheduledCleanup(); } catch (Exception e) { log.warn("[Schedule] runMessageRetention failed: {}", e.getMessage()); }
    }

    /** AI 客服对话归档到知识库（原 AiOpsService @Scheduled cron 0 30 1 * * ?） */
    public void runAiOpsArchive() {
        try { aiOpsService.archiveDailyToKnowledge(); } catch (Exception e) { log.warn("[Schedule] runAiOpsArchive failed: {}", e.getMessage()); }
    }

    /** 市场关键词爬取（原 MarketKeywordCrawlTask @Scheduled 每 5 分钟） */
    public void runMarketKeywordCrawl() {
        try { marketKeywordCrawlTask.crawlDueKeywords(); } catch (Exception e) { log.warn("[Schedule] runMarketKeywordCrawl failed: {}", e.getMessage()); }
    }

    /** 市场每日统计（原 MarketDailyComputeTask @Scheduled cron 0 17 2 * * ?） */
    public void runMarketDailyCompute() {
        try { marketDailyComputeTask.computeYesterday(); } catch (Exception e) { log.warn("[Schedule] runMarketDailyCompute failed: {}", e.getMessage()); }
    }

    // ======================== 钱包定时同步链路（A11） ========================

    /** 每 2 小时同步所有 ACTIVE 账号的钱包（余额/账单/绑定账户），触发低余额/大额交易通知。 */
    public void runWalletSync() {
        try {
            Map<Long, WalletSyncService.SyncResult> results = walletSyncService.syncAllAccounts();
            long ok = results.values().stream().filter(r -> r.success).count();
            log.info("[Schedule] wallet sync done: {}/{} accounts ok", ok, results.size());
        } catch (Exception e) {
            log.warn("[Schedule] wallet sync failed: {}", e.getMessage());
        }
    }

    // ======================== 监控任务定时链路 ========================

    /** 每 30 秒扫描到期监控任务（getDueTasks），逐个执行（executeTask） */
    public void runMonitorTasks() {
        try {
            List<MonitorTask> due = monitorTaskService.getDueTasks(50);
            if (due == null || due.isEmpty()) return;
            log.info("[Schedule] monitor due tasks: {}", due.size());
            for (MonitorTask task : due) {
                try {
                    monitorTaskRunner.executeTask(task);
                } catch (Exception e) {
                    log.warn("[Schedule] monitor task {} failed: {}", task.getId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[Schedule] runMonitorTasks failed: {}", e.getMessage());
        }
    }

    @EventListener
    public void onNotifyEvent(NotifyEvent event) {
        if ("NEW_MESSAGE".equals(event.getType())) {
            log.info("[Notify] new message: {}", event.getPayload());
        }
    }
}
