package cn.net.rjnetwork.xianyu.manager.collect.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import cn.net.rjnetwork.xianyu.manager.common.BaseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("xianyu_collect")
public class XianyuCollect extends BaseEntity {

    private Long accountId;
    /** ITEM / USER / SHOP */
    private String targetType;
    private String targetId;
    private String targetName;
    /** 收藏/关注时间 */
    private LocalDateTime collectedAt;

    // ===== 状态跟踪 / 降价监控扩展字段（收藏关注改造 2026-12）=====

    /** 封面图 URL（ITEM） */
    private String targetImage;
    /** 当前价（元），降价监控基线 */
    private BigDecimal currentPrice;
    /** 上次价（元），与 currentPrice 对比算降幅 */
    private BigDecimal lastPrice;
    /** 划线价（元） */
    private BigDecimal originalPrice;
    /** 最近一次价格变化时间 */
    private LocalDateTime priceUpdatedAt;

    /** 商品状态：ON_SALE / OFF_SALE / SOLD / DELETED / UNKNOWN（默认 UNKNOWN） */
    private String targetStatus;
    /** 关注关系（USER/SHOP）：FOLLOWING / MUTUAL / NOT_FOLLOWING / UNKNOWN */
    private String followStatus;

    /** 来源：MANUAL / SYNC / SEARCH（默认 MANUAL） */
    private String source;
    /** 是否参与降价/下架跟踪（默认 true） */
    private Boolean trackEnabled;
    /** 最近一次跟踪时间 */
    private LocalDateTime lastTrackedAt;

    /** 平台原始状态值（调试用） */
    private String statusRaw;
    /** 商品卖家 userId（ITEM） */
    private String sellerId;
    /** 商品详情链接 */
    private String detailUrl;
    /** 扩展信息 JSON（粉丝数、关注数、降价次数等，按需解析） */
    private String targetMeta;
    /** 期望价阈值（元）：降价监控命中基准，newPrice 低于此值触发 PRICE_HIT_TARGET 事件 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal targetPrice;
    /** 分组标签（G4）：如「要买的」「参考款」，便于浏览分类 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String groupName;
    /** 关注目标（USER/SHOP）上次检查的商品数快照（G3 上新感知基线，targetMeta 冗余字段，避免 JSON 解析） */
    private Integer targetItemCount;
}
