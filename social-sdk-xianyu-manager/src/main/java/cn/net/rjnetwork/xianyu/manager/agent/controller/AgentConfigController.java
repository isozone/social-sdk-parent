package cn.net.rjnetwork.xianyu.manager.agent.controller;

import cn.net.rjnetwork.xianyu.manager.agent.model.XianyuAgentConfig;
import cn.net.rjnetwork.xianyu.manager.agent.service.AgentConfigService;
import cn.net.rjnetwork.xianyu.manager.agent.service.AgentReplyClient;
import cn.net.rjnetwork.xianyu.manager.audit.annotation.Audit;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 外部 Agent 回复配置（对齐 Ydisks-Xianyu-Helper 的 Agent 回复协议：Dify / FastGPT / OpenAI 兼容 / 自定义 HTTP）。
 */
@RestController
@RequestMapping("/api/agents")
public class AgentConfigController {

    private final AgentConfigService service;
    private final AgentReplyClient client;

    public AgentConfigController(AgentConfigService service, AgentReplyClient client) {
        this.service = service;
        this.client = client;
    }

    @GetMapping
    public ApiResponse<List<XianyuAgentConfig>> list(@RequestParam(required = false) Long accountId) {
        return ApiResponse.ok(service.list(accountId));
    }

    @Audit("保存Agent配置")
    @PostMapping
    public ApiResponse<XianyuAgentConfig> save(@RequestBody XianyuAgentConfig form) {
        return ApiResponse.ok(service.save(form));
    }

    @Audit("删除Agent配置")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }

    /** 连通性自检：真实调用一次外部 Agent 并回显其文本回复。 */
    @GetMapping("/{id}/test")
    public ApiResponse<String> test(@PathVariable Long id, @RequestParam(required = false) String question) {
        return ApiResponse.ok(service.test(id, question, client));
    }
}
