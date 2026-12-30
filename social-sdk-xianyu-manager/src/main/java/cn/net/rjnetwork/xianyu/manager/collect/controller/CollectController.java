package cn.net.rjnetwork.xianyu.manager.collect.controller;

import cn.net.rjnetwork.xianyu.manager.collect.model.CollectPriceHistory;
import cn.net.rjnetwork.xianyu.manager.collect.model.XianyuCollect;
import cn.net.rjnetwork.xianyu.manager.collect.model.XianyuCollectEvent;
import cn.net.rjnetwork.xianyu.manager.collect.service.CollectService;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/collect")
public class CollectController {

    private static final Logger log = LoggerFactory.getLogger(CollectController.class);

    private final CollectService collectService;

    public CollectController(CollectService collectService) {
        this.collectService = collectService;
    }

    @GetMapping
    public ApiResponse<Page<XianyuCollect>> list(
            @RequestParam Long accountId,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean trackEnabled,
            @RequestParam(required = false) String groupName,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(collectService.page(accountId, targetType, status, keyword, trackEnabled, groupName, page, size));
    }

    /** G4 当前账号下已使用的分组标签 */
    @GetMapping("/groups")
    public ApiResponse<List<String>> groups(@RequestParam Long accountId) {
        try {
            return ApiResponse.ok(collectService.listGroups(accountId));
        } catch (Exception e) {
            log.error("[COLLECT] groups failed, accountId={}", accountId, e);
            return ApiResponse.error("GROUPS_ERROR", "查询分组失败: " + e.getMessage());
        }
    }

