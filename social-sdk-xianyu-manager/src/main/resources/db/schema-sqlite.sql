-- ============================================================================
-- 闲鱼多账号管理平台 — 全量初始化脚本（SQLite 方言）
-- ----------------------------------------------------------------------------
-- 单一事实来源：本文件即全库结构，包含业务表 + 代理池表 + 索引，全部幂等
-- （CREATE TABLE/INDEX IF NOT EXISTS）。启动时由 DatabaseInitializer 调度：
--   首次启动（空库）→ 逐条执行本文件全部语句
--   非首次启动     → 只补建缺失的表/索引，再走列级 ensure* 与 MigrationStep
-- 请勿再拆分子脚本；新增表/列一律改本文件（列级 ALTER 走 ensure* 或 MigrationStep）。
-- ============================================================================

-- 管理员用户表
CREATE TABLE IF NOT EXISTS admin_user (
    id INTEGER PRIMARY KEY,
    username VARCHAR(64) UNIQUE NOT NULL,
    password_hash VARCHAR(256) NOT NULL,
    display_name VARCHAR(128),
    email VARCHAR(128),
    phone VARCHAR(32),
    role_level INTEGER DEFAULT 1,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 闲鱼账号表
CREATE TABLE IF NOT EXISTS xianyu_account (
    id INTEGER PRIMARY KEY,
    account_name VARCHAR(64) NOT NULL,
    user_id VARCHAR(64),
    display_name VARCHAR(128),
    cookie_header TEXT,
    cookies_json TEXT,
    im_cookie_header TEXT,
    im_device_id VARCHAR(128),
    im_access_token TEXT,
    im_token_expires_at DATETIME,
    status VARCHAR(16) DEFAULT 'ACTIVE',
    remark VARCHAR(256),
    last_error VARCHAR(512),
    last_login_at DATETIME,
    last_keepalive_at DATETIME,
    cookie_expires_at DATETIME,
    -- ===== Chrome 容器隔离字段 =====
    -- 账号独占 Chrome user-data-dir 路径
    chrome_profile_path VARCHAR(512),
    -- 账号独占 Chrome CDP 端口
    cdp_port INTEGER,
    -- 账号绑定的代理 URL（http://host:port 或 socks5://host:port）
    proxy_url VARCHAR(256),
    -- Chrome 容器当前状态（RUNNING/CRASHED/STOPPED 等）
    chrome_status VARCHAR(32),
    -- Chrome 容器崩溃次数
    chrome_crash_count INTEGER DEFAULT 0,
    -- Chrome 容器指纹 seed（用于派生反检测噪声）
    chrome_seed BIGINT,
    -- Chrome 容器启动时间
    chrome_launched_at DATETIME,
    -- 个人信息（从闲鱼 API 获取）
    avatar VARCHAR(512),
    introduction TEXT,
    ip_location VARCHAR(64),
    followers INTEGER DEFAULT 0,
    following INTEGER DEFAULT 0,
    sold_count INTEGER DEFAULT 0,
    purchase_count INTEGER DEFAULT 0,
    collection_count INTEGER DEFAULT 0,
    on_sale_count INTEGER DEFAULT 0,
    shop_level VARCHAR(32),
    credit_score INTEGER DEFAULT 0,
    review_num INTEGER DEFAULT 0,
    profile_synced_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 商品表
CREATE TABLE IF NOT EXISTS xianyu_product (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    item_id VARCHAR(64),
    title VARCHAR(256) NOT NULL,
    price REAL,
    original_price REAL,
    stock INTEGER DEFAULT 0,
    status VARCHAR(16) DEFAULT 'DRAFT',
    group_id INTEGER,
    category_id VARCHAR(64),
    images TEXT,
    description TEXT,
    videos TEXT, -- 视频 URL 的 JSON 数组
    goods_type VARCHAR(16) DEFAULT 'PHYSICAL', -- PHYSICAL / VIRTUAL
    deliver_type VARCHAR(16), -- CARD / ACCOUNT / LINK / FILE (虚拟商品用)
    deliver_content_template TEXT, -- 发货内容模板(虚拟商品用)
    shipping_mode VARCHAR(16) DEFAULT 'NONE', -- NONE=无需邮寄/FREE=包邮/DISTANCE=按距离计费
    detail_url VARCHAR(512),
    image_url VARCHAR(512), -- 主图 URL（商品列表返回的首图）
    view_count INTEGER DEFAULT 0,
    favorite_count INTEGER DEFAULT 0,
    raw_data TEXT,
    auction_type VARCHAR(32),
    item_status_raw VARCHAR(32),
    post_info VARCHAR(64),
    image_infos TEXT,
    pic_width INTEGER,
    pic_height INTEGER,
    has_video BOOLEAN,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 消息表
CREATE TABLE IF NOT EXISTS xianyu_message (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    session_id VARCHAR(64) NOT NULL,
    msg_id VARCHAR(64),
    sender_id VARCHAR(64),
    sender_name VARCHAR(128),
    sender_avatar VARCHAR(512),
    content TEXT,
    msg_type VARCHAR(16) DEFAULT 'TEXT',
    direction VARCHAR(8) DEFAULT 'INCOMING',
    auto_reply BOOLEAN DEFAULT FALSE,
    message_time DATETIME,
    cid VARCHAR(64),
    biz_order_id VARCHAR(64),
    biz_item_id VARCHAR(64),
    biz_buyer_id VARCHAR(64),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 订单表
CREATE TABLE IF NOT EXISTS xianyu_order (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    type VARCHAR(16) DEFAULT 'BOUGHT', -- SOLD, BOUGHT
    order_id VARCHAR(64),
    item_id VARCHAR(64), -- 闲鱼商品 ID
    item_title VARCHAR(256),
    counterparty_name VARCHAR(128), -- 对手方昵称：SOLD=买家，BOUGHT=卖家
    buyer_id VARCHAR(64),
    seller_id VARCHAR(64),
    order_detail_url VARCHAR(512),
    raw_data TEXT,
    amount REAL,
    status VARCHAR(32) DEFAULT 'PENDING',
    trade_status_enum VARCHAR(32), -- 闲鱼原始状态枚举 (tradeStatusEnum)
    order_status VARCHAR(32) DEFAULT 'CREATED', -- BOT-O1 订单状态机：CREATED/PAID/SHIPPED/DELIVERED/COMPLETED/REFUNDING/REFUNDED/CLOSED
    pre_refund_status VARCHAR(32), -- BOT-O1 退款前状态快照，退款取消/驳回后回滚用
    is_seller INTEGER DEFAULT 0, -- 是否为卖家订单
    tracking_no VARCHAR(64),
    order_time DATETIME, -- 订单创建时间(来自闲鱼 API)
    goods_type VARCHAR(16) DEFAULT 'PHYSICAL',
    product_id INTEGER, -- 关联本地商品 id（订单同步时按 item_id 反查回填）
    require_virtual_ship INTEGER DEFAULT 0,
    virtual_shipped_at DATETIME,
    auto_receipt_at DATETIME,
    receipt_reminded_at DATETIME,
    deliver_content TEXT, -- 实际发货内容快照
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 关键词/自动回复规则表
CREATE TABLE IF NOT EXISTS xianyu_keyword_rule (
    id INTEGER PRIMARY KEY,
    account_id INTEGER,
    rule_name VARCHAR(128),
    reply_type VARCHAR(16) DEFAULT 'KEYWORD', -- KEYWORD, AI, AUTO
    keyword VARCHAR(256),
    match_type VARCHAR(16) DEFAULT 'CONTAINS',
    reply_text TEXT,
    enabled BOOLEAN DEFAULT TRUE,
    priority INTEGER DEFAULT 100,
    action VARCHAR(16), -- 触发动作: POLISH / SUPER_POLISH / null(仅回复)
    action_target_item_id VARCHAR(64), -- 动作目标 itemId(null 时取最近在架商品)
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 自动回复日志表
CREATE TABLE IF NOT EXISTS xianyu_auto_reply_log (
    id INTEGER PRIMARY KEY,
    account_id INTEGER,
    rule_id INTEGER,
    rule_name VARCHAR(128),
    reply_type VARCHAR(16),
    keyword VARCHAR(256),
    buyer_message TEXT,
    reply_text TEXT,
    matched BOOLEAN DEFAULT FALSE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- 自动回复全局配置表（按账号）
CREATE TABLE IF NOT EXISTS xianyu_auto_reply_config (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL UNIQUE,
    -- AI 配置
    ai_enabled BOOLEAN DEFAULT FALSE,
    ai_provider VARCHAR(32),
    ai_api_key VARCHAR(512),
    api_url VARCHAR(512),
    ai_model VARCHAR(64),
    ai_model_id BIGINT, -- 关联的 AI 模型 ID（ai_model.id），对应实体 aiModelId
    ai_system_prompt TEXT,
    ai_temperature REAL DEFAULT 0.7,
    -- 兜底自动回复
    auto_reply_enabled BOOLEAN DEFAULT FALSE,
    welcome_message TEXT,
    fallback_reply TEXT,
    idle_timeout_minutes INTEGER DEFAULT 30,
    idle_reply TEXT,
    offline_reply_enabled BOOLEAN DEFAULT FALSE,
    offline_reply TEXT,
    -- 全局配置
    notify_on_new_message BOOLEAN DEFAULT TRUE,
    include_chat_history BOOLEAN DEFAULT TRUE,
    -- 人工接管（真人回复后暂停该会话自动回复，对齐 Ydisks-Xianyu-Helper）
    manual_takeover_enabled BOOLEAN DEFAULT FALSE,
    manual_takeover_scope VARCHAR(16) DEFAULT 'ALL',
    manual_takeover_minutes INTEGER DEFAULT 30,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 人工接管会话表：真人回复后该会话自动回复暂停至 pause_until
CREATE TABLE IF NOT EXISTS xianyu_conversation_takeover (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    session_id VARCHAR(128) NOT NULL,
    pause_until DATETIME NOT NULL,
    scope VARCHAR(16) DEFAULT 'ALL',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_takeover_account_session ON xianyu_conversation_takeover(account_id, session_id);
CREATE INDEX IF NOT EXISTS idx_takeover_pause_until ON xianyu_conversation_takeover(pause_until);

-- 商品分组表（分组级回复/Agent 绑定）
CREATE TABLE IF NOT EXISTS xianyu_product_group (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    name VARCHAR(64) NOT NULL,
    sort INTEGER DEFAULT 100,
    agent_config_id INTEGER,
    reply_enabled BOOLEAN,
    remark VARCHAR(256),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_product_group_account ON xianyu_product_group(account_id);

-- 外部 Agent 回复配置表（Dify / FastGPT / OpenAI 兼容 / 自定义 HTTP）
CREATE TABLE IF NOT EXISTS xianyu_agent_config (
    id INTEGER PRIMARY KEY,
    account_id INTEGER,
    group_id INTEGER,
    name VARCHAR(64) NOT NULL,
    protocol VARCHAR(16) NOT NULL DEFAULT 'CUSTOM',
    base_url VARCHAR(512) NOT NULL,
    api_key VARCHAR(1024),
    app_id VARCHAR(128),
    response_paths VARCHAR(256),
    timeout_ms INTEGER DEFAULT 20000,
    priority INTEGER DEFAULT 100,
    enabled BOOLEAN DEFAULT TRUE,
    remark VARCHAR(256),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_agent_config_account ON xianyu_agent_config(account_id);

-- 审计日志表
CREATE TABLE IF NOT EXISTS audit_log (
    id INTEGER PRIMARY KEY,
    operator_id INTEGER,
    operator_name VARCHAR(128),
    action VARCHAR(256),
    resource_type VARCHAR(64),
    resource_id VARCHAR(64),
    detail TEXT,
    ip_address VARCHAR(64),
    action_time DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 钱包表
CREATE TABLE IF NOT EXISTS xianyu_wallet (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL UNIQUE,
    balance REAL DEFAULT 0,
    frozen_amount REAL DEFAULT 0,
    available_balance REAL DEFAULT 0,
    total_assets REAL DEFAULT 0,
    withdrawable_amount REAL DEFAULT 0,
    alipay_account VARCHAR(128),
    alipay_real_name VARCHAR(64),
    bank_card VARCHAR(64),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 钱包交易记录表
CREATE TABLE IF NOT EXISTS xianyu_wallet_transaction (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    transaction_id VARCHAR(64),
    type VARCHAR(16) DEFAULT 'EXPENSE',
    biz_type VARCHAR(32),
    amount REAL,
    balance_after REAL,
    description TEXT,
    status VARCHAR(16),
    trade_no VARCHAR(64),
    transaction_time DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 收藏关注表
CREATE TABLE IF NOT EXISTS xianyu_collect (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    target_type VARCHAR(16) DEFAULT 'ITEM',
    target_id VARCHAR(64),
    target_name VARCHAR(256),
    -- 新增：状态跟踪 / 降价监控字段（收藏关注改造 2026-12）
    target_image VARCHAR(512),
    current_price REAL,
    last_price REAL,
    original_price REAL,
    price_updated_at DATETIME,
    target_status VARCHAR(16) DEFAULT 'UNKNOWN',
    follow_status VARCHAR(16),
    source VARCHAR(16) DEFAULT 'MANUAL',
    track_enabled INTEGER DEFAULT 1,
    last_tracked_at DATETIME,
    status_raw VARCHAR(64),
    seller_id VARCHAR(64),
    detail_url VARCHAR(512),
    target_meta TEXT,
    target_price REAL,
    group_name VARCHAR(32),
    target_item_count INTEGER,
    collected_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 创建索引
CREATE INDEX IF NOT EXISTS idx_xianyu_product_account ON xianyu_product(account_id);
CREATE INDEX IF NOT EXISTS idx_xianyu_product_status ON xianyu_product(status);
CREATE INDEX IF NOT EXISTS idx_xianyu_product_item_id ON xianyu_product(item_id);
-- 会话内取最新一条 / 历史分页：ORDER BY message_time DESC, id DESC LIMIT n
-- 把 message_time 放进索引，才能「反向索引扫描取前 n 条」，否则要按 session 取出全部消息再排序
CREATE INDEX IF NOT EXISTS idx_xianyu_message_session_time ON xianyu_message(account_id, session_id, message_time);
-- 按买家反查会话（sender_id 双形态 OR 匹配）与按订单号 LIKE 反查，都靠 account_id + message_time 倒序扫描
CREATE INDEX IF NOT EXISTS idx_xianyu_message_sender ON xianyu_message(account_id, sender_id, message_time);
CREATE INDEX IF NOT EXISTS idx_xianyu_message_time ON xianyu_message(account_id, message_time);
-- 消息去重：每条入库前都要按 msg_id 查重（WSS 推送 + 轮询同步双路径），
-- 没有索引时这张表越大越慢，属于最热路径上的全表扫
CREATE INDEX IF NOT EXISTS idx_xianyu_message_msg_id ON xianyu_message(msg_id);
-- 订单同步每 2 分钟按 account_id + order_id 逐条 upsert；account_id 单列索引是它的前缀，故合并为复合索引
CREATE INDEX IF NOT EXISTS idx_xianyu_order_account_order ON xianyu_order(account_id, order_id);
CREATE INDEX IF NOT EXISTS idx_xianyu_keyword_rule_account ON xianyu_keyword_rule(account_id);
CREATE INDEX IF NOT EXISTS idx_audit_log_action ON audit_log(action);
CREATE INDEX IF NOT EXISTS idx_xianyu_wallet_account ON xianyu_wallet(account_id);
CREATE INDEX IF NOT EXISTS idx_xianyu_wallet_transaction_account ON xianyu_wallet_transaction(account_id);
CREATE INDEX IF NOT EXISTS idx_xianyu_collect_account ON xianyu_collect(account_id);
-- 降价/下架跟踪：按账号+状态/跟踪开关取被跟踪目标
CREATE INDEX IF NOT EXISTS idx_xianyu_collect_account_status ON xianyu_collect(account_id, target_status);
CREATE INDEX IF NOT EXISTS idx_xianyu_collect_account_track ON xianyu_collect(account_id, track_enabled, target_type);

-- 收藏目标变动事件（降价/下架/恢复/售出/关注变化），供「变动记录」Tab 与通知去重
CREATE TABLE IF NOT EXISTS xianyu_collect_event (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    collect_id INTEGER,
    target_type VARCHAR(16),
    target_id VARCHAR(64),
    target_name VARCHAR(256),
    event_type VARCHAR(32) NOT NULL,
    old_value VARCHAR(128),
    new_value VARCHAR(128),
    message VARCHAR(512),
    notified INTEGER DEFAULT 0,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_xianyu_collect_event_account ON xianyu_collect_event(account_id, created_at);
CREATE INDEX IF NOT EXISTS idx_xianyu_collect_event_type ON xianyu_collect_event(account_id, event_type, created_at);

-- 收藏目标价格历史（G2）：每次价格变化 append 一条，供前端画价格曲线
CREATE TABLE IF NOT EXISTS xianyu_collect_price_history (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    collect_id INTEGER NOT NULL,
    price REAL NOT NULL,
    source VARCHAR(16),
    recorded_at DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_xianyu_collect_price_hist_account ON xianyu_collect_price_history(account_id, collect_id, recorded_at DESC);

-- ======================== AI 模块 ========================

-- AI 厂商表（OpenAI 兼容协议：api_base_url + api_key 即可接入）
CREATE TABLE IF NOT EXISTS ai_provider (
    id INTEGER PRIMARY KEY,
    name VARCHAR(64) NOT NULL UNIQUE,           -- 展示名（如 Agnes AI / OpenAI / DeepSeek）
    api_base_url VARCHAR(256) NOT NULL,          -- API 端点（如 https://apihub.agnes-ai.com/v1）
    api_key VARCHAR(512) NOT NULL,               -- API Key（明文存储，生产可加对称加密）
    provider_type VARCHAR(32) DEFAULT 'OPENAI_COMPATIBLE',
    enabled BOOLEAN DEFAULT TRUE,
    remark VARCHAR(256),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- AI 模型表
CREATE TABLE IF NOT EXISTS ai_model (
    id INTEGER PRIMARY KEY,
    provider_id INTEGER NOT NULL,
    model_name VARCHAR(128) NOT NULL,            -- 模型标识（如 agnes-2.0-flash）
    display_name VARCHAR(128),                   -- 展示名
    model_type VARCHAR(16) NOT NULL,             -- TEXT / IMAGE / VIDEO
    capabilities TEXT,                           -- JSON 能力标签（streaming / tools / thinking / image_input）
    default_temperature REAL DEFAULT 0.7,
    default_max_tokens INTEGER DEFAULT 1024,
    enabled BOOLEAN DEFAULT TRUE,
    remark VARCHAR(256),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (provider_id) REFERENCES ai_provider(id),
    UNIQUE (provider_id, model_name)
);

CREATE INDEX IF NOT EXISTS idx_ai_model_provider ON ai_model(provider_id);
CREATE INDEX IF NOT EXISTS idx_ai_model_type ON ai_model(model_type);

-- ======================== 通知模块 ========================
-- 通知通道（邮件 SMTP / Webhook 机器人）。config_json 密文存储敏感配置。
CREATE TABLE IF NOT EXISTS notify_channel (
    id INTEGER PRIMARY KEY,
    type VARCHAR(16) NOT NULL,            -- EMAIL, WEBHOOK, SMS
    name VARCHAR(128) NOT NULL,
    enabled BOOLEAN DEFAULT TRUE,
    config_json TEXT,                     -- AES 加密后的 JSON 配置
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 通知模板（按场景）。场景常量见 NotifyScenario。
CREATE TABLE IF NOT EXISTS notify_template (
    id INTEGER PRIMARY KEY,
    scenario VARCHAR(64) NOT NULL UNIQUE,
    title_tpl TEXT,
    body_tpl TEXT,
    enabled BOOLEAN DEFAULT TRUE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 订阅规则：场景 -> 通道 + 接收范围
CREATE TABLE IF NOT EXISTS notify_subscription (
    id INTEGER PRIMARY KEY,
    scenario VARCHAR(64) NOT NULL,
    channel_id INTEGER NOT NULL,
    recipient_scope VARCHAR(16) DEFAULT 'ALL',  -- ALL / CUSTOM
    recipients TEXT,                            -- CUSTOM 时的接收人（逗号分隔/JSON）
    account_scope VARCHAR(16) DEFAULT 'ALL',    -- ALL / CUSTOM
    account_ids TEXT,                           -- CUSTOM 时的账号 ID 列表（JSON 数组）
    enabled BOOLEAN DEFAULT TRUE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- 投递日志
CREATE TABLE IF NOT EXISTS notify_log (
    id INTEGER PRIMARY KEY,
    scenario VARCHAR(64),
    channel_id INTEGER,
    channel_type VARCHAR(16),
    recipient VARCHAR(256),
    status VARCHAR(16),             -- SENT / FAILED
    payload TEXT,
    error TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    sent_at DATETIME
);

-- 站内通知收件箱
CREATE TABLE IF NOT EXISTS notify_message (
    id INTEGER PRIMARY KEY,
    account_id INTEGER,             -- 关联的闲鱼账号（可为空）
    scenario VARCHAR(64),
    title VARCHAR(256),
    content TEXT,
    is_read BOOLEAN DEFAULT FALSE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_notify_sub_scenario ON notify_subscription(scenario);
CREATE INDEX IF NOT EXISTS idx_notify_log_scenario ON notify_log(scenario);
CREATE INDEX IF NOT EXISTS idx_notify_msg_read ON notify_message(is_read);
CREATE INDEX IF NOT EXISTS idx_notify_msg_created ON notify_message(created_at);

-- 发送重试队列（失败/限频后入队，按退避重发）
CREATE TABLE IF NOT EXISTS notify_retry (
    id INTEGER PRIMARY KEY,
    scenario VARCHAR(64),
    channel_id INTEGER,
    channel_type VARCHAR(16),
    recipient VARCHAR(256),
    title TEXT,
    body TEXT,
    vars_json TEXT,               -- 触发事件的模板变量 JSON（用于重试时结构化重发）
    retry_count INTEGER DEFAULT 0,
    max_retry INTEGER DEFAULT 5,
    next_retry_at DATETIME,
    status VARCHAR(16),              -- PENDING / SENDING / DONE / GIVEN_UP
    last_error TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_notify_retry_due ON notify_retry(status, next_retry_at);

-- 每日摘要配置（单例 id=1）
CREATE TABLE IF NOT EXISTS notify_digest_config (
    id INTEGER PRIMARY KEY,
    enabled BOOLEAN DEFAULT FALSE,
    channel_id INTEGER,
    recipients TEXT,
    hour INTEGER DEFAULT 9,
    minute INTEGER DEFAULT 0,
    scenarios TEXT,                  -- JSON 数组；空=全部场景
    include_in_app BOOLEAN DEFAULT TRUE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- ======================== 虚拟商品 / 自动发货 ========================

-- 给 xianyu_order 加虚拟发货/自动收货字段（已在 CREATE TABLE 中定义，此处注释避免重复）
-- ALTER TABLE xianyu_order ADD COLUMN goods_type VARCHAR(16) DEFAULT 'PHYSICAL';
-- ALTER TABLE xianyu_order ADD COLUMN require_virtual_ship BOOLEAN DEFAULT FALSE;
-- ALTER TABLE xianyu_order ADD COLUMN virtual_shipped_at DATETIME;
-- ALTER TABLE xianyu_order ADD COLUMN auto_receipt_at DATETIME;
-- ALTER TABLE xianyu_order ADD COLUMN deliver_content TEXT;     -- 实际发货内容快照

-- 卡密池（Card / Account 类虚拟商品共用）
CREATE TABLE IF NOT EXISTS virtual_card_pool (
    id INTEGER PRIMARY KEY,
    product_id INTEGER NOT NULL,
    card_code VARCHAR(256) NOT NULL,
    card_password VARCHAR(256),
    status VARCHAR(16) DEFAULT 'AVAILABLE', -- AVAILABLE / USED / EXPIRED
    used_order_id INTEGER,
    used_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    UNIQUE(card_code),
    FOREIGN KEY (product_id) REFERENCES xianyu_product(id)
);

-- 自动发货全局配置（每账号一条）
CREATE TABLE IF NOT EXISTS virtual_ship_config (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    enabled INTEGER DEFAULT 0,
    delay_seconds INTEGER DEFAULT 0,
    auto_confirm_days INTEGER DEFAULT 7,
    confirm_receipt_message TEXT,
    notify_after_ship INTEGER DEFAULT 1,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    UNIQUE(account_id),
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id)
);

CREATE INDEX IF NOT EXISTS idx_virtual_card_pool_product ON virtual_card_pool(product_id);
CREATE INDEX IF NOT EXISTS idx_virtual_card_pool_status ON virtual_card_pool(status);
CREATE TABLE IF NOT EXISTS virtual_ship_task (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id BIGINT,
    order_id BIGINT NOT NULL UNIQUE,
    product_id BIGINT NOT NULL,
    status VARCHAR(16) DEFAULT 'PENDING',
    retry_count INTEGER DEFAULT 0,
    max_retry INTEGER DEFAULT 5,
    error_message TEXT,
    execute_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    processed_at DATETIME,
    deleted INTEGER DEFAULT 0,
    message_id VARCHAR(128),
    sent_at DATETIME
);
CREATE INDEX IF NOT EXISTS idx_virtual_ship_task_status ON virtual_ship_task(status);
CREATE INDEX IF NOT EXISTS idx_virtual_ship_task_message_id ON virtual_ship_task(message_id);
CREATE INDEX IF NOT EXISTS idx_virtual_ship_task_sent_at ON virtual_ship_task(sent_at);
CREATE INDEX IF NOT EXISTS idx_xianyu_order_require_virtual_ship ON xianyu_order(require_virtual_ship);

-- ======================== AI 客服 ========================

-- 客服会话表（按账号 + 买家分组，一个买家在一个账号下一个会话）
CREATE TABLE IF NOT EXISTS ai_cs_session (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    buyer_id VARCHAR(64) NOT NULL,
    buyer_nickname VARCHAR(64),
    product_id INTEGER,                          -- 关联商品（可为空表示闲聊）
    order_id INTEGER,                            -- 关联订单（可为空）
    status VARCHAR(16) DEFAULT 'ACTIVE',         -- ACTIVE / CLOSED / BLOCKED
    last_message_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    UNIQUE(account_id, buyer_id)
);

-- 客服消息表（完整记录买家消息 + AI/运营回复）
CREATE TABLE IF NOT EXISTS ai_cs_message (
    id INTEGER PRIMARY KEY,
    session_id INTEGER NOT NULL,
    direction VARCHAR(16),                       -- INCOMING(买家) / OUTGOING(AI/运营)
    content TEXT,
    intent VARCHAR(32),                          -- 意图分类（议价/确认商品/物流/售后/闲聊）
    intent_confidence REAL,                      -- 意图识别置信度
    ai_generated BOOLEAN DEFAULT FALSE,          -- 是否 AI 生成
    sent_by VARCHAR(16),                         -- AUTO(全自动) / AI_ASSIST(AI建议运营一键发) / HUMAN(纯手动)
    raw_ai_response TEXT,                        -- AI 原始回复（运营可能修改过）
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (session_id) REFERENCES ai_cs_session(id)
);

-- AI 知识库（商品 FAQ、通用话术，按账号隔离）
CREATE TABLE IF NOT EXISTS ai_cs_knowledge (
    id INTEGER PRIMARY KEY,
    account_id INTEGER,                          -- NULL = 全局共享
    product_id INTEGER,                          -- NULL = 通用知识
    question VARCHAR(256) NOT NULL,             -- 问题关键词 / 触发词
    answer TEXT NOT NULL,                        -- 回复内容
    category VARCHAR(32),                        -- PRICE / SHIPPING / AFTERSALES / GENERAL / PRODUCT
    priority INTEGER DEFAULT 100,                -- 优先级（越小越优先）
    is_active BOOLEAN DEFAULT TRUE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

-- AI 客服策略配置（按账号）
CREATE TABLE IF NOT EXISTS ai_cs_policy (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL UNIQUE,
    mode VARCHAR(16) DEFAULT 'ASSIST',           -- AUTO(全自动) / ASSIST(AI建议) / HYBRID(闲聊自动，议价辅助)
    auto_reply_enabled BOOLEAN DEFAULT FALSE,    -- 是否启用自动回复（AUTO 模式）
    -- 议价策略
    price_floor_pct REAL DEFAULT 0.80,           -- 底价比例（如 0.8 = 8 折是底价）
    price_step_pct REAL DEFAULT 0.05,            -- 每次降价幅度（如 0.05 = 5%）
    max_discount_steps INTEGER DEFAULT 3,        -- 最多降价几次
    -- 风控
    max_auto_replies_per_hour INTEGER DEFAULT 10, -- 单会话每小时最大自动回复数
    transfer_to_human_intents TEXT,               -- JSON: ["售后","投诉","退款"] → 这些意图转人工
    -- 话术风格
    tone VARCHAR(32) DEFAULT 'FRIENDLY',         -- FRIENDLY / PROFESSIONAL / CASUAL / HUMOROUS
    -- 时段
    enabled_from TIME,                           -- 自动回复生效时间（NULL 表示全天）
    enabled_to TIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id)
);

-- AI 客服统计表（按天汇总，用于运营查看效果）
CREATE TABLE IF NOT EXISTS ai_cs_daily_stats (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    stat_date DATE NOT NULL,
    total_sessions INTEGER DEFAULT 0,
    total_messages INTEGER DEFAULT 0,
    ai_replies INTEGER DEFAULT 0,
    human_replies INTEGER DEFAULT 0,
    auto_replies INTEGER DEFAULT 0,
    intent_price_negotiation INTEGER DEFAULT 0,  -- 议价类会话数
    intent_product_inquiry INTEGER DEFAULT 0,    -- 商品咨询数
    intent_logistics INTEGER DEFAULT 0,           -- 物流查询数
    intent_aftersales INTEGER DEFAULT 0,         -- 售后数
    avg_response_seconds INTEGER DEFAULT 0,      -- 平均响应时长（秒）
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(account_id, stat_date),
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id)
);

CREATE INDEX IF NOT EXISTS idx_ai_cs_session_account ON ai_cs_session(account_id);
CREATE INDEX IF NOT EXISTS idx_ai_cs_session_buyer ON ai_cs_session(account_id, buyer_id);
CREATE INDEX IF NOT EXISTS idx_ai_cs_message_session ON ai_cs_message(session_id);
CREATE INDEX IF NOT EXISTS idx_ai_cs_knowledge_account ON ai_cs_knowledge(account_id);
CREATE INDEX IF NOT EXISTS idx_ai_cs_daily_stats_account ON ai_cs_daily_stats(account_id);

-- ======================== AI 运营 ========================

-- AI 运营任务表（批量上品、多账号同步等）
CREATE TABLE IF NOT EXISTS ai_ops_task (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    task_type VARCHAR(32) NOT NULL,              -- BATCH_CREATE / MULTI_ACCOUNT_SYNC / AUTO_REFRESH
    status VARCHAR(16) DEFAULT 'PENDING',         -- PENDING / RUNNING / COMPLETED / FAILED
    payload TEXT,                                 -- JSON 任务参数
    result_summary TEXT,                          -- AI 生成摘要
    error_message TEXT,
    execute_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    completed_at DATETIME,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id)
);

-- AI 建议执行记录
CREATE TABLE IF NOT EXISTS ai_ops_suggestion (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    suggestion_type VARCHAR(32),                  -- PRICE_ADJUST / REFRESH_TIME / LISTING_OPTIMIZE
    product_id INTEGER,
    suggestion_content TEXT,                      -- JSON AI 建议详情
    confidence REAL,
    adopted BOOLEAN,                              -- 运营是否采纳
    adopted_at DATETIME,
    expected_impact TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id),
    FOREIGN KEY (product_id) REFERENCES xianyu_product(id)
);

-- 运营知识库
CREATE TABLE IF NOT EXISTS ai_ops_knowledge (
    id INTEGER PRIMARY KEY,
    category VARCHAR(64),                         -- 商品品类
    knowledge_type VARCHAR(32),                   -- PRICING / DESCRIPTION_STYLE / POSTING_TIME / KEYWORD
    content TEXT,
    source VARCHAR(32),                           -- AI_GENERATED / MANUAL / PLATFORM_RULE
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_ai_ops_task_account ON ai_ops_task(account_id);
CREATE INDEX IF NOT EXISTS idx_ai_ops_suggestion_account ON ai_ops_suggestion(account_id);

-- ======================== 网盘存储（虚拟发货扩展） ========================

-- 网盘账号表
CREATE TABLE IF NOT EXISTS cloud_storage_account (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,
    provider VARCHAR(32) NOT NULL,                -- BAIDU_NETDISK / QUARK_NETDISK / ALIYUN_DRIVE
    access_token VARCHAR(512),
    refresh_token VARCHAR(512),
    token_expires_at DATETIME,
    uid VARCHAR(64),
    total_space BIGINT DEFAULT 0,
    used_space BIGINT DEFAULT 0,
    is_active BOOLEAN DEFAULT TRUE,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id)
);

-- 网盘文件表
CREATE TABLE IF NOT EXISTS cloud_storage_file (
    id INTEGER PRIMARY KEY,
    storage_account_id INTEGER NOT NULL,
    file_name VARCHAR(256),
    file_path VARCHAR(512),
    file_size BIGINT,
    file_hash VARCHAR(64),
    mime_type VARCHAR(64),
    share_link VARCHAR(1024),                    -- 分享链接
    extract_code VARCHAR(16),                     -- 提取码
    share_expires_at DATETIME,                    -- 分享过期时间
    upload_status VARCHAR(32),                   -- PENDING / UPLOADING / COMPLETED / FAILED
    remote_file_id VARCHAR(128),                 -- 网盘侧 file_id
    extra_meta TEXT,                             -- JSON 扩展
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (storage_account_id) REFERENCES cloud_storage_account(id)
);

CREATE INDEX IF NOT EXISTS idx_cloud_storage_account_account ON cloud_storage_account(account_id);
CREATE INDEX IF NOT EXISTS idx_cloud_storage_file_account ON cloud_storage_file(storage_account_id);

-- ======================== OpenList 网盘服务 ========================

-- OpenList 实例表（存储初始账号密码、运行状态）
CREATE TABLE IF NOT EXISTS openlist_instance (
    id INTEGER PRIMARY KEY,
    port INTEGER NOT NULL DEFAULT 5244,
    url VARCHAR(256) DEFAULT 'http://127.0.0.1:5244',
    data_dir VARCHAR(512),
    initial_username VARCHAR(128),
    initial_password VARCHAR(128),
    install_path VARCHAR(512),
    os_name VARCHAR(32),
    arch VARCHAR(16),
    installed INTEGER DEFAULT 0,
    running INTEGER DEFAULT 0,
    first_started_at DATETIME,
    last_started_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- ======================== 对外 OpenAPI ========================

-- 对外应用（调用方凭证）。app_secret_enc 为 AES 加密后的明文 secret，绝不落明文。
CREATE TABLE IF NOT EXISTS open_app (
    id INTEGER PRIMARY KEY,
    app_name VARCHAR(128) NOT NULL,                 -- 应用展示名
    app_key VARCHAR(64) NOT NULL UNIQUE,            -- 公开标识（调用方传 appKey）
    app_secret_enc VARCHAR(512),                    -- AES 加密后的 appSecret（明文仅在创建时返回一次）
    status VARCHAR(16) DEFAULT 'ENABLED',           -- ENABLED / DISABLED
    bound_account_ids TEXT,                         -- 绑定账号白名单（JSON 数组，空=不限制）
    rate_limit_per_minute INTEGER DEFAULT 60,       -- 单应用每分钟请求上限（0=不限制）
    expire_at DATETIME,                             -- 凭证过期时间（NULL=不过期）
    last_used_at DATETIME,                          -- 最近一次成功调用时间
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_open_app_key ON open_app(app_key);

-- ======================== 价格历史 & 市场情报 ========================

-- 市场情报追踪关键词（独立于监控任务，轻量管理）
CREATE TABLE IF NOT EXISTS market_keyword (
    id INTEGER PRIMARY KEY,
    keyword VARCHAR(256) UNIQUE NOT NULL,             -- 追踪关键词
    status VARCHAR(16) DEFAULT 'ACTIVE',              -- ACTIVE / PAUSED
    crawl_interval_minutes INTEGER DEFAULT 30,        -- 抓取间隔（分钟）
    last_crawl_at DATETIME,                           -- 上次抓取时间
    last_crawl_result_count INTEGER DEFAULT 0,        -- 上次抓取到的商品数
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_market_keyword_status ON market_keyword(status);
CREATE INDEX IF NOT EXISTS idx_market_keyword_deleted ON market_keyword(deleted);

-- 市场搜索快照（定时抓取指定关键词的商品列表，用于价格趋势分析）
CREATE TABLE IF NOT EXISTS market_snapshot (
    id INTEGER PRIMARY KEY,
    task_id INTEGER,                                -- 关联 monitor_task.id（可空：市场情报抓取无任务）
    keyword VARCHAR(256) NOT NULL,                   -- 搜索关键词
    account_id INTEGER,                              -- 抓取所用账号（可空=未绑定）
    total_results INTEGER DEFAULT 0,                 -- 本次抓取到的商品总数
    raw_data TEXT,                                   -- JSON 商品列表原始数据
    snapshot_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id)
);

CREATE INDEX IF NOT EXISTS idx_market_snapshot_task ON market_snapshot(task_id);
CREATE INDEX IF NOT EXISTS idx_market_snapshot_keyword ON market_snapshot(keyword);
CREATE INDEX IF NOT EXISTS idx_market_snapshot_time ON market_snapshot(snapshot_time);

-- 价格历史记录（每个抓取到的商品一条价格记录）
CREATE TABLE IF NOT EXISTS price_history (
    id INTEGER PRIMARY KEY,
    keyword VARCHAR(256) NOT NULL,                   -- 归属关键词
    item_id VARCHAR(64),                             -- 闲鱼商品 ID（可空=无法关联）
    item_title VARCHAR(256),
    price REAL NOT NULL,
    currency VARCHAR(8) DEFAULT 'CNY',
    seller_id VARCHAR(64),
    seller_nickname VARCHAR(128),
    seller_credit_score INTEGER,
    item_condition VARCHAR(32),                      -- 全新 / 几乎全新 / 轻微使用 / 明显使用
    location VARCHAR(128),
    listing_time DATETIME,                           -- 商品发布时间
    snapshot_id INTEGER,                             -- 关联 market_snapshot.id
    snapshot_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (snapshot_id) REFERENCES market_snapshot(id)
);

CREATE INDEX IF NOT EXISTS idx_price_history_keyword ON price_history(keyword);
CREATE INDEX IF NOT EXISTS idx_price_history_item ON price_history(item_id);
CREATE INDEX IF NOT EXISTS idx_price_history_time ON price_history(snapshot_time);
CREATE INDEX IF NOT EXISTS idx_price_history_price ON price_history(price);

-- 市场每日聚合统计（按 keyword + date 预聚合，加速仪表盘查询）
CREATE TABLE IF NOT EXISTS market_daily_stat (
    id INTEGER PRIMARY KEY,
    keyword VARCHAR(256) NOT NULL,
    stat_date DATE NOT NULL,
    min_price REAL,
    max_price REAL,
    avg_price REAL,
    median_price REAL,
    p25_price REAL,                                  -- 25 分位价
    p75_price REAL,                                  -- 75 分位价
    volume INTEGER DEFAULT 0,                        -- 新增上架数
    total_listings INTEGER DEFAULT 0,                -- 总在售数
    sampled_count INTEGER DEFAULT 0,                 -- 本次采样数
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(keyword, stat_date)
);

CREATE INDEX IF NOT EXISTS idx_market_daily_stat_keyword ON market_daily_stat(keyword);
CREATE INDEX IF NOT EXISTS idx_market_daily_stat_date ON market_daily_stat(stat_date);

-- ======================== 监控爬虫调度引擎 ========================

-- 监控任务表
CREATE TABLE IF NOT EXISTS monitor_task (
    id INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL,                     -- 绑定的闲鱼账号
    name VARCHAR(128) NOT NULL,                      -- 任务名称
    task_type VARCHAR(32) DEFAULT 'KEYWORD',         -- KEYWORD / AI / CATEGORY
    status VARCHAR(16) DEFAULT 'ACTIVE',             -- ACTIVE / PAUSED / DELETED

    -- 搜索条件
    keyword VARCHAR(256),
    category_id VARCHAR(64),
    min_price REAL,
    max_price REAL,
    item_condition VARCHAR(32),                      -- 全新 / 几乎全新 / 轻微使用 / 明显使用 / ANY
    location_province VARCHAR(64),
    location_city VARCHAR(64),
    location_district VARCHAR(64),
    free_shipping INTEGER DEFAULT 0,                 -- 0=不限 1=包邮
    max_age_hours INTEGER,                           -- 只发 N 小时内新发布的

    -- AI 决策配置
    ai_enabled INTEGER DEFAULT 0,                    -- 0=关键词判断 1=AI 分析选品
    ai_prompt TEXT,                                  -- AI 自定义 prompt（可空=用默认）
    ai_model_id BIGINT,                              -- 关联 ai_model.id

    -- 调度配置
    cron_expression VARCHAR(64),                     -- Cron 表达式（为空则用全局间隔）
    interval_minutes INTEGER DEFAULT 30,             -- 默认间隔分钟数
    next_run_at DATETIME,
    last_run_at DATETIME,
    last_result_summary TEXT,                        -- JSON 上次结果摘要
    run_count INTEGER DEFAULT 0,
    consecutive_failures INTEGER DEFAULT 0,          -- 连续失败次数（熔断用）
    circuit_open INTEGER DEFAULT 0,                  -- 0=正常 1=熔断中
    circuit_open_until DATETIME,                     -- 熔断恢复时间

    -- 通知配置
    notify_on_match INTEGER DEFAULT 1,               -- 有匹配时通知
    notify_channel_id INTEGER,                       -- 默认通知通道

    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (account_id) REFERENCES xianyu_account(id),
    FOREIGN KEY (notify_channel_id) REFERENCES notify_channel(id)
);

CREATE INDEX IF NOT EXISTS idx_monitor_task_account ON monitor_task(account_id);
CREATE INDEX IF NOT EXISTS idx_monitor_task_status ON monitor_task(status);
CREATE INDEX IF NOT EXISTS idx_monitor_task_next_run ON monitor_task(next_run_at);

-- 监控结果（AI 推荐的商品）
CREATE TABLE IF NOT EXISTS monitor_result (
    id INTEGER PRIMARY KEY,
    task_id INTEGER NOT NULL,
    item_id VARCHAR(64) NOT NULL,
    item_title VARCHAR(256),
    price REAL,
    image_url VARCHAR(512),
    seller_nickname VARCHAR(128),
    seller_credit_score INTEGER,
    item_url VARCHAR(512),
    ai_score REAL,                                   -- AI 推荐置信度 0-100
    ai_reason TEXT,                                  -- AI 推荐理由
    matched_keywords TEXT,                           -- JSON 匹配到的关键词列表
    notified INTEGER DEFAULT 0,                      -- 已推送通知
    snapshot_id INTEGER,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (task_id) REFERENCES monitor_task(id),
    FOREIGN KEY (snapshot_id) REFERENCES market_snapshot(id)
);

CREATE INDEX IF NOT EXISTS idx_monitor_result_task ON monitor_result(task_id);
CREATE INDEX IF NOT EXISTS idx_monitor_result_item ON monitor_result(item_id);
CREATE INDEX IF NOT EXISTS idx_monitor_result_created ON monitor_result(created_at);

-- 卖家情报（抓取的非自有卖家信息）
CREATE TABLE IF NOT EXISTS seller_profile (
    id INTEGER PRIMARY KEY,
    user_id VARCHAR(64) UNIQUE NOT NULL,
    nickname VARCHAR(128),
    avatar VARCHAR(512),
    shop_level VARCHAR(32),
    credit_score INTEGER,
    followers INTEGER,
    following INTEGER,
    sold_count INTEGER,
    on_sale_count INTEGER,
    introduction TEXT,
    ip_location VARCHAR(64),
    last_active_at DATETIME,
    profile_synced_at DATETIME,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_seller_profile_nickname ON seller_profile(nickname);

-- ======================== 买家画像 & 会话智能 ========================

-- 买家画像（跨会话聚合）
CREATE TABLE IF NOT EXISTS buyer_profile (
    id INTEGER PRIMARY KEY,
    buyer_id VARCHAR(64) NOT NULL,                   -- 买家 union_id / userId
    first_account_id INTEGER,                        -- 首次交互账号
    nickname VARCHAR(128),
    avatar VARCHAR(512),
    first_contact_at DATETIME,
    last_contact_at DATETIME,
    total_sessions INTEGER DEFAULT 0,
    total_messages INTEGER DEFAULT 0,
    total_orders INTEGER DEFAULT 0,                  -- 成交数
    total_spent REAL DEFAULT 0,                      -- 累计成交金额
    bargain_count INTEGER DEFAULT 0,                 -- 议价总次数
    avg_response_seconds INTEGER DEFAULT 0,          -- 买家平均响应时长
    credibility_score REAL DEFAULT 50,               -- 可信度评分 0-100
    tags TEXT,                                       -- JSON 标签：["爽快买家","高频议价","疑似黄牛"]
    notes TEXT,                                      -- 运营备注
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    UNIQUE(buyer_id)
);

CREATE INDEX IF NOT EXISTS idx_buyer_profile_last_contact ON buyer_profile(last_contact_at);

-- AI 客服会话扩展字段（议价计数等状态）
CREATE TABLE IF NOT EXISTS ai_cs_session_state (
    id INTEGER PRIMARY KEY,
    session_id INTEGER NOT NULL UNIQUE,
    bargain_round INTEGER DEFAULT 0,                 -- 当前议价轮次
    original_price REAL,                             -- 询问时商品原价
    lowest_offer REAL,                               -- 买家最低出价
    current_offer REAL,                              -- 当前 AI 报价
    deal_closed INTEGER DEFAULT 0,                   -- 0=进行中 1=成交 2=未成交
    closed_at DATETIME,
    closed_reason VARCHAR(64),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0,
    FOREIGN KEY (session_id) REFERENCES ai_cs_session(id)
);

CREATE INDEX IF NOT EXISTS idx_ai_cs_session_state_deal ON ai_cs_session_state(deal_closed);

-- ======================== 故障保护 ========================

-- 熔断器状态表（按账号 + 服务维度）
CREATE TABLE IF NOT EXISTS circuit_breaker (
    id INTEGER PRIMARY KEY,
    account_id INTEGER,                              -- NULL=全局级熔断
    service_name VARCHAR(64) NOT NULL,               -- MESSAGE_SYNC / ORDER_SYNC / AI_CHAT / MONITOR / PROFILE_FETCH
    state VARCHAR(16) DEFAULT 'CLOSED',              -- CLOSED / OPEN / HALF_OPEN
    failure_count INTEGER DEFAULT 0,
    success_count INTEGER DEFAULT 0,
    last_failure_at DATETIME,
    last_failure_message TEXT,
    last_success_at DATETIME,
    opened_at DATETIME,
    cooldown_until DATETIME,
    threshold_count INTEGER DEFAULT 5,               -- 连续失败 N 次后开闸
    cooldown_seconds INTEGER DEFAULT 300,            -- 熔断持续时间（秒）
    half_open_max_success INTEGER DEFAULT 3,         -- 半开状态需连续成功 N 次才关闭
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(account_id, service_name)
);

CREATE INDEX IF NOT EXISTS idx_circuit_breaker_account ON circuit_breaker(account_id);
CREATE INDEX IF NOT EXISTS idx_circuit_breaker_state ON circuit_breaker(state);

-- 故障保护事件日志
CREATE TABLE IF NOT EXISTS circuit_breaker_event (
    id INTEGER PRIMARY KEY,
    breaker_id INTEGER NOT NULL,
    event_type VARCHAR(32) NOT NULL,                 -- FAILURE / SUCCESS / STATE_CHANGE / RESET
    from_state VARCHAR(16),
    to_state VARCHAR(16),
    message TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (breaker_id) REFERENCES circuit_breaker(id)
);

CREATE INDEX IF NOT EXISTS idx_circuit_event_breaker ON circuit_breaker_event(breaker_id);
CREATE INDEX IF NOT EXISTS idx_circuit_event_time ON circuit_breaker_event(created_at);

-- 本地商品表（待上架闲鱼）
-- 发布成功后保留记录并标记 PUBLISHED，不物理删除
CREATE TABLE IF NOT EXISTS local_product (
    id INTEGER PRIMARY KEY,
    account_id INTEGER REFERENCES xianyu_account(id),
    title VARCHAR(255),
    price DECIMAL(12,2),
    original_price DECIMAL(12,2),
    stock INTEGER DEFAULT 1,
    category_id VARCHAR(64),
    description TEXT,
    images TEXT,           -- JSON array of image URLs
    videos TEXT,           -- JSON array of video URLs
    image_url VARCHAR(512),
    goods_type VARCHAR(16) DEFAULT 'PHYSICAL',  -- PHYSICAL/VIRTUAL
    deliver_type VARCHAR(16),                    -- CARD/ACCOUNT/LINK/FILE
    deliver_content_template TEXT,
    shipping_mode VARCHAR(16) DEFAULT 'NONE',   -- NONE=无需邮寄/FREE=包邮/DISTANCE=按距离计费
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT', -- DRAFT/PENDING/PUBLISHING/FAILED
    publish_error TEXT,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted INTEGER DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_local_product_account ON local_product(account_id);
CREATE INDEX IF NOT EXISTS idx_local_product_status ON local_product(status);
CREATE INDEX IF NOT EXISTS idx_local_product_deleted ON local_product(deleted);


-- ======================== 批次日志通用框架（B9） ========================
CREATE TABLE IF NOT EXISTS batch_job (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    job_type        VARCHAR(64) NOT NULL,
    job_code        VARCHAR(128),
    trigger_source  VARCHAR(16) DEFAULT 'SCHEDULER',
    status          VARCHAR(16) DEFAULT 'RUNNING',
    total_count     INTEGER DEFAULT 0,
    success_count   INTEGER DEFAULT 0,
    failed_count    INTEGER DEFAULT 0,
    skipped_count   INTEGER DEFAULT 0,
    started_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at        DATETIME,
    summary         VARCHAR(512),
    failure_summary VARCHAR(2000),
    created_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted         INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_batch_job_type ON batch_job(job_type, started_at);
CREATE INDEX IF NOT EXISTS idx_batch_job_status ON batch_job(status, deleted);

CREATE TABLE IF NOT EXISTS batch_job_item (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    batch_id        INTEGER NOT NULL,
    item_key        VARCHAR(128),
    item_label      VARCHAR(256),
    status          VARCHAR(16),
    duration_ms     INTEGER,
    failure_reason  VARCHAR(512),
    detail          TEXT,
    started_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at        DATETIME,
    created_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted         INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_batch_item_batch ON batch_job_item(batch_id);
CREATE INDEX IF NOT EXISTS idx_batch_item_status ON batch_job_item(status, deleted);

-- ======================== I7 schema 迁移版本表 ========================
CREATE TABLE IF NOT EXISTS schema_migration (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    namespace       VARCHAR(64) NOT NULL,
    version         VARCHAR(32) NOT NULL,
    description     VARCHAR(256),
    duration_ms     INTEGER,
    status          VARCHAR(16),
    failure_reason  VARCHAR(512),
    executed_at     DATETIME DEFAULT CURRENT_TIMESTAMP,
    created_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted         INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_schema_migration_ns_ver ON schema_migration(namespace, version);
CREATE INDEX IF NOT EXISTS idx_schema_migration_status ON schema_migration(status, deleted);

-- ======================== A1 Cookie 浏览器刷新 ========================
CREATE TABLE IF NOT EXISTS cookie_refresh_schedule (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER NOT NULL,
    enabled             INTEGER DEFAULT 1,
    interval_minutes    INTEGER DEFAULT 90,
    next_run_at         DATETIME,
    last_run_at         DATETIME,
    last_result         VARCHAR(16),
    last_failure_reason VARCHAR(512),
    only_on_expired     INTEGER DEFAULT 0,
    consecutive_failures INTEGER DEFAULT 0,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_cookie_refresh_account ON cookie_refresh_schedule(account_id);
CREATE INDEX IF NOT EXISTS idx_cookie_refresh_next_run ON cookie_refresh_schedule(next_run_at, enabled, deleted);

CREATE TABLE IF NOT EXISTS scheduled_cookies_refresh_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    total_count         INTEGER DEFAULT 0,
    success_count       INTEGER DEFAULT 0,
    failed_count        INTEGER DEFAULT 0,
    skipped_count       INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    failure_summary     VARCHAR(2000),
    batch_job_id        INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_cookies_refresh_started ON scheduled_cookies_refresh_log(started_at, deleted);

-- ======================== A3 登录续期 ========================
CREATE TABLE IF NOT EXISTS login_renew_schedule (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER NOT NULL,
    enabled             INTEGER DEFAULT 1,
    login_method        VARCHAR(16) DEFAULT 'QR',
    password_encrypted  VARCHAR(512),
    max_retry           INTEGER DEFAULT 3,
    current_retry       INTEGER DEFAULT 0,
    next_run_at         DATETIME,
    last_run_at         DATETIME,
    last_result         VARCHAR(16),
    last_failure_reason VARCHAR(512),
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_login_renew_account ON login_renew_schedule(account_id);
CREATE INDEX IF NOT EXISTS idx_login_renew_next_run ON login_renew_schedule(next_run_at, enabled, deleted);

CREATE TABLE IF NOT EXISTS scheduled_login_renew_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    total_count         INTEGER DEFAULT 0,
    success_count       INTEGER DEFAULT 0,
    failed_count        INTEGER DEFAULT 0,
    skipped_count       INTEGER DEFAULT 0,
    waiting_qr_count    INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    failure_summary     VARCHAR(2000),
    batch_job_id        INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_login_renew_started ON scheduled_login_renew_log(started_at, deleted);

-- ======================== A4 Token/IM 续期 ========================
CREATE TABLE IF NOT EXISTS im_token_cache (
    id                      INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id              INTEGER NOT NULL,
    mtop_token              VARCHAR(128),
    mtop_token_cookie       VARCHAR(512),
    x5sec                   VARCHAR(512),
    im_cookie_header        TEXT,
    token_expires_at        DATETIME,
    next_renew_at           DATETIME,
    last_renew_at           DATETIME,
    last_result             VARCHAR(16),
    last_failure_reason     VARCHAR(512),
    consecutive_failures    INTEGER DEFAULT 0,
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at              DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted                 INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_im_token_account ON im_token_cache(account_id);
CREATE INDEX IF NOT EXISTS idx_im_token_next_renew ON im_token_cache(next_renew_at, deleted);

CREATE TABLE IF NOT EXISTS scheduled_token_renewal_log (
    id                      INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source          VARCHAR(16),
    total_count             INTEGER DEFAULT 0,
    success_count           INTEGER DEFAULT 0,
    failed_count            INTEGER DEFAULT 0,
    skipped_count           INTEGER DEFAULT 0,
    captcha_triggered_count INTEGER DEFAULT 0,
    status                  VARCHAR(16),
    started_at              DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at                DATETIME,
    failure_summary         VARCHAR(2000),
    batch_job_id            INTEGER,
    created_at              DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at              DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted                 INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_token_renewal_started ON scheduled_token_renewal_log(started_at, deleted);

-- ======================== A5 风控冷却/限流日志 ========================
CREATE TABLE IF NOT EXISTS risk_control_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    trigger_type        VARCHAR(32),
    trigger_scene       VARCHAR(64),
    risk_code           VARCHAR(64),
    failure_reason      VARCHAR(512),
    cooldown_seconds    INTEGER,
    cooldown_until      DATETIME,
    batch_job_id        INTEGER,
    triggered_at        DATETIME DEFAULT CURRENT_TIMESTAMP,
    recovered           INTEGER DEFAULT 0,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_risk_account ON risk_control_log(account_id, triggered_at);
CREATE INDEX IF NOT EXISTS idx_risk_type ON risk_control_log(trigger_type, recovered, deleted);
CREATE INDEX IF NOT EXISTS idx_risk_cooldown ON risk_control_log(cooldown_until, recovered);

CREATE TABLE IF NOT EXISTS scheduled_recovery_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    total_count         INTEGER DEFAULT 0,
    recovered_count     INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_recovery_started ON scheduled_recovery_log(started_at, deleted);

-- ======================== A6 卡券模型升级（四类型） ========================
CREATE TABLE IF NOT EXISTS ship_card (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    card_type       VARCHAR(16) NOT NULL,
    card_code       VARCHAR(256),
    card_password   VARCHAR(256),
    extra           VARCHAR(512),
    content         TEXT,
    status          VARCHAR(16) DEFAULT 'AVAILABLE',
    used_order_id   INTEGER,
    used_at         DATETIME,
    created_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted         INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_ship_card_type ON ship_card(card_type, status, deleted);
CREATE INDEX IF NOT EXISTS idx_ship_card_used_order ON ship_card(used_order_id);
CREATE INDEX IF NOT EXISTS idx_ship_card_code ON ship_card(card_code);

CREATE TABLE IF NOT EXISTS card_item_relation (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    product_id      INTEGER NOT NULL,
    card_id         INTEGER NOT NULL,
    priority        INTEGER DEFAULT 0,
    enabled         INTEGER DEFAULT 1,
    created_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted         INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_card_rel_product_card ON card_item_relation(product_id, card_id);
CREATE INDEX IF NOT EXISTS idx_card_rel_product ON card_item_relation(product_id, enabled, priority, deleted);
CREATE INDEX IF NOT EXISTS idx_card_rel_card ON card_item_relation(card_id);

-- ======================== A7 发货规则引擎 ========================
CREATE TABLE IF NOT EXISTS delivery_block_rule (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    rule_type           VARCHAR(32) NOT NULL,
    rule_params         TEXT,
    rule_name           VARCHAR(128),
    priority            INTEGER DEFAULT 100,
    enabled             INTEGER DEFAULT 1,
    action              VARCHAR(16) DEFAULT 'BLOCK',
    notify_template     VARCHAR(512),
    last_hit_at         DATETIME,
    hit_count           INTEGER DEFAULT 0,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_delivery_rule_account ON delivery_block_rule(account_id, enabled, priority, deleted);
CREATE INDEX IF NOT EXISTS idx_delivery_rule_type ON delivery_block_rule(rule_type, enabled, deleted);

-- ======================== B1 统一任务调度中心 ========================
CREATE TABLE IF NOT EXISTS scheduled_task (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    task_key            VARCHAR(64) NOT NULL,
    task_name           VARCHAR(128),
    category            VARCHAR(32),
    cron                VARCHAR(64),
    enabled             INTEGER DEFAULT 1,
    last_run_at         DATETIME,
    last_result         VARCHAR(16),
    last_error          VARCHAR(512),
    last_duration_ms    INTEGER,
    last_batch_job_id   INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_scheduled_task_key ON scheduled_task(task_key);
CREATE INDEX IF NOT EXISTS idx_scheduled_task_category ON scheduled_task(category, enabled, deleted);

-- ======================== B2 自动评价 ========================
CREATE TABLE IF NOT EXISTS auto_rate_config (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    enabled             INTEGER DEFAULT 1,
    rate_level          VARCHAR(16) DEFAULT 'GOOD',
    feedback_template   TEXT,
    delay_days          INTEGER DEFAULT 1,
    product_whitelist   TEXT,
    buyer_blacklist     TEXT,
    last_run_at         DATETIME,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_auto_rate_account ON auto_rate_config(account_id, enabled, deleted);

CREATE TABLE IF NOT EXISTS scheduled_rate_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    total_count         INTEGER DEFAULT 0,
    success_count       INTEGER DEFAULT 0,
    failed_count        INTEGER DEFAULT 0,
    skipped_count       INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    failure_summary     VARCHAR(2000),
    batch_job_id        INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_auto_rate_started ON scheduled_rate_log(started_at, deleted);

-- ======================== B3 求小红花 ========================
CREATE TABLE IF NOT EXISTS red_flower_config (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    enabled             INTEGER DEFAULT 1,
    target_type         VARCHAR(16) DEFAULT 'buyer',
    daily_limit         INTEGER DEFAULT 20,
    today_sent_count    INTEGER DEFAULT 0,
    today_date          DATETIME,
    buyer_whitelist     TEXT,
    last_run_at         DATETIME,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_red_flower_account ON red_flower_config(account_id, enabled, deleted);

CREATE TABLE IF NOT EXISTS scheduled_red_flower_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    total_count         INTEGER DEFAULT 0,
    success_count       INTEGER DEFAULT 0,
    failed_count        INTEGER DEFAULT 0,
    skipped_count       INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    failure_summary     VARCHAR(2000),
    batch_job_id        INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_red_flower_started ON scheduled_red_flower_log(started_at, deleted);

-- ======================== B4 定时擦亮 ========================
CREATE TABLE IF NOT EXISTS scheduled_polish_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    account_id          INTEGER,
    total_count         INTEGER DEFAULT 0,
    success_count       INTEGER DEFAULT 0,
    failed_count        INTEGER DEFAULT 0,
    skipped_count       INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    failure_summary     VARCHAR(2000),
    batch_job_id        INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_polish_started ON scheduled_polish_log(started_at, deleted);
CREATE INDEX IF NOT EXISTS idx_polish_account ON scheduled_polish_log(account_id, started_at);

CREATE TABLE IF NOT EXISTS scheduled_close_notice_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    trigger_source      VARCHAR(16),
    account_id          INTEGER,
    total_count         INTEGER DEFAULT 0,
    success_count       INTEGER DEFAULT 0,
    failed_count        INTEGER DEFAULT 0,
    skipped_count       INTEGER DEFAULT 0,
    status              VARCHAR(16),
    started_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    ended_at            DATETIME,
    failure_summary     VARCHAR(2000),
    batch_job_id        INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_close_notice_started ON scheduled_close_notice_log(started_at, deleted);
CREATE INDEX IF NOT EXISTS idx_close_notice_account ON scheduled_close_notice_log(account_id, started_at);

-- BOT-O3 发货匹配规则（关键词→卡券，决定发哪张卡/发几次；≠ A7 拦截阻断）
CREATE TABLE IF NOT EXISTS delivery_rules (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    item_id             VARCHAR(64),
    keyword             VARCHAR(500) NOT NULL,
    match_mode          VARCHAR(16) DEFAULT 'CONTAINS',
    card_id             INTEGER NOT NULL,
    delivery_count      INTEGER DEFAULT 1,
    priority            INTEGER DEFAULT 100,
    enabled             INTEGER DEFAULT 1,
    last_hit_at         DATETIME,
    hit_count           INTEGER DEFAULT 0,
    remark              VARCHAR(500),
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_delivery_rules_account ON delivery_rules(account_id, enabled, deleted);
CREATE INDEX IF NOT EXISTS idx_delivery_rules_item ON delivery_rules(item_id, enabled, deleted);

-- BOT-O4 发货日志（每次尝试发货必有一条；可按订单反查）
CREATE TABLE IF NOT EXISTS delivery_log (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    order_id            INTEGER,
    product_id          INTEGER,
    buyer_id            VARCHAR(64),
    ship_card_id        INTEGER,
    rule_decision       VARCHAR(32),
    hit_rule_name       VARCHAR(128),
    deliver_content     TEXT,
    status              VARCHAR(16),
    failure_reason      VARCHAR(2000),
    batch_job_id        INTEGER,
    shipped_at          DATETIME,
    duration_ms         INTEGER,
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_delivery_log_order ON delivery_log(order_id, deleted);
CREATE INDEX IF NOT EXISTS idx_delivery_log_account ON delivery_log(account_id, shipped_at, deleted);

-- BOT-O5 发货终态（多数量订单按 unit 跟踪 sent/finalized；支持部分成功）
CREATE TABLE IF NOT EXISTS delivery_finalization (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    order_id            INTEGER NOT NULL,
    unit_index          INTEGER NOT NULL,
    total_units         INTEGER DEFAULT 1,
    card_id             INTEGER,
    reservation_id      VARCHAR(64),
    status              VARCHAR(16) DEFAULT 'PENDING',
    delivery_log_id     INTEGER,
    finalized_at        DATETIME,
    reason              VARCHAR(500),
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_delivery_finalization ON delivery_finalization(order_id, unit_index, deleted);
CREATE INDEX IF NOT EXISTS idx_delivery_finalization_status ON delivery_finalization(status, deleted);

-- BOT-O6 卡密预留（发货前预留→成功确认消耗→失败释放；唯一约束防双花）
CREATE TABLE IF NOT EXISTS data_card_reservations (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    card_id             INTEGER NOT NULL,
    data_card_id        INTEGER NOT NULL,
    reserved_for        INTEGER NOT NULL,
    buyer_id            VARCHAR(64),
    status              VARCHAR(16) DEFAULT 'RESERVED',
    reserved_at         DATETIME DEFAULT CURRENT_TIMESTAMP,
    confirmed_at        DATETIME,
    reason              VARCHAR(500),
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_data_card_reservation ON data_card_reservations(data_card_id, status, deleted);
CREATE INDEX IF NOT EXISTS idx_data_card_reservation_order ON data_card_reservations(reserved_for, status, deleted);

-- BOT-B1 评价模板（多条+激活+账号级开关；≠ A11 AutoRateConfig 单条配置）
CREATE TABLE IF NOT EXISTS comment_templates (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER,
    category            VARCHAR(16) DEFAULT 'POSITIVE',
    content             VARCHAR(2000) NOT NULL,
    name                VARCHAR(128),
    enabled             INTEGER DEFAULT 1,
    priority            INTEGER DEFAULT 100,
    use_count           INTEGER DEFAULT 0,
    remark              VARCHAR(500),
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_comment_templates_account ON comment_templates(account_id, category, enabled, deleted);

-- BOT-D1 商品专属回复（商品级专属回复；≠ A10 通用关键词回复）
CREATE TABLE IF NOT EXISTS item_reply (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id          INTEGER NOT NULL,
    item_id             VARCHAR(64) NOT NULL,
    item_title          VARCHAR(256),
    trigger_scene       VARCHAR(32) DEFAULT 'FIRST_INQUIRY',
    reply_content       VARCHAR(2000) NOT NULL,
    enabled             INTEGER DEFAULT 1,
    priority            INTEGER DEFAULT 100,
    use_count           INTEGER DEFAULT 0,
    remark              VARCHAR(500),
    created_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME DEFAULT CURRENT_TIMESTAMP,
    deleted             INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_item_reply_match ON item_reply(account_id, item_id, trigger_scene, enabled, deleted);

-- 退款分级处理防重复记录（RefundMonitorService 启动时也会 CREATE TABLE IF NOT EXISTS 兜底）
CREATE TABLE IF NOT EXISTS refund_handle_log (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    account_id      INTEGER NOT NULL,
    order_id        TEXT NOT NULL,
    refund_status   TEXT,
    action          TEXT NOT NULL,
    detail          TEXT,
    created_at      TEXT DEFAULT (datetime('now')),
    deleted         INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_refund_handle ON refund_handle_log(account_id, order_id, deleted);

-- ============================================================================
-- 代理池（合并自 db/schema-proxy.sql + db/proxy-bindings.sql）
-- 与 social-sdk-proxys 模块同库共用，表名前缀 proxy_ 避免冲突
-- ============================================================================

-- 代理池配置表：一条记录 = 一个供应商配置 或 全局配置(global)
CREATE TABLE IF NOT EXISTS proxy_config (
    id              INTEGER PRIMARY KEY,
    provider_type   VARCHAR(32) NOT NULL,     -- 'global' / 'abuyun' / 'qg_tunnel' / 'qg_short_lived' / 'kuaidaili_tunnel' / 'kuaidaili_private' / 'smartproxy'
    config_json     TEXT NOT NULL,            -- JSON 序列化的该供应商配置
    enabled         INTEGER DEFAULT 1,        -- 0=禁用 1=启用
    sort_order      INTEGER DEFAULT 0,        -- 数字越小优先级越高
    created_at      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME DEFAULT CURRENT_TIMESTAMP
);
-- 唯一约束：每个供应商类型只允许一条配置
CREATE UNIQUE INDEX IF NOT EXISTS idx_proxy_config_type ON proxy_config(provider_type);

-- 闲鱼账号 ↔ 代理 IP 绑定表（业务主键：account_id）
CREATE TABLE IF NOT EXISTS proxy_account_binding (
    id              INTEGER PRIMARY KEY,
    account_id      INTEGER NOT NULL UNIQUE,
    provider_type   VARCHAR(32)     NOT NULL,
    host            VARCHAR(256)    NOT NULL,
    port            INTEGER         NOT NULL,
    username        VARCHAR(256),
    password        VARCHAR(512),
    exit_ip         VARCHAR(64),
    city            VARCHAR(64),
    bound_at        DATETIME        DEFAULT CURRENT_TIMESTAMP,
    last_used_at    DATETIME        DEFAULT CURRENT_TIMESTAMP,
    use_count       INTEGER         DEFAULT 0,
    captcha_passed  BOOLEAN         DEFAULT FALSE,
    deleted         INTEGER         DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_proxy_binding_account ON proxy_account_binding(account_id);
CREATE INDEX IF NOT EXISTS idx_proxy_binding_exit_ip ON proxy_account_binding(exit_ip);
CREATE INDEX IF NOT EXISTS idx_proxy_binding_deleted ON proxy_account_binding(deleted);

-- 代理 IP 冷名单表（IP 段 / IP 维度，供跨进程共享冷名单用）
CREATE TABLE IF NOT EXISTS proxy_cool_down (
    id                  INTEGER PRIMARY KEY,
    ip                  VARCHAR(64)     NOT NULL,
    provider_type       VARCHAR(32)     NOT NULL,
    consecutive_fail    INTEGER         NOT NULL DEFAULT 0,
    reason              VARCHAR(512),
    cooled_down_at      DATETIME        DEFAULT CURRENT_TIMESTAMP,
    recover_at          DATETIME,
    deleted             INTEGER         DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_proxy_cooldown_ip ON proxy_cool_down(ip, deleted);
CREATE INDEX IF NOT EXISTS idx_proxy_cooldown_recover ON proxy_cool_down(recover_at, deleted);

-- 代理操作审计日志（可选，用于排查 / 计费对账）
CREATE TABLE IF NOT EXISTS proxy_audit_log (
    id              INTEGER PRIMARY KEY,
    account_id      INTEGER,
    action          VARCHAR(32)     NOT NULL,   -- BIND / UNBIND / ACQUIRE / RELEASE / MARK_FAILURE / HEALTH_CHECK
    provider_type   VARCHAR(32),
    host            VARCHAR(256),
    port            INTEGER,
    exit_ip         VARCHAR(64),
    detail          VARCHAR(1024),
    created_at      DATETIME        DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_proxy_audit_account ON proxy_audit_log(account_id, created_at);
CREATE INDEX IF NOT EXISTS idx_proxy_audit_action ON proxy_audit_log(action, created_at);
