package cn.net.rjnetwork.xianyu.manager.openapi.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OpenApiCollectVO {

    private Long id;
    private Long accountId;
    private String targetType;  // ITEM / USER / SHOP
    private String targetId;
    private String targetName;
    private LocalDateTime collectedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // ===== 状态跟踪 / 降价监控扩展字段 =====
    private String targetImage;
    private BigDecimal currentPrice;
    private BigDecimal lastPrice;
    private BigDecimal originalPrice;
    private LocalDateTime priceUpdatedAt;
    private String targetStatus;   // ON_SALE / OFF_SALE / SOLD / DELETED / UNKNOWN
    private String followStatus;   // FOLLOWING / MUTUAL / NOT_FOLLOWING / UNKNOWN
    private String source;         // MANUAL / SYNC / SEARCH
    private Boolean trackEnabled;
    private LocalDateTime lastTrackedAt;
    private String statusRaw;
    private String sellerId;
    private String detailUrl;
    private String targetMeta;
}
