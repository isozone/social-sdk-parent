package cn.net.rjnetwork.xianyu.manager.product.model;

import cn.net.rjnetwork.xianyu.manager.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 商品分组（对齐 Ydisks-Xianyu-Helper 的商品分组 + 分组级回复配置）。
 * <p>分组可绑定专属外部 Agent（{@code agentConfigId}）并控制该组商品是否允许自动回复
 * （{@code replyEnabled}：null=跟随账号设置，true=允许，false=整组关闭自动回复）。
 * 消息链路通过 {@code xianyu_message.biz_item_id → xianyu_product.group_id} 定位分组。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("xianyu_product_group")
public class XianyuProductGroup extends BaseEntity {

    private Long accountId;

    private String name;

    /** 排序值，小的在前 */
    private Integer sort;

    /** 绑定的外部 Agent 配置；为空表示不指定 */
    private Long agentConfigId;

    /** 是否允许该组自动回复：null 跟随账号，false 整组关闭 */
    private Boolean replyEnabled;

    private String remark;
}
