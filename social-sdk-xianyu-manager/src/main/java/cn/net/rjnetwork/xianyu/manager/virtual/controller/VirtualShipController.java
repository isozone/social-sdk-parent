package cn.net.rjnetwork.xianyu.manager.virtual.controller;

import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import cn.net.rjnetwork.xianyu.manager.audit.annotation.Audit;
import cn.net.rjnetwork.xianyu.manager.virtual.dto.VirtualShipConfigRequest;
import cn.net.rjnetwork.xianyu.manager.virtual.dto.VirtualShipConfigUpdateRequest;
import cn.net.rjnetwork.xianyu.manager.virtual.dto.CardPoolImportRequest;
import cn.net.rjnetwork.xianyu.manager.virtual.dto.ShipTaskRetryRequest;
import cn.net.rjnetwork.xianyu.manager.virtual.dto.VirtualShipSendCardRequest;
import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualCardPool;
import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualShipConfig;
import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualShipTask;
import cn.net.rjnetwork.xianyu.manager.virtual.service.VirtualShipService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

/**
 * 虚拟商品 / 自动发货管理 API
 */
@RestController
@RequestMapping("/api/virtual-ship")
public class VirtualShipController {

    private final VirtualShipService shipService;

    public VirtualShipController(VirtualShipService shipService) {
        this.shipService = shipService;
    }

    // ==================== 卡密池 ====================

    /**
     * 批量导入卡密
     * POST /api/virtual/cards/import
     * {
     *   "productId": 1,
     *   "cards": ["卡号1|密码1", "卡号2", "卡号3|密码3"]
     * }
     */
    @PostMapping("/cards/import")
    @Audit("导入卡密")
    public ApiResponse<Map<String, Object>> importCards(@RequestBody CardPoolImportRequest request) {
        int count = shipService.importCards(request.getProductId(), request.getCards());
        return ApiResponse.ok(Map.of("imported", count));
    }

    /**
     * 分页查询卡密池
     * GET /api/virtual-ship/cards?productId=1&status=AVAILABLE&page=1&size=20
     */
    @GetMapping("/cards")
    public ApiResponse<Page<VirtualCardPool>> listCards(
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(shipService.pageCards(productId, status, page, size));
    }

    /**
     * 删除单条卡密
     * DELETE /api/virtual-ship/cards/{id}
     */
    @DeleteMapping("/cards/{id}")
    public ApiResponse<Void> deleteCard(@PathVariable Long id) {
        int deleted = shipService.deleteCard(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Card not found: " + id);
        }
        return ApiResponse.ok(null);
    }

    /**
     * 批量操作卡密（批量删除）
     * POST /api/virtual-ship/cards/batch
     * { "cardIds": [1,2,3] }
     */
    @PostMapping("/cards/batch")
    public ApiResponse<Map<String, Object>> batchDeleteCards(@RequestBody java.util.Map<String, Object> body) {
        Object idsObj = body != null ? body.get("cardIds") : null;
        int deleted = 0;
        if (idsObj instanceof java.util.List<?> ids) {
            for (Object id : ids) {
                try {
                    Long cardId = Long.valueOf(String.valueOf(id));
                    deleted += shipService.deleteCard(cardId);
                } catch (IllegalArgumentException ignored) {}
            }
        }
        return ApiResponse.ok(Map.of("deleted", deleted));
    }

    // ==================== 发货任务 ====================

    /**
     * 分页查询发货任务列表
     * GET /api/virtual-ship/tasks?status=PENDING&page=1&size=20
     */
    @GetMapping("/tasks")
    public ApiResponse<Page<VirtualShipTask>> listTasks(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(shipService.pageTasks(status, page, size));
    }

