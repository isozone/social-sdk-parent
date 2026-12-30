package cn.net.rjnetwork.xianyu.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 闲鱼收藏/关注 API 服务
 * 封装收藏管理、关注管理、足迹等 MTOP 接口调用
 */
public class XianyuCollectApiService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final XianyuMtopApiClient apiClient;

    public XianyuCollectApiService(XianyuMtopApiClient apiClient) {
        this.apiClient = apiClient;
    }

    /**
     * 获取我的收藏列表 — 真实接口 mtop.taobao.idle.web.favor.item.list
     * <p>真实抓包验证（2026-07-18 CDP 导航到 https://www.goofish.com/collection）：</p>
     * <ul>
     *   <li>POST https://h5api.m.goofish.com/h5/mtop.taobao.idle.web.favor.item.list/1.0/</li>
     *   <li>data: {} （无业务参数，按 cookie 解身份）</li>
     *   <li>返回 data.items[] → 每项含 id/longItemId/price/originalPrice/itemStatus/categoryId/city/province/picUrl/imageUrls[]/favorTime/favorNum/collectNum/browseCount/commentNum/title</li>
     * </ul>
     */
    /**
     * 获取我的收藏列表 — 真实接口 mtop.taobao.idle.web.favor.item.list
     * <p>坐实参数（2026-12-30 官方 JS 枚举）：{pageNumber, rowsPerPage:20, type}，
     * 注意是 rowsPerPage 不是 pageSize（旧版误用 pageSize 已修正）。</p>
     */
    public JsonNode getMyCollectList(String pageNumber, String pageSize) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (pageNumber != null && !pageNumber.isBlank()) data.put("pageNumber", pageNumber);
        if (pageSize != null && !pageSize.isBlank()) data.put("rowsPerPage", pageSize);
        data.put("type", "DEFAULT");
        return apiClient.callMtop("mtop.taobao.idle.web.favor.item.list", toJson(data));
    }

    /**
     * 收藏商品 — 真实接口 mtop.taobao.idle.collect.item
     * <p>CDP 抓包验证（2026-07-20）：点击收藏按钮后捕获到此接口</p>
     */
    public JsonNode collectItem(String itemId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("itemId", itemId != null ? itemId : "");
        return apiClient.callMtop("mtop.taobao.idle.collect.item", toJson(data));
    }

    /**
     * 取消收藏 — 真实接口 com.taobao.idle.unfavor.item
     * <p>CDP 抓包验证（2026-07-20）：点击取消收藏按钮后捕获到此接口</p>
     */
    public JsonNode uncollectItem(String itemId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("itemId", itemId != null ? itemId : "");
        return apiClient.callMtop("com.taobao.idle.unfavor.item", toJson(data));
    }

    /**
     * 获取我的关注列表。
     * <p>坐实结论（2026-12-30，闲鱼 PC 站官方 JS 包枚举）：PC 网页端没有「关注列表」的独立 MTOP 接口。
     * 网页「我关注的」页实际由被关注者主页头（mtop.idle.web.user.page.head）+ 其商品
     * （mtop.idle.web.xyh.item.list）拼装渲染，一次性 follow.list / attention.list 均不存在。
     * 因此本方法保留占位并直接返回失败结构，避免上层误用；
     * 关注列表数据应改为本地记录（xianyu_collect target_type=FOLLOW）+ 逐个 page.head 校验。</p>
     */
    public JsonNode getMyFollowList(String pageNumber, String pageSize) {
        // 远端无此接口：直接返回本地标记，避免发起无效请求。
        // 调用方（manager 服务层）应使用「本地 FOLLOW 记录 + getFollowStatus 逐个校验」代替。
        com.fasterxml.jackson.databind.node.ObjectNode node = MAPPER.createObjectNode();
        node.put("api", "local.getMyFollowList");
        node.putArray("ret").add("FAIL_BIZ_API_NOT_EXISTS::PC网页端无关注列表独立接口，请使用本地记录+page.head校验");
        return node;
    }

    /**
     * 关注用户/店铺 — 真实接口 mtop.taobao.idle.web.attention.relation
     * <p>坐实（2026-12-30，闲鱼 PC 站 p_personal-index.js 关注按钮 onClick 源码）：</p>
     * <ul>
     *   <li>关注：data={action:1, targetUserId}，成功 toast「关注成功」</li>
     *   <li>取消关注：data={action:2, targetUserId}，弹确认框「是否取消关注」后调用</li>
     *   <li>needLoginPC:true，必须登录态</li>
     * </ul>
     * 原推测的 mtop.idle.web.user.follow.add / .remove 是错的，已替换。
     */
    public JsonNode followTarget(String targetId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", 1);
        data.put("targetUserId", targetId != null ? targetId : "");
        return apiClient.callMtop("mtop.taobao.idle.web.attention.relation", toJson(data));
    }

    /** 取消关注 — 真实接口 mtop.taobao.idle.web.attention.relation（action=2） */
    public JsonNode unfollowTarget(String targetId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", 2);
        data.put("targetUserId", targetId != null ? targetId : "");
        return apiClient.callMtop("mtop.taobao.idle.web.attention.relation", toJson(data));
    }

    /**
     * 查询「我是否关注了某用户 / 其关注状态」— 真实接口 mtop.idle.web.user.page.head
     * <p>返回 data.module.social.followStatus（1=未关注，2=已关注，3=互相关注），
     * 以及 data.module.social.followers / following 数量。</p>
     *
     * @param userId 被查询用户 id
     */
    public JsonNode getFollowStatus(String userId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("self", false);
        data.put("userId", userId != null ? userId : "");
        return apiClient.callMtop("mtop.idle.web.user.page.head", toJson(data));
    }

    /** 获取我的浏览足迹 — 推测接口 mtop.idle.web.user.footprint.list */
    public JsonNode getMyFootprint(String pageNumber, String pageSize) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (pageNumber != null && !pageNumber.isBlank()) data.put("pageNumber", pageNumber);
        if (pageSize != null && !pageSize.isBlank()) data.put("pageSize", pageSize);
        return apiClient.callMtop("mtop.idle.web.user.footprint.list", toJson(data));
    }

    private static String toJson(Map<String, ?> map) {
        try { return MAPPER.writeValueAsString(map); } catch (Exception e) { return "{}"; }
    }
}
