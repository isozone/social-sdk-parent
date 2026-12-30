package cn.net.rjnetwork.xianyu.manager.common.template;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模板占位符统一渲染工具。
 *
 * <p>评价模板（B1）、商品专属回复（D1）、自动评价（A11）等所有模板化内容共用本工具，
 * 保证中英文占位符一致、渲染规则一致。支持以下占位符（成对等价，传入哪个填哪个）：</p>
 * <ul>
 *   <li>商品名：{@code {商品名}} / {@code {itemTitle}}</li>
 *   <li>买家昵称：{@code {买家昵称}} / {@code {buyerNick}}</li>
 *   <li>订单号：{@code {订单号}} / {@code {orderId}}</li>
 *   <li>账号名：{@code {账号名}} / {@code {accountName}}</li>
 * </ul>
 *
 * <p>未提供的值（null）不替换，保留占位符原样；提供空串会把占位符替换为空。</p>
 */
public final class TemplatePlaceholder {

    private TemplatePlaceholder() {}

    /** 渲染单个模板内容。所有变量为 null 时返回原文本。 */
    public static String render(String content, String itemTitle, String buyerNick, String orderId, String accountName) {
        if (content == null || content.isEmpty()) return "";
        String r = content;
        if (itemTitle != null) {
            r = r.replace("{商品名}", itemTitle).replace("{itemTitle}", itemTitle);
        }
        if (buyerNick != null) {
            r = r.replace("{买家昵称}", buyerNick).replace("{buyerNick}", buyerNick);
        }
        if (orderId != null) {
            r = r.replace("{订单号}", orderId).replace("{orderId}", orderId);
        }
        if (accountName != null) {
            r = r.replace("{账号名}", accountName).replace("{accountName}", accountName);
        }
        return r;
    }

    /** 以 Map 渲染，键为 {@link #KEY_ITEM_TITLE} 等；未设置的键不替换占位符。 */
    public static String render(String content, Map<String, String> vars) {
        if (content == null || content.isEmpty()) return "";
        String r = content;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            if (e.getKey() == null) continue;
            String v = e.getValue();
            if (v == null) continue;
            r = r.replace(e.getKey(), v);
        }
        return r;
    }

    /** 构建「全量占位符」Map：把中英文两个键都映射到同一值。未提供的值不放入，保留原占位符。 */
    public static Map<String, String> fullVars(String itemTitle, String buyerNick, String orderId, String accountName) {
        Map<String, String> m = new LinkedHashMap<>();
        put(m, "{商品名}", "{itemTitle}", itemTitle);
        put(m, "{买家昵称}", "{buyerNick}", buyerNick);
        put(m, "{订单号}", "{orderId}", orderId);
        put(m, "{账号名}", "{accountName}", accountName);
        return m;
    }

    public static final String KEY_ITEM_TITLE_CN = "{商品名}";
    public static final String KEY_ITEM_TITLE = "{itemTitle}";
    public static final String KEY_BUYER_NICK_CN = "{买家昵称}";
    public static final String KEY_BUYER_NICK = "{buyerNick}";
    public static final String KEY_ORDER_ID_CN = "{订单号}";
    public static final String KEY_ORDER_ID = "{orderId}";
    public static final String KEY_ACCOUNT_NAME_CN = "{账号名}";
    public static final String KEY_ACCOUNT_NAME = "{accountName}";

    private static void put(Map<String, String> m, String cn, String en, String value) {
        if (value == null) return;
        m.put(cn, value);
        m.put(en, value);
    }
}