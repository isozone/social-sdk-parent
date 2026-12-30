package cn.net.rjnetwork.xianyu.manager.collect.service;

import cn.net.rjnetwork.xianyu.api.XianyuApiFacade;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.collect.mapper.CollectEventMapper;
import cn.net.rjnetwork.xianyu.manager.collect.mapper.CollectMapper;
import cn.net.rjnetwork.xianyu.manager.collect.mapper.CollectPriceHistoryMapper;
import cn.net.rjnetwork.xianyu.manager.collect.model.CollectPriceHistory;
import cn.net.rjnetwork.xianyu.manager.collect.model.XianyuCollect;
import cn.net.rjnetwork.xianyu.manager.collect.model.XianyuCollectEvent;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import cn.net.rjnetwork.xianyu.proxy.core.ProxyPoolManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 收藏 / 关注 服务层。
 *
 * <p>收藏关注改造（2026-12）：支持三类目标（ITEM / USER / SHOP），
 * ITEM 走闲鱼 collectItem 真收藏；USER/SHOP 走 attention.relation 真关注；
 * 增加降价/下架跟踪、关注状态刷新、事件记录、批量操作与统计。
 */
@Service
public class CollectService {

    private static final Logger log = LoggerFactory.getLogger(CollectService.class);

    /** 多账号代理绑定：按账号出口 IP 隔离（未配置代理池时为 null，退化为直连） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ProxyPoolManager proxyPoolManager;

    private final CollectMapper collectMapper;
    private final CollectEventMapper collectEventMapper;
    private final CollectPriceHistoryMapper priceHistoryMapper;
    private final AccountMapper accountMapper;
    private final ApplicationEventPublisher eventPublisher;

    public CollectService(CollectMapper collectMapper,
                          CollectEventMapper collectEventMapper,
                          CollectPriceHistoryMapper priceHistoryMapper,
                          AccountMapper accountMapper,
                          ApplicationEventPublisher eventPublisher) {
        this.collectMapper = collectMapper;
        this.collectEventMapper = collectEventMapper;
        this.priceHistoryMapper = priceHistoryMapper;
        this.accountMapper = accountMapper;
        this.eventPublisher = eventPublisher;
    }

    // ======================== 查询 ========================

    /**
     * 服务端分页查询收藏列表（支持 targetType / status / keyword / trackEnabled 过滤）。
     */
    public Page<XianyuCollect> page(Long accountId, String targetType, String status,
                                    String keyword, Boolean trackEnabled, String groupName,
                                    int page, int size) {
        LambdaQueryWrapper<XianyuCollect> w = buildListWrapper(accountId, targetType, status, keyword, trackEnabled, groupName);
        return collectMapper.selectPage(
                new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size))), w);
    }

    /** 兼容旧调用（仅按 targetType 过滤） */
    public Page<XianyuCollect> page(Long accountId, String targetType, int page, int size) {
        return page(accountId, targetType, null, null, null, null, page, size);
    }

    /** G4 兼容调用：带分组过滤 */
    public Page<XianyuCollect> page(Long accountId, String targetType, String status,
                                    String keyword, Boolean trackEnabled, int page, int size) {
        return page(accountId, targetType, status, keyword, trackEnabled, null, page, size);
    }

    private LambdaQueryWrapper<XianyuCollect> buildListWrapper(Long accountId, String targetType,
                                                               String status, String keyword,
                                                               Boolean trackEnabled, String groupName) {
        LambdaQueryWrapper<XianyuCollect> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(XianyuCollect::getAccountId, accountId);
        if (targetType != null && !targetType.isBlank()) {
            wrapper.eq(XianyuCollect::getTargetType, targetType);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(XianyuCollect::getTargetStatus, status);
        }
        if (trackEnabled != null) {
            wrapper.eq(XianyuCollect::getTrackEnabled, trackEnabled);
        }
        if (groupName != null && !groupName.isBlank()) {
            wrapper.eq(XianyuCollect::getGroupName, groupName.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(q -> q.like(XianyuCollect::getTargetName, kw)
                    .or().like(XianyuCollect::getTargetId, kw));
        }
        wrapper.orderByDesc(XianyuCollect::getCollectedAt);
        return wrapper;
    }

    public List<XianyuCollect> list(Long accountId, String targetType) {
        LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollect::getAccountId, accountId);
        if (targetType != null && !targetType.isBlank()) w.eq(XianyuCollect::getTargetType, targetType);
        w.orderByDesc(XianyuCollect::getCollectedAt);
        return collectMapper.selectList(w);
    }

    public XianyuCollect getById(Long id) {
        return collectMapper.selectById(id);
    }

    /** 统计：各类型数量 + 跟踪中数量 + 已降价数量 */
    public Map<String, Object> stats(Long accountId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("items", countByType(accountId, "ITEM"));
        m.put("users", countByType(accountId, "USER"));
        m.put("shops", countByType(accountId, "SHOP"));
        LambdaQueryWrapper<XianyuCollect> trackW = new LambdaQueryWrapper<>();
        trackW.eq(XianyuCollect::getAccountId, accountId).eq(XianyuCollect::getTrackEnabled, true);
        m.put("trackingEnabled", collectMapper.selectCount(trackW));
        LambdaQueryWrapper<XianyuCollect> dropW = new LambdaQueryWrapper<>();
        dropW.eq(XianyuCollect::getAccountId, accountId)
                .eq(XianyuCollect::getTargetType, "ITEM")
                .isNotNull(XianyuCollect::getCurrentPrice)
                .apply("last_price IS NOT NULL")
                .apply("current_price < last_price");
        m.put("priceDrop", collectMapper.selectCount(dropW));
        LambdaQueryWrapper<XianyuCollect> offW = new LambdaQueryWrapper<>();
        offW.eq(XianyuCollect::getAccountId, accountId)
                .eq(XianyuCollect::getTargetType, "ITEM")
                .in(XianyuCollect::getTargetStatus, "OFF_SALE", "SOLD", "DELETED");
        m.put("offSale", collectMapper.selectCount(offW));
        LambdaQueryWrapper<XianyuCollect> lastW = new LambdaQueryWrapper<>();
        lastW.eq(XianyuCollect::getAccountId, accountId)
                .orderByDesc(XianyuCollect::getLastTrackedAt).last("LIMIT 1");
        XianyuCollect last = collectMapper.selectOne(lastW);
        m.put("lastTrackedAt", last != null ? last.getLastTrackedAt() : null);
        return m;
    }

    private long countByType(Long accountId, String type) {
        LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollect::getAccountId, accountId).eq(XianyuCollect::getTargetType, type);
        return collectMapper.selectCount(w);
    }

    // ======================== 事件记录 ========================

    /** 分页查询变动事件 */
    public Page<XianyuCollectEvent> events(Long accountId, String eventType, int page, int size) {
        LambdaQueryWrapper<XianyuCollectEvent> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollectEvent::getAccountId, accountId);
        if (eventType != null && !eventType.isBlank()) w.eq(XianyuCollectEvent::getEventType, eventType);
        w.orderByDesc(XianyuCollectEvent::getCreatedAt).orderByDesc(XianyuCollectEvent::getId);
        return collectEventMapper.selectPage(new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size))), w);
    }

    private void recordEvent(Long accountId, XianyuCollect c, String eventType,
                             String oldValue, String newValue, String message) {
        XianyuCollectEvent e = new XianyuCollectEvent();
        e.setAccountId(accountId);
        e.setCollectId(c != null ? c.getId() : null);
        e.setTargetType(c != null ? c.getTargetType() : null);
        e.setTargetId(c != null ? c.getTargetId() : null);
        e.setTargetName(c != null ? c.getTargetName() : null);
        e.setEventType(eventType);
        e.setOldValue(oldValue);
        e.setNewValue(newValue);
        e.setMessage(message);
        e.setNotified(0);
        e.setCreatedAt(LocalDateTime.now());
        collectEventMapper.insert(e);
    }

    // ======================== 添加 / 删除（按 targetType 分发） ========================

    /**
     * 添加收藏/关注：ITEM 走闲鱼 collectItem 真收藏，USER/SHOP 走 attention.relation 真关注。
     * 均成功落本地记录并回填可用字段。
     */
    public XianyuCollect addAndSync(Long accountId, String targetType, String targetId,
                                    String targetName, String source) throws Exception {
        if ("USER".equalsIgnoreCase(targetType) || "SHOP".equalsIgnoreCase(targetType)) {
            return followAndSync(accountId, targetType, targetId, targetName, source);
        }
        // ITEM 或默认
        return collectAndSync(accountId, targetId, targetName != null ? targetName : "", source);
    }

    /** 关注用户/店铺 — attention.relation(action=1) */
    public XianyuCollect followAndSync(Long accountId, String targetType, String targetId,
                                       String targetName, String source) throws Exception {
        XianyuAccount acc = requireAccount(accountId);
        XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
        JsonNode resp = api.followTarget(targetId);
        if (isRisk(resp)) {
            throw new IllegalStateException("关注失败（可能触发风控）: " + truncate(resp.toString(), 200));
        }
        if (!isMtopSuccess(resp)) {
            throw new IllegalStateException("关注失败: " + retStr(resp));
        }
        XianyuCollect c = upsertLocal(accountId, targetId, targetType, targetName, source, null);
        // 回填关注状态
        c.setFollowStatus(followStatusFromHead(api, targetId));
        collectMapper.updateById(c);
        log.info("[COLLECT] account={} {} {} followed via SDK", accountId, c.getTargetType(), targetId);
        return c;
    }

    /** 收藏商品 — collectItem */
    public XianyuCollect collectAndSync(Long accountId, String itemId, String itemName, String source) throws Exception {
        XianyuAccount acc = requireAccount(accountId);
        XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
        JsonNode resp = api.collectItem(itemId);
        if (isRisk(resp)) {
            throw new IllegalStateException("闲鱼收藏失败（可能触发风控）: " + truncate(resp.toString(), 200));
        }
        String ret = retStr(resp);
        boolean ok = isMtopSuccess(resp);
        if (ret != null && ok) {
            XianyuCollect existing = listByAccountAndTarget(accountId, itemId);
            if (existing != null) {
                log.info("[COLLECT] account={} item={} already in local db, skip", accountId, itemId);
                return existing;
            }
        }
        XianyuCollect c = upsertLocal(accountId, itemId, "ITEM", itemName, source, null);
        // 拉详情回填价格/图片/卖家/状态
        enrichItemFromDetail(c, api);
        collectMapper.updateById(c);
        log.info("[COLLECT] account={} item={} collected via SDK", accountId, itemId);
        return c;
    }

    /** 本地 upsert：不存在插入，存在返回旧记录（供后续回填更新） */
    private XianyuCollect upsertLocal(Long accountId, String targetId, String targetType,
                                     String targetName, String source, XianyuCollect prefill) {
        XianyuCollect c = listByAccountAndTarget(accountId, targetId);
        if (c == null) {
            c = new XianyuCollect();
            c.setAccountId(accountId);
            c.setTargetType(targetType);
            c.setTargetId(targetId);
            c.setTargetName(targetName != null ? targetName : "");
            c.setCollectedAt(LocalDateTime.now());
            c.setCreatedAt(LocalDateTime.now());
            c.setUpdatedAt(LocalDateTime.now());
            c.setSource(source != null ? source : "MANUAL");
            c.setTrackEnabled(true);
            if (targetType != null && !"ITEM".equalsIgnoreCase(targetType)) {
                c.setFollowStatus("FOLLOWING");
            } else {
                c.setTargetStatus("ON_SALE");
            }
            if (prefill != null) {
                c.setTargetImage(prefill.getTargetImage());
                c.setCurrentPrice(prefill.getCurrentPrice());
                c.setOriginalPrice(prefill.getOriginalPrice());
                c.setSellerId(prefill.getSellerId());
                c.setDetailUrl(prefill.getDetailUrl());
            }
            collectMapper.insert(c);
        }
        return c;
    }

    /**
     * 删除收藏/关注：按类型分发。ITEM=闲鱼取消收藏，USER/SHOP=取消关注，然后删本地。
     */
    public void removeAndSync(Long id) throws Exception {
        XianyuCollect collect = collectMapper.selectById(id);
        if (collect == null) {
            throw new IllegalArgumentException("收藏记录不存在");
        }
        boolean isFollow = "USER".equalsIgnoreCase(collect.getTargetType())
                || "SHOP".equalsIgnoreCase(collect.getTargetType());
        try {
            XianyuAccount acc = requireAccount(collect.getAccountId());
            XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
            if (isFollow) {
                JsonNode resp = api.unfollowTarget(collect.getTargetId());
                if (isRisk(resp)) {
                    log.warn("[COLLECT] account={} {}={} unfollow risk/ignored: {}",
                            collect.getAccountId(), collect.getTargetType(), collect.getTargetId(), truncate(resp.toString(), 120));
                }
            } else {
                JsonNode resp = api.uncollectItem(collect.getTargetId());
                if (isRisk(resp)) {
                    log.warn("[COLLECT] account={} item={} uncollect risk/ignored: {}",
                            collect.getAccountId(), collect.getTargetId(), truncate(resp.toString(), 120));
                }
            }
        } catch (Exception e) {
            log.warn("[COLLECT] removeAndSync platform call failed (will still delete local): {}", e.getMessage());
        }
        collectMapper.deleteById(id);
        log.info("[COLLECT] account={} {}={} removed, local deleted", collect.getAccountId(), collect.getTargetType(), collect.getTargetId());
    }

    // ======================== 跟踪开关 / 批量操作 ========================

    /** 开关降价/下架跟踪 */
    public XianyuCollect setTrack(Long id, boolean enabled) {
        XianyuCollect c = collectMapper.selectById(id);
        if (c == null) throw new IllegalArgumentException("收藏记录不存在");
        c.setTrackEnabled(enabled);
        c.setUpdatedAt(LocalDateTime.now());
        collectMapper.updateById(c);
        return c;
    }

    public int batchTrack(List<Long> ids, boolean enabled) {
        int n = 0;
        for (Long id : ids) {
            try { setTrack(id, enabled); n++; } catch (Exception ignore) {}
        }
        return n;
    }

    public int batchDelete(List<Long> ids) {
        int n = 0;
        for (Long id : ids) {
            XianyuCollect c = collectMapper.selectById(id);
            if (c == null) continue;
            collectMapper.deleteById(id);
            n++;
        }
        return n;
    }

    // ======================== 闲鱼侧同步（收藏列表） ========================

    /**
     * 调 SDK getMyCollectList 拉闲鱼侧收藏列表，回填本地（去重 by accountId+targetId），
     * 并对 ITEM 回填价格/图片/卖家/详情链接。
     */
    public int syncFromXianyu(Long accountId, int page, int pageSize) throws Exception {
        XianyuAccount acc = requireAccount(accountId);
        XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
        JsonNode resp = api.getMyCollectList(String.valueOf(page), String.valueOf(pageSize));
        if (isRisk(resp)) {
            throw new IllegalStateException("闲鱼拉收藏列表失败: " + truncate(resp.toString(), 200));
        }
        int synced = 0;
        JsonNode items = resp.path("data").path("items");
        if (items.isMissingNode() || !items.isArray()) items = resp.path("items");
        if (items.isMissingNode() || !items.isArray()) items = resp.path("data");
        if (items.isArray()) {
            for (JsonNode it : items) {
                String itemId = it.path("itemId").asText(it.path("id").asText(it.path("longItemId").asText("")));
                if (itemId.isBlank()) continue;
                XianyuCollect existing = listByAccountAndTarget(accountId, itemId);
                if (existing == null) {
                    XianyuCollect c = new XianyuCollect();
                    c.setAccountId(accountId);
                    c.setTargetType("ITEM");
                    c.setTargetId(itemId);
                    c.setTargetName(it.path("title").asText(it.path("itemTitle").asText("")));
                    c.setCollectedAt(LocalDateTime.now());
                    c.setCreatedAt(LocalDateTime.now());
                    c.setUpdatedAt(LocalDateTime.now());
                    c.setSource("SYNC");
                    c.setTrackEnabled(true);
                    c.setTargetStatus("UNKNOWN");
                    applyItemCardFields(c, it);
                    collectMapper.insert(c);
                    synced++;
                } else {
                    applyItemCardFields(existing, it);
                    existing.setSource("SYNC");
                    existing.setUpdatedAt(LocalDateTime.now());
                    collectMapper.updateById(existing);
                }
            }
        }
        log.info("[COLLECT] syncFromXianyu account={} synced={}", accountId, synced);
        return synced;
    }

    /** 同步所有账号的收藏列表（为定时任务准备） */
    public int syncAllAccounts() {
        List<XianyuAccount> accounts = accountMapper.selectList(null);
        int total = 0;
        for (XianyuAccount acc : accounts) {
            if (acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) continue;
            try {
                total += syncFromXianyu(acc.getId(), 1, 50);
            } catch (Exception e) {
                log.warn("[COLLECT] syncFromXianyu failed for account={}: {}", acc.getId(), e.getMessage());
            }
        }
        return total;
    }

    /** 从收藏列表卡片回填价格/图片/卖家/详情链接（不覆盖已有的跟踪结果） */
    private void applyItemCardFields(XianyuCollect c, JsonNode it) {
        c.setTargetImage(firstPicUrl(it.path("imageUrls"),
                it.path("picUrl").asText(""), it.path("imageUrls").asText("")));
        BigDecimal price = pickPriceYuan(it.path("price"), it.path("soldPrice"));
        if (price == null) price = pickPriceCents(it.path("priceInCent"));
        if (price != null) {
            c.setCurrentPrice(price);
            c.setPriceUpdatedAt(LocalDateTime.now());
        }
        BigDecimal orig = pickPriceYuan(it.path("originalPrice"));
        if (orig == null) orig = pickPriceCents(it.path("oriPriceInCent"));
        if (orig != null) c.setOriginalPrice(orig);
        String seller = it.path("sellerId").asText(it.path("sellerUserId").asText(""));
        if (!seller.isBlank()) c.setSellerId(seller);
        if (c.getDetailUrl() == null || c.getDetailUrl().isBlank()) {
            c.setDetailUrl("https://www.goofish.com/item.htm?id=" + c.getTargetId());
        }
        // 卡片上的状态
        String raw = it.path("itemStatus").asText(it.path("status").asText(""));
        if (!raw.isBlank()) {
            c.setStatusRaw(raw);
            c.setTargetStatus(mapItemStatus(raw));
        }
    }

    /** 从商品详情回填价格/图片/卖家/状态（比卡片更准） */
    private void enrichItemFromDetail(XianyuCollect c, XianyuApiFacade api) {
        try {
            JsonNode resp = api.getProductDetail(c.getTargetId());
            if (resp == null || isRisk(resp)) return;
            JsonNode data = resp.path("data");
            JsonNode itemDO = data.path("itemDO");
            if (itemDO.isMissingNode()) itemDO = data;
            BigDecimal price = pickPriceCents(itemDO.path("itemPriceDTO").path("priceInCent"), itemDO.path("priceInCent"));
            if (price == null) price = pickPriceYuan(itemDO.path("soldPrice"), itemDO.path("price"), data.path("priceInCent"));
            if (price != null) {
                c.setCurrentPrice(price);
                c.setPriceUpdatedAt(LocalDateTime.now());
            }
            BigDecimal orig = pickPriceCents(itemDO.path("oriPriceInCent"));
            if (orig == null) orig = pickPriceYuan(itemDO.path("originalPrice"));
            if (orig != null) c.setOriginalPrice(orig);
            if (c.getTargetImage() == null || c.getTargetImage().isBlank()) {
                c.setTargetImage(firstPicUrl(itemDO.path("imageInfos"),
                        itemDO.path("picUrl").asText(""), data.path("picDetailDO").path("picUrlList").asText("")));
            }
            String seller = itemDO.path("sellerId").asText(data.path("sellerId").asText(""));
            if (!seller.isBlank()) c.setSellerId(seller);
            if (c.getDetailUrl() == null || c.getDetailUrl().isBlank()) {
                c.setDetailUrl("https://www.goofish.com/item.htm?id=" + c.getTargetId());
            }
            String raw = itemDO.path("itemStatus").asText(data.path("itemStatus").asText(""));
            if (!raw.isBlank()) {
                c.setStatusRaw(raw);
                c.setTargetStatus(mapItemStatus(raw));
            }
        } catch (Exception e) {
            log.debug("[COLLECT] enrichItemFromDetail failed for item={}: {}", c.getTargetId(), e.getMessage());
        }
    }

    // ======================== 降价/下架跟踪 ========================

    /**
     * 立即对某账号跑一次降价/下架检查。
     * 对 trackEnabled=true 的 ITEM：拉详情取最新价/状态，对比本地，产生事件 + 通知。
     */
    public Map<String, Object> trackAccount(Long accountId) {
        int checked = 0, drops = 0, offSales = 0, notified = 0;
        try {
            XianyuAccount acc = requireAccount(accountId);
            XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
            String accName = accountName(accountId);
            LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
            w.eq(XianyuCollect::getAccountId, accountId)
                    .eq(XianyuCollect::getTargetType, "ITEM")
                    .eq(XianyuCollect::getTrackEnabled, true);
            List<XianyuCollect> items = collectMapper.selectList(w);
            for (XianyuCollect c : items) {
                checked++;
                try {
                    JsonNode resp = api.getProductDetail(c.getTargetId());
                    if (resp == null || isRisk(resp)) continue;
                    JsonNode data = resp.path("data");
                    JsonNode itemDO = data.path("itemDO");
                    if (itemDO.isMissingNode()) itemDO = data;

                    String raw = itemDO.path("itemStatus").asText(data.path("itemStatus").asText(""));
                    String newStatus = raw.isBlank() ? c.getTargetStatus() : mapItemStatus(raw);
                    c.setStatusRaw(raw.isBlank() ? c.getStatusRaw() : raw);
                    BigDecimal newPrice = pickPriceCents(itemDO.path("itemPriceDTO").path("priceInCent"), itemDO.path("priceInCent"));
                    if (newPrice == null) newPrice = pickPriceYuan(itemDO.path("soldPrice"), itemDO.path("price"), data.path("priceInCent"));

                    boolean statusChanged = !safeEq(c.getTargetStatus(), newStatus);
                    BigDecimal oldPrice = c.getCurrentPrice();
                    boolean priceChanged = oldPrice != null && newPrice != null
                            && newPrice.compareTo(oldPrice) != 0;
                    boolean drop = priceChanged && newPrice.compareTo(oldPrice) < 0;
                    boolean rise = priceChanged && newPrice.compareTo(oldPrice) > 0;

                    if (priceChanged) {
                        c.setLastPrice(oldPrice);
                        c.setCurrentPrice(newPrice);
                        c.setPriceUpdatedAt(LocalDateTime.now());
                        // 记录价格历史（限流：同一 collect 每小时最多写 3 条）
                        if (canRecordPriceHistory(accountId, c.getId())) {
                            recordPriceHistory(accountId, c.getId(), newPrice, "TRACK");
                        }
                    }
                    if (statusChanged) {
                        // 状态翻转事件
                        String oldS = c.getTargetStatus();
                        c.setTargetStatus(newStatus);
                        String evType;
                        if ("OFF_SALE".equals(newStatus) || "DELETED".equals(newStatus) || "SOLD".equals(newStatus)) {
                            if (!("OFF_SALE".equals(oldS) || "DELETED".equals(oldS) || "SOLD".equals(oldS))) {
                                evType = "DELETED".equals(newStatus) ? "DELETED" : "OFF_SALE";
                                recordEvent(accountId, c, evType, oldS, newStatus,
                                        "收藏商品 " + c.getTargetName() + " 由 " + oldS + " 变为 " + newStatus);
                                offSales++;
                                if (publishCollectNotify(accountId, accName, c,
                                        "COLLECT_OFF_SALE", Map.of("itemTitle", c.getTargetName(),
                                                "oldStatus", oldS, "newStatus", newStatus,
                                                "itemUrl", c.getDetailUrl()))) {
                                    notified++;
                                }
                            }
                        } else if ("ON_SALE".equals(newStatus)) {
                            if (!"ON_SALE".equals(oldS)) {
                                recordEvent(accountId, c, "BACK_ON_SALE", oldS, newStatus,
                                        "收藏商品 " + c.getTargetName() + " 已恢复在售");
                                if (publishCollectNotify(accountId, accName, c, "COLLECT_OFF_SALE",
                                        Map.of("itemTitle", c.getTargetName(), "oldStatus", oldS,
                                                "newStatus", newStatus, "itemUrl", c.getDetailUrl()))) {
                                    notified++;
                                }
                            }
                        }
                    }
                    // 降价/涨价事件（以旧 currentPrice 为基线，避免重复/延迟事件）
                    if (drop) {
                        recordEvent(accountId, c, "PRICE_DROP",
                                oldPrice.toPlainString(), newPrice.toPlainString(),
                                "收藏商品 " + c.getTargetName() + " 降价 " + oldPrice + " → " + newPrice + " 元");
                        drops++;
                        if (publishCollectNotify(accountId, accName, c, "COLLECT_PRICE_DROP",
                                Map.of("itemTitle", c.getTargetName(), "lastPrice", oldPrice,
                                        "newPrice", newPrice,
                                        "dropPercent", percentDrop(oldPrice, newPrice),
                                        "itemUrl", c.getDetailUrl()))) {
                            notified++;
                        }
                    } else if (rise) {
                        recordEvent(accountId, c, "PRICE_RISE",
                                oldPrice.toPlainString(), newPrice.toPlainString(),
                                "收藏商品 " + c.getTargetName() + " 涨价 " + oldPrice + " → " + newPrice + " 元");
                    }
                    // 期望价命中：旧价高于期望价且新价 ≤ 期望价 → 触发一次性事件 + 通知
                    BigDecimal targetPrice = c.getTargetPrice();
                    if (targetPrice != null && newPrice != null
                            && newPrice.compareTo(targetPrice) <= 0
                            && (oldPrice == null || oldPrice.compareTo(targetPrice) > 0)) {
                        recordEvent(accountId, c, "PRICE_HIT_TARGET",
                                oldPrice != null ? oldPrice.toPlainString() : null,
                                newPrice.toPlainString(),
                                "收藏商品 " + c.getTargetName() + " 已降至期望价 ¥" + newPrice
                                        + "（期望 ≤ ¥" + targetPrice + "）");
                        if (publishCollectNotify(accountId, accName, c, "COLLECT_PRICE_HIT_TARGET",
                                Map.of("itemTitle", c.getTargetName(),
                                        "newPrice", newPrice, "targetPrice", targetPrice,
                                        "itemUrl", c.getDetailUrl()))) {
                            notified++;
                        }
                    }

                    if (priceChanged || statusChanged) {
                        c.setLastTrackedAt(LocalDateTime.now());
                        collectMapper.updateById(c);
                    }
                } catch (Exception e) {
                    log.debug("[COLLECT] track item={} failed: {}", c.getTargetId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[COLLECT] trackAccount account={} failed: {}", accountId, e.getMessage());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checked", checked);
        result.put("priceDrops", drops);
        result.put("offSales", offSales);
        result.put("notified", notified);
        return result;
    }

    /** 对全部账号跑一次降价/下架跟踪 */
    public Map<String, Object> trackAllAccounts() {
        List<XianyuAccount> accounts = accountMapper.selectList(null);
        int checked = 0, drops = 0, offSales = 0, notified = 0;
        for (XianyuAccount acc : accounts) {
            if (acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) continue;
            try {
                Map<String, Object> r = trackAccount(acc.getId());
                checked += intVal(r.get("checked"));
                drops += intVal(r.get("priceDrops"));
                offSales += intVal(r.get("offSales"));
                notified += intVal(r.get("notified"));
            } catch (Exception e) {
                log.warn("[COLLECT] track account={} failed: {}", acc.getId(), e.getMessage());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checked", checked);
        result.put("priceDrops", drops);
        result.put("offSales", offSales);
        result.put("notified", notified);
        return result;
    }

    // ======================== 关注状态刷新 ========================

    /** 刷新 USER/SHOP 目标的关注状态（逐个 page.head），返回更新条数 */
    public int refreshFollowStatus(Long accountId) {
        int n = 0;
        try {
            XianyuAccount acc = requireAccount(accountId);
            XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
            LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
            w.eq(XianyuCollect::getAccountId, accountId)
                    .in(XianyuCollect::getTargetType, "USER", "SHOP");
            List<XianyuCollect> follows = collectMapper.selectList(w);
            String accName = accountName(accountId);
            for (XianyuCollect c : follows) {
                String st = followStatusFromHead(api, c.getTargetId());
                if (st == null) continue;
                String old = c.getFollowStatus();
                boolean changed = !safeEq(old, st);
                if (changed) c.setFollowStatus(st);
                // G3 关注上新感知：取卖家在售商品数，检测增加 → FOLLOW_NEW_ITEM 事件 + 通知
                boolean newItem = false;
                Integer itemCount = sellerItemCount(api, c.getTargetId());
                if (itemCount != null) {
                    Integer oldCount = c.getTargetItemCount();
                    if (oldCount != null && itemCount > oldCount) {
                        int delta = itemCount - oldCount;
                        recordEvent(accountId, c, "FOLLOW_NEW_ITEM",
                                String.valueOf(oldCount), String.valueOf(itemCount),
                                "关注的" + c.getTargetName() + " 上新 " + delta + " 件（" + oldCount + " → " + itemCount + "）");
                        if (publishCollectNotify(accountId, accName, c, "COLLECT_FOLLOW_NEW_ITEM",
                                Map.of("targetName", c.getTargetName(), "delta", delta,
                                        "oldCount", oldCount, "newCount", itemCount))) {
                            // 通知计数并入结果（result.notified 在调用处累加不便，这里记入 n 之外的专用计数）
                        }
                        newItem = true;
                    }
                    c.setTargetItemCount(itemCount);
                }
                if (changed) {
                    c.setUpdatedAt(LocalDateTime.now());
                    c.setLastTrackedAt(LocalDateTime.now());
                    recordEvent(accountId, c, "FOLLOW_CHANGED", old, st,
                            "关注状态变化：" + c.getTargetName() + "（" + old + " → " + st + "）");
                } else if (newItem || itemCount != null) {
                    c.setLastTrackedAt(LocalDateTime.now());
                }
                if (changed || newItem || itemCount != null) {
                    collectMapper.updateById(c);
                }
                n++;
            }
        } catch (Exception e) {
            log.warn("[COLLECT] refreshFollowStatus account={} failed: {}", accountId, e.getMessage());
        }
        return n;
    }

    /** 从 page.head 取关注状态：1=未关注，2=已关注，3=互相关注 */
    private String followStatusFromHead(XianyuApiFacade api, String userId) {
        try {
            JsonNode resp = api.getFollowStatus(userId);
            if (resp == null || isRisk(resp)) return null;
            JsonNode social = resp.path("data").path("module").path("social");
            if (social.isMissingNode()) social = resp.path("data").path("social");
            int st = social.path("followStatus").asInt(0);
            if (st == 3) return "MUTUAL";
            if (st == 2) return "FOLLOWING";
            if (st == 1) return "NOT_FOLLOWING";
            if (st == 0) {
                // 再试一次常见字段
                String s = social.path("followStatus").asText("");
                if (s.contains("3") || s.contains("互")) return "MUTUAL";
                if (s.contains("2")) return "FOLLOWING";
            }
            return "UNKNOWN";
        } catch (Exception e) {
            log.debug("[COLLECT] followStatusFromHead user={} failed: {}", userId, e.getMessage());
            return null;
        }
    }

    // ======================== 搜索 / 识别 ========================

    /** 搜索闲鱼商品 — 用于"添加收藏"弹窗里的关键词搜索 */
    public List<Map<String, String>> searchItems(Long accountId, String keyword) {
        XianyuAccount acc = requireAccount(accountId);
        XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
        try {
            JsonNode resp = api.searchProducts(keyword, "1", "20");
            if (isRisk(resp)) {
                throw new IllegalStateException("搜索失败（可能触发风控）");
            }
            List<Map<String, String>> results = new ArrayList<>();
            JsonNode items = resp.path("data").path("items");
            if (items.isMissingNode() || !items.isArray()) items = resp.path("items");
            if (items.isMissingNode() || !items.isArray()) items = resp.path("data").path("list");
            if (items.isArray()) {
                for (JsonNode it : items) {
                    String itemId = it.path("itemId").asText(it.path("id").asText(it.path("longItemId").asText("")));
                    if (itemId.isBlank()) continue;
                    Map<String, String> m = new LinkedHashMap<>();
                    m.put("itemId", itemId);
                    m.put("title", it.path("title").asText(it.path("itemTitle").asText("")));
                    m.put("price", it.path("price").asText(it.path("soldPrice").asText("")));
                    m.put("pic", it.path("picUrl").asText(it.path("picInfo").path("picUrl").asText("")));
                    m.put("sellerId", it.path("sellerId").asText(it.path("sellerUserId").asText("")));
                    m.put("detailUrl", "https://www.goofish.com/item.htm?id=" + itemId);
                    results.add(m);
                }
            }
            return results;
        } catch (Exception e) {
            log.warn("[COLLECT] searchItems failed: {}", e.getMessage());
            throw new RuntimeException("搜索失败: " + e.getMessage());
        }
    }

    /** 根据类型和ID自动查询目标信息（用于添加弹窗的"自动识别"） */
    public Map<String, String> lookupTarget(Long accountId, String targetType, String targetId) {
        XianyuAccount acc = requireAccount(accountId);
        XianyuApiFacade api = new XianyuApiFacade(acc.getCookieHeader(), proxyPoolManager, acc.getId());
        Map<String, String> result = new LinkedHashMap<>();
        result.put("targetId", targetId);
        result.put("targetType", targetType);
        try {
            if ("ITEM".equalsIgnoreCase(targetType)) {
                JsonNode resp = api.getProductDetail(targetId);
                if (isRisk(resp)) throw new IllegalStateException("查询商品失败（可能触发风控）");
                JsonNode data = resp.path("data");
                JsonNode itemDO = data.path("itemDO");
                if (itemDO.isMissingNode()) itemDO = data;
                String title = itemDO.path("title").asText(data.path("title").asText(""));
                result.put("targetName", title);
                BigDecimal price = pickPriceCents(itemDO.path("itemPriceDTO").path("priceInCent"), itemDO.path("priceInCent"));
                if (price == null) price = pickPriceYuan(itemDO.path("soldPrice"), itemDO.path("price"), itemDO.path("price"));
                if (price != null) result.put("currentPrice", price.toPlainString());
                result.put("detailUrl", "https://www.goofish.com/item.htm?id=" + targetId);
                String seller = itemDO.path("sellerId").asText(data.path("sellerId").asText(""));
                if (!seller.isBlank()) result.put("sellerId", seller);
            } else if ("USER".equalsIgnoreCase(targetType) || "SHOP".equalsIgnoreCase(targetType)) {
                JsonNode resp = api.getUserHomePage(targetId);
                if (isRisk(resp)) throw new IllegalStateException("查询用户失败（可能触发风控）");
                JsonNode user = resp.path("data").path("user");
                if (user.isMissingNode()) user = resp.path("data");
                String nickname = user.path("nickname").asText(user.path("nick").asText(
                        resp.path("data").path("nickname").asText("")));
                result.put("targetName", nickname);
                String st = followStatusFromHead(api, targetId);
                if (st != null) result.put("followStatus", st);
            } else {
                throw new IllegalArgumentException("不支持的类型: " + targetType);
            }
        } catch (Exception e) {
            log.warn("[COLLECT] lookupTarget failed: type={}, id={}, err={}", targetType, targetId, e.getMessage());
            throw new RuntimeException("查询目标信息失败: " + e.getMessage());
        }
        return result;
    }

    // ======================== G2 期望价 / 价格历史 ========================

    /** 设置某收藏的期望价阈值（null 表示清除） */
    public XianyuCollect setTargetPrice(Long id, BigDecimal targetPrice) {
        XianyuCollect c = collectMapper.selectById(id);
        if (c == null) throw new IllegalArgumentException("收藏记录不存在");
        c.setTargetPrice(targetPrice);
        c.setUpdatedAt(LocalDateTime.now());
        collectMapper.updateById(c);
        return c;
    }

    /** 设置分组标签（G4，null 表示清除） */
    public XianyuCollect setGroup(Long id, String groupName) {
        XianyuCollect c = collectMapper.selectById(id);
        if (c == null) throw new IllegalArgumentException("收藏记录不存在");
        c.setGroupName(groupName == null || groupName.isBlank() ? null : groupName.trim());
        c.setUpdatedAt(LocalDateTime.now());
        collectMapper.updateById(c);
        return c;
    }

    /** 某账号下出现过的分组标签列表（去重） */
    public List<String> listGroups(Long accountId) {
        LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollect::getAccountId, accountId)
                .isNotNull(XianyuCollect::getGroupName)
                .select(XianyuCollect::getGroupName)
                .groupBy(XianyuCollect::getGroupName)
                .orderByAsc(XianyuCollect::getGroupName);
        List<XianyuCollect> rows = collectMapper.selectList(w);
        List<String> out = new ArrayList<>();
        for (XianyuCollect x : rows) out.add(x.getGroupName());
        return out;
    }

    /** 某收藏的价格历史（按时间倒序，最多取 limit 条） */
    public List<CollectPriceHistory> priceHistory(Long accountId, Long collectId, int limit) {
        LambdaQueryWrapper<CollectPriceHistory> w = new LambdaQueryWrapper<>();
        w.eq(CollectPriceHistory::getAccountId, accountId)
                .eq(CollectPriceHistory::getCollectId, collectId)
                .orderByDesc(CollectPriceHistory::getRecordedAt)
                .orderByDesc(CollectPriceHistory::getId)
                .last("LIMIT " + Math.max(1, Math.min(500, limit)));
        return priceHistoryMapper.selectList(w);
    }

    /** 写入一条价格历史 */
    private void recordPriceHistory(Long accountId, Long collectId, BigDecimal price, String source) {
        CollectPriceHistory h = new CollectPriceHistory();
        h.setAccountId(accountId);
        h.setCollectId(collectId);
        h.setPrice(price);
        h.setSource(source != null ? source : "TRACK");
        h.setRecordedAt(LocalDateTime.now());
        priceHistoryMapper.insert(h);
    }

    /** 高频限流：同一 collect 最近 1h 内已写 ≥3 条则拒绝再写 */
    private boolean canRecordPriceHistory(Long accountId, Long collectId) {
        LambdaQueryWrapper<CollectPriceHistory> w = new LambdaQueryWrapper<>();
        w.eq(CollectPriceHistory::getAccountId, accountId)
                .eq(CollectPriceHistory::getCollectId, collectId)
                .ge(CollectPriceHistory::getRecordedAt, LocalDateTime.now().minusHours(1));
        Long cnt = priceHistoryMapper.selectCount(w);
        return cnt == null || cnt < 3;
    }

    // ======================== G5 事件筛选 / 统计 ========================

    /** 按事件类型 + 时间窗口统计条数（用于前端事件面板聚合） */
    public Map<String, Long> eventStats(Long accountId, int days) {
        LocalDateTime since = LocalDateTime.now().minusDays(Math.max(1, days));
        LambdaQueryWrapper<XianyuCollectEvent> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollectEvent::getAccountId, accountId)
                .ge(XianyuCollectEvent::getCreatedAt, since);
        List<XianyuCollectEvent> list = collectEventMapper.selectList(w);
        Map<String, Long> m = new LinkedHashMap<>();
        for (XianyuCollectEvent e : list) {
            String t = e.getEventType() != null ? e.getEventType() : "UNKNOWN";
            m.merge(t, 1L, Long::sum);
        }
        m.put("TOTAL", (long) list.size());
        return m;
    }

    // ======================== 内部工具方法 ========================

    /** 卖家在售宝贝数（page.head → module.tabs.item.number），取不到返回 null */
    private Integer sellerItemCount(XianyuApiFacade api, String userId) {
        try {
            // getFollowStatus 与关注状态同源，均为 mtop.idle.web.user.page.head（self=false + userId），
            // 一次调用同时拿到 social.followStatus 与 tabs.item.number，无需二次请求
            JsonNode head = api.getFollowStatus(userId);
            if (head == null || isRisk(head)) return null;
            JsonNode tabs = head.path("data").path("module").path("tabs");
            if (tabs.isMissingNode()) tabs = head.path("data").path("tabs");
            int num = tabs.path("item").path("number").asInt(-1);
            if (num < 0) num = tabs.path("item").path("count").asInt(-1);
            return num < 0 ? null : num;
        } catch (Exception e) {
            log.debug("[COLLECT] sellerItemCount user={} failed: {}", userId, e.getMessage());
            return null;
        }
    }

    private boolean exists(Long accountId, String targetId) {
        LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollect::getAccountId, accountId).eq(XianyuCollect::getTargetId, targetId);
        return collectMapper.selectCount(w) > 0;
    }

    private XianyuCollect listByAccountAndTarget(Long accountId, String targetId) {
        LambdaQueryWrapper<XianyuCollect> w = new LambdaQueryWrapper<>();
        w.eq(XianyuCollect::getAccountId, accountId).eq(XianyuCollect::getTargetId, targetId);
        return collectMapper.selectOne(w);
    }

    private boolean isRisk(JsonNode resp) {
        if (resp == null) return false;
        String s = resp.toString();
        return s.contains("FAIL_SYS_USER_VALIDATE") || s.contains("punish") || s.contains("RGV587");
    }

    private boolean isMtopSuccess(JsonNode resp) {
        if (resp == null) return false;
        String ret = retStr(resp);
        if (ret == null) return resp.has("data");
        return ret.contains("SUCCESS");
    }

    private String retStr(JsonNode resp) {
        if (resp == null) return null;
        JsonNode ret = resp.path("ret");
        if (!ret.isArray() || ret.size() == 0) return null;
        return ret.get(0).asText("");
    }

    private String truncate(String s, int max) {
        return s == null ? "" : (s.length() > max ? s.substring(0, max) + "..." : s);
    }

    private XianyuAccount requireAccount(Long accountId) {
        XianyuAccount acc = accountMapper.selectById(accountId);
        if (acc == null || acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) {
            throw new IllegalArgumentException("Account not found or cookie expired, accountId=" + accountId);
        }
        return acc;
    }

    private String accountName(Long accountId) {
        XianyuAccount a = accountMapper.selectById(accountId);
        if (a == null) return String.valueOf(accountId);
        return a.getDisplayName() != null ? a.getDisplayName() : a.getAccountName();
    }

    /** 发送收藏场景通知（返回是否实际发送成功，非通知类事件仅返回 true 供统计） */
    private boolean publishCollectNotify(Long accountId, String accountName, XianyuCollect c,
                                         String scenario, Map<String, Object> extraVars) {
        try {
            Map<String, Object> vars = new HashMap<>(extraVars);
            vars.putIfAbsent("accountName", accountName);
            eventPublisher.publishEvent(new NotifyEvent(scenario, accountId, accountName, vars));
            return true;
        } catch (Exception e) {
            log.debug("[COLLECT] publish notify {} failed: {}", scenario, e.getMessage());
            return false;
        }
    }

    private String percentDrop(BigDecimal last, BigDecimal now) {
        if (last == null || now == null || last.compareTo(BigDecimal.ZERO) <= 0) return "0";
        BigDecimal pct = last.subtract(now)
                .divide(last, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(1, RoundingMode.HALF_UP);
        return pct.toPlainString();
    }

    private boolean safeEq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private int intVal(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    /** 闲鱼商品状态映射到本地枚举。itemStatus：0=在售，1=下架，2=草稿 */
    private String mapItemStatus(String raw) {
        if (raw == null) return "UNKNOWN";
        String s = raw.trim();
        if ("0".equals(s)) return "ON_SALE";
        if ("1".equals(s)) return "OFF_SALE";
        if ("2".equals(s)) return "OFF_SALE";
        String sl = s.toLowerCase();
        if (sl.contains("sold") || s.contains("已售")) return "SOLD";
        if (sl.contains("deleted") || s.contains("删除")) return "DELETED";
        if (sl.contains("on") || sl.contains("sale") || sl.contains("sell")) return "ON_SALE";
        if (sl.contains("off") || s.contains("下架")) return "OFF_SALE";
        return "UNKNOWN";
    }

    /** 价格提取：priceInCent/priceInCent 类字段单位为分（需/100），其余按元。
     *  按调用顺序传参，先传 *_InCent 字段再传元字段；命中即返回。 */
    private BigDecimal pickPriceCents(JsonNode... nodes) {
        for (JsonNode n : nodes) {
            BigDecimal v = readDecimal(n);
            if (v != null) return v.divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
        return null;
    }

    /** 价格提取：按元计价的字段（price / soldPrice 等） */
    private BigDecimal pickPriceYuan(JsonNode... nodes) {
        for (JsonNode n : nodes) {
            BigDecimal v = readDecimal(n);
            if (v != null) return v.setScale(2, RoundingMode.HALF_UP);
        }
        return null;
    }

    private BigDecimal readDecimal(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return null;
        if (n.isNumber()) return new BigDecimal(n.asText());
        String t = n.asText("").trim();
        if (t.isBlank()) return null;
        try { return new BigDecimal(t); } catch (Exception e) { return null; }
    }

    /** 取主图 URL：兼容 imageUrls[]（数组取首）或 picUrl/picUrlList（字符串） */
    private String firstPicUrl(JsonNode arrayNode, String picUrlText, String listText) {
        if (arrayNode != null && arrayNode.isArray() && arrayNode.size() > 0) {
            String u = arrayNode.get(0).asText("");
            if (!u.isBlank()) return u;
        }
        if (picUrlText != null && !picUrlText.isBlank()) return picUrlText;
        if (listText != null && !listText.isBlank()) {
            // picUrlList 可能是 JSON 数组字符串
            String t = listText.trim();
            if (t.startsWith("[")) {
                int end = t.indexOf(',');
                if (end > 0) t = t.substring(1, end).replace("\"", "").trim();
            }
            if (!t.isBlank()) return t;
        }
        return null;
    }
}
