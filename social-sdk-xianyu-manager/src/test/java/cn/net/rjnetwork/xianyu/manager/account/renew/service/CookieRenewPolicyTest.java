package cn.net.rjnetwork.xianyu.manager.account.renew.service;

import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.CookieRefreshScheduleMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.mapper.ScheduledCookiesRefreshLogMapper;
import cn.net.rjnetwork.xianyu.manager.account.renew.model.CookieRefreshSchedule;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.batch.service.BatchJobService;
import cn.net.rjnetwork.xianyu.manager.circuit.CircuitBreakerService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Cookie 续期保活策略单测（P0/P1）。
 * <p>覆盖：保活默认值、urgent 判据、A1 假阳性判定（cookie 指纹对比）、
 * 连续失败升级链计数（内存 + 持久化双写、阈值触发、冷却、清零）。</p>
 * <p>纯逻辑 + mock 依赖，不触网、不起 Spring 容器。</p>
 */
class CookieRenewPolicyTest {

    private final AccountMapper accountMapper = mock(AccountMapper.class);
    private final CookieRefreshScheduleMapper scheduleMapper = mock(CookieRefreshScheduleMapper.class);
    private final ScheduledCookiesRefreshLogMapper logMapper = mock(ScheduledCookiesRefreshLogMapper.class);
    private final AccountService accountService = mock(AccountService.class);
    private final CircuitBreakerService circuitBreaker = mock(CircuitBreakerService.class);
    private final BatchJobService batchJobService = mock(BatchJobService.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final ApiCookieRenewService apiCookieRenewService = mock(ApiCookieRenewService.class);
    private final LoginRenewService loginRenewService = mock(LoginRenewService.class);

    private CookieRenewService service;
    private XianyuAccount account;
    /** 追踪最后一次 updateById 写入的 schedule（断言持久化结果）。 */
    private final java.util.concurrent.atomic.AtomicReference<CookieRefreshSchedule> lastPersisted =
            new java.util.concurrent.atomic.AtomicReference<>();
    /** 模拟 DB 中 cookie_refresh_schedule.consecutive_failures 的当前值（selectByAccountId 读、updateById 写）。 */
    private final java.util.concurrent.atomic.AtomicInteger dbFailures =
            new java.util.concurrent.atomic.AtomicInteger(0);

    /** 构造一个反映当前模拟 DB 状态的 schedule（selectByAccountId 返回真实联动对象）。 */
    private CookieRefreshSchedule currentDbSchedule() {
        CookieRefreshSchedule s = new CookieRefreshSchedule();
        s.setAccountId(91L);
        s.setConsecutiveFailures(dbFailures.get());
        return s;
    }

    /** 返回最后一次被 updateById 持久化的 schedule 快照。 */
    private CookieRefreshSchedule lastPersisted() {
        CookieRefreshSchedule s = lastPersisted.get();
        assertNotNull(s, "应有 schedule 被持久化");
        return s;
    }

    @BeforeEach
    void init() {
        // MyBatis-Plus LambdaUpdateWrapper 需要实体 TableInfo 初始化（updateById/lambda 查询依赖）
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "fixture"),
                XianyuAccount.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "fixture"),
                CookieRefreshSchedule.class);
        service = new CookieRenewService(accountMapper, scheduleMapper, logMapper, accountService,
                circuitBreaker, batchJobService, eventPublisher, apiCookieRenewService, loginRenewService);

        account = new XianyuAccount();
        account.setId(91L);
        account.setUserId("local-a");
        account.setStatus("ACTIVE");
        account.setCookieHeader("cookie2=old-c2; unb=123; sgcookie=old-sg; _tb_token_=old-tb; cna=xyz");
        when(accountMapper.updateById(any())).thenReturn(1);
        when(accountMapper.update(any(), any())).thenReturn(1);
        // schedule 持久化真实联动：selectByAccountId 读当前模拟 DB 值，updateById 写回并追踪
        dbFailures.set(0);
        lastPersisted.set(null);
        when(scheduleMapper.selectByAccountId(91L)).thenAnswer(inv -> currentDbSchedule());
        when(scheduleMapper.updateById(any(CookieRefreshSchedule.class))).thenAnswer(inv -> {
            CookieRefreshSchedule written = inv.getArgument(0);
            lastPersisted.set(written);
            dbFailures.set(written.getConsecutiveFailures() == null ? 0 : written.getConsecutiveFailures());
            return 1;
        });
    }

    // ==================== P0-2：urgent 判据 ====================

    @Test
    void expiredStatusIsAlwaysUrgent() {
        account.setStatus("COOKIE_EXPIRED");
        account.setCookieExpiresAt(LocalDateTime.now().plusDays(30)); // 即使窗口未过也 urgent
        assertTrue(service.isRenewalUrgent(account));
    }

    @Test
    void missingCookieIsUrgent() {
        account.setStatus("ACTIVE");
        account.setCookieHeader(null);
        assertTrue(service.isRenewalUrgent(account));
        account.setCookieHeader("   ");
        assertTrue(service.isRenewalUrgent(account));
    }

    @Test
    void expiredHorizonIsUrgentButFutureIsNot() {
        account.setStatus("ACTIVE");
        account.setCookieHeader("cookie2=x; unb=1");
        account.setCookieExpiresAt(LocalDateTime.now().minusHours(1));
        assertTrue(service.isRenewalUrgent(account), "续期窗口已过应 urgent");
        account.setCookieExpiresAt(LocalDateTime.now().plusHours(5));
        assertFalse(service.isRenewalUrgent(account), "窗口未过不应 urgent");
        account.setCookieExpiresAt(null);
        assertFalse(service.isRenewalUrgent(account), "无窗口信号不 urgent（存量假值兼容）");
    }

    // ==================== P1-1：cookie 值抽取 ====================

    @Test
    void extractCookieValuesParsesHeader() {
        Map<String, String> values = service.extractCookieValues(
                "cookie2=abc; unb=999; _m_h5_tk=token_123",
                CookieRenewService.SESSION_COOKIE_NAMES);
        assertEquals("abc", values.get("cookie2"));
        assertEquals("999", values.get("unb"));
        assertNull(values.get("sgcookie"), "header 中不存在的 key 不入 map");
        assertTrue(service.extractCookieValues(null, CookieRenewService.SESSION_COOKIE_NAMES).isEmpty());
        assertTrue(service.extractCookieValues("", CookieRenewService.SESSION_COOKIE_NAMES).isEmpty());
    }

    // ==================== P1-1：A1 假阳性判定 ====================

    @Test
    void unchangedSessionCookiesAreNotRenewed() {
        Map<String, String> baseline = service.extractCookieValues(account.getCookieHeader(),
                CookieRenewService.SESSION_COOKIE_NAMES);
        // 导航后提取到的 cookie 与基线完全一致 = 服务端没重下 session = 未续上
        assertTrue(service.isSessionNotRenewed(account.getCookieHeader(), baseline));
    }

    @Test
    void anyRotatedSessionCookieCountsAsRenewed() {
        Map<String, String> baseline = service.extractCookieValues(account.getCookieHeader(),
                CookieRenewService.SESSION_COOKIE_NAMES);
        String rotated = "cookie2=NEW-c2; unb=123; sgcookie=old-sg; _tb_token_=old-tb";
        assertFalse(service.isSessionNotRenewed(rotated, baseline), "cookie2 换新即真实续上");
        String rotatedUnb = "cookie2=old-c2; unb=NEW-id; sgcookie=old-sg; _tb_token_=old-tb";
        assertFalse(service.isSessionNotRenewed(rotatedUnb, baseline), "unb 换新也算续上");
    }

    @Test
    void emptyBaselineOrNewCookiePassesThrough() {
        // 基线为空（旧 cookie 缺关键值）：无从对比，放行给 checkLoginStatus，不误杀
        assertFalse(service.isSessionNotRenewed("cookie2=x", new HashMap<>()));
        assertFalse(service.isSessionNotRenewed("cookie2=x", null));
        // 新 cookie 为空：同样放行（由上层空值分支处理）
        Map<String, String> baseline = service.extractCookieValues(account.getCookieHeader(),
                CookieRenewService.SESSION_COOKIE_NAMES);
        assertFalse(service.isSessionNotRenewed("", baseline));
        assertFalse(service.isSessionNotRenewed(null, baseline));
    }

    @Test
    void newCookieMissingAllBaselineKeysPassesThrough() {
        Map<String, String> baseline = service.extractCookieValues(account.getCookieHeader(),
                CookieRenewService.SESSION_COOKIE_NAMES);
        // 新 cookie 一个基线 key 都没有：无法对比，放行（不在此误判）
        assertFalse(service.isSessionNotRenewed("cna=only; other=1", baseline));
    }

    // ==================== P1-3：升级链计数（内存 + 持久化） ====================

    @Test
    void failureCountEscalatesAtThresholdAndSyncsDbOnlyThen() {
        // 计数权威在内存：未达阈值不写库（失败高频，不每轮写 DB），达阈值才同步。dbFailures 初始 0。
        when(loginRenewService.escalateFromA1(any())).thenReturn(LoginRenewService.RenewResult.WAITING_QR);

        // 第 1、2 次失败：内存累计递增，未达阈值不写库、不升级
        service.maybeEscalateToA3(account);
        service.maybeEscalateToA3(account);
        verify(loginRenewService, never()).escalateFromA1(any());
        verify(scheduleMapper, never()).updateById(any(CookieRefreshSchedule.class));

        // 第 3 次失败：达阈值 → 同步 DB + 触发 A3 升级（WAITING_QR → 进冷却）
        service.maybeEscalateToA3(account);
        assertEquals(3, lastPersisted().getConsecutiveFailures().intValue(), "达阈值时同步 DB 为 3");
        verify(loginRenewService, times(1)).escalateFromA1(account);

        // 冷却期内再失败：内存继续累计（4），不重复升级
        service.maybeEscalateToA3(account);
        verify(loginRenewService, times(1)).escalateFromA1(account);
    }

    @Test
    void escalationSuccessResetsCounters() {
        dbFailures.set(2); // 重启前 DB 已积累 2 次
        when(loginRenewService.escalateFromA1(any())).thenReturn(LoginRenewService.RenewResult.SUCCESS);

        // 内存空 + DB 基线 2 → 首次失败恢复为 3 → 达阈值升级成功 → 计数清零 + 状态恢复 ACTIVE
        service.maybeEscalateToA3(account);
        verify(loginRenewService, times(1)).escalateFromA1(account);
        assertEquals(0, lastPersisted().getConsecutiveFailures().intValue(), "升级成功后持久化计数清零");
        assertEquals("ACTIVE", account.getStatus());

        // 清零后（内存已 remove）再失败：DB 基线 0 → 从 1 累计，冷却已清除可立即再升级
        when(loginRenewService.escalateFromA1(any())).thenReturn(LoginRenewService.RenewResult.FAILED);
        service.maybeEscalateToA3(account);
        // 未达阈值不写库，内存=1；再失败 2 次到 3 触发升级，验证从 1 重新累计
        service.maybeEscalateToA3(account);
        service.maybeEscalateToA3(account); // 内存=3 达阈值 → 同步 DB=3 + 升级
        assertEquals(3, lastPersisted().getConsecutiveFailures().intValue(), "清零后重新累计到 3 才触发升级");
        verify(loginRenewService, times(2)).escalateFromA1(account);
    }

    @Test
    void persistedCountSurvivesRestartViaLazyLoad() {
        dbFailures.set(2); // 重启前 DB 已积累 2 次
        when(loginRenewService.escalateFromA1(any())).thenReturn(LoginRenewService.RenewResult.WAITING_QR);

        // 新实例（模拟重启，内存表空）：首次失败从 DB 基线 2 恢复为 3 → 触发升级。
        // 回归守护：基线只读不回填内存，防止 merge 与 DB 值双重计数（曾致 2→4 跳变）
        CookieRenewService restarted = new CookieRenewService(accountMapper, scheduleMapper, logMapper,
                accountService, circuitBreaker, batchJobService, eventPublisher, apiCookieRenewService,
                loginRenewService);
        restarted.maybeEscalateToA3(account);
        verify(loginRenewService, times(1)).escalateFromA1(account);
        assertEquals(3, lastPersisted().getConsecutiveFailures().intValue(), "重启后从 DB 基线 2 恢复为 3，非 4");
    }

    @Test
    void resetClearsBothMemoryAndDatabase() {
        // 先积累到阈值（内存=3，DB 同步=3）。dbFailures 初始 0。
        when(loginRenewService.escalateFromA1(any())).thenReturn(LoginRenewService.RenewResult.WAITING_QR);
        service.maybeEscalateToA3(account);
        service.maybeEscalateToA3(account);
        service.maybeEscalateToA3(account); // 达阈值，DB 同步为 3
        assertEquals(3, lastPersisted().getConsecutiveFailures().intValue());

        // 重置：内存 + DB 同步清零
        service.resetA1ConsecutiveFailures(91L);
        assertEquals(0, lastPersisted().getConsecutiveFailures().intValue(), "重置后 DB 计数清零");

        // 重置后失败：内存从空开始 + DB 基线 0 → 从 1 累计。未达阈值不写库，
        // 再失败 2 次到 3 触发升级，验证确实从 1 重新累计（而非被残留值拉高）
        service.maybeEscalateToA3(account);
        service.maybeEscalateToA3(account);
        service.maybeEscalateToA3(account); // 内存=3 达阈值 → 同步 DB=3
        assertEquals(3, lastPersisted().getConsecutiveFailures().intValue(), "重置后重新累计到 3");
    }

    // ==================== P0-1：保活默认值 ====================

    @Test
    void upsertScheduleDefaultsToKeepaliveMode() {
        when(scheduleMapper.selectByAccountId(91L)).thenReturn(null); // 新计划
        CookieRefreshSchedule created = service.upsertSchedule(91L, null, null);
        assertEquals(90, created.getIntervalMinutes().intValue(), "默认间隔 90min（保活）");
        assertEquals(0, created.getOnlyOnExpired().intValue(), "默认保活模式（非仅失效才刷）");
        assertEquals(1, created.getEnabled().intValue());
        verify(scheduleMapper).insert(created);

        // 显式传参仍可切回省资源模式
        when(scheduleMapper.selectByAccountId(92L)).thenReturn(null);
        CookieRefreshSchedule manual = service.upsertSchedule(92L, 720, 1);
        assertEquals(720, manual.getIntervalMinutes().intValue());
        assertEquals(1, manual.getOnlyOnExpired().intValue());
    }

    @Test
    void existingScheduleKeepsUserConfiguredValues() {
        CookieRefreshSchedule existing = new CookieRefreshSchedule();
        existing.setAccountId(91L);
        existing.setIntervalMinutes(360); // 用户自配置
        existing.setOnlyOnExpired(1);
        when(scheduleMapper.selectByAccountId(91L)).thenReturn(existing);
        CookieRefreshSchedule updated = service.upsertSchedule(91L, null, null);
        assertEquals(360, updated.getIntervalMinutes().intValue(), "已有计划不覆盖用户配置");
        assertEquals(1, updated.getOnlyOnExpired().intValue());
        verify(scheduleMapper).updateById(updated);
    }

    // ==================== 常量语义守护 ====================

    @Test
    void horizonConstantsAreConservative() {
        assertEquals(20, CookieRenewService.RENEWED_COOKIE_HORIZON_HOURS,
                "续期窗口 20h 必须小于实测 ~24h 硬 TTL（留检测余量）");
        assertEquals(3, CookieRenewService.MAX_A1_CONSECUTIVE_FAILURES);
        assertTrue(CookieRenewService.SESSION_COOKIE_NAMES.containsAll(
                List.of("cookie2", "unb", "sgcookie", "_tb_token_")),
                "假阳性判定必须覆盖全部关键 session cookie");
    }

    // ==================== 持久票据保护（fix10） ====================

    @Test
    void clearSessionCookiesPreservesPersistentTickets() {
        double now = System.currentTimeMillis() / 1000.0;
        assertTrue(CookieRenewService.isSessionCookieToClear("cookie2", ".goofish.com", true, null, now));
        assertTrue(CookieRenewService.isSessionCookieToClear("_tb_token_", ".goofish.com", true, null, now));
        assertTrue(CookieRenewService.isSessionCookieToClear("XSRF-TOKEN", "passport.goofish.com", true, null, now));
        assertFalse(CookieRenewService.isSessionCookieToClear("unb", ".goofish.com", false, now + 3 * 86400, now),
                "unb(3天) 是免登换票必需票据，不得删除");
        assertFalse(CookieRenewService.isSessionCookieToClear("sgcookie", ".goofish.com", false, now + 365 * 86400, now),
                "sgcookie(365天) 是免登换票必需票据，不得删除");
        assertFalse(CookieRenewService.isSessionCookieToClear("tracknick", ".goofish.com", false, now + 365 * 86400, now),
                "tracknick(365天) 是免登换票必需票据，不得删除");
        assertFalse(CookieRenewService.isSessionCookieToClear("cookie2", ".other.com", true, null, now),
                "非生态域不处理");
    }

    @Test
    void replaceCookieHeaderValueRepairsUnauthenticatedSessionCookie2() {
        String container = "unb=2215024781926; sgcookie=sg; cookie2=166ecaf8b9f7; tracknick=xy673842029150";
        String repaired = CookieRenewService.replaceCookieHeaderValue(container, "cookie2", "1e33b9b49a40afb4");
        assertEquals("1e33b9b49a40afb4", CookieRenewService.cookieValue(repaired, "cookie2"));
        assertEquals("2215024781926", CookieRenewService.cookieValue(repaired, "unb"));
        assertEquals("sg", CookieRenewService.cookieValue(repaired, "sgcookie"));
        assertEquals("xy673842029150", CookieRenewService.cookieValue(repaired, "tracknick"));
        assertEquals("a=1; cookie2=new", CookieRenewService.replaceCookieHeaderValue("a=1", "cookie2", "new"));
        assertNull(CookieRenewService.cookieValue(repaired, "missing"));
        String stripped = cn.net.rjnetwork.xianyu.api.XianyuMtopApiClient.stripMtopTokenCookies(
                repaired + "; _m_h5_tk=dead_9999999999999; _m_h5_tk_enc=xxx; m_h5_tk=old");
        assertEquals(repaired, stripped, "必须剔除旧 MTOP 签名 token 以强制重新预热");
    }
}