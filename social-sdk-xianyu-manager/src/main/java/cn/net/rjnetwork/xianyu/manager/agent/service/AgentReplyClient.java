package cn.net.rjnetwork.xianyu.manager.agent.service;

import cn.net.rjnetwork.xianyu.manager.agent.model.XianyuAgentConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 外部 Agent 调用客户端：按协议构造请求并解析文本回复。
 * <p>失败一律返回 null 并由调用方回退 AI 客服/兜底话术，绝不抛异常打断消息链路。</p>
 */
@Service
public class AgentReplyClient {

    private static final Logger log = LoggerFactory.getLogger(AgentReplyClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEFAULT_PATHS = "answer,content,text,reply,message";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /**
     * @param sessionId 闲鱼会话 cid，用于维持 Agent 侧多轮上下文
     * @param buyerKey  买家标识，作为 Agent 的 user/external id
     * @return Agent 生成的文本；无结果或异常返回 null
     */
    public String reply(XianyuAgentConfig cfg, String question, String sessionId, String buyerKey) {
        if (cfg == null || cfg.getBaseUrl() == null || cfg.getBaseUrl().isBlank()) {
            return null;
        }
        try {
            String protocol = cfg.getProtocol() == null ? "CUSTOM" : cfg.getProtocol().toUpperCase();
            int timeout = cfg.getTimeoutMs() != null && cfg.getTimeoutMs() > 0 ? cfg.getTimeoutMs() : 20000;

            ObjectNode body = MAPPER.createObjectNode();
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "application/json");
            if (cfg.getApiKey() != null && !cfg.getApiKey().isBlank()) {
                headers.put("Authorization", "Bearer " + cfg.getApiKey());
            }
            String url;

            switch (protocol) {
                case "DIFY" -> {
                    url = trimSlash(cfg.getBaseUrl()) + "/chat-messages";
                    body.put("inputs", MAPPER.createObjectNode());
                    body.put("query", question == null ? "" : question);
                    body.put("response_mode", "blocking");
                    body.put("conversation_id", sessionId == null ? "" : sessionId);
                    body.put("user", buyerKey == null ? "xianyu" : buyerKey);
                }
                case "FASTGPT" -> {
                    url = trimSlash(cfg.getBaseUrl()) + "/api/v1/chat/completions";
                    ArrayNode msgs = body.putArray("messages");
                    ObjectNode m = msgs.addObject();
                    m.put("role", "user");
                    m.put("content", question == null ? "" : question);
                    body.put("stream", false);
                    body.put("detail", false);
                    if (sessionId != null) body.put("sessionId", sessionId);
                }
                case "OPENAI" -> {
                    url = trimSlash(cfg.getBaseUrl()) + "/chat/completions";
                    body.put("model", cfg.getAppId() == null || cfg.getAppId().isBlank()
                            ? "gpt-3.5-turbo" : cfg.getAppId());
                    body.put("stream", false);
                    ArrayNode msgs = body.putArray("messages");
                    ObjectNode m = msgs.addObject();
                    m.put("role", "user");
                    m.put("content", question == null ? "" : question);
                }
                default -> {
                    url = cfg.getBaseUrl();
                    body.put("query", question == null ? "" : question);
                    body.put("content", question == null ? "" : question);
                    body.put("sessionId", sessionId == null ? "" : sessionId);
                    body.put("buyerId", buyerKey == null ? "" : buyerKey);
                }
            }

            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(timeout))
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)));
            headers.forEach(rb::header);

            HttpResponse<String> resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("[Agent] {} 非 2xx 响应 status={} body={}", cfg.getName(), resp.statusCode(),
                        abbrev(resp.body()));
                return null;
            }
            String text = extractText(resp.body(), cfg.getResponsePaths());
            if (text == null || text.isBlank()) {
                log.warn("[Agent] {} 响应无可解析文本 body={}", cfg.getName(), abbrev(resp.body()));
                return null;
            }
            log.info("[Agent] {} 命中回复 len={}", cfg.getName(), text.length());
            return text.trim();
        } catch (Exception e) {
            log.warn("[Agent] {} 调用失败: {}", cfg.getName(), e.getMessage());
            return null;
        }
    }

    /** 按候选路径依次取文本；支持一层嵌套常见位置（data.x / choices[0].message.content）。 */
    static String extractText(String rawBody, String responsePaths) {
        if (rawBody == null || rawBody.isBlank()) return null;
        try {
            JsonNode root = MAPPER.readTree(rawBody);
            String paths = (responsePaths == null || responsePaths.isBlank()) ? DEFAULT_PATHS : responsePaths;
            for (String p : paths.split(",")) {
                String key = p.trim();
                if (key.isEmpty()) continue;
                JsonNode n = root.path(key);
                if (n.isValueNode() && !n.asText().isBlank()) return n.asText();
                JsonNode d = root.path("data").path(key);
                if (d.isValueNode() && !d.asText().isBlank()) return d.asText();
            }
            JsonNode choice = root.path("choices").path(0).path("message").path("content");
            if (choice.isValueNode() && !choice.asText().isBlank()) return choice.asText();
            JsonNode msg = root.path("message").path("content");
            if (msg.isValueNode() && !msg.asText().isBlank()) return msg.asText();
            JsonNode obj = root.path("data").path("text");
            if (obj.isValueNode() && !obj.asText().isBlank()) return obj.asText();
            return null;
        } catch (Exception e) {
            return rawBody.trim().startsWith("{") ? null : rawBody.trim();
        }
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String abbrev(String s) {
        if (s == null) return "null";
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
