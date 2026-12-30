package cn.net.rjnetwork.xianyu.manager.product.reply.service;

import cn.net.rjnetwork.xianyu.manager.common.template.TemplatePlaceholder;
import cn.net.rjnetwork.xianyu.manager.product.reply.mapper.ItemReplyMapper;
import cn.net.rjnetwork.xianyu.manager.product.reply.model.ItemReply;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 商品专属回复服务 —— BOT-D1。
 *
 * <p>不同于通用关键词回复（A10），本服务是 <b>商品级专属回复</b>：
 * 指定商品在指定触发场景下回复固定内容，优先级高于通用关键词回复。</p>
 *
 * <p>链路：</p>
 * <ol>
 *   <li>CRUD item_reply 表（按账号/商品/场景维度配置）；</li>
 *   <li>支持占位符替换：{商品名} {买家昵称} {订单号} {账号名} 及英文等价；</li>
 *   <li>匹配时按 accountId+itemId+triggerScene 精匹配，enabled=1 过滤，取最小优先级档随机选；</li>
 *   <li>「选用」与「记数」分离：{@link #pick} 不写 useCount；真实回复发送成功后再调 {@link #recordUse}。</li>
 * </ol>
 */
@Service
public class ItemReplyService {

    private static final Logger log = LoggerFactory.getLogger(ItemReplyService.class);

    public static final String SCENE_FIRST_INQUIRY = "FIRST_INQUIRY";
    public static final String SCENE_ORDER_PLACED = "ORDER_PLACED";
    public static final String SCENE_ORDER_PAID = "ORDER_PAID";

    private static final Set<String> VALID_SCENES = Set.of(SCENE_FIRST_INQUIRY, SCENE_ORDER_PLACED, SCENE_ORDER_PAID);

    private final ItemReplyMapper replyMapper;

    public ItemReplyService(ItemReplyMapper replyMapper) {
        this.replyMapper = replyMapper;
    }

    /** 分页查询商品专属回复（可按 accountId/itemId/triggerScene 过滤）。 */
    public Page<ItemReply> page(long page, long size, Long accountId, String itemId, String triggerScene) {
        Page<ItemReply> p = new Page<>(page, size);
        LambdaQueryWrapper<ItemReply> w = new LambdaQueryWrapper<>();
        if (accountId != null) w.eq(ItemReply::getAccountId, accountId);
        if (itemId != null && !itemId.isBlank()) w.eq(ItemReply::getItemId, itemId);
        if (triggerScene != null && !triggerScene.isBlank()) w.eq(ItemReply::getTriggerScene, triggerScene);
        w.orderByAsc(ItemReply::getPriority).orderByDesc(ItemReply::getCreatedAt);
        return replyMapper.selectPage(p, w);
    }

    /** 列表查询（不分页）。 */
    public List<ItemReply> list(Long accountId, String itemId, String triggerScene) {
        LambdaQueryWrapper<ItemReply> w = new LambdaQueryWrapper<>();
        if (accountId != null) w.eq(ItemReply::getAccountId, accountId);
        if (itemId != null && !itemId.isBlank()) w.eq(ItemReply::getItemId, itemId);
        if (triggerScene != null && !triggerScene.isBlank()) w.eq(ItemReply::getTriggerScene, triggerScene);
        w.orderByAsc(ItemReply::getPriority).orderByDesc(ItemReply::getCreatedAt);
        return replyMapper.selectList(w);
    }

    /** 新建商品专属回复（校验账号/商品/场景/文本）。 */
    @Transactional
    public ItemReply create(ItemReply reply) {
        if (reply == null) throw new IllegalArgumentException("回复内容不能为空");
        if (reply.getAccountId() == null) throw new IllegalArgumentException("必须指定账号");
        if (reply.getItemId() == null || reply.getItemId().isBlank()) throw new IllegalArgumentException("必须指定商品");
        if (reply.getTriggerScene() == null || reply.getTriggerScene().isBlank()) {
            reply.setTriggerScene(SCENE_FIRST_INQUIRY);
        } else {
            String s = reply.getTriggerScene().trim().toUpperCase();
            if (!VALID_SCENES.contains(s)) throw new IllegalArgumentException("不支持的触发场景: " + reply.getTriggerScene());
            reply.setTriggerScene(s);
        }
        if (reply.getReplyContent() == null || reply.getReplyContent().isBlank()) {
            throw new IllegalArgumentException("回复内容不能为空");
        }
        if (reply.getEnabled() == null) reply.setEnabled(1);
        if (reply.getPriority() == null) reply.setPriority(100);
        if (reply.getUseCount() == null) reply.setUseCount(0);
        reply.setCreatedAt(LocalDateTime.now());
        reply.setUpdatedAt(LocalDateTime.now());
        replyMapper.insert(reply);
        return reply;
    }

    @Transactional
    public ItemReply update(Long id, ItemReply patch) {
        ItemReply existing = replyMapper.selectById(id);
        if (existing == null) throw new IllegalArgumentException("商品专属回复不存在 id=" + id);
        if (patch.getAccountId() != null) existing.setAccountId(patch.getAccountId());
        if (patch.getItemId() != null && !patch.getItemId().isBlank()) existing.setItemId(patch.getItemId());
        if (patch.getItemTitle() != null) existing.setItemTitle(patch.getItemTitle());
        if (patch.getTriggerScene() != null && !patch.getTriggerScene().isBlank()) {
            String s = patch.getTriggerScene().trim().toUpperCase();
            if (!VALID_SCENES.contains(s)) throw new IllegalArgumentException("不支持的触发场景: " + patch.getTriggerScene());
            existing.setTriggerScene(s);
        }
        if (patch.getReplyContent() != null && !patch.getReplyContent().isBlank()) existing.setReplyContent(patch.getReplyContent());
        if (patch.getEnabled() != null) existing.setEnabled(patch.getEnabled());
        if (patch.getPriority() != null) existing.setPriority(patch.getPriority());
        if (patch.getRemark() != null) existing.setRemark(patch.getRemark());
        existing.setUpdatedAt(LocalDateTime.now());
        replyMapper.updateById(existing);
        return existing;
    }

    @Transactional
    public void delete(Long id) {
        if (replyMapper.selectById(id) == null) {
            throw new IllegalArgumentException("商品专属回复不存在");
        }
        replyMapper.deleteById(id);
    }

    /** 启用/停用（账号级开关）。 */
    @Transactional
    public void toggleEnabled(Long id, boolean enabled) {
        ItemReply r = replyMapper.selectById(id);
        if (r == null) throw new IllegalArgumentException("商品专属回复不存在 id=" + id);
        r.setEnabled(enabled ? 1 : 0);
        r.setUpdatedAt(LocalDateTime.now());
        replyMapper.updateById(r);
    }

    /**
     * 选取一条可用回复（<b>不写 useCount</b>，预览/真实链路共用）。
     *
     * @param accountId    账号 ID
     * @param itemId       商品 ID
     * @param triggerScene 触发场景（FIRST_INQUIRY/ORDER_PLACED/ORDER_PAID）
     * @return 选中的回复；无可用回复返回 null（调用方应回退到通用关键词回复）
     */
    public ItemReply pick(Long accountId, String itemId, String triggerScene) {
        if (accountId == null || itemId == null || itemId.isBlank()) return null;
        String scene = normalizeScene(triggerScene);
        LambdaQueryWrapper<ItemReply> w = new LambdaQueryWrapper<>();
        w.eq(ItemReply::getEnabled, 1);
        w.eq(ItemReply::getAccountId, accountId);
        w.eq(ItemReply::getItemId, itemId);
        w.eq(ItemReply::getTriggerScene, scene);
        w.orderByAsc(ItemReply::getPriority);
        List<ItemReply> candidates = replyMapper.selectList(w);
        if (candidates.isEmpty()) {
            log.debug("[BOT-D1] 账号 {} 商品 {} 场景 {} 无可用专属回复", accountId, itemId, scene);
            return null;
        }
        int minPriority = candidates.stream().mapToInt(t -> Optional.ofNullable(t.getPriority()).orElse(100)).min().orElse(100);
        List<ItemReply> topTier = candidates.stream()
                .filter(t -> Optional.ofNullable(t.getPriority()).orElse(100) == minPriority)
                .toList();
        return topTier.get(ThreadLocalRandom.current().nextInt(topTier.size()));
    }

    /** 渲染回复内容：替换 {商品名}/{买家昵称}/{订单号}/{账号名} 中英文占位符。 */
    public String render(ItemReply reply, String buyerNick, String orderId, String accountName) {
        if (reply == null) return "";
        return TemplatePlaceholder.render(reply.getReplyContent(), reply.getItemTitle(), buyerNick, orderId, accountName);
    }

    /**
     * 选取 + 渲染（<b>预览</b>，不写 useCount）。管理端 /preview 端点调用；
     * 商品标题取配置里快照的 itemTitle，orderId/accountName 传 null 保留占位符原样。
     *
     * @return 渲染后的回复文本；无可用回复返回 null
     */
    public String pickAndRender(Long accountId, String itemId, String triggerScene, String buyerNick) {
        ItemReply chosen = pick(accountId, itemId, triggerScene);
        if (chosen == null) return null;
        return render(chosen, buyerNick, null, null);
    }

    /** 记录一次真实使用（useCount++）。回复发送成功后调用；失败只记日志不阻断主链路。 */
    public void recordUse(Long replyId) {
        if (replyId == null) return;
        try {
            ItemReply chosen = replyMapper.selectById(replyId);
            if (chosen == null) return;
            chosen.setUseCount(Optional.ofNullable(chosen.getUseCount()).orElse(0) + 1);
            chosen.setUpdatedAt(LocalDateTime.now());
            replyMapper.updateById(chosen);
        } catch (Exception e) {
            log.warn("[BOT-D1] item_reply id={} 使用次数更新失败（非致命）: {}", replyId, e.getMessage());
        }
    }

    private String normalizeScene(String scene) {
        if (scene == null || scene.isBlank()) return SCENE_FIRST_INQUIRY;
        String s = scene.trim().toUpperCase();
        return VALID_SCENES.contains(s) ? s : SCENE_FIRST_INQUIRY;
    }
}