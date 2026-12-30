package cn.net.rjnetwork.xianyu.manager.account.renew.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 持久登录票据判据测试。
 * 判据来自 CDP 实测：扫码并确认「保持在线」后，容器 jar 内出现
 * unb（≈3天）+ sgcookie/tracknick（≈365天）；仅会话级 cookie2 时账号约 24h 被回收。
 */
class CookieRenewPersistentTicketTest {

    @Test
    void unbWithLongLivedMarkerIsPersistent() {
        assertTrue(CookieRenewService.hasPersistentTicket("cookie2=abc; unb=2215024781926; sgcookie=xyz"));
        assertTrue(CookieRenewService.hasPersistentTicket("unb=1; tracknick=nick"));
    }

    @Test
    void sessionOnlyTicketIsNotPersistent() {
        assertFalse(CookieRenewService.hasPersistentTicket("cookie2=abc; _tb_token_=def; cna=ghi"));
        assertFalse(CookieRenewService.hasPersistentTicket("sgcookie=xyz; tracknick=nick"));
        assertFalse(CookieRenewService.hasPersistentTicket(null));
        assertFalse(CookieRenewService.hasPersistentTicket(""));
    }
}