    /** G4 设置/清除某收藏的分组标签 */
    @PostMapping("/{id}/group")
    public ApiResponse<XianyuCollect> setGroup(@PathVariable Long id,
                                                @RequestParam(required = false) String groupName) {
        try {
            return ApiResponse.ok(collectService.setGroup(id, groupName));
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] set-group failed, id={}", id, e);
            return ApiResponse.error("GROUP_ERROR", "设置分组失败: " + e.getMessage());
        }
    }

    /** G2 设置/清除期望价阈值（null 表示清除） */
    @PostMapping("/{id}/target-price")
    public ApiResponse<XianyuCollect> setTargetPrice(@PathVariable Long id,
                                                      @RequestParam(required = false) String targetPrice) {
        try {
            BigDecimal v = targetPrice == null || targetPrice.isBlank() ? null : new BigDecimal(targetPrice);
            return ApiResponse.ok(collectService.setTargetPrice(id, v));
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] set-target-price failed, id={}", id, e);
            return ApiResponse.error("TARGET_PRICE_ERROR", "设置期望价失败: " + e.getMessage());
        }
    }

    /** G2 价格历史（曲线数据源） */
    @GetMapping("/{id}/price-history")
    public ApiResponse<List<CollectPriceHistory>> priceHistory(
            @PathVariable Long id,
            @RequestParam Long accountId,
            @RequestParam(defaultValue = "100") int limit) {
        try {
            return ApiResponse.ok(collectService.priceHistory(accountId, id, limit));
        } catch (Exception e) {
            log.error("[COLLECT] price-history failed, id={}", id, e);
            return ApiResponse.error("PRICE_HISTORY_ERROR", "查询价格历史失败: " + e.getMessage());
        }
    }

    /** G5 事件类型统计（近 days 天） */
    @GetMapping("/events/stats")
    public ApiResponse<Map<String, Long>> eventStats(
            @RequestParam Long accountId,
            @RequestParam(defaultValue = "7") int days) {
        try {
            return ApiResponse.ok(collectService.eventStats(accountId, days));
        } catch (Exception e) {
            log.error("[COLLECT] event-stats failed, accountId={}", accountId, e);
            return ApiResponse.error("EVENT_STATS_ERROR", "统计失败: " + e.getMessage());
        }
    }

    /**
     * 根据类型和ID自动查询目标信息 — 用于"添加收藏/关注"弹窗的自动识别
     */
    @GetMapping("/lookup")
    public ApiResponse<Map<String, String>> lookup(
            @RequestParam Long accountId,
            @RequestParam String targetType,
            @RequestParam String targetId) {
        try {
            Map<String, String> result = collectService.lookupTarget(accountId, targetType, targetId);
            return ApiResponse.ok(result);
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] lookup failed", e);
            return ApiResponse.error("LOOKUP_ERROR", "查询失败: " + e.getMessage());
        }
    }

    /**
     * 搜索闲鱼商品 — 用于"添加收藏"弹窗里的关键词搜索
     */
    @GetMapping("/search")
    public ApiResponse<List<Map<String, String>>> search(
            @RequestParam Long accountId,
            @RequestParam String keyword) {
        try {
            List<Map<String, String>> results = collectService.searchItems(accountId, keyword);
            return ApiResponse.ok(results);
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] search failed", e);
            return ApiResponse.error("SEARCH_ERROR", "搜索失败: " + e.getMessage());
        }
    }

    /**
     * 添加收藏/关注：按 targetType 分发（ITEM=闲鱼收藏，USER/SHOP=闲鱼关注），同时落本地记录
     */
    @PostMapping
    public ApiResponse<?> add(@RequestBody XianyuCollect collect) {
        if (collect.getAccountId() == null) {
            return ApiResponse.badRequest("accountId 不能为空");
        }
        if (collect.getTargetId() == null || collect.getTargetId().isBlank()) {
            return ApiResponse.badRequest("targetId 不能为空");
        }
        String type = collect.getTargetType() != null && !collect.getTargetType().isBlank()
                ? collect.getTargetType() : "ITEM";
        try {
            XianyuCollect result = collectService.addAndSync(
                    collect.getAccountId(), type, collect.getTargetId(),
                    collect.getTargetName() != null ? collect.getTargetName() : "", collect.getSource());
            return ApiResponse.ok(result);
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (IllegalStateException e) {
            return ApiResponse.error("COLLECT_FAIL", e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] add failed", e);
            return ApiResponse.error("COLLECT_ERROR", "收藏/关注失败: " + e.getMessage());
        }
    }

    /**
     * 移除收藏/关注：按类型分发（ITEM=取消收藏，USER/SHOP=取消关注），并删本地记录
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> remove(@PathVariable Long id) {
        try {
            XianyuCollect collect = collectService.getById(id);
            if (collect == null) {
                return ApiResponse.badRequest("收藏记录不存在");
            }
            collectService.removeAndSync(id);
            return ApiResponse.ok(null);
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] remove failed, id={}", id, e);
            return ApiResponse.error("UNCOLLECT_ERROR", "取消收藏/关注失败: " + e.getMessage());
        }
    }

    /**
     * 从闲鱼同步收藏列表（按账号拉取最新收藏）
     */
    @PostMapping("/sync")
    public ApiResponse<Integer> sync(@RequestParam Long accountId,
                                     @RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "50") int pageSize) {
        try {
            int synced = collectService.syncFromXianyu(accountId, page, pageSize);
            return ApiResponse.ok(synced);
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] sync failed, accountId={}", accountId, e);
            ApiResponse<Integer> resp = ApiResponse.error("SYNC_ERROR", "同步失败: " + e.getMessage());
            resp.setData(0);
            return resp;
        }
    }

    /** 统计 */
    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats(@RequestParam Long accountId) {
        try {
            return ApiResponse.ok(collectService.stats(accountId));
        } catch (Exception e) {
            log.error("[COLLECT] stats failed, accountId={}", accountId, e);
            return ApiResponse.error("STATS_ERROR", "统计失败: " + e.getMessage());
        }
    }

    /** 变动记录分页 */
    @GetMapping("/events")
    public ApiResponse<Page<XianyuCollectEvent>> events(
            @RequestParam Long accountId,
            @RequestParam(required = false) String eventType,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            return ApiResponse.ok(collectService.events(accountId, eventType, page, size));
        } catch (Exception e) {
            log.error("[COLLECT] events failed, accountId={}", accountId, e);
            return ApiResponse.error("EVENTS_ERROR", "查询变动记录失败: " + e.getMessage());
        }
    }

    /** 开关降价/下架跟踪 */
    @PostMapping("/{id}/track")
    public ApiResponse<XianyuCollect> track(@PathVariable Long id, @RequestParam(defaultValue = "true") boolean enabled) {
        try {
            return ApiResponse.ok(collectService.setTrack(id, enabled));
        } catch (IllegalArgumentException e) {
            return ApiResponse.badRequest(e.getMessage());
        } catch (Exception e) {
            log.error("[COLLECT] track switch failed, id={}", id, e);
            return ApiResponse.error("TRACK_ERROR", "操作失败: " + e.getMessage());
        }
    }

    /** 批量开关跟踪 */
    @PostMapping("/batch-track")
    public ApiResponse<Integer> batchTrack(@RequestBody Map<String, Object> body) {
        try {
            @SuppressWarnings("unchecked")
            List<Number> ids = (List<Number>) body.get("ids");
            Boolean enabled = body.get("enabled") instanceof Boolean b ? b : true;
            List<Long> idList = ids == null ? List.of() : ids.stream().map(Number::longValue).toList();
            int n = collectService.batchTrack(idList, enabled);
            return ApiResponse.ok(n);
        } catch (Exception e) {
            log.error("[COLLECT] batch-track failed", e);
            return ApiResponse.error("BATCH_TRACK_ERROR", "批量操作失败: " + e.getMessage());
        }
    }

    /** 批量删除 */
    @PostMapping("/batch-delete")
    public ApiResponse<Integer> batchDelete(@RequestBody Map<String, Object> body) {
        try {
            @SuppressWarnings("unchecked")
            List<Number> ids = (List<Number>) body.get("ids");
            List<Long> idList = ids == null ? List.of() : ids.stream().map(Number::longValue).toList();
            int n = collectService.batchDelete(idList);
            return ApiResponse.ok(n);
        } catch (Exception e) {
            log.error("[COLLECT] batch-delete failed", e);
            return ApiResponse.error("BATCH_DELETE_ERROR", "批量删除失败: " + e.getMessage());
        }
    }

    /** 立即对指定账号跑一次降价/下架跟踪检查 */
    @PostMapping("/track/run")
    public ApiResponse<Map<String, Object>> trackRun(@RequestParam Long accountId) {
        try {
            return ApiResponse.ok(collectService.trackAccount(accountId));
        } catch (Exception e) {
            log.error("[COLLECT] track/run failed, accountId={}", accountId, e);
            return ApiResponse.error("TRACK_RUN_ERROR", "跟踪检查失败: " + e.getMessage());
        }
    }

    /** 刷新 USER/SHOP 关注状态 */
    @PostMapping("/follow/refresh")
    public ApiResponse<Integer> followRefresh(@RequestParam Long accountId) {
        try {
            int n = collectService.refreshFollowStatus(accountId);
            return ApiResponse.ok(n);
        } catch (Exception e) {
            log.error("[COLLECT] follow/refresh failed, accountId={}", accountId, e);
            return ApiResponse.error("FOLLOW_REFRESH_ERROR", "刷新关注状态失败: " + e.getMessage());
        }
    }
}
