package cn.net.rjnetwork.xianyu.manager.collect.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收藏目标变动事件：降价 / 涨价 / 下架 / 恢复在售 / 售出 / 失效 / 关注变化。
 * 供「变动记录」Tab 展示，也用于通知去重。
 */
@Data
@TableName("xianyu_collect_event")
public class XianyuCollectEvent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long accountId;
    private Long collectId;
    private String targetType;
    private String targetId;
    private String targetName;
    /** PRICE_DROP / PRICE_RISE / OFF_SALE / BACK_ON_SALE / SOLD / DELETED / FOLLOW_CHANGED */
    private String eventType;
    private String oldValue;
    private String newValue;
    private String message;
    /** 是否已触发通知：1 已通知 / 0 未通知 */
    private Integer notified;
    private LocalDateTime createdAt;
}
