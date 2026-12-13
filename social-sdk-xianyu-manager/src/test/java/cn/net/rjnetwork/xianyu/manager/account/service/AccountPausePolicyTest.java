package cn.net.rjnetwork.xianyu.manager.account.service;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService.LoginStatusResult;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import cn.net.rjnetwork.xianyu.manager.task.ScheduledTasks;
import cn.net.rjnetwork.xianyu.manager.product.service.ProductService;
import cn.net.rjnetwork.xianyu.manager.order.service.OrderSyncService;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import static cn.net.rjnetwork.xianyu.manager.account.service.AccountSessionGuard.Result.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountPausePolicyTest {
    private final AccountMapper rows = mock(AccountMapper.class);
    private final ApplicationEventPublisher notices = mock(ApplicationEventPublisher.class);
    private final AccountSessionGuard service = new AccountSessionGuard(rows, notices);
    private final LocalDateTime start = LocalDateTime.of(2026, 1, 1, 12, 0);
    private final XianyuAccount a = new XianyuAccount();

    @BeforeEach void init() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "fixture"), XianyuAccount.class);
        a.setId(91L);
        a.setUserId("local-a");
        a.setStatus("ACTIVE");
        a.setCookieHeader("synthetic-placeholder");
        a.setLastLoginAt(start);
        when(rows.selectById(91L)).thenReturn(a);
        when(rows.update(isNull(), any())).thenReturn(1);
    }

    private static LoginStatusResult reply(String subject, String message) {
        var r = new LoginStatusResult();
        r.userId = subject;
        r.loggedIn = subject != null;
        r.message = message;
        return r;
    }

    @Test void pausedAndFutureStatesNeverSchedule() {
        assertTrue(AccountSessionGuard.allowsScheduledWork(a));
        assertFalse(AccountSessionGuard.allowsScheduledWork(null));
        for (String state : List.of("OFFLINE", "DISABLED", "FROZEN", "COOKIE_EXPIRED", "UNKNOWN", "")) {
            a.setStatus(state);
            assertFalse(AccountSessionGuard.allowsScheduledWork(a));
            assertEquals("OFFLINE".equals(state), AccountSessionGuard.checkable(a));
        }
        a.setStatus(null);
        assertFalse(AccountSessionGuard.allowsScheduledWork(a));
    }

    @Test void queuedWorkMustMatchCurrentActiveOwnerAndLogin() {
        var current = new XianyuAccount();
        current.setId(a.getId());
        current.setUserId(a.getUserId());
        current.setStatus("ACTIVE");
        current.setLastLoginAt(start);
        assertTrue(AccountSessionGuard.stillCurrent(a, current));
        assertFalse(AccountSessionGuard.stillCurrent(a, null));
        current.setStatus("FROZEN");
        assertFalse(AccountSessionGuard.stillCurrent(a, current));
        current.setStatus("ACTIVE");
        current.setUserId("local-b");
        assertFalse(AccountSessionGuard.stillCurrent(a, current));
        current.setUserId(a.getUserId());
        current.setLastLoginAt(start.plusSeconds(1));
        assertFalse(AccountSessionGuard.stillCurrent(a, current));
        current.setLastLoginAt(start);
        current.setId(92L);
        assertFalse(AccountSessionGuard.stillCurrent(a, current));
        current.setId(a.getId());
        current.setUpdatedAt(start.plusSeconds(2));
        assertFalse(AccountSessionGuard.stillCurrent(a, current));
    }

    private static class Queues {
        @Mock AccountMapper accounts;
        @Mock ProductService products;
        @Mock OrderSyncService orders;
        @InjectMocks ScheduledTasks tasks;
    }

    @Test void entryPointsDropPausedAndSwitchedRowsBeforeDispatch() throws Exception {
        var q = new Queues();
        try (var mocks = MockitoAnnotations.openMocks(q)) {
            var paused = new XianyuAccount();
            paused.setId(92L);
            paused.setStatus("FROZEN");
            when(q.accounts.selectList(any())).thenReturn(List.of(paused, a));
            var switched = new XianyuAccount();
            switched.setId(a.getId());
            switched.setStatus("ACTIVE");
            switched.setUserId("local-b");
            switched.setLastLoginAt(start);
            when(q.accounts.selectOne(any())).thenReturn(null, switched);
            q.tasks.autoSyncProducts();
            q.tasks.autoSyncOrders();
            verify(q.accounts, times(2)).selectOne(any());
            verifyNoInteractions(q.products, q.orders);
        }
    }

    @Test void activeQueueCallsEachMockOnlyOnce() throws Exception {
        var q = new Queues();
        try (var mocks = MockitoAnnotations.openMocks(q)) {
            when(q.accounts.selectList(any())).thenReturn(List.of(a));
            when(q.accounts.selectOne(any())).thenReturn(a);
            when(q.products.syncFromXianyu(91L)).thenReturn(new ProductService.SyncResult(0, 0, 0));
            when(q.orders.syncOrders(91L)).thenReturn(OrderSyncService.SyncResult.error("synthetic offline"));
            q.tasks.autoSyncProducts();
            q.tasks.autoSyncOrders();
            verify(q.products).syncFromXianyu(91L);
            verify(q.orders).syncOrders(91L);
            verifyNoMoreInteractions(q.products, q.orders);
        }
    }

    @Test void restartingDoesNotReleaseManualHolds() {
        for (String state : List.of("FROZEN", "DISABLED", "COOKIE_EXPIRED")) {
            a.setStatus(state);
            new AccountSessionGuard(rows, notices).observe(a, reply("local-a", "ok"));
            assertFalse(AccountSessionGuard.allowsScheduledWork(a));
        }
        verifyNoInteractions(rows, notices);
    }

    @Test void onlyExplicitResponseCodesCount() {
        assertEquals(UNKNOWN, AccountSessionGuard.classify("local-a", null));
        for (String status : List.of("Login status unknown", "Login failed: timeout",
                "Not logged in: FAIL_SYS_LOGIN_BUSY", "Recoverable sign error: expired")) {
            assertEquals(UNKNOWN, AccountSessionGuard.classify("local-a", reply(null, status)));
        }
        assertEquals(CHALLENGE, AccountSessionGuard.classify("local-a", reply(null, "Not logged in: FAIL_SYS_USER_VALIDATE::test")));
        assertEquals(EXPIRED, AccountSessionGuard.classify("local-a", reply(null, "Not logged in: FAIL_SYS_SESSION_EXPIRED::test")));
        assertEquals(MISMATCH, AccountSessionGuard.classify("local-a", reply("local-b", "ok")));
        assertEquals(UNKNOWN, AccountSessionGuard.classify("local-a", reply("", "ok")));
    }

    @Test void noExpiryBasedOnLocalAge() {
        a.setCookieExpiresAt(start.plusHours(24));
        for (int hour : List.of(23, 24, 25)) {
            a.setUpdatedAt(start.plusHours(hour));
            assertEquals(VERIFIED, service.observe(a, reply("local-a", "ok")));
            assertEquals(start, a.getLastLoginAt());
        }
        verifyNoInteractions(rows, notices);
    }

    @Test void transportFailureDoesNotSendAnExpiryNotice() {
        assertEquals(UNKNOWN, service.observe(a, null));
        verify(notices).publishEvent(argThat((NotifyEvent event) -> "ACCOUNT_OFFLINE".equals(event.getScenario())));
    }

    @Test void staleObservationIsDiscarded() {
        var replacement = new XianyuAccount();
        replacement.setId(91L);
        replacement.setStatus("ACTIVE");
        replacement.setUserId("local-a");
        replacement.setLastLoginAt(start.plusDays(1));
        when(rows.selectById(91L)).thenReturn(replacement);
        assertEquals(UNKNOWN, service.observe(a, reply(null, "Not logged in: FAIL_SYS_LOGIN")));
        verify(rows, never()).update(any(), any());
        verifyNoInteractions(notices);
    }

    @Test void onlyWinningTransitionNotifies() {
        var first = new AtomicBoolean(true);
        when(rows.update(isNull(), any())).thenAnswer(ignored -> first.getAndSet(false) ? 1 : 0);
        Runnable check = () -> service.observe(a, reply(null, "Not logged in: FAIL_SYS_LOGIN"));
        CompletableFuture.allOf(CompletableFuture.runAsync(check), CompletableFuture.runAsync(check)).join();
        verify(notices, times(1)).publishEvent(argThat((NotifyEvent event) ->
                "ACCOUNT_COOKIE_EXPIRED".equals(event.getScenario()) && event.getAccountId().equals(91L)));
    }
}