    /**
     * 重试失败任务
     * POST /api/virtual/tasks/retry
     * { "taskId": 1 }
     */
    @PostMapping("/tasks/retry")
    public ApiResponse<Void> retryTask(@RequestBody ShipTaskRetryRequest request) {
        VirtualShipTask task = shipService.listTasks("FAILED", 1, 100).stream()
                .filter(t -> t.getId().equals(request.getTaskId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Task not found: " + request.getTaskId()));
        shipService.processShipTask(task);
        return ApiResponse.ok(null);
    }

    /**
     * 手动触发发货任务（仅 PENDING 状态）
     * POST /api/virtual-ship/tasks/{id}/trigger
     */
    @PostMapping("/tasks/{id}/trigger")
    public ApiResponse<Void> triggerTask(@PathVariable Long id) {
        shipService.triggerTask(id);
        return ApiResponse.ok(null);
    }

    /**
     * 手动发卡 / 触发发货（小程序 sendCard 对齐）
     * POST /api/virtual-ship/cards/send
     * { "taskId": 1 } 或 { "orderId": 1 }
     */
    @PostMapping("/cards/send")
    @Audit("手动触发虚拟发货")
    public ApiResponse<Map<String, Object>> sendCard(@RequestBody VirtualShipSendCardRequest request) {
        if (request == null) {
            return ApiResponse.fail("BAD_REQUEST", "request body required");
        }
        if (request.getTaskId() != null) {
            shipService.retryTaskForShip(request.getTaskId());
            return ApiResponse.ok(Map.of("taskId", request.getTaskId(), "triggered", true));
        }
        if (request.getOrderId() != null) {
            VirtualShipTask task = shipService.createShipTaskIfVirtual(request.getOrderId());
            if (task == null) {
                return ApiResponse.fail("NOT_VIRTUAL", "订单无需虚拟发货或商品非虚拟类型");
            }
            // 人工发货：PENDING/FAILED/消息已发待确认 均可重试（补 dummyDelivery 不重发 IM）
            shipService.retryTaskForShip(task.getId());
            return ApiResponse.ok(Map.of(
                    "taskId", task.getId(),
                    "orderId", request.getOrderId(),
                    "status", "TRIGGERED",
                    "triggered", true
            ));
        }
        return ApiResponse.fail("BAD_REQUEST", "taskId 或 orderId 必填其一");
    }

    // ==================== 配置 ====================

    /**
     * 查询自动发货配置
     * GET /api/virtual/config?accountId=1
     */
    @GetMapping("/config")
    public ApiResponse<VirtualShipConfig> getConfig(@RequestParam Long accountId) {
        return ApiResponse.ok(shipService.getConfig(accountId));
    }

    /**
     * 创建/更新自动发货配置
     * POST /api/virtual/config
     * {
     *   "accountId": 1,
     *   "enabled": true,
     *   "delaySeconds": 30,
     *   "autoConfirmDays": 7,
     *   "notifyAfterShip": true
     * }
     */
    @PostMapping("/config")
    public ApiResponse<VirtualShipConfig> saveConfig(@RequestBody VirtualShipConfigRequest request) {
        return ApiResponse.ok(shipService.saveConfig(
                request.getAccountId(),
                request.getEnabled(),
                request.getDelaySeconds(),
                request.getAutoConfirmDays(),
                request.getNotifyAfterShip()
        ));
    }

    /**
     * 更新配置（部分更新）
     * PUT /api/virtual/config/{id}
     */
    @PutMapping("/config/{id}")
    public ApiResponse<VirtualShipConfig> updateConfig(@PathVariable Long id, @RequestBody VirtualShipConfigUpdateRequest request) {
        request.setId(id);
        VirtualShipConfig existing = shipService.getConfig(request.getId());
        if (existing == null) return ApiResponse.fail("NOT_FOUND", "Config not found");
        return ApiResponse.ok(shipService.saveConfig(
                existing.getAccountId(),
                request.getEnabled(),
                request.getDelaySeconds(),
                request.getAutoConfirmDays(),
                request.getNotifyAfterShip()
        ));
    }
}
