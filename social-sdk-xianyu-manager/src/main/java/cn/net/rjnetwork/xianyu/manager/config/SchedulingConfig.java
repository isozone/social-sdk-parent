package cn.net.rjnetwork.xianyu.manager.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 独立定时调度线程池。
 * <p>Spring @Scheduled 默认单线程，订单同步、商品同步、Cookie 续期等长任务会互相阻塞，
 * 导致某些 cron 到达时无法执行。这里提供多线程 TaskScheduler，保证各类定时业务独立推进。</p>
 */
@Configuration
public class SchedulingConfig {

    @Bean
    public TaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(6);
        scheduler.setThreadNamePrefix("xianyu-scheduler-");
        // 调度线程池里是长周期任务，等它们跑完只会让每次停机都卡到超时
        // （日志反复出现 Timed out while waiting for executor 'taskScheduler' to terminate）。
        // 进行中的批次由各自的幂等/批次日志兜底，不需要在关闭时等满。
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        scheduler.setAwaitTerminationSeconds(5);
        scheduler.setRemoveOnCancelPolicy(true);
        scheduler.initialize();
        return scheduler;
    }
}
