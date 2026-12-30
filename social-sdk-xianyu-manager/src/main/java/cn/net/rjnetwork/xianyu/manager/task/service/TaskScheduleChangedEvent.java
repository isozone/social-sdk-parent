package cn.net.rjnetwork.xianyu.manager.task.service;

/**
 * 任务调度变更事件：任务中心改 cron / 启停后发布，由 DynamicTaskScheduler 监听并重排调度，
 * 免重启即时生效（静态 @Scheduled 无法运行时改 cron）。
 */
public record TaskScheduleChangedEvent(String taskKey) {
}
