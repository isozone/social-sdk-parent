package cn.net.rjnetwork.xianyu.manager.monitor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MonitorSearchItemParserTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void unwrapNestedSearchCard() throws Exception {
        String json = """
                {
                  "data": {
                    "item": {
                      "main": {
                        "clickParam": {"args": {"item_id": "1110656043385", "price": "285"}},
                        "exContent": {
                          "itemId": "1110656043385",
                          "title": "全新现货秒发 ARbox 1/64 保时捷911 GT3 R",
                          "picUrl": "http://img.alicdn.com/a.jpg",
                          "userNickName": "宇宙平稳的珍珠",
                          "detailParams": {"soldPrice": "285"},
                          "price": [{"text": "¥"}, {"text": "285"}]
                        },
                        "targetUrl": "fleamarket://item?id=1110656043385"
                      }
                    }
                  },
                  "style": {},
                  "type": "item"
                }
                """;
        JsonNode flat = MonitorTaskRunner.unwrapSearchItem(MAPPER.readTree(json));
        assertEquals("1110656043385", flat.path("itemId").asText());
        assertEquals("全新现货秒发 ARbox 1/64 保时捷911 GT3 R", flat.path("title").asText());
        assertEquals("285", flat.path("price").asText());
        assertEquals("http://img.alicdn.com/a.jpg", flat.path("imageUrl").asText());
        assertEquals("宇宙平稳的珍珠", flat.path("sellerNickname").asText());
        assertEquals("https://www.goofish.com/item?id=1110656043385", flat.path("itemUrl").asText());
    }

    @Test
    void unwrapKeepsFlatLegacyItem() throws Exception {
        JsonNode flat = MAPPER.readTree("{\"itemId\":\"123\",\"title\":\"旧格式\",\"price\":\"9.9\"}");
        JsonNode result = MonitorTaskRunner.unwrapSearchItem(flat);
        assertEquals("123", result.path("itemId").asText());
        assertEquals("旧格式", result.path("title").asText());
        assertEquals("9.9", result.path("price").asText());
    }
}
