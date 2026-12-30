package cn.net.rjnetwork.xianyu.manager.virtual.service;

import cn.net.rjnetwork.xianyu.manager.account.service.DeliveryRecovery;

import cn.net.rjnetwork.xianyu.manager.batch.service.BatchJobService;
import cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualShipTaskMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualShipTask;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 自动补发货服务 —— A9。
 * <p>定时扫「FAILED / SKIPPED 但未超重试上限」的 virtual_ship_task，按指数退避重新执行 A8 主链路。
 * 对标参考项目 redelivery_service.py：有限次重试（默认 5 次）+ 批次日志 + 超限转人工。</p>
 *
 * <p>链路：</p>
 * <ol>
 *   <li>扫 retryCount &lt; maxRetry（默认 5）的 FAILED/SKIPPED task，且 nextRunAt 已到（退避间隔）；</li>
 *   <li>retryCount++，调 {@link AutoShipService#processShipTask} 重跑主链路；</li>
 *   <li>结果仍失败：retryCount 未超上限则按指数退避（30s/2m/10m/1h/6h）排下次，超上限则标 RETRY_EXHAUSTED 并推人工；</li>
 *   <li>结果成功：标 SUCCESS，清 errorMessage；</li>
 *   <li>批次日志复用 B9 BatchJobService（job_type=redelivery）。</li>
 * </ol>
 */
@Service
public class RedeliveryService {
    @org.springframework.beans.factory.annotation.Autowired
    private DeliveryRecovery recovery = DeliveryRecovery.disabled();

    private static final Logger log = LoggerFactory.getLogger(RedeliveryService.class);
    private static final String JOB_TYPE = "redelivery";
    private static final int DEFAULT_MAX_RETRY = 5;
    /** 指数退避间隔（秒）：30s / 2m / 10m / 1h / 6h */
    private static final int[] BACKOFF_SECONDS = {30, 120, 600, 3600, 21600};

    private final VirtualShipTaskMapper taskMapper;
    private final AutoShipService autoShipService;
    private final BatchJobService batchJobService;

    public RedeliveryService(VirtualShipTaskMapper taskMapper,
                              AutoShipService autoShipService,
                              BatchJobService batchJobService) {
        this.taskMapper = taskMapper;
        this.autoShipService = autoShipService;
        this.batchJobService = batchJobService;
    }

    /** 执行一次补发批次。由 RedeliveryTask 定时调用，也可管理端手动触发。 */
    public Long runBatch(String triggerSource) {
        List<VirtualShipTask> candidates = collectCandidates();
        var job = batchJobService.startBatch(JOB_TYPE, triggerSource, triggerSource, candidates.size());
        int success = 0, failed = 0, skipped = 0, exhausted = 0;
        for (VirtualShipTask task : candidates) {
            long t0 = System.currentTimeMillis();
            try {
                RenewOutcome outcome = retryOne(task);
                switch (outcome) {
                    case SUCCESS -> {
                        success++;
                        batchJobService.recordItem(job.getId(), String.valueOf(task.getOrderId()),
                                "order#" + task.getOrderId(), "SUCCESS",
                                System.currentTimeMillis() - t0, null, null);
                    }
                    case RESCHEDULED -> {
                        skipped++;
                        batchJobService.recordItem(job.getId(), String.valueOf(task.getOrderId()),
                                "order#" + task.getOrderId(), "SKIPPED",
                                System.currentTimeMillis() - t0,
                                "rescheduled: " + Optional.ofNullable(task.getErrorMessage()).orElse(""), null);
                    }
                    case EXHAUSTED -> {
                        exhausted++;
                        batchJobService.recordItem(job.getId(), String.valueOf(task.getOrderId()),
                                "order#" + task.getOrderId(), "FAILED",
                                System.currentTimeMillis() - t0,
                                "retry exhausted", null);
                    }
                }
            } catch (Exception e) {
                failed++;
                batchJobService.recordItem(job.getId(), String.valueOf(task.getOrderId()),
                        "order#" + task.getOrderId(), "FAILED",
                        System.currentTimeMillis() - t0, e.getMessage(), null);
            }
        }
        boolean partial = failed > 0 || skipped > 0 || exhausted > 0;
        batchJobService.endBatch(job.getId(), partial, success == 0 && failed > 0,
                String.format("total=%d success=%d failed=%d skipped=%d exhausted=%d",
                        candidates.size(), success, failed, skipped, exhausted));
        return job.getId();
    }

    /** 对单个 task 执行补发重试。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RenewOutcome retryOne(VirtualShipTask task) {
        recovery.refuseReplay(task);
        int retry = Optional.ofNullable(task.getRetryCount()).orElse(0);
        int maxRetry = Optional.ofNullable(task.getMaxRetry()).orElse(DEFAULT_MAX_RETRY);
        // 保留 MESSAGE_SENT 前缀：消息已发出时后续只补 dummyDelivery，禁止补发链路抹掉幂等标记。
        String previousError = task.getErrorMessage();
        boolean messageAlreadySent = previousError != null && previousError.startsWith("MESSAGE_SENT:");
        if (retry >= maxRetry) {
            task.setStatus("RETRY_EXHAUSTED");
            task.setErrorMessage(messageAlreadySent
                    ? previousError + " | 重试耗尽（" + retry + "/" + maxRetry + "），转人工介入"
                    : "重试耗尽（" + retry + "/" + maxRetry + "），转人工介入");
            task.setProcessedAt(LocalDateTime.now());
            taskMapper.updateById(task);
            log.warn("[A9] order {} retry exhausted ({}/{})", task.getOrderId(), retry, maxRetry);
            return RenewOutcome.EXHAUSTED;
        }
        // retryCount++ 后重跑主链路（不清理 MESSAGE_SENT 标记）
        task.setRetryCount(retry + 1);
        task.setStatus("PENDING");
        taskMapper.updateById(task);
        try {
            autoShipService.processShipTask(task);
        } catch (Exception e) {
            task.setStatus("FAILED");
            String err = e.getMessage();
            if (messageAlreadySent && (err == null || !err.startsWith("MESSAGE_SENT:"))) {
                err = previousError + (err == null || err.isBlank() ? "" : " | " + err);
            }
            task.setErrorMessage(err);
            taskMapper.updateById(task);
        }
        // 重新读取，防止 processShipTask 独立事务更新后本地对象过期
        VirtualShipTask latest = taskMapper.selectById(task.getId());
        if (latest != null) {
            task = latest;
        }
        String st = Optional.ofNullable(task.getStatus()).orElse("FAILED");
        if ("SUCCESS".equals(st) || "SHIPPED".equals(st)) {
            task.setErrorMessage(null);
            taskMapper.updateById(task);
            return RenewOutcome.SUCCESS;
        }
        // 仍失败：按指数退避排下次重试（未超上限），并保留 MESSAGE_SENT 标记
        String currentError = task.getErrorMessage();
        boolean stillMessageSent = currentError != null && currentError.startsWith("MESSAGE_SENT:");
        if (retry + 1 < maxRetry) {
            int backoffIdx = Math.min(retry, BACKOFF_SECONDS.length - 1);
            LocalDateTime next = LocalDateTime.now().plusSeconds(BACKOFF_SECONDS[backoffIdx]);
            task.setExecuteAt(next);
            task.setStatus("FAILED");
            if (stillMessageSent) {
                // 不覆盖 MESSAGE_SENT 前缀
                task.setErrorMessage(currentError);
            }
            taskMapper.updateById(task);
            return RenewOutcome.RESCHEDULED;
        }
        // 超上限
        task.setStatus("RETRY_EXHAUSTED");
        task.setErrorMessage(stillMessageSent
                ? currentError + " | 重试耗尽（" + (retry + 1) + "/" + maxRetry + "），转人工介入"
                : "重试耗尽（" + (retry + 1) + "/" + maxRetry + "），转人工介入");
        task.setProcessedAt(LocalDateTime.now());
        taskMapper.updateById(task);
        return RenewOutcome.EXHAUSTED;
    }

    /**
     * 收集待补发 task：FAILED/SKIPPED/SENT_PENDING_ACK(超时由 ShipAckTimeoutTask 转过来) 且 retryCount < maxRetry 且 executeAt 已到。
     * <p>SQL 层就按「retryCount < maxRetry(默认 5)」过滤，避免 RETRY_EXHAUSTED 的 task 因 status 残留 FAILED 又被扫进候选池
     * 反复进批次日志（P1-5 补发防重复加固，与 retryOne 的内存判断双保险）。</p>
     */
    private List<VirtualShipTask> collectCandidates() {
        return taskMapper.selectList(new LambdaQueryWrapper<VirtualShipTask>()
                .in(VirtualShipTask::getStatus, "FAILED", "SKIPPED", "SENT_PENDING_ACK")
                .and(w -> w.lt(VirtualShipTask::getRetryCount, DEFAULT_MAX_RETRY)
                        .or().isNull(VirtualShipTask::getRetryCount))
                .and(!recovery.scope().isEmpty(), w -> w.isNull(VirtualShipTask::getAccountId)
                        .or().notIn(VirtualShipTask::getAccountId, recovery.scope()))
                .and(w -> w.isNull(VirtualShipTask::getExecuteAt)
                        .or().le(VirtualShipTask::getExecuteAt, LocalDateTime.now())));
    }

    public enum RenewOutcome { SUCCESS, RESCHEDULED, EXHAUSTED }
}
