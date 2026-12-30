package cn.net.rjnetwork.xianyu.manager.task.aspect;

import cn.net.rjnetwork.xianyu.manager.task.service.ScheduledTaskService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 定时任务统一闸门（B1 接通）。
 *
 * <p>背景：{@code scheduled_task} 注册表、{@code shouldRun/recordRun} 与
 * {@code /api/scheduled-tasks/toggle} 早已存在，但 {@code ScheduledTasks} 的 20 个
 * {@code @Scheduled} 方法体从未调用它们——页面上的「停用」开关实际不生效，
 * 也没有任何执行结果/耗时/失败原因被记录。</p>
 *
 * <p>本切面以方法名作为 taskKey 环绕 {@code ScheduledTasks} 的全部公开任务方法，
 * 统一完成三件事，且不需要逐个改动业务方法：</p>
 * <ol>
 *   <li>停用即跳过执行（真正让开关生效），并记 SKIPPED 便于页面可见；</li>
 *   <li>成功/失败写回 lastRunAt / lastResult / lastError / lastDurationMs；</li>
 *   <li>异常原样抛出，保持 Spring 调度层既有错误行为。</li>
 * </ol>
 * 未在注册表出现的 taskKey 由 {@code shouldRun} 默认放行，兼容历史链路。
 */
@Aspect
@Component
public class ScheduledTaskGateAspect {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskGateAspect.class);

    private final ScheduledTaskService scheduledTaskService;

    public ScheduledTaskGateAspect(ScheduledTaskService scheduledTaskService) {
        this.scheduledTaskService = scheduledTaskService;
    }

    @Around("execution(public * cn.net.rjnetwork.xianyu.manager.task.ScheduledTasks.*(..))")
    public Object gate(ProceedingJoinPoint pjp) throws Throwable {
        String taskKey = pjp.getSignature().getName();
        long t0 = System.currentTimeMillis();

        if (!scheduledTaskService.shouldRun(taskKey)) {
            log.info("[任务中心] {} 已被停用，跳过本次执行", taskKey);
            safeRecord(taskKey, "SKIPPED", "任务已在任务中心停用", System.currentTimeMillis() - t0);
            return null;
        }

        try {
            Object result = pjp.proceed();
            safeRecord(taskKey, "SUCCESS", null, System.currentTimeMillis() - t0);
            return result;
        } catch (Throwable e) {
            safeRecord(taskKey, "FAILED",
                    e.getClass().getSimpleName() + ": " + e.getMessage(),
                    System.currentTimeMillis() - t0);
            throw e;
        }
    }

    /** 记录失败不能反过来影响任务本身。 */
    private void safeRecord(String taskKey, String result, String error, long durationMs) {
        try {
            scheduledTaskService.recordRun(taskKey, result, error, durationMs, null);
        } catch (Exception e) {
            log.debug("[任务中心] 记录 {} 执行结果失败: {}", taskKey, e.getMessage());
        }
    }
}
