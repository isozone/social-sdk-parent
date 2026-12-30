package cn.net.rjnetwork.xianyu.manager.agent.model;

import cn.net.rjnetwork.xianyu.manager.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 外部 Agent 回复配置（对齐 Ydisks-Xianyu-Helper 的 Agent 回复能力）。
 * <p>买家消息在关键词规则未命中时，可先转发给外部 Agent（Dify / FastGPT / OpenAI 兼容 /
 * 自定义 HTTP 协议），由 Agent 生成回复；Agent 无结果再回退 AI 客服与兜底话术。
 * 会话连续性通过 {@code sessionId} 透传（Dify 的 conversation_id、FastGPT 的 outerReflow 等）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("xianyu_agent_config")
public class XianyuAgentConfig extends BaseEntity {

    /** 适用账号；为空表示全局默认配置 */
    private Long accountId;

    /**
     * 适用商品分组；为空表示不限分组。命中分组时优先于账号级配置，
     * 与 {@code xianyu_product_group.agent_config_id} 对应。
     */
    private Long groupId;

    private String name;

    /** 协议：DIFY / FASTGPT / OPENAI / CUSTOM */
    private String protocol;

    /** 服务地址，Dify 形如 https://api.dify.ai/v1，FastGPT 形如 https://api.fastgpt.in */
    private String baseUrl;

    /** API Key / Token（入库前由 CryptoUtil 加密） */
    private String apiKey;

    /** OPENAI 协议下作为 model 名；其它协议可留空 */
    private String appId;

    /**
     * CUSTOM 协议的响应取值路径，逗号分隔的候选字段名，默认 answer,content,text,reply,message
     */
    private String responsePaths;

    /** 超时（毫秒） */
    private Integer timeoutMs;

    /** 优先级，数值小者优先 */
    private Integer priority;

    private Boolean enabled;

    private String remark;
}
