package cn.net.rjnetwork.xianyu.manager.message.service;

import cn.net.rjnetwork.xianyu.manager.message.mapper.ConversationTakeoverMapper;
import cn.net.rjnetwork.xianyu.manager.message.model.ConversationTakeover;
import cn.net.rjnetwork.xianyu.manager.rule.model.XianyuAutoReplyConfig;
import cn.net.rjnetwork.xianyu.manager.rule.service.RuleService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话人工接管服务 —— 对齐参考项目「人工接管」。
 * <p>真人（后台客服）回复买家会话后，该会话自动回复暂停一段可配置时间；到期或买家再次
 * 触发时按配置范围（仅 AI / 全部）决定是否放行机器人回复。</p>
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>接管状态以 {@code xianyu_conversation_takeover} 表为准（重启不丢），
 *       {@link #cache} 只是热路径内存缓存（key = accountId:sessionId → pauseUntil）。</li>
 *   <li>是否在接管中，取决于当前配置的 {@code manualTakeoverEnabled}：关掉开关即刻放行，
 *       不依赖历史行。</li>
 *   <li>{@link #markTakeover} 只在客服真人显式发送（manualReply=true）时调用，是唯一权威写入点，
 *       避免虚拟发货、确认收货等系统消息及同步回显误判为人工接管。</li>
 * </ul>
 */
@Service
public class ConversationTakeoverService {

    private static final Logger log = LoggerFactory.getLogger(ConversationTakeoverService.class);

    /** 接管范围：全部自动回复（关键词 + AI）暂停。 */
    public static final String SCOPE_ALL = "ALL";
    /** 接管范围：仅 AI 接管暂停，关键词规则仍放行。 */
    public static final String SCOPE_AI_ONLY = "AI_ONLY";

    /** 缓存条目软上限，超过时清理已过期项，防止无界增长。 */
    private static final int CACHE_SOFT_LIMIT = 2000;

    private final ConversationTakeoverMapper takeoverMapper;

    /** 反向注入 RuleService 读取账号级接管配置；@Lazy 规避潜在启动期循环依赖。 */
    @Autowired
    @Lazy
    private RuleService ruleService;

    /** 热路径缓存：accountId:sessionId → pauseUntil。 */
    private final Map<String, LocalDateTime> cache = new ConcurrentHashMap<>();

    public ConversationTakeoverService(ConversationTakeoverMapper takeoverMapper) {
        this.takeoverMapper = takeoverMapper;
    }

    /**
     * 真人回复后标记接管：按当前账号配置刷新该会话的暂停截止时间（重复接管重新计时）。
     * 配置未开启接管时直接忽略。
     */
    public void markTakeover(Long accountId, String sessionId) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        XianyuAutoReplyConfig cfg = safeConfig(accountId);
        if (cfg == null || !Boolean.TRUE.equals(cfg.getManualTakeoverEnabled())) {
            return;
        }
        int minutes = cfg.getManualTakeoverMinutes() != null ? cfg.getManualTakeoverMinutes() : 30;
        if (minutes <= 0) {
            return;
        }
        String scope = normalizeScope(cfg.getManualTakeoverScope());
        LocalDateTime pauseUntil = LocalDateTime.now().plusMinutes(minutes);
        try {
            ConversationTakeover existing = findBySession(accountId, sessionId);
            if (existing != null) {
                existing.setPauseUntil(pauseUntil);
                existing.setScope(scope);
                existing.setUpdatedAt(LocalDateTime.now());
                takeoverMapper.updateById(existing);
            } else {
                ConversationTakeover row = new ConversationTakeover();
                row.setAccountId(accountId);
                row.setSessionId(sessionId);
                row.setPauseUntil(pauseUntil);
                row.setScope(scope);
                row.setCreatedAt(LocalDateTime.now());
                row.setUpdatedAt(LocalDateTime.now());
                takeoverMapper.insert(row);
            }
            trimCacheIfNeeded();
            cache.put(cacheKey(accountId, sessionId), pauseUntil);
            log.info("[TAKEOVER] account {} session {} manual takeover until {} (scope={})",
                    accountId, sessionId, pauseUntil, scope);
        } catch (Exception e) {
            log.warn("[TAKEOVER] mark failed account={} session={}: {}", accountId, sessionId, e.getMessage());
        }
    }

    /**
     * 查询该会话当前是否处于人工接管暂停中。
     *
     * @return 生效范围 {@link #SCOPE_ALL} / {@link #SCOPE_AI_ONLY}；未暂停或接管关闭时返回 {@code null}
     */
    public String pausedScope(Long accountId, String sessionId) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return null;
        }
        XianyuAutoReplyConfig cfg = safeConfig(accountId);
        if (cfg == null || !Boolean.TRUE.equals(cfg.getManualTakeoverEnabled())) {
            return null;
        }
        LocalDateTime pauseUntil = resolvePauseUntil(accountId, sessionId);
        if (pauseUntil == null) {
            return null;
        }
        if (!LocalDateTime.now().isBefore(pauseUntil)) {
            cache.remove(cacheKey(accountId, sessionId));
            return null;
        }
        return normalizeScope(cfg.getManualTakeoverScope());
    }

    /** 解除某会话的接管（恢复自动回复）。 */
    public void release(Long accountId, String sessionId) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        cache.remove(cacheKey(accountId, sessionId));
        try {
            ConversationTakeover existing = findBySession(accountId, sessionId);
            if (existing != null) {
                takeoverMapper.deleteById(existing.getId());
            }
        } catch (Exception e) {
            log.warn("[TAKEOVER] release failed account={} session={}: {}", accountId, sessionId, e.getMessage());
        }
    }

    /** 列出账号当前仍在接管中的会话（pauseUntil &gt; now）。 */
    public List<ConversationTakeover> listPaused(Long accountId) {
        LambdaQueryWrapper<ConversationTakeover> w = new LambdaQueryWrapper<>();
        if (accountId != null) {
            w.eq(ConversationTakeover::getAccountId, accountId);
        }
        w.gt(ConversationTakeover::getPauseUntil, LocalDateTime.now())
                .orderByDesc(ConversationTakeover::getPauseUntil);
        return takeoverMapper.selectList(w);
    }

    // ===== 内部工具 =====

    private LocalDateTime resolvePauseUntil(Long accountId, String sessionId) {
        String key = cacheKey(accountId, sessionId);
        LocalDateTime cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        ConversationTakeover row = findBySession(accountId, sessionId);
        LocalDateTime pauseUntil = row != null ? row.getPauseUntil() : null;
        if (pauseUntil != null) {
            trimCacheIfNeeded();
            cache.put(key, pauseUntil);
        }
        return pauseUntil;
    }

    private ConversationTakeover findBySession(Long accountId, String sessionId) {
        LambdaQueryWrapper<ConversationTakeover> w = new LambdaQueryWrapper<>();
        w.eq(ConversationTakeover::getAccountId, accountId)
                .eq(ConversationTakeover::getSessionId, sessionId)
                .orderByDesc(ConversationTakeover::getPauseUntil)
                .last("LIMIT 1");
        return takeoverMapper.selectOne(w);
    }

    private XianyuAutoReplyConfig safeConfig(Long accountId) {
        if (ruleService == null) {
            return null;
        }
        try {
            return ruleService.getAutoReplyConfig(accountId);
        } catch (Exception e) {
            log.debug("[TAKEOVER] read config failed account={}: {}", accountId, e.getMessage());
            return null;
        }
    }

    private String normalizeScope(String scope) {
        return SCOPE_AI_ONLY.equalsIgnoreCase(scope) ? SCOPE_AI_ONLY : SCOPE_ALL;
    }

    private static String cacheKey(Long accountId, String sessionId) {
        return accountId + ":" + sessionId;
    }

    private void trimCacheIfNeeded() {
        if (cache.size() <= CACHE_SOFT_LIMIT) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        cache.entrySet().removeIf(e -> e.getValue() == null || !now.isBefore(e.getValue()));
    }
}
