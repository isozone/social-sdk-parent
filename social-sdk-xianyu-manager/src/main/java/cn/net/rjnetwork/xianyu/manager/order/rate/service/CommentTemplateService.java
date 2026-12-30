package cn.net.rjnetwork.xianyu.manager.order.rate.service;

import cn.net.rjnetwork.xianyu.manager.common.template.TemplatePlaceholder;
import cn.net.rjnetwork.xianyu.manager.order.rate.mapper.CommentTemplateMapper;
import cn.net.rjnetwork.xianyu.manager.order.rate.model.CommentTemplate;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 评价模板服务 —— BOT-B1。
 *
 * <p>不同于 {@link AutoRateService}（A11 自动评价执行，单条配置），本服务是 <b>多条模板管理</b>：
 * 买家确认收货后随机选一条评价文本发送，避免重复评价被风控。</p>
 *
 * <p>链路：</p>
 * <ol>
 *   <li>CRUD comment_templates 表（按账号/分类维度配置）；</li>
 *   <li>支持占位符替换：{商品名} {买家昵称} {订单号} {账号名} 及英文等价；</li>
 *   <li>选中模板：enabled=1 + category 匹配 + 账号专属优先，再取最小优先级档随机；</li>
 *   <li>「选用」与「记数」分离：{@link #pick} 只做选取（预览/试用不写 useCount），
 *       真实评价成功后再调 {@link #recordUse} 写 useCount，保证统计只反映实际使用。</li>
 * </ol>
 */
@Service
public class CommentTemplateService {

    private static final Logger log = LoggerFactory.getLogger(CommentTemplateService.class);

    /** 允许的模板分类：好评 / 中评 / 差评 / 追评回复。 */
    private static final Set<String> VALID_CATEGORIES = Set.of("POSITIVE", "NEUTRAL", "NEGATIVE", "REPLY");

    private final CommentTemplateMapper templateMapper;

    public CommentTemplateService(CommentTemplateMapper templateMapper) {
        this.templateMapper = templateMapper;
    }

    /** 分页查询评价模板（可按 accountId/category 过滤）。 */
    public Page<CommentTemplate> page(long page, long size, Long accountId, String category) {
        Page<CommentTemplate> p = new Page<>(page, size);
        LambdaQueryWrapper<CommentTemplate> w = new LambdaQueryWrapper<>();
        if (accountId != null) w.eq(CommentTemplate::getAccountId, accountId);
        if (category != null && !category.isBlank()) w.eq(CommentTemplate::getCategory, category);
        w.orderByAsc(CommentTemplate::getPriority).orderByDesc(CommentTemplate::getCreatedAt);
        return templateMapper.selectPage(p, w);
    }

    /** 列表查询（不分页）。 */
    public List<CommentTemplate> list(Long accountId, String category) {
        LambdaQueryWrapper<CommentTemplate> w = new LambdaQueryWrapper<>();
        if (accountId != null) w.eq(CommentTemplate::getAccountId, accountId);
        if (category != null && !category.isBlank()) w.eq(CommentTemplate::getCategory, category);
        w.orderByAsc(CommentTemplate::getPriority).orderByDesc(CommentTemplate::getCreatedAt);
        return templateMapper.selectList(w);
    }

    /** 新建评价模板（校验分类与文本非空）。 */
    @Transactional
    public CommentTemplate create(CommentTemplate tpl) {
        if (tpl == null) throw new IllegalArgumentException("模板内容不能为空");
        if (tpl.getContent() == null || tpl.getContent().isBlank()) {
            throw new IllegalArgumentException("评价文本不能为空");
        }
        if (tpl.getCategory() == null || tpl.getCategory().isBlank()) tpl.setCategory("POSITIVE");
        else {
            String c = tpl.getCategory().toUpperCase();
            if (!VALID_CATEGORIES.contains(c)) throw new IllegalArgumentException("不支持的分类: " + tpl.getCategory());
            tpl.setCategory(c);
        }
        if (tpl.getEnabled() == null) tpl.setEnabled(1);
        if (tpl.getPriority() == null) tpl.setPriority(100);
        if (tpl.getUseCount() == null) tpl.setUseCount(0);
        tpl.setCreatedAt(LocalDateTime.now());
        tpl.setUpdatedAt(LocalDateTime.now());
        templateMapper.insert(tpl);
        return tpl;
    }

    @Transactional
    public CommentTemplate update(Long id, CommentTemplate patch) {
        CommentTemplate existing = templateMapper.selectById(id);
        if (existing == null) throw new IllegalArgumentException("模板不存在 id=" + id);
        if (patch.getAccountId() != null) existing.setAccountId(patch.getAccountId());
        if (patch.getCategory() != null && !patch.getCategory().isBlank()) {
            String c = patch.getCategory().toUpperCase();
            if (!VALID_CATEGORIES.contains(c)) throw new IllegalArgumentException("不支持的分类: " + patch.getCategory());
            existing.setCategory(c);
        }
        if (patch.getContent() != null && !patch.getContent().isBlank()) existing.setContent(patch.getContent());
        if (patch.getName() != null) existing.setName(patch.getName());
        if (patch.getEnabled() != null) existing.setEnabled(patch.getEnabled());
        if (patch.getPriority() != null) existing.setPriority(patch.getPriority());
        if (patch.getRemark() != null) existing.setRemark(patch.getRemark());
        existing.setUpdatedAt(LocalDateTime.now());
        templateMapper.updateById(existing);
        return existing;
    }

    @Transactional
    public void delete(Long id) {
        if (templateMapper.selectById(id) == null) {
            throw new IllegalArgumentException("评论模板不存在");
        }
        templateMapper.deleteById(id);
    }

    /** 启用/停用模板（账号级开关）。 */
    @Transactional
    public void toggleEnabled(Long id, boolean enabled) {
        CommentTemplate tpl = templateMapper.selectById(id);
        if (tpl == null) throw new IllegalArgumentException("模板不存在 id=" + id);
        tpl.setEnabled(enabled ? 1 : 0);
        tpl.setUpdatedAt(LocalDateTime.now());
        templateMapper.updateById(tpl);
    }

    /**
     * 选取一条可用模板（<b>不写 useCount</b>，预览/真实链路共用）。
     *
     * @param accountId 账号 ID（优先匹配账号专属，再匹配全局 accountId=null）
     * @param category  模板分类（POSITIVE/NEUTRAL/NEGATIVE/REPLY）
     * @return 选中的模板；无可用模板返回 null（调用方应回退到单条配置或默认话术）
     */
    public CommentTemplate pick(Long accountId, String category) {
        String cat = normalizeCategory(category);
        LambdaQueryWrapper<CommentTemplate> w = new LambdaQueryWrapper<>();
        w.eq(CommentTemplate::getEnabled, 1);
        w.eq(CommentTemplate::getCategory, cat);
        w.and(ww -> ww.eq(CommentTemplate::getAccountId, accountId).or().isNull(CommentTemplate::getAccountId));
        w.orderByAsc(CommentTemplate::getPriority);
        List<CommentTemplate> candidates = templateMapper.selectList(w);
        if (candidates.isEmpty()) {
            log.debug("[BOT-B1] 账号 {} 分类 {} 无可用评价模板", accountId, cat);
            return null;
        }
        // 账号专属优先（accountId 精确匹配），同优先级档内随机，避免每次都命中同一条被风控
        List<CommentTemplate> accountSpecific = candidates.stream()
                .filter(t -> accountId != null && accountId.equals(t.getAccountId()))
                .toList();
        List<CommentTemplate> pool = !accountSpecific.isEmpty() ? accountSpecific : candidates;
        int minPriority = pool.stream().mapToInt(t -> Optional.ofNullable(t.getPriority()).orElse(100)).min().orElse(100);
        List<CommentTemplate> topTier = pool.stream()
                .filter(t -> Optional.ofNullable(t.getPriority()).orElse(100) == minPriority)
                .toList();
        return topTier.get(ThreadLocalRandom.current().nextInt(topTier.size()));
    }

    /** 按评价等级（GOOD/NORMAL/BAD）映射到模板分类，供 {@link AutoRateService} 使用。 */
    public static String categoryForRateLevel(String rateLevel) {
        if (rateLevel == null) return "POSITIVE";
        switch (rateLevel.toUpperCase()) {
            case "NORMAL": return "NEUTRAL";
            case "BAD": return "NEGATIVE";
            default: return "POSITIVE";
        }
    }

    /** 渲染模板内容：替换 {商品名}/{买家昵称}/{订单号}/{账号名} 中英文占位符。 */
    public String render(CommentTemplate tpl, String productName, String buyerNick, String orderId, String accountName) {
        if (tpl == null) return "";
        return TemplatePlaceholder.render(tpl.getContent(), productName, buyerNick, orderId, accountName);
    }

    /**
     * 选取 + 渲染（<b>预览</b>，不写 useCount）。
     * 管理端 /preview 端点调用；orderId/accountName 传 null 时保留占位符原样。
     *
     * @return 渲染后的评价文本；无可用模板返回 null
     */
    public String pickAndRender(Long accountId, String category, String productName, String buyerNick) {
        CommentTemplate chosen = pick(accountId, category);
        if (chosen == null) return null;
        return render(chosen, productName, buyerNick, null, null);
    }

    /** 记录一次真实使用（useCount++）。评价/回复成功后调用；失败只记日志不阻断主链路。 */
    public void recordUse(Long templateId) {
        if (templateId == null) return;
        try {
            CommentTemplate chosen = templateMapper.selectById(templateId);
            if (chosen == null) return;
            chosen.setUseCount(Optional.ofNullable(chosen.getUseCount()).orElse(0) + 1);
            chosen.setUpdatedAt(LocalDateTime.now());
            templateMapper.updateById(chosen);
        } catch (Exception e) {
            log.warn("[BOT-B1] 模板 id={} 使用次数更新失败（非致命）: {}", templateId, e.getMessage());
        }
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) return "POSITIVE";
        String c = category.trim().toUpperCase();
        return VALID_CATEGORIES.contains(c) ? c : "POSITIVE";
    }
}