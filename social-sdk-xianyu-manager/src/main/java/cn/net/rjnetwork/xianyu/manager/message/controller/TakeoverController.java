package cn.net.rjnetwork.xianyu.manager.message.controller;

import cn.net.rjnetwork.xianyu.manager.audit.annotation.Audit;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import cn.net.rjnetwork.xianyu.manager.message.model.ConversationTakeover;
import cn.net.rjnetwork.xianyu.manager.message.service.ConversationTakeoverService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 人工接管接口 —— 对齐 Ydisks-Xianyu-Helper「真人回复后暂停机器人自动回复」。
 * <p>接管开关/范围/时长本身随账号自动回复配置一起走 {@code /api/rules} 的配置读写；
 * 这里只提供「查看接管中的会话」与「手动解除接管」。</p>
 */
@RestController
@RequestMapping("/api/takeover")
public class TakeoverController {

    private final ConversationTakeoverService takeoverService;

    public TakeoverController(ConversationTakeoverService takeoverService) {
        this.takeoverService = takeoverService;
    }

    /** 列出某账号当前仍在人工接管（自动回复暂停）中的会话。 */
    @GetMapping("/paused")
    public ApiResponse<List<ConversationTakeover>> paused(@RequestParam(required = false) Long accountId) {
        return ApiResponse.ok(takeoverService.listPaused(accountId));
    }

    /** 手动解除某会话的接管，立即恢复自动回复。 */
    @PostMapping("/release")
    @Audit("解除人工接管")
    public ApiResponse<Void> release(@RequestBody Map<String, Object> body) {
        Object acc = body.get("accountId");
        Object sid = body.get("sessionId");
        if (acc == null || sid == null) {
            return ApiResponse.badRequest("accountId 与 sessionId 必填");
        }
        Long accountId;
        try {
            accountId = Long.valueOf(String.valueOf(acc));
        } catch (NumberFormatException e) {
            return ApiResponse.badRequest("accountId 非法");
        }
        takeoverService.release(accountId, String.valueOf(sid));
        return ApiResponse.ok(null);
    }
}
