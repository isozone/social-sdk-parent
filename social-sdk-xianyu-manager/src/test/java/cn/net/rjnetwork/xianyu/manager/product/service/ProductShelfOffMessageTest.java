package cn.net.rjnetwork.xianyu.manager.product.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductShelfOffMessageTest {

    @Test
    void wuyoumaiPromotionGetsActionableChineseMessage() {
        String message = ProductService.friendlyShelfOffMessage(
                "FAIL_BIZ_BAD_REQUEST::为保障无忧卖流量推广效果，请前往「无忧卖-售卖中」修改价格和库存||DOWN_SHELF_FAIL");

        assertTrue(message.contains("无忧卖"));
        assertTrue(message.contains("闲鱼 App → 无忧卖 → 售卖中"));
        assertTrue(message.contains("退出推广"));
    }

    @Test
    void otherErrorsKeepOriginalDetail() {
        assertEquals("下架失败：FAIL_SYS_SESSION_EXPIRED::session expired",
                ProductService.friendlyShelfOffMessage("FAIL_SYS_SESSION_EXPIRED::session expired"));
    }
}
