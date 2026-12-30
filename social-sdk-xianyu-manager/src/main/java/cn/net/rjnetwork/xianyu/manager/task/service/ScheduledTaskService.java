package cn.net.rjnetwork.xianyu.manager.task.service;

import cn.net.rjnetwork.xianyu.manager.task.mapper.ScheduledTaskMapper;
import cn.net.rjnetwork.xianyu.manager.task.model.ScheduledTask;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 统一任务调度中心服务 —— B1。
 * <p>把现有 ScheduledTasks 的 12+ cron 任务注册成可管理态：启停、改 cron、手动触发、查看最近执行。
 * 对标参考项目 scheduled_task_registry：避免每个任务散落管理，统一在管理端「任务调度」页操作。</p>
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>启动时调 {@link #registerDefaults} 把现有 cron 任务（runCookieRefresh 等）写一行注册表，幂等；</li>
 *   <li>Spring @Scheduled 是静态注解，运行时改 cron 需走 SchedulingConfigurer 动态注册——
 *       本表先把「期望 cron」存下来，重启后由 ScheduledTaskService 重建（替代静态注解的渐进路径）；</li>
 *   <li>启停：enabled=0 时 ScheduledTasks 调前先查本表，停用的任务跳过执行；</li>
 *   <li>手动触发：管理端调 {@link #triggerManually}，按 taskKey 找到对应 Runnable 跑一次并记结果。</li>
 * </ul>
 */
@Service
public class ScheduledTaskService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskService.class);

    private final ScheduledTaskMapper mapper;
    private final ApplicationEventPublisher eventPublisher;

    public ScheduledTaskService(ScheduledTaskMapper mapper, ApplicationEventPublisher eventPublisher) {
        this.mapper = mapper;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 注册一个任务，幂等 upsert。启动时由 ScheduledTasks 调：
     * <ul>
     *   <li>不存在：插入新行（enabled=1）。</li>
     *   <li>已存在：更新 taskName/category/cron 为代码声明的默认值，但【保留 enabled 与执行历史】，
     *       避免运营在任务中心停用的任务被重启意外重新启用；同时把代码里最新的默认 cron 同步进 DB，
     *       供 updateCron 之后重建动态调度时参照。</li>
     * </ul>
     * 注意：Spring {@code @Scheduled} 静态注解的 cron 在编译期固定，改 DB 的 cron 不会即时影响
     * 已启动的静态任务；真正让改 cron 即时生效需配合动态调度器（见 updateCron 注释）。
     */
    @Transactional
    public void register(String taskKey, String taskName, String category, String cron) {
        if (taskKey == null || taskKey.isBlank()) return;
        ScheduledTask existing = mapper.selectByTaskKey(taskKey);
        if (existing == null) {
            ScheduledTask row = new ScheduledTask();
            row.setTaskKey(taskKey);
            row.setTaskName(taskName);
            row.setCategory(category);
            row.setCron(cron);
            row.setEnabled(1);
            mapper.insert(row);
            log.info("[B1] registered task {} ({}) cron={}", taskKey, taskName, cron);
            return;
        }
        // DB 为准：只在字段缺失/空白时补全，不覆盖运营在任务中心改过的 cron / 启停设置，
        // 否则每次重启都会把自定义 cron 冲回代码默认值，任务中心改 cron 就失去意义了。
        boolean changed = false;
        if ((existing.getTaskName() == null || existing.getTaskName().isBlank())
                && taskName != null && !taskName.isBlank()) { existing.setTaskName(taskName); changed = true; }
        if ((existing.getCategory() == null || existing.getCategory().isBlank())
                && category != null && !category.isBlank()) { existing.setCategory(category); changed = true; }
        if ((existing.getCron() == null || existing.getCron().isBlank())
                && cron != null && !cron.isBlank()) { existing.setCron(cron); changed = true; }
        if (changed) {
            mapper.updateById(existing);
            log.info("[B1] filled defaults for task {} cron={}", taskKey, existing.getCron());
        }
    }

    /**
     * 改任务 cron 表达式并使其即时生效。
     * <p>静态 {@code @Scheduled} 无法运行时改，这里改为：更新 DB 后，把该任务从静态注解调度器
     * 卸载、用 {@code DynamicTaskScheduler} 按新 cron 重新挂载，实现免重启改调度。</p>
     */

    /** 启停任务。 */
    @Transactional
    public boolean toggle(String taskKey, boolean enabled) {
        ScheduledTask row = mapper.selectByTaskKey(taskKey);
        if (row == null) return false;
        row.setEnabled(enabled ? 1 : 0);
        mapper.updateById(row);
        eventPublisher.publishEvent(new TaskScheduleChangedEvent(taskKey));
        return true;
    }

    /** 改任务 cron 表达式，并发布变更事件让动态调度器即时重排（免重启生效）。 */
    @Transactional
    public boolean updateCron(String taskKey, String cron) {
        ScheduledTask row = mapper.selectByTaskKey(taskKey);
        if (row == null) return false;
        row.setCron(cron);
        mapper.updateById(row);
        log.info("[B1] task {} cron updated to {}", taskKey, cron);
        eventPublisher.publishEvent(new TaskScheduleChangedEvent(taskKey));
        return true;
    }

    /** 任务执行前调：返回 true=允许执行，false=已停用跳过。 */
    public boolean shouldRun(String taskKey) {
        ScheduledTask row = mapper.selectByTaskKey(taskKey);
        if (row == null) return true; // 未注册的任务默认放行（兼容旧链路）
        return row.getEnabled() != null && row.getEnabled() == 1;
    }

    /** 任务执行后调：记 lastRunAt/lastResult/lastError/lastDurationMs。 */
    @Transactional
    public void recordRun(String taskKey, String result, String error, Long durationMs, Long batchJobId) {
        ScheduledTask row = mapper.selectByTaskKey(taskKey);
        if (row == null) return;
        row.setLastRunAt(LocalDateTime.now());
        row.setLastResult(result);
        row.setLastError(error);
        row.setLastDurationMs(durationMs);
        row.setLastBatchJobId(batchJobId);
        mapper.updateById(row);
    }

    /** 便捷封装：跑一个 Runnable 并自动记执行结果。 */
    public void runWithRecord(String taskKey, Runnable action) {
        if (!shouldRun(taskKey)) {
            log.debug("[B1] task {} disabled, skip", taskKey);
            return;
        }
        long t0 = System.currentTimeMillis();
        try {
            action.run();
            recordRun(taskKey, "SUCCESS", null, System.currentTimeMillis() - t0, null);
        } catch (Exception e) {
            recordRun(taskKey, "FAILED", e.getClass().getSimpleName() + ": " + e.getMessage(),
                    System.currentTimeMillis() - t0, null);
            log.warn("[B1] task {} failed: {}", taskKey, e.getMessage());
        }
    }

    /** 分页查询任务列表，可选 category/enabled 过滤。给管理端「任务调度」页用。 */
    public Page<ScheduledTask> list(int page, int size, String category, Integer enabled) {
        Page<ScheduledTask> p = new Page<>(page, size);
        LambdaQueryWrapper<ScheduledTask> wrapper = new LambdaQueryWrapper<>();
        if (category != null && !category.isBlank()) wrapper.eq(ScheduledTask::getCategory, category);
        if (enabled != null) wrapper.eq(ScheduledTask::getEnabled, enabled);
        wrapper.orderByAsc(ScheduledTask::getCategory, ScheduledTask::getTaskKey);
        return mapper.selectPage(p, wrapper);
    }

    /** 拿单任务注册信息。 */
    public ScheduledTask get(String taskKey) {
        return mapper.selectByTaskKey(taskKey);
    }

    /** 启动时注册现有 cron 任务（幂等）。由 ScheduledTasks @PostConstruct 调。 */
    public void registerDefaults() {
        register("runCookieRefresh", "Cookie 浏览器刷新", "renew", "0 0/10 * * * *");
        register("runLoginRenew", "登录续期", "renew", "0 0/15 * * * *");
        register("runTokenRenewal", "Token/IM 续期", "renew", "0 0/20 * * * *");
        register("runRedelivery", "自动补发货", "ship", "0 0/5 * * * *");
        register("runConfirmReceipt", "催确认收货", "ship", "0 0 10 * * *");
        register("autoSyncProducts", "商品定时拉取", "sync", "0 0/30 * * * *");
        register("runHealthCheck", "账号健康检测", "monitor", "0 0/5 * * * *");
        register("autoScanVirtualShip", "虚拟发货扫描", "ship", "0 * * * * *");
        register("retryFailedShipTasks", "发货失败重试", "ship", "0 0/5 * * * *");
        register("autoConfirmReceipt", "自动确认收货", "ship", "0 0 3 * * *");
        register("autoSyncOrders", "订单定时拉取", "sync", "0 0/2 * * * *");
        register("autoSyncCollects", "收藏定时拉取", "sync", "0 0/30 * * * *");
        register("autoTrackCollects", "收藏目标降价/下架跟踪", "sync", "0 15 * * * *");
        register("runMonitorTasks", "监控任务执行", "monitor", "0/30 * * * * *");
        // 此前漏注册的自动化任务：任务中心里看不到也就无法启停，一并补齐（与 ScheduledTasks 上的 cron 保持一致）
        register("runPolish", "商品自动擦亮", "maintenance", "0 0 17 * * *");
        register("runAutoRate", "自动评价", "maintenance", "0 0 11 * * *");
        register("runRedFlower", "自动送小红花", "maintenance", "0 0 9 * * *");
        register("runCloseNotice", "关闭提醒", "maintenance", "0 0 0/1 * * *");
        register("runRefundMonitor", "退款监听", "monitor", "0 0/15 * * * *");
        register("runSessionKeepalive", "会话保活探测", "renew", "0 0 * * * *");
        register("runShipAckTimeout", "发货确认超时处理", "ship", "0 0/2 * * * *");
        register("runWalletSync", "钱包定时同步", "wallet", "0 0/2 * * * *");
        register("runNotifyDigest", "通知日报", "notify", "0 0 9 * * *");
        register("runLogCleanup", "日志清理", "maintenance", "0 0 3 * * *");
        register("runMessageRetention", "消息保留清理", "maintenance", "0 30 4 * * *");
        register("runAiOpsArchive", "AI 客服对话归档", "ai", "0 30 1 * * *");
        register("runMarketKeywordCrawl", "市场关键词爬取", "market", "0 */5 * * * *");
        register("runMarketDailyCompute", "市场每日统计", "market", "0 17 2 * * *");
        register("hourlyStats", "整点统计与缓存清理", "maintenance", "0 0 * * * *");
    }
}
