package cn.net.rjnetwork.xianyu.manager.task.controller;

import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import cn.net.rjnetwork.xianyu.manager.task.model.ScheduledTask;
import cn.net.rjnetwork.xianyu.manager.task.ScheduledTasks;
import cn.net.rjnetwork.xianyu.manager.task.service.ScheduledTaskService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.context.ApplicationContext;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 统一任务调度中心管理端 API —— B1。
 * <p>给前端「任务调度」页调用：分页列表、启停、改 cron、手动触发、查最近执行。
 * taskKey 对应 ScheduledTasks 的方法名（如 runCookieRefresh）。</p>
 */
@RestController
@RequestMapping("/api/scheduled-tasks")
public class ScheduledTaskController {

    private final ScheduledTaskService scheduledTaskService;
    private final ApplicationContext context;

    public ScheduledTaskController(ScheduledTaskService scheduledTaskService, ApplicationContext context) {
        this.scheduledTaskService = scheduledTaskService;
        this.context = context;
    }

    /** 分页查询任务列表，可选 category/enabled 过滤。 */
    @GetMapping
    public ApiResponse<Page<ScheduledTask>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Integer enabled) {
        return ApiResponse.ok(scheduledTaskService.list(page, size, category, enabled));
    }

    /** 查单任务注册信息。 */
    @GetMapping("/{taskKey}")
    public ApiResponse<ScheduledTask> get(@PathVariable String taskKey) {
        return ApiResponse.ok(scheduledTaskService.get(taskKey));
    }

    /** 启停任务。 */
    @PutMapping("/{taskKey}/toggle")
    public ApiResponse<Boolean> toggle(@PathVariable String taskKey, @RequestParam boolean enabled) {
        return ApiResponse.ok(scheduledTaskService.toggle(taskKey, enabled));
    }

    /** 改任务 cron 表达式。改后需重启服务生效（静态注解链路）或由动态调度器即时生效。 */
    @PutMapping("/{taskKey}/cron")
    public ApiResponse<Boolean> updateCron(@PathVariable String taskKey, @RequestParam String cron) {
        return ApiResponse.ok(scheduledTaskService.updateCron(taskKey, cron));
    }

    /**
     * 手动触发一次任务执行。
     * <p>直接反射调用 {@code ScheduledTasks} 上的同名方法，因此会经过
     * {@code ScheduledTaskGateAspect} 的闸门与执行记录（停用中同样会被跳过）。</p>
     */
    @PostMapping("/{taskKey}/run")
    public ApiResponse<Map<String, Object>> triggerManually(@PathVariable String taskKey) {
        ScheduledTask row = scheduledTaskService.get(taskKey);
        if (row == null) return ApiResponse.fail("NOT_FOUND", "任务未注册");
        if (!scheduledTaskService.shouldRun(taskKey)) {
            return ApiResponse.fail("DISABLED", "任务当前为停用状态，请先在任务中心启用");
        }

        long t0 = System.currentTimeMillis();
        java.lang.reflect.Method target = null;
        for (java.lang.reflect.Method m : ScheduledTasks.class.getMethods()) {
            if (m.getName().equals(taskKey) && m.getParameterCount() == 0) {
                target = m;
                break;
            }
        }
        if (target == null) return ApiResponse.fail("NO_METHOD", "未找到可执行的任务方法：" + taskKey);

        try {
            ScheduledTasks bean = context.getBean(ScheduledTasks.class);
            target.invoke(bean);
            return ApiResponse.ok(Map.of(
                    "taskKey", taskKey,
                    "taskName", row.getTaskName() == null ? "" : row.getTaskName(),
                    "result", "SUCCESS",
                    "durationMs", System.currentTimeMillis() - t0));
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return ApiResponse.fail("RUN_FAILED", cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }
    }
}
