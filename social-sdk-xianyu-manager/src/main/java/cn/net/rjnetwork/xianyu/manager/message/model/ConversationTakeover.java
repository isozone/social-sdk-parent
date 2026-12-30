package cn.net.rjnetwork.xianyu.manager.message.model;

import cn.net.rjnetwork.xianyu.manager.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 会话人工接管记录 —— 对齐参考项目「人工接管」能力。
 * <p>客服/运营在后台真人回复某个买家会话后，该会话的自动回复在 {@link #pauseUntil}
 * 之前保持暂停，避免机器人插话。每个 (accountId, sessionId) 仅保留一行，重复接管时刷新
 * pauseUntil（重新计时）。scope 记录接管当时生效的范围，用于暂停列表展示。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("xianyu_conversation_takeover")
public class ConversationTakeover extends BaseEntity {

    private Long accountId;

    /** 闲鱼会话 cid，与 xianyu_message.session_id 对齐。 */
    private String sessionId;

    /** 自动回复暂停到的时间点，now &lt; pauseUntil 视为接管中。 */
    private LocalDateTime pauseUntil;

    /** 接管范围快照：ALL（关键词+AI 全暂停）/ AI_ONLY（仅 AI 接管暂停，关键词仍放行）。 */
    private String scope;
}
