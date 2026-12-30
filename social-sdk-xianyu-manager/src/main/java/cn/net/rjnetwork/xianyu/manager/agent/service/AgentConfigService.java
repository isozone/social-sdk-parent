package cn.net.rjnetwork.xianyu.manager.agent.service;

import cn.net.rjnetwork.xianyu.manager.agent.mapper.XianyuAgentConfigMapper;
import cn.net.rjnetwork.xianyu.manager.agent.model.XianyuAgentConfig;
import cn.net.rjnetwork.xianyu.manager.common.CryptoUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 外部 Agent 配置管理：CRUD + 按「分组 → 账号 → 全局」优先级选取生效配置。
 * <p>apiKey 入库前用 {@link CryptoUtil} 加密，出参一律脱敏，避免前端泄漏。</p>
 */
@Service
public class AgentConfigService {

    private static final Logger log = LoggerFactory.getLogger(AgentConfigService.class);

    private final XianyuAgentConfigMapper mapper;

    public AgentConfigService(XianyuAgentConfigMapper mapper) {
        this.mapper = mapper;
    }

    public List<XianyuAgentConfig> list(Long accountId) {
        LambdaQueryWrapper<XianyuAgentConfig> w = new LambdaQueryWrapper<>();
        if (accountId != null) {
            w.and(x -> x.eq(XianyuAgentConfig::getAccountId, accountId)
                    .or().isNull(XianyuAgentConfig::getAccountId));
        }
        w.orderByAsc(XianyuAgentConfig::getPriority).orderByDesc(XianyuAgentConfig::getId);
        List<XianyuAgentConfig> all = mapper.selectList(w);
        all.forEach(this::mask);
        return all;
    }

    @Transactional
    public XianyuAgentConfig save(XianyuAgentConfig form) {
        LocalDateTime now = LocalDateTime.now();
        if (form.getId() == null) {
            if (form.getEnabled() == null) form.setEnabled(true);
            if (form.getPriority() == null) form.setPriority(100);
            if (form.getTimeoutMs() == null || form.getTimeoutMs() <= 0) form.setTimeoutMs(20000);
            encryptApiKey(form);
            form.setCreatedAt(now);
            form.setUpdatedAt(now);
            mapper.insert(form);
        } else {
            XianyuAgentConfig db = mapper.selectById(form.getId());
            if (db == null) throw new IllegalArgumentException("Agent 配置不存在");
            db.setAccountId(form.getAccountId());
            db.setGroupId(form.getGroupId());
            if (form.getName() != null) db.setName(form.getName());
            if (form.getProtocol() != null) db.setProtocol(form.getProtocol());
            if (form.getBaseUrl() != null) db.setBaseUrl(form.getBaseUrl());
            // 前端回传掩码值表示"不修改密钥"
            if (form.getApiKey() != null && !form.getApiKey().contains("****")) {
                db.setApiKey(encrypt(form.getApiKey()));
            }
            if (form.getAppId() != null) db.setAppId(form.getAppId());
            if (form.getResponsePaths() != null) db.setResponsePaths(form.getResponsePaths());
            if (form.getTimeoutMs() != null) db.setTimeoutMs(form.getTimeoutMs());
            if (form.getPriority() != null) db.setPriority(form.getPriority());
            if (form.getEnabled() != null) db.setEnabled(form.getEnabled());
            if (form.getRemark() != null) db.setRemark(form.getRemark());
            db.setUpdatedAt(now);
            mapper.updateById(db);
            form = db;
        }
        mask(form);
        return form;
    }

    @Transactional
    public void delete(Long id) {
        mapper.deleteById(id);
    }

    /**
     * 选取生效配置：分组级 &gt; 账号级 &gt; 全局，同级按 priority 升序。
     * 返回的实例 apiKey 已解密，仅供服务端内部调用。
     */
    public XianyuAgentConfig resolve(Long accountId, Long groupId) {
        List<XianyuAgentConfig> candidates = mapper.selectList(
                new LambdaQueryWrapper<XianyuAgentConfig>().eq(XianyuAgentConfig::getEnabled, true));
        XianyuAgentConfig pick = null;
        int bestRank = Integer.MAX_VALUE;
        for (XianyuAgentConfig c : candidates) {
            int rank;
            if (groupId != null && groupId.equals(c.getGroupId())) {
                rank = 1;
            } else if (accountId != null && accountId.equals(c.getAccountId()) && c.getGroupId() == null) {
                rank = 2;
            } else if (c.getAccountId() == null && c.getGroupId() == null) {
                rank = 3;
            } else {
                continue;
            }
            int prio = c.getPriority() == null ? 100 : c.getPriority();
            if (rank < bestRank || (rank == bestRank && pick != null && prio < (pick.getPriority() == null ? 100 : pick.getPriority()))) {
                bestRank = rank;
                pick = c;
            }
        }
        if (pick != null) {
            pick.setApiKey(decrypt(pick.getApiKey()));
        }
        return pick;
    }

    /** 连通性测试：返回 Agent 回复文本或错误说明。 */
    public String test(Long id, String question, AgentReplyClient client) {
        XianyuAgentConfig cfg = mapper.selectById(id);
        if (cfg == null) return "配置不存在";
        cfg.setApiKey(decrypt(cfg.getApiKey()));
        String r = client.reply(cfg, question == null ? "你好" : question, "test-" + id, "test-user");
        return r == null ? "调用失败或无文本回复（详见服务端日志）" : r;
    }

    private void encryptApiKey(XianyuAgentConfig form) {
        form.setApiKey(encrypt(form.getApiKey()));
    }

    private String encrypt(String plain) {
        if (plain == null || plain.isBlank()) return plain;
        try {
            return CryptoUtil.instance() != null ? CryptoUtil.instance().encrypt(plain) : plain;
        } catch (Exception e) {
            log.warn("[Agent] apiKey 加密失败，按明文保存: {}", e.getMessage());
            return plain;
        }
    }

    private String decrypt(String stored) {
        if (stored == null || stored.isBlank()) return stored;
        try {
            return CryptoUtil.instance() != null ? CryptoUtil.instance().decrypt(stored) : stored;
        } catch (Exception e) {
            return stored;
        }
    }

    private void mask(XianyuAgentConfig c) {
        String k = c.getApiKey();
        if (k != null && !k.isBlank()) {
            String plain = decrypt(k);
            c.setApiKey(plain.length() <= 8 ? "****"
                    : plain.substring(0, 4) + "****" + plain.substring(plain.length() - 4));
        }
    }
}
