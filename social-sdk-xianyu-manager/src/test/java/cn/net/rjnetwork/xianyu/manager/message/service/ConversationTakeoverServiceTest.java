package cn.net.rjnetwork.xianyu.manager.message.service;

import cn.net.rjnetwork.xianyu.manager.message.mapper.ConversationTakeoverMapper;
import cn.net.rjnetwork.xianyu.manager.message.model.ConversationTakeover;
import cn.net.rjnetwork.xianyu.manager.rule.model.XianyuAutoReplyConfig;
import cn.net.rjnetwork.xianyu.manager.rule.service.RuleService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConversationTakeoverServiceTest {

    private ConversationTakeoverMapper mapper;
    private RuleService ruleService;
    private ConversationTakeoverService service;
    private XianyuAutoReplyConfig config;

    @BeforeEach
    void setUp() {
        mapper = mock(ConversationTakeoverMapper.class);
        ruleService = mock(RuleService.class);
        service = new ConversationTakeoverService(mapper);
        ReflectionTestUtils.setField(service, "ruleService", ruleService);

        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), ConversationTakeover.class);
        config = new XianyuAutoReplyConfig();
        config.setManualTakeoverEnabled(true);
        config.setManualTakeoverScope("AI_ONLY");
        config.setManualTakeoverMinutes(30);
        when(ruleService.getAutoReplyConfig(9L)).thenReturn(config);
    }

    @Test
    void manualSendMarksTakeoverAndAiOnlyScopeIsReturned() {
        service.markTakeover(9L, "cid-1");

        assertEquals(ConversationTakeoverService.SCOPE_AI_ONLY, service.pausedScope(9L, "cid-1"));
        org.mockito.Mockito.verify(mapper).insert(any(ConversationTakeover.class));
    }

    @Test
    void disabledConfigReleasesImmediately() {
        when(mapper.selectOne(any())).thenReturn(row(LocalDateTime.now().plusMinutes(10)));

        assertEquals(ConversationTakeoverService.SCOPE_AI_ONLY, service.pausedScope(9L, "cid-1"));
        config.setManualTakeoverEnabled(false);
        assertNull(service.pausedScope(9L, "cid-1"));
    }

    @Test
    void expiredTakeoverIsNotPaused() {
        when(mapper.selectOne(any())).thenReturn(row(LocalDateTime.now().minusSeconds(1)));

        assertNull(service.pausedScope(9L, "cid-1"));
    }

    private ConversationTakeover row(LocalDateTime pauseUntil) {
        ConversationTakeover row = new ConversationTakeover();
        row.setAccountId(9L);
        row.setSessionId("cid-1");
        row.setPauseUntil(pauseUntil);
        return row;
    }
}
