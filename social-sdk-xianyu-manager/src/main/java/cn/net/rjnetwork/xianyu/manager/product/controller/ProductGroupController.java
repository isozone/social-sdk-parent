package cn.net.rjnetwork.xianyu.manager.product.controller;

import cn.net.rjnetwork.xianyu.manager.audit.annotation.Audit;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProductGroup;
import cn.net.rjnetwork.xianyu.manager.product.service.ProductGroupService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 商品分组与分组级回复配置（对齐 Ydisks-Xianyu-Helper 商品分组能力）。
 */
@RestController
@RequestMapping("/api/product-groups")
public class ProductGroupController {

    private final ProductGroupService service;

    public ProductGroupController(ProductGroupService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<XianyuProductGroup>> list(@RequestParam(required = false) Long accountId) {
        return ApiResponse.ok(service.list(accountId));
    }

    @Audit("保存商品分组")
    @PostMapping
    public ApiResponse<XianyuProductGroup> save(@RequestBody XianyuProductGroup form) {
        return ApiResponse.ok(service.save(form));
    }

    @Audit("删除商品分组")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }

    /** 清空分组上的 agentConfigId / replyEnabled 覆盖项。 */
    @Audit("清除商品分组覆盖项")
    @DeleteMapping("/{id}/{field}")
    public ApiResponse<Void> clear(@PathVariable Long id, @PathVariable String field) {
        service.clearField(id, field);
        return ApiResponse.ok(null);
    }

    /** 批量划入分组：{"groupId":1,"productIds":[2,3]}；groupId 为空表示移出。 */
    @Audit("商品批量分组")
    @PostMapping("/assign")
    @SuppressWarnings("unchecked")
    public ApiResponse<Integer> assign(@RequestBody Map<String, Object> body) {
        Long groupId = body.get("groupId") == null ? null : Long.valueOf(String.valueOf(body.get("groupId")));
        List<Number> ids = (List<Number>) body.get("productIds");
        if (ids == null) return ApiResponse.ok(0);
        List<Long> productIds = ids.stream().map(Number::longValue).toList();
        return ApiResponse.ok(service.assign(groupId, productIds));
    }
}
