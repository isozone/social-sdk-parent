package cn.net.rjnetwork.xianyu.manager.task;

import cn.net.rjnetwork.xianyu.manager.task.model.ScheduledTask;
import cn.net.rjnetwork.xianyu.manager.task.service.ScheduledTaskService;
import cn.net.rjnetwork.xianyu.manager.task.service.TaskScheduleChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 动态任务调度器 —— 替代 {@code @Scheduled} 静态注解，让任务中心的「改 cron / 启停」免重启即时生效。
 *
 * <p>启动（ApplicationReadyEvent）时按 scheduled_task 表里每个任务当前生效的 cron/enabled 排程；
 * 任务中心改 cron（updateCron）或启停（toggle）会发 {@link TaskScheduleChangedEvent}，
 * 本调度器监听后对单个任务 cancel + 重排，全程无需重启。</p>
 *
 * <p>ScheduledTasks 上的静态 @Scheduled 注解已全部移除，避免双跑；
 * 排程后实际执行的仍是 ScheduledTasks 同名方法，经 {@code ScheduledTaskGateAspect}
 * 闸门拦截，继续记录停用跳过/执行结果/耗时。</p>
 */
@Component
public class DynamicTaskScheduler {

    private static final Logger log = LoggerFactory.getLogger(DynamicTaskScheduler.class);

    /** 这些任务在注解里显式声明 zone = UTC，动态调度保持一致，避免改 cron 后时区漂移。 */
    private static final Set<String> UTC_TASKS = Set.of(
            "runConfirmReceipt", "runAutoRate", "runRedFlower", "runPolish", "autoConfirmReceipt");

    private final ScheduledTasks tasks;
    private final ScheduledTaskService taskService;
    private final TaskScheduler taskScheduler;

    /** taskKey → 真实执行体（经 AOP 代理走闸门）。顺序即默认排程顺序。 */
    private final Map<String, Runnable> actions = new LinkedHashMap<>();
    private final Map<String, ScheduledFuture<?>> futures = new ConcurrentHashMap<>();

    public DynamicTaskScheduler(ScheduledTasks tasks, ScheduledTaskService taskService, TaskScheduler taskScheduler) {
        this.tasks = tasks;
        this.taskService = taskService;
        this.taskScheduler = taskScheduler;

        actions.put("runCookieRefresh", tasks::runCookieRefresh);
        actions.put("runRefundMonitor", tasks::runRefundMonitor);
        actions.put("runLoginRenew", tasks::runLoginRenew);
        actions.put("runTokenRenewal", tasks::runTokenRenewal);
        actions.put("runRedelivery", tasks::runRedelivery);
        actions.put("runConfirmReceipt", tasks::runConfirmReceipt);
        actions.put("runAutoRate", tasks::runAutoRate);
        actions.put("runRedFlower", tasks::runRedFlower);
        actions.put("runPolish", tasks::runPolish);
        actions.put("runCloseNotice", tasks::runCloseNotice);
        actions.put("autoSyncProducts", tasks::autoSyncProducts);
        actions.put("runHealthCheck", tasks::runHealthCheck);
        actions.put("runSessionKeepalive", tasks::runSessionKeepalive);
        actions.put("hourlyStats", tasks::hourlyStats);
        actions.put("autoScanVirtualShip", tasks::autoScanVirtualShip);
        actions.put("retryFailedShipTasks", tasks::retryFailedShipTasks);
        actions.put("runShipAckTimeout", tasks::runShipAckTimeout);
        actions.put("autoConfirmReceipt", tasks::autoConfirmReceipt);
        actions.put("autoSyncOrders", tasks::autoSyncOrders);
        actions.put("autoSyncCollects", tasks::autoSyncCollects);
        actions.put("autoTrackCollects", tasks::autoTrackCollects);
        actions.put("runWalletSync", tasks::runWalletSync);
        actions.put("runNotifyDigest", tasks::runNotifyDigest);
        actions.put("runLogCleanup", tasks::runLogCleanup);
        actions.put("runMessageRetention", tasks::runMessageRetention);
        actions.put("runAiOpsArchive", tasks::runAiOpsArchive);
        actions.put("runMarketKeywordCrawl", tasks::runMarketKeywordCrawl);
        actions.put("runMarketDailyCompute", tasks::runMarketDailyCompute);
        actions.put("runMonitorTasks", tasks::runMonitorTasks);
    }

    /** 应用就绪后按任务中心当前配置全量排程。 */
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void startAll() {
        for (String taskKey : actions.keySet()) {
            reschedule(taskKey);
        }
        log.info("[动态调度] 启动完成，共 {} 个任务", futures.size());
    }

    /** 任务中心改 cron / 启停后，对单个任务 cancel + 重排。 */
    @EventListener
    public synchronized void onTaskChanged(TaskScheduleChangedEvent event) {
        reschedule(event.taskKey());
    }

    /** cancel 单个任务现有排程。 */
    private synchronized void cancel(String taskKey) {
        ScheduledFuture<?> f = futures.remove(taskKey);
        if (f != null) {
            f.cancel(false);
        }
    }

    /** 按任务中心当前 cron/enabled 排程；停用则取消排程（保留 cancel，下次启用时重排）。 */
    private synchronized void reschedule(String taskKey) {
        Runnable action = actions.get(taskKey);
        if (action == null) {
            log.debug("[动态调度] 未知任务 {}，跳过", taskKey);
            return;
        }
        cancel(taskKey);

        ScheduledTask row = taskService.get(taskKey);
        if (row != null && row.getEnabled() != null && row.getEnabled() == 0) {
            log.info("[动态调度] {} 已停用，取消排程", taskKey);
            return;
        }

        String cron = (row != null && row.getCron() != null && !row.getCron().isBlank()) ? row.getCron() : null;
        if (cron == null) {
            log.warn("[动态调度] {} 缺少 cron（任务中心未注册？），不排程", taskKey);
            return;
        }

        ZoneId zone = UTC_TASKS.contains(taskKey) ? ZoneId.of("UTC") : ZoneId.systemDefault();
        try {
            CronTrigger trigger = new CronTrigger(cron, zone);
            futures.put(taskKey, taskScheduler.schedule(action, trigger));
            log.info("[动态调度] {} cron={} zone={} 已排程", taskKey, cron, zone);
        } catch (Exception e) {
            log.error("[动态调度] {} 排程失败 cron={}: {}", taskKey, cron, e.getMessage(), e);
        }
    }
}
