package cn.net.rjnetwork.xianyu.manager.collect.model;

import cn.net.rjnetwork.xianyu.manager.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 收藏目标价格历史（G2）：每次价格变化 append 一条，供前端画价格曲线、算降幅区间。
 * 高频限流：同一 collect 1h 最多 3 条，避免刷屏。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("xianyu_collect_price_history")
public class CollectPriceHistory extends BaseEntity {

    private Long accountId;
    private Long collectId;
    /** 该时刻的商品价（元） */
    private BigDecimal price;
    /** 触发原因：TRACK（定时跟踪）/ MANUAL（手动同步）/ SYNC */
    private String source;
    /** 记录时间 */
    private java.time.LocalDateTime recordedAt;
}
