package cn.net.rjnetwork.xianyu.manager.virtual.dto;

import lombok.Data;

/**
 * 商品级虚拟发货配置请求
 * <p>配置商品的发货方式（CARD/ACCOUNT/LINK/FILE）和发货内容模板。
 * 模板支持变量占位符：${cardCode} ${cardPassword} ${link} ${fileName} ${itemTitle} ${orderId}（FILE 走 OpenList 素材池直链，无提取码）</p>
 */
@Data
public class VirtualShipProductConfigRequest {
    /** 本地商品 id */
    private Long productId;
    /** 商品类型：VIRTUAL / PHYSICAL */
    private String goodsType;
    /** 发货类型：CARD / ACCOUNT / LINK / FILE */
    private String deliverType;
    /**
     * 发货内容模板：
     * - CARD/ACCOUNT: 支持 ${cardCode} ${cardPassword}，留空走默认"卡号/密码"格式
     * - LINK: 直接作为发货内容，支持 ${itemTitle} 等通用占位符
     * - FILE: OpenList 素材池内路径（/xianyu-virtual-ship/xxx）或本地磁盘路径（首次发货自动入池），用 ${link} ${fileName} 渲染
     */
    private String deliverContentTemplate;
}
