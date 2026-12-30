package cn.net.rjnetwork.xianyu.manager.agent.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 外部 Agent 响应文本解析测试：覆盖 Dify / FastGPT / OpenAI / 自定义协议的常见返回形态。
 */
class AgentReplyClientTest {

    @Test
    void difyAnswerIsExtracted() {
        String body = "{\"event\":\"message\",\"answer\":\"在的，亲\",\"conversation_id\":\"c1\"}";
        assertEquals("在的，亲", AgentReplyClient.extractText(body, null));
    }

    @Test
    void openAICompatibleChoicesAreExtracted() {
        String body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"9.9包邮\"}}]}";
        assertEquals("9.9包邮", AgentReplyClient.extractText(body, null));
    }

    @Test
    void fastgptDataTextAnswerIsExtracted() {
        String body = "{\"data\":{\"textAnswer\":\"已为你保留库存\"},\"choices\":[]}";
        assertEquals("已为你保留库存", AgentReplyClient.extractText(body, "textAnswer"));
    }

    @Test
    void customConfiguredPathWins() {
        String body = "{\"result\":{\"ok\":true},\"replyText\":\"自定义话术\"}";
        assertEquals("自定义话术", AgentReplyClient.extractText(body, "replyText"));
    }

    @Test
    void unparseableStructuredBodyReturnsNull() {
        assertNull(AgentReplyClient.extractText("{\"code\":500,\"msg\":\"boom\"}", null));
    }
}
