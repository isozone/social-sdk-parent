package cn.net.rjnetwork.xianyu.manager.product.service;

import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductGroupMapper;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProduct;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProductGroup;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 商品分组管理与商品归属维护。
 */
@Service
public class ProductGroupService {

    private final ProductGroupMapper groupMapper;
    private final ProductMapper productMapper;

    public ProductGroupService(ProductGroupMapper groupMapper, ProductMapper productMapper) {
        this.groupMapper = groupMapper;
        this.productMapper = productMapper;
    }

    public List<XianyuProductGroup> list(Long accountId) {
        LambdaQueryWrapper<XianyuProductGroup> w = new LambdaQueryWrapper<>();
        if (accountId != null) w.eq(XianyuProductGroup::getAccountId, accountId);
        w.orderByAsc(XianyuProductGroup::getSort).orderByDesc(XianyuProductGroup::getId);
        return groupMapper.selectList(w);
    }

    /** 按商品 itemId 解析其分组（供消息链路判定分组级回复/Agent 配置）。 */
    public XianyuProductGroup resolveByItemId(Long accountId, String itemId) {
        if (accountId == null || itemId == null || itemId.isBlank()) return null;
        XianyuProduct p = productMapper.selectOne(new LambdaQueryWrapper<XianyuProduct>()
                .eq(XianyuProduct::getAccountId, accountId)
                .eq(XianyuProduct::getItemId, itemId)
                .last("LIMIT 1"));
        if (p == null || p.getGroupId() == null) return null;
        return groupMapper.selectById(p.getGroupId());
    }

    @Transactional
    public XianyuProductGroup save(XianyuProductGroup form) {
        LocalDateTime now = LocalDateTime.now();
        if (form.getId() == null) {
            if (form.getSort() == null) form.setSort(100);
            form.setCreatedAt(now);
            form.setUpdatedAt(now);
            groupMapper.insert(form);
        } else {
            XianyuProductGroup db = groupMapper.selectById(form.getId());
            if (db == null) throw new IllegalArgumentException("分组不存在");
            if (form.getName() != null) db.setName(form.getName());
            if (form.getSort() != null) db.setSort(form.getSort());
            if (form.getAgentConfigId() != null) db.setAgentConfigId(form.getAgentConfigId());
            if (form.getReplyEnabled() != null) db.setReplyEnabled(form.getReplyEnabled());
            if (form.getRemark() != null) db.setRemark(form.getRemark());
            db.setUpdatedAt(now);
            groupMapper.updateById(db);
            form = db;
        }
        return form;
    }

    /** 显式清空分组上的 Agent 绑定或回复开关（updateById 会忽略 null）。 */
    @Transactional
    public void clearField(Long id, String field) {
        LambdaUpdateWrapper<XianyuProductGroup> u = new LambdaUpdateWrapper<>();
        u.eq(XianyuProductGroup::getId, id);
        if ("agentConfigId".equals(field)) {
            u.set(XianyuProductGroup::getAgentConfigId, null);
        } else if ("replyEnabled".equals(field)) {
            u.set(XianyuProductGroup::getReplyEnabled, null);
        } else {
            throw new IllegalArgumentException("unsupported field");
        }
        u.set(XianyuProductGroup::getUpdatedAt, LocalDateTime.now());
        groupMapper.update(null, u);
    }

    @Transactional
    public void delete(Long id) {
        LambdaUpdateWrapper<XianyuProduct> u = new LambdaUpdateWrapper<>();
        u.eq(XianyuProduct::getGroupId, id)
                .set(XianyuProduct::getGroupId, null)
                .set(XianyuProduct::getUpdatedAt, LocalDateTime.now());
        productMapper.update(null, u);
        groupMapper.deleteById(id);
    }

    /** 批量把商品划入分组；groupId 传 null 表示移出分组。 */
    @Transactional
    public int assign(Long groupId, List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return 0;
        LambdaUpdateWrapper<XianyuProduct> u = new LambdaUpdateWrapper<>();
        u.in(XianyuProduct::getId, productIds)
                .set(XianyuProduct::getGroupId, groupId)
                .set(XianyuProduct::getUpdatedAt, LocalDateTime.now());
        return productMapper.update(null, u);
    }
}
