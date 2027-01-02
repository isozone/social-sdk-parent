package cn.net.rjnetwork.xianyu.manager.message.service;

import cn.net.rjnetwork.xianyu.api.XianyuImAccsClient;
import cn.net.rjnetwork.xianyu.api.XianyuMtopApiClient;
import cn.net.rjnetwork.xianyu.api.XianyuMessageApiService;
import cn.net.rjnetwork.xianyu.api.XianyuProfileApiService;
import cn.net.rjnetwork.xianyu.captcha.service.XianyuCaptchaSolver;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.audit.model.AuditLog;
import cn.net.rjnetwork.xianyu.manager.audit.service.AuditService;
import cn.net.rjnetwork.xianyu.manager.circuit.RiskControlProtector;
import cn.net.rjnetwork.xianyu.manager.message.dto.MessageSendRequest;
import cn.net.rjnetwork.xianyu.manager.message.mapper.MessageMapper;
import cn.net.rjnetwork.xianyu.manager.message.model.XianyuMessage;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import cn.net.rjnetwork.xianyu.manager.rule.service.RuleService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class MessageService {

    private static final Logger log = LoggerFactory.getLogger(MessageService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final MessageMapper messageMapper;
    private final RuleService ruleService;
    private final ApplicationEventPublisher eventPublisher;
    private final AccountMapper accountMapper;
    private final XianyuCaptchaSolver captchaSolver;
    private final Map<Long, ReentrantLock> accountSyncLocks = new ConcurrentHashMap<>();
    private final Map<Long, XianyuMessageApiService> accountMessageApis = new ConcurrentHashMap<>();
    private final Map<Long, String> accountCookieFingerprints = new ConcurrentHashMap<>();
    /** 账号 selfUserId 内存缓存：避免每次 normalizeDirections 都 selectById + 远程拉 userId */
    private final Map<Long, String> selfUserIdCache = new ConcurrentHashMap<>();
    /** 已自动回复过的 msgId 集合（幂等去重，避免 WSS 推送 + 轮询同步两条路径重复触发同一消息的自动回复） */
    private final java.util.Set<String> autoRepliedMsgIds = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    /** 账号服务 — 用于风控触发时按账号启动独占 Chrome 容器（per-account CDP 端点）。 */
    private AccountService accountService;
    /** 审计服务 — 记录滑块验证失败事件到 audit_log 表。 */
    private final AuditService auditService;
    /** 风控暂停保护（BOT-A6）—— 识别风控码后暂停账号 + 写 risk_log。可选注入避免循环依赖。 */
    private RiskControlProtector riskControlProtector;
    /**
     * 虚拟发货主链路（A8）。@Lazy 避循环依赖：AutoShipService 已注入本 MessageService，
     * 本服务反向回写送达 ack（markShipSuccessByMessageId）必须走 Lazy 代理。
     */
    private cn.net.rjnetwork.xianyu.manager.virtual.service.AutoShipService autoShipService;
    @org.springframework.beans.factory.annotation.Autowired
    private cn.net.rjnetwork.xianyu.manager.sdk.XianyuMtopClientFactory xianyuMtopClientFactory;

    /** AI 自动回复专用线程池（与消息同步池隔离，AI 调用慢不挤占同步线程） */
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.beans.factory.annotation.Qualifier(cn.net.rjnetwork.xianyu.manager.config.AsyncConfig.AUTO_REPLY_EXECUTOR)
    private java.util.concurrent.Executor autoReplyExecutor;

    public MessageService(MessageMapper messageMapper, RuleService ruleService,
                          ApplicationEventPublisher eventPublisher, AccountMapper accountMapper,
                          XianyuCaptchaSolver captchaSolver, AuditService auditService) {
        this.messageMapper = messageMapper;
        this.ruleService = ruleService;
        this.eventPublisher = eventPublisher;
        this.accountMapper = accountMapper;
        this.captchaSolver = captchaSolver;
        this.auditService = auditService;
    }

    /** Spring 注入 AccountService（可选，避免启动期循环依赖）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAccountService(AccountService accountService) {
        this.accountService = accountService;
    }

    /** Spring 注入 RiskControlProtector（可选，避免启动期循环依赖）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRiskControlProtector(RiskControlProtector riskControlProtector) {
        this.riskControlProtector = riskControlProtector;
    }

    /** AI 客服引擎（可选注入）：规则未命中时按账号策略 AUTO 模式自动接管回复（闭环兜底）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.net.rjnetwork.xianyu.manager.cs.engine.AiCsEngine aiCsEngine;

    /** 人工接管服务（可选注入）：真人回复后按配置暂停该会话自动回复（对齐 Ydisks-Xianyu-Helper）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private ConversationTakeoverService conversationTakeoverService;

    /** 商品分组服务（可选注入）：按会话商品定位分组级回复策略与 Agent 绑定。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private cn.net.rjnetwork.xianyu.manager.product.service.ProductGroupService productGroupService;

    /** 外部 Agent 配置与客户端（可选注入）：关键词未命中时优先转外部 Agent。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private cn.net.rjnetwork.xianyu.manager.agent.service.AgentConfigService agentConfigService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.net.rjnetwork.xianyu.manager.agent.service.AgentReplyClient agentReplyClient;

    /** Spring 注入 AutoShipService（@Lazy 避启动期循环依赖：AutoShipService 已注入本 MessageService）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAutoShipService(@org.springframework.context.annotation.Lazy
                                    cn.net.rjnetwork.xianyu.manager.virtual.service.AutoShipService autoShipService) {
        this.autoShipService = autoShipService;
    }

    /** 商品专属回复服务（BOT-D1）：发送成功后记录 useCount，保证统计只反映实际使用。可选注入避免循环依赖。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.net.rjnetwork.xianyu.manager.product.reply.service.ItemReplyService itemReplyService;

    /** 返回会话摘要：sessionId、对方昵称、头像、最后消息时间、未读数（从缓存的 session 列表补） */
    public List<Map<String, Object>> listSessionSummaries(Long accountId) {
        // 先从本地库按 account 维度统计会话信息
        List<String> sessionIds = messageMapper.selectDistinctSessions(accountId);
        if (sessionIds == null || sessionIds.isEmpty()) return new ArrayList<>();

        List<Map<String, Object>> summaries = new ArrayList<>();
        for (String sid : sessionIds) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sessionId", sid);

            // 取该会话最新一条消息作为“最后消息”。
            // 关键：用 selectLatestBySession（ORDER BY message_time DESC, id DESC LIMIT 1），
            // 而不是 selectBySession(..., 1) —— 后者外层会再排一次 ASC，且当多条消息同一秒时
            // 仅按 message_time DESC 取 LIMIT 1 可能取到中间一条，导致会话列表显示错误摘要。
            XianyuMessage last = messageMapper.selectLatestBySession(accountId, sid);
            if (last != null) {
                row.put("lastContent", last.getContent());
                row.put("contentType", last.getMsgType() != null ? last.getMsgType() : "TEXT");
                row.put("lastTime", last.getMessageTime() != null ? last.getMessageTime().toString() : null);
                row.put("direction", last.getDirection());
            }

            // 会话标题必须取“对方”信息：按 senderId 排除当前账号自己。
            // 历史库里曾有 direction 全写成 INCOMING 的数据，不能再依赖 direction='INCOMING' 判断对方，
            // 因此废弃 selectLatestIncoming 兜底，统一用 selectLatestPeerMessage。
            String selfUserId = extractSelfUserId(accountId);
            XianyuMessage peerMsg = messageMapper.selectLatestPeerMessage(
                    accountId, sid, stripGoofishSuffix(selfUserId), ensureGoofishSuffix(selfUserId));
            String peer = peerMsg != null ? peerMsg.getSenderName() : null;
            String peerId = peerMsg != null ? peerMsg.getSenderId() : null;
            String peerAvatar = peerMsg != null ? peerMsg.getSenderAvatar() : null;
            if (peer == null || peer.isBlank()) peer = peerId != null ? peerId : "未知";
            row.put("counterpartyName", peer);
            row.put("counterpartyId", peerId);
            row.put("counterpartyAvatar", peerAvatar);
            summaries.add(row);
        }
        return summaries;
    }

    public List<XianyuMessage> getHistory(Long accountId, String sessionId, int limit) {
        return normalizeDirections(accountId, messageMapper.selectBySession(accountId, sessionId, limit));
    }

    public XianyuMessage getById(Long id) {
        return messageMapper.selectById(id);
    }

    /** 如果本会话没有本地历史，主动通过 IM 长连接拉取并合并入库 */
    public void pullHistoryIfEmpty(Long accountId, String sessionId, int limit) {
        try {
            XianyuAccount acc = accountMapper.selectById(accountId);
            if (acc == null || acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) return;
            List<XianyuMessage> local = messageMapper.selectBySession(accountId, sessionId, 1);
            if (local != null && !local.isEmpty()) return;
            pullHistoryInternal(acc, sessionId, limit, true);
        } catch (Exception e) {
            log.warn("[MESSAGE] pullHistoryIfEmpty failed: accountId={}, sessionId={}", accountId, sessionId, e);
        }
    }

    /**
     * 实时监听定时任务 — 每 30 秒按账号拉新增消息推入本地
     * <p>这是「实时监听」的核心：定时轮询所有活跃账号的最新会话，
     * saveIncomingFromLwp 按 msgId 去重，已有消息不重复插，所以每次只增量存新消息。
     * saveIncomingFromLwp 第 447 行有「eventPublisher.publishEvent(NEW_MESSAGE)」，
     * 新消息会触发 NotifyEvent，实时推送给 AI 自动回复 / WebSocket 广播。</p>
     *
     * <p>「实时」= 30 秒粒度的轮询实时，不是 WSS 长连接推送实时。
     * 闲鱼 LWP frame 拉消息比 WSS 推送更稳定（不依赖长连接保活），30s 延迟可接受。
     * 若后续要秒级实时，可改用 {@link XianyuImAccsClient#addPushListener} 监听推送帧。</p>
     */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 30000)
    public void pullAllAccountsScheduled() {
        syncAllAccounts();
    }

    /** 一次性从 API 拉取所有账号的最新会话 + 历史，供调试按钮调用 */
    public void syncAllAccounts() {
        List<XianyuAccount> accounts;
        try {
            accounts = accountMapper.selectList(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<XianyuAccount>()
                            .ne(XianyuAccount::getStatus, "DISABLED"));
        } catch (Exception e) {
            return;
        }
        for (XianyuAccount acc : accounts) {
            if (acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) continue;
            try {
                pullMessages(acc, false, false);
            } catch (Exception e) {
                log.warn("[MESSAGE] syncAllAccounts failed for account {}: {}", acc.getId(), e.getMessage());
            }
        }
    }

    /**
     * 单账号手动同步消息 — 真调闲鱼按 accountId 拉最新会话推入本地
     * <p>供 MessageController.syncByAccount 调，前端「手动同步」按钮触发，
     * 比 syncAllAccounts（全账号循环）更轻量，专拉一个账号。</p>
     */
    public void syncSingleAccount(Long accountId) {
        XianyuAccount acc;
        try {
            acc = accountMapper.selectById(accountId);
        } catch (Exception e) {
            throw new IllegalArgumentException("Account not found: " + accountId);
        }
        if (acc == null) {
            throw new IllegalArgumentException("Account not found: " + accountId);
        }
        if (acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + accountId);
        }
        try {
            // 手动同步允许自动过滑块：若当前 imCookie 仍有效则直接成功；
            // 若被 punish 拦截，pullHistoryInternal 会调 solveCaptchaAndRetry 自动刷新 IM cookie 并重试。
            // 之前「已有 imCookie 就 allowCaptcha=false」会让滑块失效场景直接放弃，用户被迫手动重过验证。
            boolean ok = pullMessages(acc, true, true);
            if (!ok) {
                throw new IllegalStateException("IM 同步失败：可能仍被风控拦截或滑块自动解题失败，请完成滑块验证后重试");
            }
        } catch (Exception e) {
            log.warn("[MESSAGE] syncSingleAccount failed for account {}: {}", accountId, e.getMessage());
            throw new IllegalStateException("Sync failed: " + e.getMessage(), e);
        }
    }

    /**
     * 按账号拉本地已同步的消息列表 — 前端消息页面渲染用
     * <p>不再只按 sessionId 拉单会话，而是按 accountId 拉该账号所有消息，
     * 前端按 sessionId 二次分组渲染会话卡片，每个账号一个 tab。
     * 按 messageTime 倒序排（最新消息在前），limit 控制返回条数。</p>
     */
    public List<XianyuMessage> listByAccount(Long accountId, int limit) {
        if (limit <= 0 || limit > 500) limit = 100;
        LambdaQueryWrapper<XianyuMessage> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(XianyuMessage::getAccountId, accountId)
               .orderByDesc(XianyuMessage::getMessageTime)
               .last("LIMIT " + limit);
        return normalizeDirections(accountId, messageMapper.selectList(wrapper));
    }

    /** 定时任务：每 30 秒拉取一次所有活跃账号的消息 */
    @PostConstruct
    public void init() {
        // 无需额外初始化
    }

    /**
     * 轮询方式拉取消息。
     * 先通过 WSS 获取会话列表，再逐条拉历史消息。
     */
    public boolean pullMessages(XianyuAccount acc) throws Exception {
        return pullMessages(acc, true, true);
    }

    private boolean pullMessages(XianyuAccount acc, boolean waitForLock, boolean allowCaptcha) throws Exception {
        ReentrantLock lock = accountSyncLocks.computeIfAbsent(acc.getId(), id -> new ReentrantLock());
        boolean locked;
        if (waitForLock) {
            lock.lock();
            locked = true;
        } else {
            locked = lock.tryLock();
        }
        if (!locked) {
            log.info("[MESSAGE] account {} sync already running, skip scheduled pull", acc.getId());
            return true;
        }
        try {
            return pullMessagesLocked(acc, allowCaptcha);
        } finally {
            lock.unlock();
        }
    }

    private boolean pullMessagesLocked(XianyuAccount acc, boolean allowCaptcha) throws Exception {
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(acc);
        // 传递 IM/滑块验证 cookie（x5sec 等），与登录 cookie 合并用于 IM 连接
        if (acc.getImCookieHeader() != null && !acc.getImCookieHeader().isBlank()) {
            mtopClient.setImCookieHeader(acc.getImCookieHeader());
        }

        // 先拿 IM accessToken / 建立长连接，才能拉真实历史
        boolean ok = pullHistoryInternal(acc, null, 50, allowCaptcha);

        // mtop.taobao.idlemessage.pc.session.sync 当前返回 FAIL_SYS_API_NOT_FOUNDED，
        // 会话与历史统一走 IM WSS /r/Conversation/listNewestPagination + /r/MessageManager/listUserMessages。
        return ok;
    }

    /**
     * 给 IM WSS 长连接挂推送监听器，让实时帧（新消息/会话变更）直接落库。
     * <p>闲鱼 IM 推送帧的 lwp 路径主要几类：</p>
     * <ul>
     *   <li>{@code /r/MessageManager/push} 或类似：新消息推送，body.userMessageModels 是消息列表</li>
     *   <li>{@code /r/Conversation/notify} 或 {@code /r/Conversation/change}：会话变更</li>
     *   <li>{@code /r/SyncStatus/notify}：增量同步通知，含新消息/会话变更</li>
     * </ul>
     * <p>监听器做兜底：把所有疑似包含消息数组的推送帧走 saveIncomingFromLwp 落库，
     * 已有 msgId 会被去重，所以重复推送无害。</p>
     *
     * @param accountId 当前账号 id
     * @param accsClient IM 长连接客户端
     */
    private XianyuMessageApiService getMessageApiForAccount(XianyuAccount acc, XianyuMtopApiClient mtopClient) {
        String fingerprint = cookieFingerprint(acc);
        String oldFingerprint = accountCookieFingerprints.get(acc.getId());
        XianyuMessageApiService existing = accountMessageApis.get(acc.getId());
        if (existing != null && fingerprint.equals(oldFingerprint)) {
            return existing;
        }
        closeMessageApi(acc.getId(), existing);
        XianyuMessageApiService created = new XianyuMessageApiService(mtopClient);
        accountMessageApis.put(acc.getId(), created);
        accountCookieFingerprints.put(acc.getId(), fingerprint);
        return created;
    }

    private String cookieFingerprint(XianyuAccount acc) {
        String loginCookie = acc.getCookieHeader() != null ? acc.getCookieHeader() : "";
        String imCookie = acc.getImCookieHeader() != null ? acc.getImCookieHeader() : "";
        // SHA-256 而非 hashCode：32 位 hashCode 对长 cookie 碰撞会导致
        // 账号 B 复用账号 A 的 IM 客户端（发消息/拉历史全走 A 的登录态）
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((loginCookie + "\n" + imCookie).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            // JVM 必带 SHA-256，理论不可达；退化为明文等值比较
            return loginCookie + "\n" + imCookie;
        }
    }

    private void closeMessageApi(Long accountId, XianyuMessageApiService msgApi) {
        if (msgApi == null) return;
        try {
            msgApi.closeAccsClient();
        } catch (Exception e) {
            log.debug("[MESSAGE] close old IM client failed for account {}: {}", accountId, e.getMessage());
        }
    }

    @PreDestroy
    public void destroy() {
        for (Map.Entry<Long, XianyuMessageApiService> entry : accountMessageApis.entrySet()) {
            closeMessageApi(entry.getKey(), entry.getValue());
        }
        accountMessageApis.clear();
        accountCookieFingerprints.clear();
    }

    private void registerPushListener(Long accountId, XianyuImAccsClient accsClient) {
        final String listenerKey = "msg-sync-" + accountId;
        // 先移除旧监听器，避免账号切换时重复挂监听
        accsClient.removePushListener(listenerKey);
        accsClient.addPushListener(listenerKey, frame -> {
            try {
                // ① 发货送达回执匹配：帧 headers.mid 与本地 SENT_PENDING_ACK task.messageId 同即送达成功
                // sendByReceiverScope 服务端回执帧带原 mid（XianyuImAccsClient.handleFrame 会把无 pending 匹配的帧推给所有 listener）
                String ackMid = frame.path("headers").path("mid").asText("");
                if (!ackMid.isBlank() && autoShipService != null) {
                    try {
                        autoShipService.markShipSuccessByMessageId(ackMid);
                    } catch (Exception ae) {
                        log.warn("[MESSAGE] markShipSuccessByMessageId failed mid={} err={}", ackMid, ae.getMessage());
                    }
                }

                JsonNode body = frame.path("body");
                if (body.isMissingNode() || body.isNull()) return;

                // 兼容多种推送结构：直接数组 / {userMessageModels:[...]} / {messages:[...]}
                List<JsonNode> messages = extractArrayNodes(body,
                        "userMessageModels", "messages", "messageList", "userMessages", "list");
                if (messages.isEmpty()) return;

                int saved = 0;
                for (JsonNode msg : messages) {
                    try {
                        saveIncomingFromLwp(accountId, msg, "");
                        saved++;
                    } catch (Exception me) {
                        log.warn("[MESSAGE] push-listener save failed: {}", me.getMessage());
                    }
                }
                if (saved > 0) {
                    log.info("[MESSAGE] push-listener saved {} new messages for account {}", saved, accountId);
                }
            } catch (Exception e) {
                log.warn("[MESSAGE] push-listener parse failed: {}", e.getMessage());
            }
        });
    }

    /** 通过 IM 长连接拉取指定会话或全量历史 */
    private boolean pullHistoryInternal(XianyuAccount acc, String targetCid, int limit, boolean allowCaptcha) throws Exception {
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(acc);
        if (acc.getImCookieHeader() != null && !acc.getImCookieHeader().isBlank()) {
            mtopClient.setImCookieHeader(acc.getImCookieHeader());
        }
        XianyuMessageApiService msgApi = getMessageApiForAccount(acc, mtopClient);

        try {
            if (targetCid != null && !targetCid.isEmpty()) {
                // 单会话拉取
                JsonNode historyData = msgApi.getMessageHistory(normalizeCid(targetCid), Math.max(1, limit));
                if (isLwpError(historyData)) return false;
                saveMessagesFromHistoryResponse(acc.getId(), historyData, normalizeCid(targetCid));
                return true;
            }

            // 全量拉取：先获取会话列表，再逐条拉历史
            JsonNode convList = msgApi.getConversationList(limit > 0 ? limit : 50);
            if (convList == null) {
                log.warn("[MESSAGE] getConversationList returned null");
                return false;
            }
            if (isLwpError(convList)) {
                log.warn("[MESSAGE] conversation list lwp error, resp={}", truncate(convList.toString(), 2000));
                if (isRiskControlText(convList.toString())) {
                    return allowCaptcha && solveCaptchaAndRetry(acc, mtopClient, convList.toString());
                }
                return false;
            }
            List<JsonNode> conversations = extractArrayNodes(convList, "userConvs", "conversations", "conversationList", "sessions", "list");
            if (conversations.isEmpty()) {
                log.info("[MESSAGE] conversation list empty, keys={}, resp={}", fieldNames(convList), truncate(convList.toString(), 2000));
                return true;
            }
            log.info("[MESSAGE] found {} conversations", conversations.size());

            int historySuccess = 0;
            int historyFailure = 0;
            for (JsonNode conv : conversations) {
                String cid = extractConversationId(conv);
                if (cid.isEmpty()) {
                    log.warn("[MESSAGE] cannot find cid from conv: {}", truncate(conv.toString(), 1000));
                    historyFailure++;
                    continue;
                }
                try {
                    String normalizedCid = normalizeCid(cid);
                    // 从会话列表 reminderUrl 提取 itemId，回填该会话最新消息的 biz_item_id，
                    // 打通咨询阶段商品上下文（RuleService.resolveProductContext 路径 1.5）
                    String convItemId = extractItemIdFromConversation(conv);
                    if (convItemId != null) {
                        try {
                            XianyuMessage last = messageMapper.selectLatestBySession(acc.getId(), normalizedCid);
                            if (last != null && (last.getBizItemId() == null || last.getBizItemId().isBlank())) {
                                last.setBizItemId(convItemId);
                                messageMapper.updateById(last);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    // 已知空会话在 TTL 内不再重复拉取
                    Long emptyUntil = emptyHistoryCids.get(normalizedCid);
                    if (emptyUntil != null) {
                        if (emptyUntil > System.currentTimeMillis()) {
                            continue;
                        }
                        emptyHistoryCids.remove(normalizedCid);
                    }
                    JsonNode historyData;
                    try {
                        historyData = msgApi.getMessageHistory(normalizedCid, 20);
                    } catch (Exception first) {
                        // 单帧超时多为 WSS 抖动，重试一次避免漏拉该会话历史；
                        // 风控等其他异常直接抛出，交给外层统一处理
                        String msg = first.getMessage();
                        if (msg == null || !msg.contains("IM WSS frame timeout")) {
                            throw first;
                        }
                        log.debug("[MESSAGE] retry history once after WSS frame timeout, cid={}", normalizedCid);
                        historyData = msgApi.getMessageHistory(normalizedCid, 20);
                    }
                    if (isLwpError(historyData)) {
                        log.warn("[MESSAGE] history lwp error for cid={}, resp={}", cid, truncate(String.valueOf(historyData), 1000));
                        historyFailure++;
                        continue;
                    }
                    saveMessagesFromHistoryResponse(acc.getId(), historyData, normalizedCid);
                    historySuccess++;
                } catch (Exception e) {
                    historyFailure++;
                    log.warn("[MESSAGE] failed to pull history for cid={}: {}", cid, e.getMessage());
                }
            }
            if (historySuccess == 0 && historyFailure > 0) {
                log.warn("[MESSAGE] all conversation histories failed, conversations={}", conversations.size());
                return false;
            }

            // 历史拉完后挂 pushListener，让 WSS 实时推送帧直接落库（图片/视频/文本/语音）
            // 注意：getAccsClient() 内部会调 ensureAccs()，复用同一条已建立的长连接
            try {
                XianyuImAccsClient accsClient = msgApi.getAccsClient();
                if (accsClient != null) {
                    registerPushListener(acc.getId(), accsClient);
                }
            } catch (Exception pe) {
                log.warn("[MESSAGE] registerPushListener failed for account {}: {}", acc.getId(), pe.getMessage());
            }

            return true;
        } catch (Exception e) {
            log.warn("[MESSAGE] full history pull failed for account {}: {}", acc.getId(), e.getMessage());
            
            // 检测风控并自动解决（统一复用 RiskControlProtector 的风控/过载判定，避免重复正则）
            String errorMessage = e.getMessage();
            boolean isRisk = riskControlProtector != null
                    && riskControlProtector.isRiskControlTriggered(errorMessage);
            boolean isOverload = riskControlProtector != null
                    && riskControlProtector.isServerOverload(errorMessage);
            boolean captchaOrToken = errorMessage != null && (errorMessage.contains("captcha")
                    || errorMessage.contains("FAIL_SYS_TOKEN_EXPIRED")
                    || errorMessage.contains("FAIL_SYS_TOKEN_EMPTY")
                    || errorMessage.contains("FAIL_SYS_ILLEGAL_REQUEST"));
            if (isRisk || isOverload || captchaOrToken) {
                // BOT-A6 风控暂停保护：识别风控码后暂停账号 + 写 risk_log
                // （内部已做过载短路 + 登录态二次复核，健康账号不会被误冻）
                if (riskControlProtector != null) {
                    try {
                        riskControlProtector.handleRiskControl(acc.getId(), "MESSAGE_SYNC",
                                extractRiskCode(errorMessage), errorMessage);
                    } catch (Exception rce) {
                        log.warn("[MESSAGE] BOT-A6 风控暂停保护调用失败（非致命）: {}", rce.getMessage());
                    }
                }
                if (!allowCaptcha) {
                    log.info("[MESSAGE] risk control detected during scheduled pull, skip captcha solving for account {}", acc.getId());
                    return false;
                }
                log.warn("[MESSAGE] Risk control detected! Attempting automatic slider captcha...");
                return solveCaptchaAndRetry(acc, mtopClient, errorMessage);
            }
            return false;
        }
    }

    /**
     * 自动解决滑块验证码并刷新 cookie
     */
    private boolean solveCaptchaAndRetry(XianyuAccount acc, XianyuMtopApiClient mtopClient, String exceptionMessage) {
        try {
            // 风控信息可能出现在：1.MTOP lastErrorResponse；2.当前异常消息本身（LWP/WebSocket层）
            String rawError = mtopClient.getLastErrorResponse();
            if (rawError == null || rawError.isEmpty()) {
                rawError = "";
            }
            if (exceptionMessage != null && !exceptionMessage.isBlank()) {
                rawError = rawError.isBlank() ? exceptionMessage : rawError + "\n" + exceptionMessage;
            }

            log.info("[CDP-AUTH] Raw error: {}", truncate(rawError, 800));

            // 从 JSON data.url 提取，也支持从异常消息里的明文 JSON 串正则提取
            String url = extractPunishUrlFromRaw(rawError);

            // token 过期 / 非法请求：pc.login.token 可能只返回 FAIL_SYS_TOKEN_EXOIRED 而
            // 不带 punish URL（data 为空）。此时仍需回到 IM 页刷新 x5sec，不能直接放弃。
            boolean tokenExpiredTrigger = rawError.contains("FAIL_SYS_TOKEN_EXOIRED")
                    || rawError.contains("FAIL_SYS_TOKEN_EMPTY")
                    || rawError.contains("FAIL_SYS_ILLEGAL_REQUEST");

            if ((url == null || url.isEmpty()) && !tokenExpiredTrigger) {
                log.warn("[MESSAGE] No punish URL found in error");
                return false;
            }

            if (url != null && !url.isEmpty()) {
                log.info("[CDP-AUTH] Punish URL: {}", truncate(url, 250));
            } else {
                log.info("[CDP-AUTH] Token expired without punish URL, will refresh via IM page");
            }
            publishCaptchaRequired(acc, url, rawError);
            // 风控触发时，按账号启动（或复用）独占 Chrome 容器，并把它返回的 CDP 端点传给 captchaSolver，
            // 避免 captchaSolver 写死连全局单点 127.0.0.1:9222（用户没手动开 Chrome 时连不上）。
            String accountCdpEndpoint = ensureAccountCdpEndpoint(acc);
            // 把账号登录 cookie + IM cookie 一并传给 solver，让它在导航到 goofish.com/im 之前
            // 通过 CDP Network.setCookies 注入到 Chrome 容器，解决空白 profile 没登录态的问题。
            cn.net.rjnetwork.xianyu.captcha.model.CaptchaResult result = captchaSolver.solve(
                    url, accountCdpEndpoint, resolveChromeSeed(acc), acc.getCookieHeader(), acc.getImCookieHeader());

            // 登录态失效：注入登录 cookie 后 IM 页仍跳到登录页，说明账号登录 cookie 已过期。
            // 此时滑块过了也进不了消息页，推送 ACCOUNT_COOKIE_EXPIRED 通知，让用户在网页端重新登录。
            if (result.isLoginExpired()) {
                log.error("[MESSAGE] Account {} login cookie expired, IM page redirected to login", acc.getId());
                auditCaptchaFailure(acc, "滑块验证-登录过期", "登录态失效，IM 页重定向到登录页，需重新扫码登录");
                publishLoginExpired(acc);
                return false;
            }

            if (result.isSuccess()) {
                log.info("[MESSAGE] Slider captcha solved successfully!");

                // 重要：滑块验证获取的 cookie（x5sec 等）是 IM 专用，不能覆盖登录 cookie！
                // 必须存到 imCookieHeader 字段，与登录 cookie 分开管理
                acc.setImCookieHeader(result.getNewCookie());
                accountMapper.updateById(acc);
                log.info("[MESSAGE] Saved IM cookie (x5sec etc.) to imCookieHeader, login cookie preserved. imCookie={}",
                        truncate(result.getNewCookie(), 200));

                // 重新同步消息：已拿到新的 IM cookie 后只验证消息链路，不要在重试失败时再次打开验证码页，避免循环拉起滑块。
                log.info("[MESSAGE] Retrying message sync with new IM cookie (captcha disabled for retry)...");
                return pullMessages(acc, true, false);

            } else {
                log.error("[MESSAGE] Slider captcha failed: {}", result.getError());
                auditCaptchaFailure(acc, "滑块验证失败", result.getError());
                return false;
            }
        } catch (Exception e) {
            log.error("[MESSAGE] Failed to solve captcha and retry: {}", e.getMessage(), e);
            auditCaptchaFailure(acc, "滑块验证异常", e.getMessage());
            return false;
        }
    }

    /**
     * 发送场景专用：解决滑块验证码并刷新 IM cookie，但不重试拉消息（与 solveCaptchaAndRetry 区别在此）。
     * <p>调用链：sendMessage → ensureAccs/connect 抛 IllegalStateException(含 punish URL)
     * → 抽 punish URL → captchaSolver.solve → 拿到 x5sec cookie 写入 imCookieHeader
     * → 上层 sendMessage 重试发送。</p>
     *
     * @param rawError 含 punish URL 的原始错误文本（IllegalStateException.getMessage()）
     * @return true=滑块已解决、IM cookie 已刷新，可重试发送；false=无法解决
     */
    private boolean solveCaptchaForSend(XianyuAccount acc, String rawError) {
        try {
            if (rawError == null || rawError.isBlank()) return false;
            log.info("[CDP-AUTH] sendMessage risk control, raw error: {}", truncate(rawError, 800));

            String url = extractPunishUrlFromRaw(rawError);

            // token 过期 / 非法请求同样需要走 IM 页刷新 x5sec
            boolean tokenExpiredTrigger = rawError.contains("FAIL_SYS_TOKEN_EXOIRED")
                    || rawError.contains("FAIL_SYS_TOKEN_EMPTY")
                    || rawError.contains("FAIL_SYS_ILLEGAL_REQUEST");

            if ((url == null || url.isEmpty()) && !tokenExpiredTrigger) {
                log.warn("[MESSAGE] sendMessage: No punish URL found in error");
                return false;
            }

            if (url != null && !url.isEmpty()) {
                log.info("[CDP-AUTH] sendMessage Punish URL: {}", truncate(url, 250));
            } else {
                log.info("[CDP-AUTH] sendMessage: Token expired without punish URL, will refresh via IM page");
            }
            publishCaptchaRequired(acc, url, rawError);
            String accountCdpEndpoint = ensureAccountCdpEndpoint(acc);
            cn.net.rjnetwork.xianyu.captcha.model.CaptchaResult result = captchaSolver.solve(
                    url, accountCdpEndpoint, resolveChromeSeed(acc), acc.getCookieHeader(), acc.getImCookieHeader());

            // 登录态失效：推送 ACCOUNT_COOKIE_EXPIRED 通知，sendMessage 上层不再重试
            if (result.isLoginExpired()) {
                log.error("[MESSAGE] sendMessage: Account {} login cookie expired", acc.getId());
                auditCaptchaFailure(acc, "滑块验证-登录过期", "登录态失效，IM 页重定向到登录页，需重新扫码登录");
                publishLoginExpired(acc);
                return false;
            }

            if (result.isSuccess()) {
                log.info("[MESSAGE] sendMessage: Slider captcha solved successfully!");
                // x5sec 等 IM 专用 cookie 单独存，不能覆盖登录 cookie
                acc.setImCookieHeader(result.getNewCookie());
                accountMapper.updateById(acc);
                log.info("[MESSAGE] sendMessage: Saved IM cookie (x5sec), len={}",
                        result.getNewCookie() != null ? result.getNewCookie().length() : 0);
                return true;
            } else {
                log.error("[MESSAGE] sendMessage: Slider captcha failed: {}", result.getError());
                auditCaptchaFailure(acc, "滑块验证失败", result.getError());
                return false;
            }
        } catch (Exception e) {
            log.error("[MESSAGE] sendMessage: Failed to solve captcha: {}", e.getMessage(), e);
            auditCaptchaFailure(acc, "滑块验证异常", e.getMessage());
            return false;
        }
    }

    /**
     * 将滑块验证失败事件持久化到 audit_log，供「审计日志」页查询。
     */
    private void auditCaptchaFailure(XianyuAccount acc, String action, String errorDetail) {
        try {
            if (auditService == null) return;
            AuditLog log = new AuditLog();
            log.setOperatorId(acc.getId());
            log.setOperatorName(acc.getAccountName() != null ? acc.getAccountName() : "账号#" + acc.getId());
            log.setAction(action);
            log.setResourceType("FAILURE");
            log.setResourceId("accountId=" + acc.getId());
            log.setDetail(errorDetail != null ? truncate(errorDetail, 500) : null);
            log.setIpAddress("system");
            log.setActionTime(LocalDateTime.now());
            auditService.save(log);
        } catch (Exception e) {
            // 审计记录失败不应影响业务
            this.log.debug("[MESSAGE] audit captcha failure skipped: {}", e.getMessage());
        }
    }

    private void publishCaptchaRequired(XianyuAccount acc, String captchaUrl, String rawError) {
        try {
            String accountName = accountName(acc.getId());
            String controlUrl = "/cdp-proxy/open?accountId=" + acc.getId();
            eventPublisher.publishEvent(new NotifyEvent("CAPTCHA_REQUIRED", acc.getId(), accountName,
                    Map.of("accountName", accountName,
                            "controlUrl", controlUrl,
                            "captchaUrl", captchaUrl != null ? captchaUrl : "",
                            "imPageUrl", captchaSolver.getManualVerificationPageUrl(),
                            "cdpEndpoint", captchaSolver.getCdpHttpEndpoint(),
                            "errorSummary", extractErrorSummary(rawError))));
        } catch (Exception e) {
            log.debug("[MESSAGE] publish CAPTCHA_REQUIRED failed: {}", e.getMessage());
        }
    }

    /**
     * 登录态失效时推送 ACCOUNT_COOKIE_EXPIRED 通知。
     * <p>触发条件：solve 流程已注入账号登录 cookie，但 IM 页仍跳到登录页，
     * 说明账号登录 Cookie 已过期，滑块过了也进不了消息页。</p>
     * <p>动作：同时把账号 status 标记为 COOKIE_EXPIRED，让上层任务跳过该账号，
     * 等用户在网页端重新登录后恢复。</p>
     *
     * <p><b>加固：二次复核，避免误判过期</b><br>
     * 上游 captchaSolver.solve 返回 loginExpired 的场景本身较可靠（IM 页真跳登录页），
     * 但仍可能在 _m_h5_tk token 过期、风控跳转、页面加载抖动等情况下误判。
     * 因此 publishLoginExpired 入口再做一次轻量 MTOP 登录态校验：
     * <ul>
     *   <li>校验确认 loggedIn=false 且不是可恢复签名错误 → 才标记 COOKIE_EXPIRED + 发事件</li>
     *   <li>校验仍 loggedIn=true，或属可恢复签名错误（TOKEN_EXOIRED / ILLEGAL_REQUEST / TOKEN_EMPTY）→
     *       不标记过期、不发事件，避免把还活几十天的登录 cookie 误判失效</li>
     *   <li>复核本身抛异常 → 不标记过期，等下轮重试再判定（宁可多重试也不误报）</li>
     * </ul>
     * </p>
     */
    private void publishLoginExpired(XianyuAccount acc) {
        try {
            String accountName = accountName(acc.getId());

            // 二次复核：用账号当前登录 cookie 调一次 MTOP 登录态接口
            String loginCookie = acc.getCookieHeader();
            if (loginCookie == null || loginCookie.isBlank()) {
                // 登录 cookie 真空了，确属登录态失效
                markCookieExpired(acc, accountName);
                return;
            }
            cn.net.rjnetwork.xianyu.api.XianyuLoginApiService.LoginStatusResult verify =
                    new cn.net.rjnetwork.xianyu.api.XianyuLoginApiService(loginCookie).checkLoginStatus(loginCookie);
            // 校验仍登录态 → 上游 loginExpired 是误判，不标记过期
            if (verify != null && verify.loggedIn) {
                log.warn("[MESSAGE] publishLoginExpired 复核：账号 {} 仍为登录态，跳过 COOKIE_EXPIRED 标记（疑似误判）",
                        acc.getId());
                return;
            }
            // 可恢复签名错误（_m_h5_tk token 抖动）→ 登录 cookie 本体仍健康，不标记过期
            String msg = verify == null || verify.message == null ? "" : verify.message.toLowerCase();
            if (msg.contains("token_exoired")
                    || msg.contains("illegal_request")
                    || msg.contains("token_empty")
                    || msg.contains("recoverable sign error")) {
                log.warn("[MESSAGE] publishLoginExpired 复核：账号 {} 命中可恢复签名错误 ({}), 跳过 COOKIE_EXPIRED 标记",
                        acc.getId(), msg);
                return;
            }

            // 确认真登录态失效 → 标记 + 发事件
            markCookieExpired(acc, accountName);
        } catch (Exception e) {
            log.warn("[MESSAGE] publish ACCOUNT_COOKIE_EXPIRED failed: {}", e.getMessage());
        }
    }

    /** 真正标记账号 COOKIE_EXPIRED + 发事件。 */
    private void markCookieExpired(XianyuAccount acc, String accountName) {
        acc.setStatus("COOKIE_EXPIRED");
        acc.setLastError("Login cookie expired, IM page redirected to login");
        acc.setUpdatedAt(java.time.LocalDateTime.now());
        accountMapper.updateById(acc);
        eventPublisher.publishEvent(new NotifyEvent("ACCOUNT_COOKIE_EXPIRED", acc.getId(), accountName,
                Map.of("accountName", accountName)));
        log.warn("[MESSAGE] Published ACCOUNT_COOKIE_EXPIRED for account {} ({})",
                acc.getId(), accountName);
    }

    /**
     * 风控触发时，按账号启动（或复用）独占 Chrome 容器，返回该容器的 CDP HTTP 端点。
     * <p>如果 AccountService 不可用或容器启动失败，直接抛出明确异常，不再回落全局 9222；
     * 否则会出现已打开账号 Chrome 空白页，但 solver 仍连接 127.0.0.1:9222 的错配。</p>
     * <p>这是解决「无法连接 CDP 浏览器：null」的关键：
     * 用户没手动用 {@code --remote-debugging-port=9222} 启动 Chrome 时，
     * 系统按账号自动拉起一个独占 Chrome 容器（独立 profile dir + CDP 端口 + 代理 + 指纹 seed）。</p>
     */
    private String ensureAccountCdpEndpoint(XianyuAccount acc) {
        if (accountService == null) {
            throw new IllegalStateException("AccountService 未注入，无法按账号启动 Chrome 容器");
        }

        long accountId = acc.getId();
        // 容器已存活 → 必须使用内存中 ChromeProfile 的实时端口，不能使用 acc.cdpPort（可能是旧库里的过期端口）
        java.util.Optional<cn.net.rjnetwork.xianyu.chrome.model.ChromeProfile> liveProfile = accountService.getChromeProfile(accountId);
        if (liveProfile.isPresent() && liveProfile.get().isAlive() && liveProfile.get().getCdpPort() > 0) {
            String endpoint = "http://127.0.0.1:" + liveProfile.get().getCdpPort();
            log.info("[MESSAGE] reuse alive Chrome container for account {}, cdpEndpoint={}", accountId, endpoint);
            return endpoint;
        }

        // 容器未启动或已崩溃 → 启动该账号独占容器
        boolean launched = accountService.launchChromeContainer(acc);
        if (!launched || acc.getCdpPort() == null || acc.getCdpPort() <= 0) {
            String reason = accountService.getLastChromeLaunchError(accountId).orElse("未知原因");
            throw new IllegalStateException("账号 Chrome 容器启动失败，无法进行自动滑块验证: " + reason);
        }
        String endpoint = "http://127.0.0.1:" + acc.getCdpPort();
        log.info("[MESSAGE] launched Chrome container for account {}, cdpEndpoint={}", accountId, endpoint);
        return endpoint;
    }

    private long resolveChromeSeed(XianyuAccount acc) {
        if (acc.getChromeSeed() != null) return acc.getChromeSeed();
        long accountId = acc.getId() != null ? acc.getId() : 0L;
        return accountId == 0L ? cn.net.rjnetwork.xianyu.captcha.service.SliderAntiDetect.DEFAULT_SEED : accountId;
    }

    /**
     * 从原始错误信息中提取 punish URL。支持两种格式：
     * 1) JSON data.url: {"ret": [...], "data": {"url": "..."}}
     * 2) 异常消息中内嵌的明文 JSON 字符串，如 resp={"ret":[...],"data":{"url":"..."}}
     */
    private String extractPunishUrlFromRaw(String raw) {
        if (raw == null || raw.isEmpty()) return null;

        // 1. 直接是 JSON
        String json = extractJsonPunishUrl(raw);
        if (json != null && !json.isEmpty()) return json;

        // 2. 消息里包含 resp= 或类似 JSON 片段
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("resp=(\\{.*?\\})")
                .matcher(raw);
        while (m.find()) {
            String jsonStr = m.group(1);
            try {
                JsonNode node = MAPPER.readTree(jsonStr);
                if (node.has("data") && node.path("data").has("url")) {
                    return node.path("data").path("url").asText();
                }
            } catch (Exception e) {
                // skip
            }
        }

        // 3. 兜底：直接在任意位置找 h5api.m.goofish.com:443/h5/mtop.*/punish?...
        java.util.regex.Matcher urlMatcher = java.util.regex.Pattern.compile("(https?://[^\"]+punish[^\"]+)")
                .matcher(raw);
        if (urlMatcher.find()) {
            return urlMatcher.group(1).trim().replaceAll("[\\s]+$", "");
        }

        return null;
    }

    /**
     * 从 JSON 字符串中解析 data.url 字段的 punish URL
     */
    private String extractJsonPunishUrl(String jsonStr) {
        if (jsonStr == null || jsonStr.isEmpty()) return null;
        try {
            JsonNode node = MAPPER.readTree(jsonStr);
            JsonNode data = node.path("data");
            if (data.has("url")) {
                return data.path("url").asText();
            }
        } catch (Exception e) {
            log.warn("[CDP-AUTH] Failed to parse error body as JSON: {}", e.getMessage());
        }
        return null;
    }

    /**
     * 从原始错误文本中提取用户友好的简短错误类型描述，避免把完整 JSON 直接塞进通知。
     * 优先取 JSON ret[0] 的错误码（如 FAIL_SYS_USER_VALIDATE），否则截断明文。
     */
    private static String extractErrorSummary(String raw) {
        if (raw == null || raw.isBlank()) return "未知风控";
        // 尝试找 JSON 片段 ret[0]
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"ret\"\\s*:\\s*\\[\\s*\"([^\"]+)\"\\]").matcher(raw);
        if (m.find()) {
            String ret = m.group(1);
            // 取 :: 后面的中文描述更友好，否则返回完整 ret
            int idx = ret.indexOf("::");
            return idx > 0 ? ret.substring(idx + 2) : ret;
        }
        // 兜底：不是 JSON 就截断
        return raw.length() > 200 ? raw.substring(0, 200) + "..." : raw;
    }

    /** 从原始错误信息里提取风控码（供 BOT-A6 写 risk_control_log.risk_code）。 */
    private static String extractRiskCode(String raw) {
        if (raw == null || raw.isBlank()) return "UNKNOWN";
        if (raw.contains("FAIL_SYS_USER_VALIDATE")) return "FAIL_SYS_USER_VALIDATE";
        if (raw.contains("RGV587")) return "RGV587_ERROR";
        if (raw.contains("punish")) return "punish";
        if (raw.contains("FAIL_SYS_TOKEN_EXPIRED") || raw.contains("FAIL_SYS_TOKEN_EMPTY"))
            return "FAIL_SYS_TOKEN";
        if (raw.contains("FAIL_SYS_ILLEGAL_REQUEST")) return "FAIL_SYS_ILLEGAL_REQUEST";
        if (raw.contains("captcha")) return "CAPTCHA";
        return "UNKNOWN";
    }

    private static String truncate(String s, int max) {
        if (s == null) return "null";
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }

    private void saveMessagesFromHistoryResponse(Long accountId, JsonNode historyData, String fallbackCid) {
        if (historyData == null) {
            log.warn("[MESSAGE] history response is null, cid={}", fallbackCid);
            return;
        }
        List<JsonNode> messages = extractArrayNodes(historyData, "userMessageModels", "messages", "messageList", "userMessages", "list");
        if (messages.isEmpty()) {
            // 服务端确实返回空 body（code=200、hasMore=0、无消息数组），属正常空会话，
            // 不是故障：降为 DEBUG 并记 TTL，避免每轮刷日志与重复拉取
            emptyHistoryCids.put(fallbackCid, System.currentTimeMillis() + EMPTY_HISTORY_TTL_MS);
            if (log.isDebugEnabled()) {
                log.debug("[MESSAGE] history has no messages, cid={}, keys={}", fallbackCid, fieldNames(historyData));
            }
            return;
        }
        int before = messages.size();
        for (JsonNode msg : messages) {
            saveIncomingFromLwp(accountId, msg, fallbackCid);
        }
        log.info("[MESSAGE] processed {} history messages, cid={}", before, fallbackCid);
    }

    /** 从 LWP 响应体中保存消息（userMessageModels） */
    private void saveMessagesFromLwpResponse(Long accountId, JsonNode msgsNode) {
        if (msgsNode == null || !msgsNode.isArray()) return;
        for (JsonNode msg : msgsNode) {
            saveIncomingFromLwp(accountId, msg, "");
        }
    }

    private List<JsonNode> extractArrayNodes(JsonNode root, String... fieldNames) {
        List<JsonNode> result = new ArrayList<>();
        if (root == null || root.isMissingNode() || root.isNull()) return result;
        if (root.isArray()) {
            root.forEach(result::add);
            return result;
        }
        for (String fieldName : fieldNames) {
            JsonNode direct = root.path(fieldName);
            if (direct.isArray()) {
                direct.forEach(result::add);
                return result;
            }
        }
        if (root.isObject()) {
            for (java.util.Iterator<JsonNode> it = root.elements(); it.hasNext(); ) {
                JsonNode child = it.next();
                if (!child.isObject()) continue;
                List<JsonNode> nested = extractArrayNodes(child, fieldNames);
                if (!nested.isEmpty()) return nested;
            }
        }
        return result;
    }

    private boolean isLwpError(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return true;
        JsonNode code = node.path("code");
        return !code.isMissingNode() && code.asInt(200) >= 400;
    }

    /**
     * 判断 LWP / MTOP 响应文本是否含闲鱼风控关键字。
     * 用于在 WSS 业务帧返回 code>=400 时决定是否触发自动滑块。
     * 关键字覆盖：FAIL_SYS_USER_VALIDATE / punish / captcha / x5sec / 安全拦截 / 验证码。
     */
    private boolean isRiskControlText(String text) {
        if (text == null || text.isEmpty()) return false;
        String lower = text.toLowerCase();
        return text.contains("FAIL_SYS_USER_VALIDATE")
                || text.contains("punish")
                || text.contains("captcha")
                || lower.contains("x5sec")
                || text.contains("验证")
                || text.contains("拦截");
    }

    private List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        if (node == null || !node.isObject()) return names;
        for (java.util.Iterator<String> it = node.fieldNames(); it.hasNext(); ) {
            names.add(it.next());
        }
        return names;
    }

    private String extractConversationId(JsonNode node) {
        String cid = firstText(node, "cid", "conversationId", "conversationID", "userConvId", "sessionId");
        if (!cid.isEmpty()) return cid;
        JsonNode singleConv = node.path("singleChatUserConversation").path("singleChatConversation");
        cid = firstText(singleConv, "cid", "conversationId", "conversationID");
        if (!cid.isEmpty()) return cid;
        JsonNode lastMessage = node.path("singleChatUserConversation").path("lastMessage").path("message");
        cid = firstText(lastMessage, "cid", "conversationId", "conversationID");
        if (!cid.isEmpty()) return cid;
        // 群聊会话：此前只认单聊结构（singleChatUserConversation），导致
        // groupChatUserConversation 全部落到「cannot find cid」，群会话及其消息整体丢失
        // （实测 3 小时 194+ 次）。
        JsonNode groupConv = node.path("groupChatUserConversation").path("groupChatConversation");
        cid = firstText(groupConv, "cid", "conversationId", "conversationID", "chatId", "groupId");
        if (!cid.isEmpty()) return cid;
        JsonNode groupLastMsg = node.path("groupChatUserConversation").path("lastMessage").path("message");
        cid = firstText(groupLastMsg, "cid", "conversationId", "conversationID");
        if (!cid.isEmpty()) return cid;
        // 兜底再试一次通用深层查找，避免结构差异导致漏取
        cid = firstTextDeep(node, "cid", "conversationId", "conversationID");
        if (!cid.isEmpty()) return cid;
        String userId = firstText(node, "userId", "peerUserId", "counterUserId", "receiverId", "buyerId");
        return userId.isEmpty() ? "" : normalizeCid(userId);
    }

    /**
     * 已知"无历史消息"的会话（cid → 到期时间）。
     * <p>实测这些多为系统/官方会话，服务端确实返回空 body
     * （code=200、body 内无消息数组、hasMore=0）。每轮重复拉取既无意义又刷日志
     * （3 小时 2290 条 MESSAGE 日志），故记一个 TTL 跳过。</p>
     */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> emptyHistoryCids =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long EMPTY_HISTORY_TTL_MS = 30 * 60 * 1000L;

    private String firstText(JsonNode node, String... fields) {
        if (node == null || node.isMissingNode() || node.isNull()) return "";
        for (String field : fields) {
            String value = node.path(field).asText("");
            if (!value.isBlank()) return value.trim();
        }
        return "";
    }

    private String firstTextDeep(JsonNode node, String... fields) {
        if (node == null || node.isMissingNode() || node.isNull()) return "";
        String direct = firstText(node, fields);
        if (!direct.isEmpty()) return direct;
        if (node.isObject()) {
            for (java.util.Iterator<JsonNode> it = node.elements(); it.hasNext(); ) {
                String nested = firstTextDeep(it.next(), fields);
                if (!nested.isEmpty()) return nested;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String nested = firstTextDeep(child, fields);
                if (!nested.isEmpty()) return nested;
            }
        }
        return "";
    }

    private String normalizeCid(String cid) {
        if (cid == null || cid.isBlank()) return "";
        String trimmed = cid.trim();
        return trimmed.contains("@") ? trimmed : trimmed + "@goofish";
    }

    private void saveIncomingFromApi(Long accountId, JsonNode msg) {
        String msgId = msg.path("msgId").asText("");
        if (msgId.isEmpty()) return;

        Long count = messageMapper.selectCount(
                new LambdaQueryWrapper<XianyuMessage>().eq(XianyuMessage::getMsgId, msgId));
        if (count != null && count > 0) return;

        String sessionId = msg.path("cid").asText(msg.path("conversationId").asText(""));
        XianyuMessage entity = new XianyuMessage();
        entity.setAccountId(accountId);
        entity.setSessionId(sessionId);
        entity.setMsgId(msgId);
        // MTOP 结构：sender 信息在嵌套 sender 对象里（sender.uid / sender.nick / sender.avatar），
        // 不是顶层 senderId/senderNick。旧实现取顶层导致 senderId 永远为空，direction 判错。
        JsonNode senderNode = msg.path("sender");
        entity.setSenderId(firstText(senderNode, "uid", "userId", "senderId", "senderUserId", "id"));
        if (entity.getSenderId().isEmpty()) {
            entity.setSenderId(msg.path("senderId").asText(""));
        }
        if (entity.getSenderId().isEmpty()) {
            entity.setSenderId(msg.path("senderUserId").asText(""));
        }
        if (entity.getSenderId().isEmpty() && !senderNode.isMissingNode()) {
            entity.setSenderId(senderNode.path("id").asText(""));
        }
        entity.setSenderName(firstText(senderNode, "nick", "name", "displayName", "senderNickName", "senderNick"));
        if (entity.getSenderName().isEmpty()) {
            entity.setSenderName(msg.path("senderNick").asText(""));
        }
        entity.setSenderAvatar(firstTextDeep(msg,
                "avatar", "avatarUrl", "headUrl", "headImg", "headPic", "userAvatar", "userAvatarUrl",
                "senderAvatar", "senderAvatarUrl", "senderHeadUrl", "logo", "portrait", "displayPic"));
        // direction: 不能用 senderRole（闲鱼 MTOP 里对方发的消息 senderRole=SENDER，自己发的=RECEIVER，
        // 直接判会把对方发的当成 OUTGOING，方向全反）。必须用 selfUserId 比对：senderId == selfId → OUTGOING。
        String selfUserId = extractSelfUserId(accountId);
        String senderId = entity.getSenderId();
        boolean isOutgoing = isSelfSender(selfUserId, senderId);
        entity.setDirection(isOutgoing ? "OUTGOING" : "INCOMING");
        entity.setMsgType(msg.path("msgType").asText("TEXT"));
        entity.setAutoReply(Boolean.TRUE.equals(msg.path("isAutoReply").asBoolean()));
        // 用闲鱼返回的真实时间，不要写死 now()，否则历史消息时间全是当下
        entity.setMessageTime(parseMessageTime(msg));

        JsonNode content = msg.path("content");
        if (content.has("text")) {
            entity.setContent(content.path("text").asText());
        } else if (content.has("body") && content.path("body").has("text")) {
            entity.setContent(content.path("body").path("text").asText());
        } else {
            entity.setContent(content.asText(""));
        }

        messageMapper.insert(entity);
        if ("INCOMING".equals(entity.getDirection())) {
            publishIncomingMessage(entity);
            if (shouldAutoReplySyncedMessage(entity)) {
                autoReplyIfNeeded(accountId, entity);
            }
        }
        log.info("[MESSAGE] pulled msg {} in session {} from account {}", msgId, sessionId, accountId);
    }

    /** 从 LWP 响应体保存消息（userMessageModels） */
    private void saveIncomingFromLwp(Long accountId, JsonNode msg, String fallbackCid) {
        // listUserMessages 返回常见结构是 userMessageModel.message，兼容 message 外包一层。
        JsonNode messageNode = msg.has("message") && msg.path("message").isObject() ? msg.path("message") : msg;
        String msgId = firstText(messageNode, "messageId", "msgId", "id", "messageID");
        if (msgId.isEmpty()) {
            log.warn("[MESSAGE] skip history message without msgId: {}", truncate(msg.toString(), 1000));
            return;
        }

        Long count = messageMapper.selectCount(
                new LambdaQueryWrapper<XianyuMessage>().eq(XianyuMessage::getMsgId, msgId));
        if (count != null && count > 0) return;

        String cid = firstText(messageNode, "cid", "conversationId", "conversationID", "sessionId", "userConvId");
        if (cid.isEmpty()) cid = fallbackCid;
        cid = normalizeCid(cid);
        if (cid.isEmpty()) {
            log.warn("[MESSAGE] skip history message without cid: {}", truncate(msg.toString(), 1000));
            return;
        }

        XianyuMessage entity = new XianyuMessage();
        entity.setAccountId(accountId);
        entity.setSessionId(cid);
        entity.setMsgId(msgId);
        JsonNode extension = messageNode.path("extension");
        // 从 reminderUrl（fleamarket://message_chat?itemId=...&sid=...）提取商品 ID，
        // 打通咨询阶段商品上下文（此前 xianyu_message.biz_item_id 1063 条全为空）
        String lwpItemId = extractItemIdFromExtension(extension);
        if (lwpItemId != null) entity.setBizItemId(lwpItemId);
        // CDP 校验 2026-07-21：闲鱼 LWP 真实结构里发送方信息在两处：
        //   - messageNode.sender.uid = "2221026227266@goofish"（带 @goofish 后缀的完整 uid）
        //   - extension.senderUserId = "2221026227266"（裸 id）
        //   - messageNode.sender.nick / sender.avatar（昵称和头像在 sender 嵌套对象里）
        // 旧实现 firstText(messageNode,"senderId","senderUserId","uid") 在顶层找不到这些字段，
        // 导致 senderId 永远为空，direction 判错（全部 INCOMING），头像昵称也拿不到。
        JsonNode senderNode = messageNode.path("sender");
        entity.setSenderId(firstText(senderNode, "uid", "userId", "senderId", "senderUserId", "id"));
        if (entity.getSenderId().isEmpty()) {
            entity.setSenderId(firstText(messageNode, "senderId", "senderUserId", "uid"));
        }
        if (entity.getSenderId().isEmpty()) {
            // extension.senderUserId 是裸 id（不带 @goofish），补后缀与对话方向判定对齐
            String bareUid = firstText(extension, "senderUserId", "senderId");
            if (!bareUid.isEmpty()) {
                entity.setSenderId(bareUid.contains("@") ? bareUid : bareUid + "@goofish");
            }
        }
        // 昵称：sender.nick / sender.name / sender.displayName（嵌套在 sender 对象里）
        entity.setSenderName(firstText(senderNode, "nick", "name", "displayName", "senderNickName", "senderNick"));
        if (entity.getSenderName().isEmpty()) {
            entity.setSenderName(firstTextDeep(msg,
                    "senderNickName", "senderNick", "senderName", "nick", "nickname", "displayName"));
        }
        if (entity.getSenderName().isEmpty()) {
            entity.setSenderName(firstText(extension, "reminderTitle", "senderNickName", "senderNick"));
        }
        if (entity.getSenderName().isEmpty()) {
            entity.setSenderName(firstTextDeep(extension.path("sender"),
                    "nick", "nickname", "displayName", "name"));
        }
        // 头像：sender.avatar / sender.avatarUrl / sender.head（嵌套在 sender 对象里）
        entity.setSenderAvatar(firstText(senderNode,
                "avatar", "avatarUrl", "head", "headUrl", "headImg", "portrait", "logo", "icon"));
        if (entity.getSenderAvatar().isEmpty()) {
            entity.setSenderAvatar(firstTextDeep(msg,
                    "avatar", "avatarUrl", "headUrl", "headImg", "headPic", "userAvatar", "userAvatarUrl",
                    "senderAvatar", "senderAvatarUrl", "senderHeadUrl", "logo", "portrait", "displayPic",
                    "senderIcon", "senderLogo"));
        }
        if (entity.getSenderAvatar().isEmpty()) {
            entity.setSenderAvatar(firstTextDeep(extension.path("sender"),
                    "avatar", "avatarUrl", "head", "headUrl", "headImg", "portrait", "logo", "icon"));
        }
        if (entity.getSenderAvatar().isEmpty()) {
            entity.setSenderAvatar(firstTextDeep(extension,
                    "senderAvatar", "senderAvatarUrl", "senderHeadUrl", "avatar", "headUrl"));
        }

        // direction: senderId == selfId（账号 cookie 里的 userId）是 OUTGOING，否则 INCOMING
        // 原 bug：写死 INCOMING，导致自己发的消息被当进来消息，会话列表全是自己回自己的怪状
        String selfUserId = extractSelfUserId(accountId);
        String senderId = entity.getSenderId();
        boolean isOutgoing = isSelfSender(selfUserId, senderId);
        entity.setDirection(isOutgoing ? "OUTGOING" : "INCOMING");
        entity.setAutoReply(false);
        // messageTime: 用闲鱼返回的真实时间（msgTime / createTime / timestamp 字段，毫秒级 Unix）
        // 原 bug：写死 LocalDateTime.now()，导致所有消息时间戳错位（同步历史消息时间全是当下）
        entity.setMessageTime(parseMessageTime(messageNode));

        // 解析 content：闲鱼 IM 消息内容封装在 content 里，
        // - contentType=1：文本，custom.data 是 base64({"text":{"text":"..."}})
        // - contentType=2/3/4...：图片/视频/语音，custom.data 是 base64 JSON 含 url/path/pix
        // 旧实现只认 text.text，导致图片/视频消息 content 解码失败落空，丢失同步
        entity.setMsgType("TEXT");
        entity.setContent(parseLwpContent(messageNode, extension, entity));

        messageMapper.insert(entity);
        if ("INCOMING".equals(entity.getDirection())) {
            publishIncomingMessage(entity);
            if (shouldAutoReplySyncedMessage(entity)) {
                autoReplyIfNeeded(accountId, entity);
            }
        }
        log.info("[MESSAGE] pulled lwp msg {} in session {} from account {} (dir={}, type={})",
                msgId, cid, accountId, entity.getDirection(), entity.getMsgType());
    }

    /** 从会话列表对象（含 singleChatUserConversation.lastMessage.extension.reminderUrl）提取 itemId。 */
    private String extractItemIdFromConversation(JsonNode conv) {
        if (conv == null) return null;
        Matcher m = Pattern.compile("itemId=(\\d+)").matcher(conv.toString());
        return m.find() ? m.group(1) : null;
    }

    /** 从 LWP extension 的 reminderUrl / extJson 中提取 itemId，补齐咨询阶段商品上下文。 */
    private String extractItemIdFromExtension(JsonNode extension) {
        if (extension == null) return null;
        String url = firstText(extension, "reminderUrl", "detailUrl", "url");
        if (url.isEmpty()) {
            String extJson = extension.path("extJson").asText("");
            int idx = extJson.indexOf("itemId=");
            if (idx >= 0) url = extJson.substring(Math.max(0, idx - 1));
        }
        if (url.isEmpty()) return null;
        Matcher m = Pattern.compile("itemId=(\\d+)").matcher(url);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 解析 LWP 消息 content 字段，兼容 文本/图片/视频/语音/系统消息。
     * <p>闲鱼 IM content 结构：</p>
     * <ul>
     *   <li>{@code contentType=1}：文本消息，{@code custom.data} 是 base64 编码的 JSON
     *       {@code {"text":{"text":"消息内容"}}}（contentType 内层也可能是 1）</li>
     *   <li>{@code contentType=2/3/101}：图片/视频消息，{@code custom.data} 解码后含
     *       {@code url} / {@code path} / {@code pix} / {@code width} / {@code height} 等</li>
     *   <li>{@code contentType=4/5}：语音/文件</li>
     *   <li>系统消息（reminder 类）：{@code extension.reminderContent}</li>
     * </ul>
     *
     * @return 解析后的展示内容；图片/视频返回 CDN URL，便于前端直接渲染
     */
    private String parseLwpContent(JsonNode messageNode, JsonNode extension, XianyuMessage entity) {
        // 旁路业务字段透传：闲鱼消息体里的 cid/commonData/biz 等关联键，原链路只取显消息字段全丢了。
        // 此处一并提取保留，方便后续业务按 cid 定位卡片动作、按 orderId/itemId 关联订单/商品、按 buyerId 关联买家档案。
        String cid = firstText(messageNode, "cid", "conversationId", "convId");
        if (!cid.isEmpty()) entity.setCid(cid);
        JsonNode commonData = messageNode.path("commonData");
        if (commonData.isObject()) {
            String orderId = commonData.has("orderIdStr")
                    ? commonData.path("orderIdStr").asText("")
                    : firstText(commonData, "orderId");
            if (!orderId.isEmpty()) entity.setBizOrderId(orderId);
            String itemId = firstText(commonData, "itemId");
            if (!itemId.isEmpty()) entity.setBizItemId(itemId);
        }
        // biz/peerUserId/buyerId：买家用户 ID（消息↔买家档案关联键）
        String buyerId = firstText(messageNode, "buyerId", "peerUserId", "biz.buyerId");
        if (buyerId.isEmpty() && messageNode.has("biz")) {
            buyerId = firstText(messageNode.path("biz"), "buyerId", "peerUserId");
        }
        if (!buyerId.isEmpty()) entity.setBizBuyerId(buyerId);

        JsonNode content = messageNode.path("content");
        int contentType = content.path("contentType").asInt(0);

        // 0. 系统 tip 消息（如 "你已发货"/"订单已付款" 等平台通知）：contentType=14 且带 tip 字段。
        //    这类不是买家真实消息，标记 SYSTEM 供自动回复过滤，避免 AI 对着系统通知乱回复。
        if (contentType == 14 && content.has("tip")) {
            entity.setMsgType("SYSTEM");
            String tip = content.path("tip").path("tip").asText("");
            if (tip.isEmpty()) tip = content.path("tip").asText("");
            return tip.isEmpty() ? "【系统消息】" : "【系统消息】" + tip;
        }
        // 0b. 兼容 content 为字符串形式 JSON 的结构（如 "{\"contentType\":14,\"tip\":{...}}"）
        if (content.isTextual()) {
            String raw = content.asText("");
            if (raw.trim().startsWith("{")) {
                try {
                    JsonNode parsed = MAPPER.readTree(raw);
                    if (parsed.path("contentType").asInt(0) == 14 && parsed.has("tip")) {
                        entity.setMsgType("SYSTEM");
                        String tip = parsed.path("tip").path("tip").asText("");
                        if (tip.isEmpty()) tip = parsed.path("tip").asText("");
                        return tip.isEmpty() ? "【系统消息】" : "【系统消息】" + tip;
                    }
                } catch (Exception ignored) {
                    // 解析失败按普通文本处理
                }
            }
        }

        // 1. custom.data base64 -> JSON（文本/图片/视频通用封装）
        if (content.has("custom") && content.path("custom").has("data")) {
            String decodedText = "";
            try {
                byte[] decoded = java.util.Base64.getDecoder().decode(content.path("custom").path("data").asText());
                decodedText = new String(decoded, StandardCharsets.UTF_8);
                JsonNode plain = MAPPER.readTree(decodedText);

                // contentType==1 文本：{"text":{"text":"..."}}
                if (contentType == 1 || contentType == 0) {
                    String text = plain.path("text").path("text").asText("");
                    if (!text.isEmpty()) {
                        entity.setMsgType("TEXT");
                        return text;
                    }
                }

                // 图片消息：{"image":{"url":"http://...","width":W,"height":H}}
                // 视频消息：{"video":{"url":"http://...","duration":D,"pic":"http://封面"}}
                // 语音消息：{"audio":{"url":"http://...","duration":D}}
                // 通用兜底：直接取 url/path 字段
                String mediaUrl = firstTextDeep(plain,
                        "url", "path", "imageUrl", "videoUrl", "audioUrl", "mediaUrl", "fileUrl");
                String mediaPic = firstTextDeep(plain, "pic", "cover", "coverUrl", "thumbnail", "poster");
                long duration = plain.path("video").path("duration").asLong(0);
                if (duration == 0) duration = plain.path("audio").path("duration").asLong(0);

                // 根据 contentType 判定类型；contentType==0 时尝试根据 JSON 子节点名推断
                String detectedType = detectMediaType(contentType, plain);
                if ("IMAGE".equals(detectedType)) {
                    entity.setMsgType("IMAGE");
                    return mediaUrl.isEmpty() ? decodedText : mediaUrl;
                }
                if ("VIDEO".equals(detectedType)) {
                    entity.setMsgType("VIDEO");
                    StringBuilder sb = new StringBuilder();
                    sb.append(mediaUrl.isEmpty() ? decodedText : mediaUrl);
                    if (!mediaPic.isEmpty()) sb.append("|poster=").append(mediaPic);
                    if (duration > 0) sb.append("|duration=").append(duration);
                    return sb.toString();
                }
                if ("AUDIO".equals(detectedType)) {
                    entity.setMsgType("AUDIO");
                    return mediaUrl.isEmpty() ? decodedText : mediaUrl + (duration > 0 ? "|duration=" + duration : "");
                }
                if ("FILE".equals(detectedType)) {
                    entity.setMsgType("FILE");
                    return mediaUrl.isEmpty() ? decodedText : mediaUrl;
                }

                // 兜底：尝试 text.text
                String text = plain.path("text").path("text").asText("");
                if (!text.isEmpty()) {
                    entity.setMsgType("TEXT");
                    return text;
                }
                // 解码后没有可用字段，保留原始 base64 解码结果（便于排障）
                return decodedText;
            } catch (Exception e) {
                // base64 解码或 JSON 解析失败：保留原始 custom.data 文本，避免丢消息
                return content.path("custom").path("data").asText("");
            }
        }

        // 2. 直接 text 字段（非 custom 封装）
        if (content.has("text")) {
            entity.setMsgType("TEXT");
            return content.path("text").asText("");
        }
        if (content.has("body") && content.path("body").has("text")) {
            entity.setMsgType("TEXT");
            return content.path("body").path("text").asText("");
        }

        // 3. 系统提醒类消息（订单提醒、加购提醒等）：取 extension.reminderContent / summary
        String reminder = firstText(extension, "reminderContent", "summary", "content", "reminderTitle");
        if (!reminder.isEmpty()) {
            entity.setMsgType("SYSTEM");
            return reminder;
        }

        // 4. 完全无内容时，存 contentType 元信息便于排障
        return content.asText("");
    }

    /** 根据 contentType 和 JSON 子节点名推断媒体类型 */
    private String detectMediaType(int contentType, JsonNode plain) {
        // 闲鱼已知 contentType：1=文本, 2=图片, 3=语音, 4=视频, 5=文件, 101=系统/卡片
        switch (contentType) {
            case 2: return "IMAGE";
            case 3: return "AUDIO";
            case 4: return "VIDEO";
            case 5: return "FILE";
            case 1: return "TEXT";
            default: break;
        }
        // contentType 未知时根据 JSON 子节点名推断
        if (plain.has("image")) return "IMAGE";
        if (plain.has("video")) return "VIDEO";
        if (plain.has("audio")) return "AUDIO";
        if (plain.has("file")) return "FILE";
        return "TEXT";
    }

    /**
     * 提取当前账号 selfUserId，用于判消息方向：senderId == selfId 则 OUTGOING，否则 INCOMING。
     */
    private String extractSelfUserId(Long accountId) {
        // 先查内存缓存，避免每次 normalizeDirections 都 selectById + 远程拉 userId
        String cached = selfUserIdCache.get(accountId);
        if (cached != null && !cached.isBlank()) return cached;
        try {
            XianyuAccount acc = accountMapper.selectById(accountId);
            if (acc == null) return "";
            // 优先用账号已同步的 userId 字段
            if (acc.getUserId() != null && !acc.getUserId().isBlank()) {
                String uid = stripGoofishSuffix(acc.getUserId());
                selfUserIdCache.put(accountId, uid);
                return uid;
            }
            // 其次从 cookie 解析 unb/userId
            String cookie = acc.getCookieHeader();
            String unb = cookieValue(cookie, "unb");
            if (!unb.isBlank()) {
                String uid = stripGoofishSuffix(unb);
                selfUserIdCache.put(accountId, uid);
                return uid;
            }
            String userId = cookieValue(cookie, "userId");
            if (!userId.isBlank()) {
                String uid = stripGoofishSuffix(userId);
                selfUserIdCache.put(accountId, uid);
                return uid;
            }
            // 兜底：主动调闲鱼 mtop.taobao.idlemessage.pc.loginuser.get 拉真实 userId 并回写 acc.userId
            // 这是根治「自己的消息不显示在右侧」的关键 —— 不依赖 cookie 解析，直接问闲鱼我是谁
            if (cookie != null && !cookie.isBlank()) {
                try {
                    XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(cookie, accountId);
                    XianyuProfileApiService profileApi = new XianyuProfileApiService(mtopClient);
                    JsonNode loginInfo = profileApi.getLoginUserInfo();
                    if (loginInfo != null) {
                        JsonNode data = loginInfo.path("data");
                        String uid = data.path("userId").asText("");
                        if (!uid.isEmpty()) {
                            uid = stripGoofishSuffix(uid);
                            // 回写账号 userId 字段，后续调用直接命中缓存
                            acc.setUserId(uid);
                            try { accountMapper.updateById(acc); } catch (Exception ue) {
                                log.warn("[MESSAGE] account {} 回写 userId 失败（非致命）: {}", accountId, ue.getMessage());
                            }
                            selfUserIdCache.put(accountId, uid);
                            log.info("[MESSAGE] account {} 通过 getLoginUserInfo 兜底拉到 userId={}", accountId, uid);
                            return uid;
                        }
                    }
                } catch (Exception fe) {
                    log.warn("[MESSAGE] account {} getLoginUserInfo 兜底失败: {}", accountId, fe.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[MESSAGE] extractSelfUserId failed for account {}: {}", accountId, e.getMessage());
        }
        return "";
    }

    private String cookieValue(String cookie, String name) {
        if (cookie == null || cookie.isBlank() || name == null || name.isBlank()) return "";
        String prefix = name + "=";
        for (String seg : cookie.split(";")) {
            String trimmed = seg.trim();
            if (trimmed.startsWith(prefix)) {
                return trimmed.substring(prefix.length()).trim();
            }
        }
        return "";
    }

    private List<XianyuMessage> normalizeDirections(Long accountId, List<XianyuMessage> rows) {
        if (rows == null || rows.isEmpty()) return rows;
        String selfUserId = extractSelfUserId(accountId);
        if (selfUserId == null || selfUserId.isBlank()) {
            log.warn("[MESSAGE] account {} selfUserId 为空，所有消息将判 INCOMING（自己的消息不显示在右侧）。"
                    + "请检查账号 user_id 字段是否已同步、cookie 是否含 unb/userId。", accountId);
        }
        for (XianyuMessage row : rows) {
            if (row == null) continue;
            row.setDirection(isSelfSender(selfUserId, row.getSenderId()) ? "OUTGOING" : "INCOMING");
        }
        return rows;
    }

    private boolean isSelfSender(String selfUserId, String senderId) {
        if (selfUserId == null || selfUserId.isBlank() || senderId == null || senderId.isBlank()) return false;
        String selfBare = stripGoofishSuffix(selfUserId);
        String senderBare = stripGoofishSuffix(senderId);
        return !selfBare.isBlank() && selfBare.equals(senderBare);
    }

    private String ensureGoofishSuffix(String userId) {
        if (userId == null || userId.isBlank()) return "";
        String trimmed = userId.trim();
        return trimmed.contains("@") ? trimmed : trimmed + "@goofish";
    }

    private String stripGoofishSuffix(String userId) {
        if (userId == null) return "";
        String trimmed = userId.trim();
        int at = trimmed.indexOf('@');
        return at > 0 ? trimmed.substring(0, at) : trimmed;
    }

    /**
     * 从闲鱼 LWP 消息里解析真实时间戳，多个候选字段名兼容
     * 候选：msgTime / createTime / timestamp / time（毫秒级 Unix），转 LocalDateTime
     * 解析失败回退 LocalDateTime.now()（保留原 bug 行为不至于存不进 DB）
     */
    private LocalDateTime parseMessageTime(JsonNode msg) {
        // CDP 校验 2026-07-21：真实帧字段名是 createAt（不是 createTime）
        String[] candidates = {"createAt", "msgTime", "createTime", "timestamp", "time", "createTimeInMs"};
        for (String key : candidates) {
            JsonNode v = msg.path(key);
            if (v.isMissingNode() || v.isNull()) continue;
            try {
                long ms = v.asLong(0);
                if (ms > 0) {
                    // 13 位毫秒级 Unix 时间戳
                    return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms),
                            java.time.ZoneId.systemDefault());
                }
            } catch (Exception ignored) {}
        }
        return LocalDateTime.now();
    }

    public XianyuMessage sendMessage(MessageSendRequest request) throws Exception {
        XianyuAccount acc = accountMapper.selectById(request.getAccountId());
        if (acc == null || acc.getCookieHeader() == null || acc.getCookieHeader().isBlank()) {
            throw new IllegalArgumentException("Account not found or cookie expired");
        }

        // CDP 校验 2026-07-21：sendByReceiverScope 的 actualReceivers 必须是
        // [对方userId@goofish, 自己userId@goofish]，用 cid 兜底会被服务端拒绝。
        // selfUserId 从账号 cookie 的 unb 字段提取；
        // peerUserId 从该会话最新一条 INCOMING 消息的 senderId 取。
        String selfUserId = extractSelfUserId(request.getAccountId());
        if (selfUserId.isBlank()) {
            throw new IllegalStateException("无法从账号 cookie 提取 selfUserId，请重新登录");
        }
        String sessionId = request.getSessionId();
        String buyerId = request.getBuyerId();
        // 反查真实会话：闲鱼 IM 会话 ID(cid) 与用户 ID 不同，绝不能拿 buyerId 硬拼 @goofish 假会话
        // （假会话在服务端不存在，消息"发出去"但买家收不到，本地却标记成功）。
        // 反查优先级：① 按订单号 —— 下单后订单会话会自动收到"我已拍下/已付款"卡片消息，
        //              其内容（fleamarket://order_detail?id=xxx）含闲鱼订单号，是订单→会话最可靠锚点；
        //            ② 按买家 userId 最近一条消息所在会话。
        // 关键：不论调用方有没有传 sessionId，只要能传 orderId/buyerId，就优先反查真 cid 覆盖之——
        //       避免上游（旧版 AutoShipService）传 normalizeCid(buyerId) 假会话绕过反查、走假 cid 发帧。
        //       前端手动发送场景 sessionId 是用户从会话列表选的真 cid，反查查到的也是同一个，覆盖无副作用。
        if ((request.getOrderId() != null && !request.getOrderId().isBlank())
                || (buyerId != null && !buyerId.isBlank())) {
            String realSession = null;
            if (request.getOrderId() != null && !request.getOrderId().isBlank()) {
                realSession = messageMapper.selectSessionIdByOrderId(
                        request.getAccountId(), "%" + request.getOrderId() + "%");
            }
            if ((realSession == null || realSession.isBlank()) && buyerId != null && !buyerId.isBlank()) {
                realSession = messageMapper.selectSessionIdByBuyer(
                        request.getAccountId(),
                        stripGoofishSuffix(buyerId),
                        ensureGoofishSuffix(buyerId));
            }
            if (realSession != null && !realSession.isBlank()) {
                // 反查到真 cid → 覆盖调用方传的任何 sessionId（含假 cid 兜底）
                sessionId = realSession;
                request.setSessionId(sessionId);
            } else if (sessionId == null || sessionId.isBlank()) {
                // 反查查不到 且 调用方也没传 sessionId → 直接抛错，绝不兜底假发
                throw new IllegalStateException("找不到买家真实会话（本地无该订单/买家消息记录），"
                        + "无法发送发货消息，请先同步该买家会话消息后重试");
            }
            // 反查查不到 但 调用方传了 sessionId（如前端手动发送选的真 cid）→ 沿用调用方传的，不抛错
        }

        XianyuMessage peerMsg = sessionId == null || sessionId.isBlank() ? null : messageMapper.selectLatestPeerMessage(
                request.getAccountId(), sessionId, stripGoofishSuffix(selfUserId), ensureGoofishSuffix(selfUserId));
        // 系统链路（虚拟发货/自动回复）传入 buyerId 时，以业务明确买家为准，避免历史会话误配导致发错人。
        // 前端手动发送未传 buyerId 时，再使用会话最新对方消息兜底。
        String peerUserId = buyerId != null && !buyerId.isBlank() ? buyerId : (peerMsg != null ? peerMsg.getSenderId() : "");
        if (peerUserId.isBlank()) {
            // 该会话还没收到过对方消息（刚发起的会话），用 sessionId 兜底
            // sessionId 形如 "57783854401@goofish"，去掉 @goofish 后缀就是对方 userId
            String sid = sessionId != null ? sessionId : "";
            peerUserId = sid.contains("@") ? sid.substring(0, sid.indexOf('@')) : sid;
        }
        if (peerUserId.isBlank()) {
            throw new IllegalStateException("无法确定对方 userId，请先同步该会话消息，或提供 buyerId");
        }

        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(acc);
        // IM/滑块 cookie（x5sec）与登录 cookie 合并，用于 IM 连接与 MTOP 风控后重试
        if (acc.getImCookieHeader() != null && !acc.getImCookieHeader().isBlank()) {
            mtopClient.setImCookieHeader(acc.getImCookieHeader());
        }
        XianyuMessageApiService msgApi = new XianyuMessageApiService(mtopClient);

        // 通过 IM 长连接发送文本消息
        // 风控链路：ensureAccs/connect 拿 token 被 punish → 抛 IllegalStateException(含 punish URL)
        // → 抽 URL 调 captchaSolver → 拿到 x5sec 写入 imCookieHeader → 重建 mtopClient + msgApi 重试
        JsonNode sendResp = null;
        String lastRiskError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                sendResp = msgApi.sendMessage(request.getSessionId(), request.getContent(), selfUserId, peerUserId);
                break;
            } catch (IllegalStateException ie) {
                String msg = ie.getMessage() != null ? ie.getMessage() : "";
                boolean isRisk = msg.contains("FAIL_SYS_USER_VALIDATE") || msg.contains("punish")
                        || msg.contains("captcha") || msg.contains("RGV587_ERROR")
                        || msg.contains("FAIL_SYS_TOKEN_EXOIRED")
                        || msg.contains("FAIL_SYS_TOKEN_EMPTY")
                        || msg.contains("FAIL_SYS_ILLEGAL_REQUEST");
                if (!isRisk || attempt > 0) {
                    // 非风控异常，或重试后仍失败：原样抛
                    throw ie;
                }
                lastRiskError = msg;
                log.warn("[MESSAGE] sendMessage hit risk control on attempt {}, solving captcha...", attempt + 1);
                boolean solved = solveCaptchaForSend(acc, msg);
                if (!solved) {
                    // 滑块没解出来：把 punish URL 带回去给前端，而不是抱一个赤裸的 IllegalStateException
                    throw new IllegalStateException("发送失败：闲鱼风控拦截，滑块未通过。错误摘要："
                            + truncate(msg, 300), ie);
                }
                // 滑块通过：用新 cookie 重建 mtopClient / msgApi，下一轮重试发送
                mtopClient = xianyuMtopClientFactory.create(acc);
                mtopClient.setImCookieHeader(acc.getImCookieHeader());
                msgApi = new XianyuMessageApiService(mtopClient);
            }
        }
        if (sendResp == null) {
            // 重试后仍拿不到响应（理论上上面 catch 已抛过），保险兜底
            throw new IllegalStateException("sendMessage returned null after retry, lastRisk=" + truncate(lastRiskError, 200));
        }
        // 异步帧立即返回合成 ack（code=200, async=true），发送是否真正成功要靠
        // pushListener 监听 sendByReceiverScope 回执或买家侧确认。
        // 这里只要 WSS 写出没抛异常就认为「已发出」，落本地 OUTGOING 记录。
        // 注意：合成响应里带 mid（sendFrameAsync 写入的帧 mid），取出落到 msg.msgId，
        // 上游（虚拟发货）据此存进 virtual_ship_task.message_id，pushListener 收到回执按 mid 匹配回写 SUCCESS。
        String sentMid = sendResp.path("mid").asText("");

        // 构造本地落库记录
        XianyuMessage msg = new XianyuMessage();
        msg.setAccountId(request.getAccountId());
        msg.setSessionId(request.getSessionId());
        // 优先用 sendFrameAsync 合成响应里的 mid；拿不到时回退到本地合成 msgId。
        // mid 也是帧的唯一标识，且服务端回执帧会带同一 mid，能用于送达匹配。
        msg.setMsgId(!sentMid.isBlank() ? sentMid
                : "local-out-" + System.currentTimeMillis() + "-" + request.getAccountId());
        msg.setSenderId(selfUserId);
        msg.setSenderName(acc.getDisplayName() != null ? acc.getDisplayName() : acc.getAccountName());
        msg.setContent(request.getContent());
        msg.setMsgType("TEXT");
        msg.setDirection("OUTGOING");
        msg.setAutoReply(Boolean.TRUE.equals(request.getAutoReply()));
        msg.setMessageTime(LocalDateTime.now());
        msg.setCreatedAt(LocalDateTime.now());
        msg.setUpdatedAt(LocalDateTime.now());
        messageMapper.insert(msg);
        // 人工接管：仅客服真人显式发送（manualReply=true）时触发。
        // 不能用 autoReply=false 判断：虚拟发货等系统消息也复用该标记，会误暂停会话。
        if (conversationTakeoverService != null && Boolean.TRUE.equals(request.getManualReply())) {
            conversationTakeoverService.markTakeover(request.getAccountId(), msg.getSessionId());
        }
        return msg;
    }

    public void saveIncomingMessage(XianyuMessage msg) {
        msg.setCreatedAt(LocalDateTime.now());
        msg.setUpdatedAt(LocalDateTime.now());
        messageMapper.insert(msg);
        // 仅对"收到的买家消息"发布通知（自动回复的 OUTGOING 不触发）
        if ("INCOMING".equals(msg.getDirection())) {
            publishIncomingMessage(msg);
        }
    }

    /**
     * 新买家消息站内/站外通知统一入口。
     * 定时同步、LWP 落库、WebSocket 入口都走这里，保证 NEW_MESSAGE 事件变量完整。
     */
    private void publishIncomingMessage(XianyuMessage msg) {
        if (msg == null || !"INCOMING".equals(msg.getDirection())) {
            return;
        }
        Long accountId = msg.getAccountId();
        String accountName = accountName(accountId);
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("accountName", accountName != null ? accountName : "");
        vars.put("content", msg.getContent() != null ? msg.getContent() : "");
        vars.put("sessionId", msg.getSessionId() != null ? msg.getSessionId() : "");
        vars.put("senderId", msg.getSenderId() != null ? msg.getSenderId() : "");
        vars.put("senderName", msg.getSenderName() != null ? msg.getSenderName() : "");
        eventPublisher.publishEvent(new NotifyEvent("NEW_MESSAGE", accountId, accountName, vars));
    }

    private String accountName(Long accountId) {
        cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount a =
                accountMapper.selectById(accountId);
        if (a == null) return String.valueOf(accountId);
        return a.getDisplayName() != null ? a.getDisplayName() : a.getAccountName();
    }

    /**
     * 同步/轮询链路只自动回复新近消息，避免首次同步历史消息时批量刷屏。
     */
    private boolean shouldAutoReplySyncedMessage(XianyuMessage msg) {
        if (msg == null || msg.getMessageTime() == null) {
            return false;
        }
        return !msg.getMessageTime().isBefore(LocalDateTime.now().minusMinutes(3));
    }

    /**
     * 自动回复（异步）：把 AI 调用 + 发送回复提交到独立线程池，立即返回不阻塞消息同步链路。
     * AI 调用慢（数秒级），若与消息同步共线程会占住同步线程导致链路阻塞。
     * 异步跑完后会自动调 sendMessage 把回复发给买家，并发 AUTO_REPLY_SENT/FAILED 通知事件。
     * @return null（异步任务已提交，同步链路不需要返回值）
     */
    public String autoReplyIfNeeded(Long accountId, XianyuMessage incomingMessage) {
        if (incomingMessage == null || !"INCOMING".equals(incomingMessage.getDirection())) {
            return null;
        }
        // 系统消息（tip/提醒/订单卡片，如"你已发货"/"买家已确认收货"/订单 dxCard）不是买家真实消息，不触发自动回复。
        // 过滤兜底：
        //   a) msgType 已标 SYSTEM：LWP 链路 parseLwpContent 把 contentType=14 的 tip 消息落库时赋的；
        //   b) content 是 JSON 字符串（WebSocket/轮询链路直接存原始 JSON，msgType 仍为 TEXT）：
        //      contentType=14（tip/系统提示）或 contentType=26/28（dxCard 订单卡片）均属系统消息，
        //      直接跳过——否则 AI 会对着订单卡片连发"拍下了还没付款"等无意义回复刷屏；
        //   c) content 含「系统消息」前缀或匹配闲鱼 tip/reminder 话术：纯文本链路的兜底。
        String content = incomingMessage.getContent();
        boolean isSystemJson = false;
        if ("SYSTEM".equals(incomingMessage.getMsgType())) {
            isSystemJson = true;
        } else if (content != null && content.trim().startsWith("{")) {
            // JSON 消息：按 contentType 判断是否系统消息
            isSystemJson = content.contains("\"contentType\":14")
                    || content.contains("\"contentType\":26")
                    || content.contains("\"contentType\":28");
        }
        boolean isSystemText = content != null && (content.startsWith("【系统消息】")
                || content.contains("已确认收货") || content.contains("交易成功")
                || content.contains("给ta一个评价") || content.contains("给个评价")
                || content.contains("说说这次的交易体验")
                || content.contains("已发货") || content.contains("已付款")
                || content.contains("订单提醒") || content.contains("加购提醒"));
        boolean isSystem = isSystemJson || isSystemText;
        if (isSystem) {
            log.info("[MESSAGE] auto reply skipped (system message): msgId={} session={} type={} contentHead={}",
                    incomingMessage.getMsgId(), incomingMessage.getSessionId(), incomingMessage.getMsgType(),
                    content == null ? "" : content.length() > 40 ? content.substring(0, 40) : content);
            return null;
        }
        // 无内容（图片等媒体消息可能无文本）或无发送者，不触发自动回复
        if (incomingMessage.getContent() == null || incomingMessage.getContent().isBlank()) {
            return null;
        }
        if (incomingMessage.getSenderId() == null || incomingMessage.getSenderId().isBlank()) {
            return null;
        }
        // 消息级去重：同一 msgId 只触发一次自动回复（WSS 推送 + 轮询同步两条路径都会调本方法）
        String msgKey = incomingMessage.getMsgId();
        if (msgKey != null && !msgKey.isBlank()) {
            if (!autoRepliedMsgIds.add(msgKey)) {
                log.info("[MESSAGE] auto reply skipped (already replied): msgId={} session={}", msgKey, incomingMessage.getSessionId());
                return null;
            }
            // 集合会无限增长，定期清理超 1000 条时清最早的（内存兜底，DB 已有 msgId 唯一约束做持久化兜底）
            if (autoRepliedMsgIds.size() > 1000) {
                autoRepliedMsgIds.clear();
            }
        }
        // 复制一份消息快照，避免异步任务里读到被改的 entity
        XianyuMessage snapshot = new XianyuMessage();
        snapshot.setAccountId(accountId);
        snapshot.setSessionId(incomingMessage.getSessionId());
        snapshot.setSenderId(incomingMessage.getSenderId());
        snapshot.setContent(incomingMessage.getContent());
        snapshot.setDirection(incomingMessage.getDirection());
        snapshot.setMessageTime(incomingMessage.getMessageTime());
        // 透传业务关联键，供异步自动回复里做 商品/订单 上下文解析与 首次咨询 判定
        snapshot.setMsgId(incomingMessage.getMsgId());
        snapshot.setMsgType(incomingMessage.getMsgType());
        snapshot.setBizItemId(incomingMessage.getBizItemId());
        snapshot.setBizOrderId(incomingMessage.getBizOrderId());
        snapshot.setBizBuyerId(incomingMessage.getBizBuyerId());

        autoReplyExecutor.execute(() -> {
            try {
                String reply = autoReplyNow(accountId, snapshot);
                if (reply != null && !reply.isBlank()) {
                    log.info("[MESSAGE] auto reply sent async: account={} session={} replyLen={}",
                            accountId, snapshot.getSessionId(), reply.length());
                } else {
                    log.info("[MESSAGE] auto reply async no match: account={} session={}",
                            accountId, snapshot.getSessionId());
                }
            } catch (Exception e) {
                log.warn("[MESSAGE] auto reply async failed account={} session={}: {}",
                        accountId, snapshot.getSessionId(), e.getMessage());
            }
        });
        return null;
    }

    /**
     * AI 客服 AUTO 接管：识别意图 → 按策略生成回复 → 返回内容。
     * 配置为「转人工」的意图返回 null（不自动发送，交人工处理）。
     */
    private String aiCsAutoReply(Long accountId, XianyuMessage incomingMessage) {
        try {
            cn.net.rjnetwork.xianyu.manager.cs.model.AiCsMessage aiMsg = aiCsEngine.handleIncomingMessage(
                    accountId,
                    stripGoofishSuffix(incomingMessage.getSenderId()),
                    incomingMessage.getSenderName(),
                    incomingMessage.getContent(),
                    null);
            if (aiMsg == null || aiMsg.getContent() == null || aiMsg.getContent().isBlank()) {
                return null;
            }
            // 转人工意图：落库留痕但不自动发送
            if (aiCsEngine.isTransferIntent(accountId, aiMsg.getIntent())) {
                log.info("[MESSAGE] AI CS intent {} marked transfer-to-human, skip auto send: account={} session={}",
                        aiMsg.getIntent(), accountId, incomingMessage.getSessionId());
                return null;
            }
            logServiceLike(aiMsg, accountId);
            return aiMsg.getContent();
        } catch (Exception e) {
            log.warn("[MESSAGE] AI CS auto reply failed: account={} session={} err={}",
                    accountId, incomingMessage.getSessionId(), e.getMessage());
            return null;
        }
    }

    /** AI 客服接管回复记录到自动回复日志（便于命中统计与排查）。 */
    private void logServiceLike(cn.net.rjnetwork.xianyu.manager.cs.model.AiCsMessage aiMsg, Long accountId) {
        try {
            eventPublisher.publishEvent(new NotifyEvent("AI_CS_AUTO_REPLIED", accountId, "AI 客服",
                    Map.of("intent", aiMsg.getIntent() == null ? "" : aiMsg.getIntent())));
        } catch (Exception ignored) {
        }
    }

    /**
     * 自动回复（同步执行）：检查消息是否命中规则，命中后真实调用闲鱼 IM 发送并发布站内/站外通知。
     * 仅供异步包装、测试接口、手动触发使用，不要直接在消息同步链路里调（会阻塞）。
     */
    public String autoReplyNow(Long accountId, XianyuMessage incomingMessage) {
        if (incomingMessage == null || !"INCOMING".equals(incomingMessage.getDirection())) {
            return null;
        }
        // 买家 id（sender_id 去 @goofish 后缀）用于「买家→最近订单→商品」反查上下文：
        // sessionId 是会话 cid 而非商品 itemId，单靠它解析不出商品
        String buyerId = incomingMessage.getSenderId();
        if (buyerId != null && buyerId.contains("@")) {
            buyerId = buyerId.split("@")[0].trim();
        }
        // 人工接管：客服真人回复过该会话后，按配置在暂停窗口内抑制自动回复（对齐 Ydisks-Xianyu-Helper）。
        //   ALL      → 关键词规则与 AI 兜底全部跳过（完全交还人工）；
        //   AI_ONLY  → 仅跳过 AI 兜底，关键词精准问答照常放行。
        String takeoverScope = conversationTakeoverService != null
                ? conversationTakeoverService.pausedScope(accountId, incomingMessage.getSessionId())
                : null;
        if (ConversationTakeoverService.SCOPE_ALL.equals(takeoverScope)) {
            log.info("[人工接管] 账号 {} 会话 {} 接管中，跳过关键词与 AI 自动回复", accountId, incomingMessage.getSessionId());
            return null;
        }
        // 商品专属回复场景：本会话首条买家消息 → FIRST_INQUIRY（BOT-D1）；非首条只走常规三层
        String itemReplyScene = null;
        if (incomingMessage.getBizItemId() != null && !incomingMessage.getBizItemId().isBlank()) {
            try {
                int incomingCount = messageMapper.countIncomingBySession(accountId, incomingMessage.getSessionId());
                if (incomingCount <= 1) itemReplyScene = "FIRST_INQUIRY";
            } catch (Exception e) {
                log.debug("[商品专属回复] 统计会话消息数失败(忽略): {}", e.getMessage());
            }
        }
        cn.net.rjnetwork.xianyu.manager.rule.service.RuleService.ReplyDecision decision = ruleService.autoReplyDecision(
                accountId, incomingMessage.getContent(), incomingMessage.getSessionId(), buyerId,
                incomingMessage.getBizItemId(), incomingMessage.getBizOrderId(),
                incomingMessage.getSenderName(), itemReplyScene);
        String reply = decision != null ? decision.reply() : null;

        // 商品分组：定位本次会话关联商品的分组，取分组级回复策略与 Agent 绑定。
        Long groupId = null;
        if (productGroupService != null && incomingMessage.getBizItemId() != null
                && !incomingMessage.getBizItemId().isBlank()) {
            try {
                cn.net.rjnetwork.xianyu.manager.product.model.XianyuProductGroup g =
                        productGroupService.resolveByItemId(accountId, incomingMessage.getBizItemId());
                if (g != null) {
                    groupId = g.getId();
                    if (Boolean.FALSE.equals(g.getReplyEnabled())) {
                        log.info("[商品分组] 分组「{}」已关闭自动回复，跳过 AI/Agent 兜底", g.getName());
                        return null;
                    }
                }
            } catch (Exception e) {
                log.debug("[商品分组] 解析分组失败(忽略): {}", e.getMessage());
            }
        }

        // 外部 Agent 回复（对齐 Ydisks-Xianyu-Helper）：关键词未命中时先问外部 Agent，
        // 分组绑定的 Agent 优先于账号/全局配置；Agent 无结果再落内置 AI 客服。
        if ((reply == null || reply.isBlank()) && takeoverScope == null
                && agentConfigService != null && agentReplyClient != null) {
            try {
                cn.net.rjnetwork.xianyu.manager.agent.model.XianyuAgentConfig agentCfg =
                        agentConfigService.resolve(accountId, groupId);
                if (agentCfg != null) {
                    reply = agentReplyClient.reply(agentCfg, incomingMessage.getContent(),
                            incomingMessage.getSessionId(), buyerId);
                }
            } catch (Exception e) {
                log.warn("[Agent] 外部 Agent 回复异常(回退 AI): {}", e.getMessage());
            }
        }

        // 规则/关键词/AI 接管/兜底均未命中 → AI 客服 AUTO 模式接管（此前 AiCsEngine 从未接入真实消息链路）
        // 人工接管(AI_ONLY)期间跳过 AI 兜底，把对话交还真人。
        if ((reply == null || reply.isBlank()) && takeoverScope == null && aiCsEngine != null
                && aiCsEngine.isAutoReplyEnabled(accountId)) {
            reply = aiCsAutoReply(accountId, incomingMessage);
        }
        if (reply == null || reply.isBlank()) {
            return reply;
        }
        String accountName = safe(accountName(accountId));
        try {
            MessageSendRequest req = new MessageSendRequest();
            req.setAccountId(accountId);
            req.setSessionId(incomingMessage.getSessionId());
            req.setBuyerId(stripGoofishSuffix(incomingMessage.getSenderId()));
            req.setContent(reply);
            req.setAutoReply(true);
            sendMessage(req);
            // 发送成功后记录商品专属回复使用次数（预览/未发送不计数）
            if (decision != null && decision.itemReplyId() != null && itemReplyService != null) {
                try {
                    itemReplyService.recordUse(decision.itemReplyId());
                } catch (Exception e) {
                    log.debug("[商品专属回复] recordUse 失败(忽略): {}", e.getMessage());
                }
            }

            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("accountName", accountName);
            vars.put("sessionId", safe(incomingMessage.getSessionId()));
            vars.put("content", reply);
            eventPublisher.publishEvent(new NotifyEvent("AUTO_REPLY_SENT", accountId, accountName, vars));
            return reply;
        } catch (Exception e) {
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("accountName", accountName);
            vars.put("sessionId", safe(incomingMessage.getSessionId()));
            vars.put("content", safe(incomingMessage.getContent()));
            vars.put("reason", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            eventPublisher.publishEvent(new NotifyEvent("AUTO_REPLY_FAILED", accountId, accountName, vars));
            log.warn("[MESSAGE] auto reply failed account={} session={}: {}", accountId, incomingMessage.getSessionId(), e.getMessage());
            return null;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
