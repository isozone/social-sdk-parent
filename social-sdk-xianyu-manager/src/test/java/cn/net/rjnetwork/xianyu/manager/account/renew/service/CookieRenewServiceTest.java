package cn.net.rjnetwork.xianyu.manager.account.renew.service;

import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.CookieRefreshScheduleMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.ScheduledCookiesRefreshLogMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.model.CookieRefreshSchedule;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.batch.service.BatchJobService;
import cn.net.rjnetwork.xianyu.manager.circuit.CircuitBreakerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CookieRenewServiceTest {

    private CookieRefreshScheduleMapper scheduleMapper;
    private CookieRenewService service;

    @BeforeEach
    void setUp() {
        scheduleMapper = mock(CookieRefreshScheduleMapper.class);
        service = new CookieRenewService(
                mock(AccountMapper.class),
                scheduleMapper,
                mock(ScheduledCookiesRefreshLogMapper.class),
                mock(AccountService.class),
                mock(CircuitBreakerService.class),
                mock(BatchJobService.class),
                mock(ApplicationEventPublisher.class),
                mock(ApiCookieRenewService.class),
                mock(LoginRenewService.class));
    }

    @Test
    void newScheduleDefaultsToForcedBrowserKeepalive() {
        when(scheduleMapper.selectByAccountId(1L)).thenReturn(null);

        CookieRefreshSchedule saved = service.upsertSchedule(1L, null, null);

        assertEquals(90, saved.getIntervalMinutes());
        assertEquals(0, saved.getOnlyOnExpired());
        assertNotNull(saved.getNextRunAt());
        verify(scheduleMapper).insert(saved);
    }

    @Test
    void legacyDefaultScheduleMigratesToForcedKeepalive() {
        CookieRefreshSchedule legacy = schedule(1L, 720, 1);

        int migrated = service.migrateLegacySchedules(List.of(legacy));

        assertEquals(1, migrated);
        assertEquals(90, legacy.getIntervalMinutes());
        assertEquals(0, legacy.getOnlyOnExpired());
        assertNotNull(legacy.getNextRunAt());
        verify(scheduleMapper).updateById(legacy);
    }

    @Test
    void customScheduleIsPreserved() {
        CookieRefreshSchedule custom = schedule(2L, 60, 1);

        int migrated = service.migrateLegacySchedules(List.of(custom));

        assertEquals(0, migrated);
        assertEquals(60, custom.getIntervalMinutes());
        assertEquals(1, custom.getOnlyOnExpired());
    }

    private CookieRefreshSchedule schedule(Long accountId, int intervalMinutes, int onlyOnExpired) {
        CookieRefreshSchedule schedule = new CookieRefreshSchedule();
        schedule.setAccountId(accountId);
        schedule.setIntervalMinutes(intervalMinutes);
        schedule.setOnlyOnExpired(onlyOnExpired);
        return schedule;
    }
}
