package cn.net.rjnetwork.xianyu.manager.config;

import cn.net.rjnetwork.xianyu.manager.auth.service.AuthService;
import cn.net.rjnetwork.xianyu.manager.config.migration.MigrationExecutor;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 数据库初始化配置
 * 启动时自动执行 schema.sql 初始化数据库表结构
 */
@Component
public class DatabaseInitializer {

    private static final Logger logger = LoggerFactory.getLogger(DatabaseInitializer.class);

    private final DataSource dataSource;
    private final AuthService authService;
    private final cn.net.rjnetwork.xianyu.manager.config.db.DatabaseProvider databaseProvider;
    private final MigrationExecutor migrationExecutor;

    @Value("${jwt.secret}")
    private String jwtSecret;

    /** 当前方言（sqlite/mysql/postgres），databaseProvider 为空时兜底 sqlite */
    private String dialect() {
        return databaseProvider != null ? databaseProvider.dialect().toLowerCase() : "sqlite";
    }

    /** 是否 SQLite 方言 */
    private boolean isSqlite() { return "sqlite".equals(dialect()); }

    /**
     * 查表是否存在（多方言）。
     * SQLite: sqlite_master；MySQL/PG: information_schema.tables。
     * MySQL 的 table_schema 是库名，用 DATABASE()；PG 的 table_schema 是 public。
     */
    private boolean tableExists(java.sql.Connection conn, String table) {
        String sql = isSqlite()
                ? "SELECT name FROM sqlite_master WHERE type='table' AND name='" + table + "'"
                : "SELECT 1 FROM information_schema.tables WHERE table_schema = "
                    + (dialect().equals("postgres") ? "'public'" : "DATABASE()")
                    + " AND table_name = '" + table + "' LIMIT 1";
        try (java.sql.Statement st = conn.createStatement();
             java.sql.ResultSet rs = st.executeQuery(sql)) {
            return rs.next();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean indexExists(java.sql.Connection conn, String table, String indexName) {
        if (indexName == null || indexName.isBlank()) return false;
        String sql;
        if (isSqlite()) {
            sql = "SELECT name FROM sqlite_master WHERE type='index' AND name='" + indexName + "'";
        } else if ("postgres".equals(dialect())) {
            sql = "SELECT 1 FROM pg_indexes WHERE schemaname = 'public' AND indexname = '" + indexName + "' LIMIT 1";
        } else {
            sql = "SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE() "
                    + "AND index_name = '" + indexName + "'"
                    + (table == null || table.isBlank() ? "" : " AND table_name = '" + table + "'")
                    + " LIMIT 1";
        }
        try (java.sql.Statement st = conn.createStatement();
             java.sql.ResultSet rs = st.executeQuery(sql)) {
            return rs.next();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 查列是否存在（多方言）。
     * SQLite: sqlite_master 的 sql 字段正则匹配；MySQL/PG: information_schema.columns。
     */
    private boolean columnExists(java.sql.Connection conn, String table, String column) {
        if (isSqlite()) {
            try (java.sql.Statement st = conn.createStatement();
                 java.sql.ResultSet rs = st.executeQuery(
                         "SELECT sql FROM sqlite_master WHERE type='table' AND name='" + table + "'")) {
                if (rs.next()) {
                    String createSql = rs.getString(1);
                    if (createSql == null) return false;
                    return java.util.regex.Pattern.compile(
                            "\\b" + java.util.regex.Pattern.quote(column) + "\\b",
                            java.util.regex.Pattern.CASE_INSENSITIVE).matcher(createSql).find();
                }
            } catch (Exception ignored) {
            }
            return false;
        }
        // MySQL/PG: information_schema.columns
        String sql = "SELECT 1 FROM information_schema.columns WHERE table_schema = "
                + (dialect().equals("postgres") ? "'public'" : "DATABASE()")
                + " AND table_name = '" + table + "' AND column_name = '" + column + "' LIMIT 1";
        try (java.sql.Statement st = conn.createStatement();
             java.sql.ResultSet rs = st.executeQuery(sql)) {
            return rs.next();
        } catch (Exception ignored) {
            return false;
        }
    }

    public DatabaseInitializer(DataSource dataSource, AuthService authService,
                               cn.net.rjnetwork.xianyu.manager.config.db.DatabaseProvider databaseProvider,
                               MigrationExecutor migrationExecutor) {
        this.dataSource = dataSource;
        this.authService = authService;
        this.databaseProvider = databaseProvider;
        this.migrationExecutor = migrationExecutor;
    }

    @PostConstruct
    public void init() {
        try {
            String dbPath = System.getProperty("user.dir") + "/data";
            File dbDir = new File(dbPath);
            if (!dbDir.exists()) {
                dbDir.mkdirs();
            }
        } catch (Exception e) {
            logger.warn("Prepare data dir failed: {}", e.getMessage());
        }

        // ===== 1) 表结构：全量脚本是唯一事实来源 =====
        // db/schema-{dialect}.sql 一份文件即全库结构（业务表 + 代理池表 + 索引，全部幂等）。
        //   首次启动（库里连 admin_user 都没有）→ 逐条执行全量脚本，一次建全；
        //   非首次启动                        → 只补建脚本里有、库里缺的表/索引（新模块升级路径）。
        // 列级演进不写进脚本（避免各方言 ALTER 分叉），统一交给下面的 ensure* 与 MigrationStep。
        String schemaFile = databaseProvider != null
                ? databaseProvider.schemaFile()
                : "db/schema-sqlite.sql";
        boolean firstRun = isFirstRun();
        try {
            if (firstRun) {
                logger.info("首次启动：执行全量初始化脚本 {} (dialect={})", schemaFile, dialect());
                executeSchemaFile(schemaFile, true);
                recordInstall();
            } else {
                logger.info("已有数据库：按全量脚本增量补建缺失表/索引 {} (dialect={})", schemaFile, dialect());
                executeSchemaFile(schemaFile, false);
            }
        } catch (Exception e) {
            logger.warn("Database schema initialization failed (non-fatal): {}", e.getMessage());
        }

        // ===== 1.5) 冗余索引清理 =====
        // 索引结构升级后，旧索引可能被新索引完全覆盖（前缀相同、列更多）。
        // 留着只会白吃写入开销、还可能误导优化器，这里在新索引确认存在后把它摘掉。
        pruneRedundantIndexes();

        // ===== 2) 旧库列补齐链路 =====
        // 独立 try：executeSchemaFile 遇到硬错会冒泡，若与 ensure* 同处一个 try，
        // 整条兜底链会被跳过 → 老库缺列（如 xianyu_account.last_keepalive_at）永远补不上，
        // 运行期持续抛 "Unknown column 'xxx' in 'field list'"。
        // ensure* 内部已对表/列存在性做幂等判断，schema 失败时它们只是空跑或按 tableExists 跳过。
        try {
            ensureNotifyRetryColumns();
            ensureNotifyDigestConfigTable();
            ensureProductColumns();
            ensureAiColumns();
            ensureVirtualColumns();
            ensureOrderColumns();
            ensureMessageColumns();
            ensureOpenAppTable();
            ensureImColumns();
            ensureAccountIdentityFromCookie();
            ensureRuleColumns();
            // ===== 新增模块的列补齐 =====
            ensureMarketColumns();
            ensureMarketKeywordTable();
            ensureMonitorColumns();
            ensureBuyerProfileColumns();
            ensureCircuitBreakerColumns();
            ensureAdminUserColumns();
            ensureAiCsSessionStateColumns();
            ensureAutoReplyLogTable();
            ensureManualTakeoverSchema();
            ensureAgentGroupSchema();
            ensureCollectSchema();
            // ===== B9 批次日志框架：batch_job / batch_job_item 旧库补建 =====
            ensureBatchTables();

            // ===== 账号会话/资料字段 + Chrome 容器隔离字段补齐（旧库升级）=====
            // ensureColumn 内部已做 tableExists 兜底，主 schema 失败时空库不会对着不存在的表 ALTER。
            ensureAccountColumns();
            ensureChromeColumns();
            // 本地商品运费偏好列（shipping_mode）旧库升级兜底
            ensureLocalProductShippingModeColumn();
            // A1 连续失败计数持久化列（consecutive_failures）旧库升级兜底
            ensureColumn("cookie_refresh_schedule", "consecutive_failures", "INTEGER DEFAULT 0");
        } catch (Exception e) {
            logger.warn("Database column backfill skipped: {}", e.getMessage());
        }

        // ===== 默认管理员 =====
        // 密码优先级：环境变量 ADMIN_INIT_PASSWORD > 内置 admin123（仅首次建号时生效，已有账号不会被覆盖）。
        // 生产部署务必设置 ADMIN_INIT_PASSWORD，或登录后立刻在「个人中心」改密。
        try {
            String initPassword = System.getenv("ADMIN_INIT_PASSWORD");
            boolean fromEnv = initPassword != null && !initPassword.isBlank();
            if (fromEnv && initPassword.length() < 8) {
                // 只告警不改值：悄悄替换掉用户设的口令会让人登不进去，比弱口令更难排查。
                // 但这行 ERROR 必须显眼 —— 8 位是最低门槛，1 位口令等于没有门锁。
                logger.error("ADMIN_INIT_PASSWORD 仅 {} 位，低于最低要求 8 位。当前仍按该口令创建，"
                        + "但请立即改用至少 8 位（建议 16 位以上随机串）并重启：", initPassword.length());
            }
            if (!fromEnv) {
                initPassword = "admin123";
            }
            authService.initDefaultAdmin("admin", initPassword);
            if (fromEnv) {
                logger.info("Default admin account initialized (username: admin, password: 来自 ADMIN_INIT_PASSWORD)");
            } else {
                logger.info("Default admin account initialized (username: admin, password: admin123)");
            }
        } catch (Exception e) {
            logger.warn("Admin initialization skipped: {}", e.getMessage());
        }

        // ===== 3) I7 数据迁移：启动时幂等执行所有 MigrationStep Bean =====
        // 必须在主 schema + ensure* 补列之后跑，避免迁移对着不存在的表 ALTER 会炸。
        // 失败仅记录不中断启动，由 schema_migration.failure_reason 告警人工介入。
        try {
            migrationExecutor.startup();
        } catch (Exception e) {
            logger.warn("Schema migration startup hook failed (non-fatal): {}", e.getMessage());
        }
    }

    /**
     * 是否首次启动（空库）。
     * 判据：库里没有 admin_user —— 它是全量脚本的第一张表，任何完成过初始化的库都必然有；
     * 反过来说，只要它不在，就说明这是全新库（或被人为清空），应当跑全量脚本。
     */
    private boolean isFirstRun() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            boolean first = !tableExists(conn, "admin_user");
            if (first) {
                logger.info("检测到空库，按首次启动处理");
            }
            return first;
        } catch (Exception e) {
            // 连不上库时按「非首次」处理，避免误删式全量执行；后续 ensure*/迁移会报出真实错误
            logger.warn("检测首次启动失败，按已有数据库处理: {}", e.getMessage());
            return false;
        }
    }

    /** 全量安装完成后写一条 schema_migration 记录，便于运维确认库是「新装」还是「升级」。 */
    private void recordInstall() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (!tableExists(conn, "schema_migration")) {
                return;
            }
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO schema_migration (namespace, version, description, duration_ms, status, executed_at) "
                            + "VALUES ('install', 'full', '全量初始化脚本执行完成', 0, 'SUCCESS', CURRENT_TIMESTAMP)")) {
                ps.executeUpdate();
            }
            logger.info("[Schema] 已写入安装标记 schema_migration(namespace=install)");
        } catch (Exception e) {
            logger.debug("[Schema] 写入安装标记失败（不影响启动）：{}", e.getMessage());
        }
    }

    private void ensureNotifyRetryColumns() {
        ensureColumn("notify_retry", "vars_json", "TEXT");
        // notify_log 投递日志表早期 schema 缺 sent_at 列（schema-*.sql 新建库已含，此处兜底老库升级），
        // 缺则 NotifyLogService 落库时报 "column 'sent_at' not found"，需用户手工 ALTER 很不友好。
        ensureColumn("notify_log", "sent_at", "TIMESTAMP");
    }

    private void ensureNotifyDigestConfigTable() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (tableExists(conn, "notify_digest_config")) {
                return;
            }
            try (java.sql.Statement st = conn.createStatement()) {
                st.execute(createNotifyDigestConfigSql());
                logger.info("Created missing table notify_digest_config (dialect={})", dialect());
            }
        } catch (Exception e) {
            logger.warn("ensureNotifyDigestConfigTable skipped: {}", e.getMessage());
        }
    }

    /** notify_digest_config 建表 SQL（按方言分发） */
    private String createNotifyDigestConfigSql() {
        String d = dialect();
        switch (d) {
            case "mysql":
                return "CREATE TABLE notify_digest_config ("
                        + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                        + "enabled TINYINT(1) DEFAULT 0, "
                        + "channel_id INTEGER, "
                        + "recipients TEXT, "
                        + "hour INTEGER DEFAULT 9, "
                        + "minute INTEGER DEFAULT 0, "
                        + "scenarios TEXT, "
                        + "include_in_app TINYINT(1) DEFAULT 1, "
                        + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                        + "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";
            case "postgres":
                return "CREATE TABLE notify_digest_config ("
                        + "id BIGSERIAL PRIMARY KEY, "
                        + "enabled BOOLEAN DEFAULT FALSE, "
                        + "channel_id INTEGER, "
                        + "recipients TEXT, "
                        + "hour INTEGER DEFAULT 9, "
                        + "minute INTEGER DEFAULT 0, "
                        + "scenarios TEXT, "
                        + "include_in_app BOOLEAN DEFAULT TRUE, "
                        + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                        + "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP"
                        + ")";
            default:
                return "CREATE TABLE notify_digest_config ("
                        + "id INTEGER PRIMARY KEY, "
                        + "enabled BOOLEAN DEFAULT FALSE, "
                        + "channel_id INTEGER, "
                        + "recipients TEXT, "
                        + "hour INTEGER DEFAULT 9, "
                        + "minute INTEGER DEFAULT 0, "
                        + "scenarios TEXT, "
                        + "include_in_app BOOLEAN DEFAULT TRUE, "
                        + "created_at DATETIME DEFAULT CURRENT_TIMESTAMP, "
                        + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP"
                        + ")";
        }
    }

    /**
     * 执行全量 schema 脚本（唯一事实来源）。
     *
     * @param schemaFile classpath 下的脚本路径，如 db/schema-mysql.sql
     * @param full       true = 首次启动，逐条全跑；false = 已有库，只补库里缺失的表/索引
     */
    private void executeSchemaFile(String schemaFile, boolean full) throws Exception {
        ClassPathResource resource = new ClassPathResource(schemaFile);
        if (!resource.exists()) {
            logger.error("Schema file NOT FOUND on classpath: {} —— 检查 resources/db 下是否缺失该方言脚本", schemaFile);
            return;
        }
        try (java.sql.Connection conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             BufferedReader br = new BufferedReader(new InputStreamReader(
                     resource.getInputStream(), StandardCharsets.UTF_8))) {

            StringBuilder cur = new StringBuilder();
            List<String> stmts = new ArrayList<>();
            String line;
            while ((line = br.readLine()) != null) {
                line = stripInlineComment(line);
                String stripped = line.trim();
                if (stripped.isEmpty()) continue;
                cur.append(line).append('\n');
                if (stripped.endsWith(";")) {
                    String s = cur.toString().trim();
                    if (!s.isEmpty()) stmts.add(s);
                    cur.setLength(0);
                }
            }
            if (cur.length() > 0) {
                String s = cur.toString().trim();
                if (!s.isEmpty()) stmts.add(s);
            }

            int ok = 0, skip = 0;
            Exception firstHardError = null;
            for (String sql : stmts) {
                // 非首次启动：脚本里已存在的表直接跳过，只补建新表（新增模块的升级路径）。
                if (!full) {
                    String table = createTableParts(sql);
                    if (table != null && tableExists(conn, table)) {
                        skip++;
                        logger.debug("schema table skipped (already exists): {}", table);
                        continue;
                    }
                }
                String[] indexParts = createIndexParts(sql);
                if (indexParts != null && indexExists(conn, indexParts[1], indexParts[0])) {
                    skip++;
                    logger.debug("schema index skipped (already exists): {}", indexParts[0]);
                    continue;
                }
                try {
                    st.execute(sql);
                    ok++;
                } catch (Exception ex) {
                    // 「表/索引已存在」是幂等建表（CREATE TABLE IF NOT EXISTS / CREATE INDEX）的正常情况，跳过；
                    // 其他错误（语法错、列冲突等）是真错误，必须冒泡让 init() 停下，否则后续
                    // ensureColumn 会对着空库 ALTER TABLE 抛 no such table，刷屏。
                    //
                    // MySQL 8 的 CREATE INDEX 不支持 IF NOT EXISTS，二次启动会抛
                    // "Duplicate key name 'xxx'"；PG 抛 "relation ... already exists"。
                    // SQLite 抛 "already exists"。把这些幂等文案都当 skip。
                    String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
                    boolean alreadyExists = msg.contains("already exists")
                            || msg.contains("已存在")
                            || msg.contains("duplicate key name")
                            || msg.contains("duplicate entry")
                            || msg.contains("relation") && msg.contains("already exists");
                    if (alreadyExists) {
                        skip++;
                        logger.debug("schema stmt skipped (already exists): {}", sql.substring(0, Math.min(80, sql.length())));
                        continue;
                    }
                    // 老库升级期：schema 文件里「CREATE INDEX ON 新列」对还没 ALTER 补列的旧表会抛
                    // no such column / does not exist / unknown column。这是升级期正常情况——
                    // 后续 ensureColumn 会幂等补列，不该当硬错冒泡跳掉 ensure* 兜底链。
                    // 必须放 skip 而非冒泡，否则 ensureVirtualColumns() 会被整个跳过（现网症结）。
                    boolean newColumnNotYetAdded = msg.contains("no such column")
                            || msg.contains("no such column:")
                            || msg.contains("unknown column")
                            || msg.contains("does not exist")
                            || msg.contains("column") && (msg.contains("not found") || msg.contains("missing"));
                    if (newColumnNotYetAdded && sql.trim().toUpperCase().startsWith("CREATE INDEX")) {
                        skip++;
                        logger.debug("schema CREATE INDEX skipped (column not yet ALTER-ed, ensureColumn will backfill): {}",
                                sql.substring(0, Math.min(80, sql.length())));
                        continue;
                    }
                    if (firstHardError == null) firstHardError = ex;
                    logger.error("schema stmt FAILED (hard error): {} | sql: {}", ex.getMessage(),
                            sql.substring(0, Math.min(120, sql.length())));
                }
            }
            logger.info("Schema executed ({}): {} statements ok, {} skipped", schemaFile, ok, skip);
            if (firstHardError != null) {
                throw firstHardError;
            }
        }
    }

    /** 解析 CREATE TABLE 语句里的表名；非建表语句返回 null。 */
    private String createTableParts(String sql) {
        if (sql == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?is)^\\s*CREATE\\s+TABLE(?:\\s+IF\\s+NOT\\s+EXISTS)?\\s+[`\\\"]?([a-zA-Z0-9_]+)[`\\\"]?\\s*\\(")
                .matcher(sql);
        return m.find() ? m.group(1) : null;
    }

    private String stripInlineComment(String line) {
        boolean inSingle = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\'') {
                inSingle = !inSingle;
            } else if (c == '-' && i + 1 < line.length() && line.charAt(i + 1) == '-' && !inSingle) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private String[] createIndexParts(String sql) {
        if (sql == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?is)^\\s*CREATE\\s+(?:UNIQUE\\s+)?INDEX(?:\\s+IF\\s+NOT\\s+EXISTS)?\\s+[`\\\"]?([a-zA-Z0-9_]+)[`\\\"]?\\s+ON\\s+[`\\\"]?([a-zA-Z0-9_]+)[`\\\"]?\\s*\\(")
                .matcher(sql);
        if (!m.find()) return null;
        return new String[] { m.group(1), m.group(2) };
    }

    private void ensureProductColumns() {
        ensureColumn("xianyu_product", "image_url", "VARCHAR(512)");
        ensureColumn("xianyu_product", "raw_data", "TEXT");
        ensureColumn("xianyu_product", "auction_type", "VARCHAR(32)");
        ensureColumn("xianyu_product", "item_status_raw", "VARCHAR(32)");
        ensureColumn("xianyu_product", "post_info", "VARCHAR(64)");
        ensureColumn("xianyu_product", "image_infos", "TEXT");
        ensureColumn("xianyu_product", "pic_width", "INTEGER");
        ensureColumn("xianyu_product", "pic_height", "INTEGER");
        ensureColumn("xianyu_product", "has_video", "BOOLEAN");
        // 运费偏好列（NONE=无需邮寄/FREE=包邮/DISTANCE=按距离计费）：
        // 实体 XianyuProduct.shippingMode 映射，旧库升级需 ALTER 兜底，否则 MyBatis-Plus
        // 全字段 SELECT 报 Unknown column 'shipping_mode'
        ensureColumn("xianyu_product", "shipping_mode", "VARCHAR(16) DEFAULT 'NONE'");
    }

    private void ensureAiColumns() {
        ensureColumn("xianyu_auto_reply_config", "ai_model_id", "BIGINT");
        ensureColumn("ai_ops_task", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_ops_suggestion", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
    }

    private void ensureVirtualColumns() {
        ensureColumn("virtual_card_pool", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("virtual_card_pool", "used_order_id", "INTEGER");
        // virtual_ship_task 早期 schema 缺 account_id 等列，旧库 ALTER 补齐（幂等）
        ensureColumn("virtual_ship_task", "account_id", "BIGINT");
        ensureColumn("virtual_ship_task", "order_id", "BIGINT");
        ensureColumn("virtual_ship_task", "product_id", "BIGINT");
        ensureColumn("virtual_ship_task", "status", "VARCHAR(16) DEFAULT 'PENDING'");
        ensureColumn("virtual_ship_task", "retry_count", "INTEGER DEFAULT 0");
        ensureColumn("virtual_ship_task", "max_retry", "INTEGER DEFAULT 5");
        ensureColumn("virtual_ship_task", "error_message", "TEXT");
        ensureColumn("virtual_ship_task", "execute_at", "DATETIME");
        ensureColumn("virtual_ship_task", "processed_at", "DATETIME");
        // virtual_ship_task 发货送达回执链路新增列（幂等）：sent_at 在 sqlite/mysql 写 DATETIME、postgres 写 TIMESTAMP，
        // 现网 ensureColumn 第三参数 DDL 方言无关（PG 把 DATETIME 当 TIMESTAMP 兼容），照 processed_at 写法即可。
        ensureColumn("virtual_ship_task", "message_id", "VARCHAR(128)");
        ensureColumn("virtual_ship_task", "sent_at", "DATETIME");
        // virtual_ship_config 早期 schema 缺列，旧库 ALTER 补齐（幂等）
        ensureColumn("virtual_ship_config", "account_id", "BIGINT");
        ensureColumn("virtual_ship_config", "enabled", "INTEGER DEFAULT 0");
        ensureColumn("virtual_ship_config", "delay_seconds", "INTEGER DEFAULT 0");
        ensureColumn("virtual_ship_config", "auto_confirm_days", "INTEGER DEFAULT 7");
        ensureColumn("virtual_ship_config", "confirm_receipt_message", "TEXT");
        ensureColumn("virtual_ship_config", "notify_after_ship", "INTEGER DEFAULT 1");
    }

    private void ensureOrderColumns() {
        ensureColumn("xianyu_order", "type", "VARCHAR(16) DEFAULT 'BOUGHT'");
        ensureColumn("xianyu_order", "item_id", "VARCHAR(64)");
        ensureColumn("xianyu_order", "buyer_id", "VARCHAR(64)");
        ensureColumn("xianyu_order", "seller_id", "VARCHAR(64)");
        ensureColumn("xianyu_order", "order_detail_url", "VARCHAR(512)");
        ensureColumn("xianyu_order", "raw_data", "TEXT");
        ensureColumn("xianyu_order", "trade_status_enum", "VARCHAR(32)");
        ensureColumn("xianyu_order", "is_seller", "TINYINT(1)");
        ensureColumn("xianyu_order", "goods_type", "VARCHAR(16) DEFAULT 'PHYSICAL'");
        ensureColumn("xianyu_order", "product_id", "INTEGER");
        ensureColumn("xianyu_order", "require_virtual_ship", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_order", "virtual_shipped_at", "DATETIME");
        ensureColumn("xianyu_order", "auto_receipt_at", "DATETIME");
        ensureColumn("xianyu_order", "deliver_content", "TEXT");
        // BOT-O1 订单状态机后加的列，旧库可能缺失（ensureColumn 幂等，已有则跳过）
        ensureColumn("xianyu_order", "order_id", "VARCHAR(64)");
        ensureColumn("xianyu_order", "status", "VARCHAR(32) DEFAULT 'PENDING'");
        ensureColumn("xianyu_order", "amount", "REAL");
        ensureColumn("xianyu_order", "item_title", "VARCHAR(256)");
        ensureColumn("xianyu_order", "counterparty_name", "VARCHAR(128)");
        ensureColumn("xianyu_order", "order_time", "DATETIME");
        ensureColumn("xianyu_order", "tracking_no", "VARCHAR(64)");
        ensureColumn("xianyu_order", "order_status", "VARCHAR(32) DEFAULT 'CREATED'");
        ensureColumn("xianyu_order", "pre_refund_status", "VARCHAR(32)");
        // A10 催确认收货防重复催字段：ConfirmReceiptService / 虚拟发货扫描会查这一列，旧库缺失会让每分钟调度报 Unknown column
        ensureColumn("xianyu_order", "receipt_reminded_at", "DATETIME");
    }

    private void ensureMessageColumns() {
        ensureColumn("xianyu_message", "msg_id", "VARCHAR(64)");
        ensureColumn("xianyu_message", "sender_id", "VARCHAR(64)");
        ensureColumn("xianyu_message", "sender_name", "VARCHAR(128)");
        ensureColumn("xianyu_message", "sender_avatar", "VARCHAR(512)");
        ensureColumn("xianyu_message", "msg_type", "VARCHAR(16)");
        ensureColumn("xianyu_message", "direction", "VARCHAR(8)");
        ensureColumn("xianyu_message", "auto_reply", "BOOLEAN");
        // 旁路业务字段（cid + biz_order/item/buyer_id）老库升级兜底
        ensureColumn("xianyu_message", "cid", "VARCHAR(64)");
        ensureColumn("xianyu_message", "biz_order_id", "VARCHAR(64)");
        ensureColumn("xianyu_message", "biz_item_id", "VARCHAR(64)");
        ensureColumn("xianyu_message", "biz_buyer_id", "VARCHAR(64)");
    }

    private void ensureImColumns() {
        ensureColumn("xianyu_account", "im_cookie_header", "TEXT");
        ensureColumn("xianyu_account", "im_device_id", "VARCHAR(128)");
        ensureColumn("xianyu_account", "im_access_token", "TEXT");
        ensureColumn("xianyu_account", "im_token_expires_at", "DATETIME");
    }

    private void ensureRuleColumns() {
        ensureColumn("xianyu_keyword_rule", "action", "VARCHAR(16)");
        ensureColumn("xianyu_keyword_rule", "action_target_item_id", "VARCHAR(64)");
    }

    private void ensureAccountIdentityFromCookie() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (!tableExists(conn, "xianyu_account")) return;
            try (java.sql.PreparedStatement query = conn.prepareStatement(
                    "SELECT id, account_name, user_id, display_name, cookie_header FROM xianyu_account WHERE deleted = 0");
                 java.sql.ResultSet rs = query.executeQuery();
                 java.sql.PreparedStatement update = conn.prepareStatement(
                         "UPDATE xianyu_account SET user_id = ?, display_name = ? WHERE id = ?")) {
                int updated = 0;
                while (rs.next()) {
                    String userId = trim(rs.getString("user_id"));
                    String displayName = trim(rs.getString("display_name"));
                    String accountName = trim(rs.getString("account_name"));
                    // 裸 JDBC 不经过 MyBatis TypeHandler，密文需手动解密；历史明文无前缀会原样返回
                    String cookie = cn.net.rjnetwork.xianyu.manager.common.EncryptedFieldTypeHandler
                            .decryptValue(rs.getString("cookie_header"));
                    String cookieUserId = firstNotBlank(cookieValue(cookie, "unb"), cookieValue(cookie, "userId"));
                    String resolvedUserId = firstNotBlank(userId, stripGoofishSuffix(cookieUserId));
                    String resolvedDisplayName = firstNotBlank(displayName, accountName, cookieValue(cookie, "tracknick"));
                    if (resolvedUserId.equals(userId) && resolvedDisplayName.equals(displayName)) continue;
                    update.setString(1, resolvedUserId);
                    update.setString(2, resolvedDisplayName);
                    update.setLong(3, rs.getLong("id"));
                    update.addBatch();
                    updated++;
                }
                if (updated > 0) {
                    update.executeBatch();
                    logger.info("Backfilled {} xianyu_account identity rows from cookie", updated);
                }
            }
        } catch (Exception e) {
            logger.warn("ensureAccountIdentityFromCookie skipped: {}", e.getMessage());
        }
    }

    private String cookieValue(String cookie, String name) {
        if (cookie == null || cookie.isBlank() || name == null || name.isBlank()) return "";
        String prefix = name + "=";
        for (String seg : cookie.split(";")) {
            String trimmed = seg.trim();
            if (trimmed.startsWith(prefix)) return trimmed.substring(prefix.length()).trim();
        }
        return "";
    }

    private String firstNotBlank(String... values) {
        if (values == null) return "";
        for (String value : values) {
            String trimmed = trim(value);
            if (!trimmed.isEmpty()) return trimmed;
        }
        return "";
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private String stripGoofishSuffix(String userId) {
        String trimmed = trim(userId);
        int at = trimmed.indexOf('@');
        return at > 0 ? trimmed.substring(0, at) : trimmed;
    }

    /**
     * 补齐 xianyu_account 的会话/资料字段（旧库升级场景）。
     * <p>老库在 last_keepalive_at 之前建表，MyBatis-Plus 按实体全字段 SELECT 时会抛
     * "Unknown column 'last_keepalive_at' in 'field list'"，导致账号列表/保活任务全挂。
     * schema-*.sql 新建库已含这些列；此处用 ALTER 逐列兜底已有库，保证与
     * {@code XianyuAccount} 实体字段一一对应。</p>
     */
    private void ensureAccountColumns() {
        // 会话与 Cookie 生命周期
        ensureColumn("xianyu_account", "last_login_at", "DATETIME");
        ensureColumn("xianyu_account", "last_keepalive_at", "DATETIME");
        ensureColumn("xianyu_account", "cookie_expires_at", "DATETIME");
        ensureColumn("xianyu_account", "cookies_json", "TEXT");
        ensureColumn("xianyu_account", "last_error", "VARCHAR(512)");
        // 个人信息（闲鱼 API 拉取）
        ensureColumn("xianyu_account", "avatar", "VARCHAR(512)");
        ensureColumn("xianyu_account", "introduction", "TEXT");
        ensureColumn("xianyu_account", "ip_location", "VARCHAR(64)");
        ensureColumn("xianyu_account", "followers", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "following", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "sold_count", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "purchase_count", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "collection_count", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "on_sale_count", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "shop_level", "VARCHAR(32)");
        ensureColumn("xianyu_account", "credit_score", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "review_num", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "profile_synced_at", "DATETIME");
    }

    /**
     * 补齐 xianyu_account 的 Chrome 容器隔离字段（旧库升级场景）。
     * schema-sqlite.sql 新建库已含这些列；此处用 ALTER 兜底已有库。
     */
    private void ensureChromeColumns() {
        ensureColumn("xianyu_account", "chrome_profile_path", "VARCHAR(512)");
        ensureColumn("xianyu_account", "cdp_port", "INTEGER");
        ensureColumn("xianyu_account", "proxy_url", "VARCHAR(256)");
        ensureColumn("xianyu_account", "chrome_status", "VARCHAR(32)");
        ensureColumn("xianyu_account", "chrome_crash_count", "INTEGER DEFAULT 0");
        ensureColumn("xianyu_account", "chrome_seed", "BIGINT");
        ensureColumn("xianyu_account", "chrome_launched_at", "DATETIME");
    }

    /**
     * 补齐 local_product 的 shipping_mode 列（旧库升级场景）。
     * schema-*.sql 新建库已含此列；此处用 ALTER 兜底已有库，
     * 与 LocalProduct.shippingMode 字段 + 导入链路 COL_SHIPPING_MODE 对齐。
     */
    private void ensureLocalProductShippingModeColumn() {
        ensureColumn("local_product", "shipping_mode", "VARCHAR(16) DEFAULT 'NONE'");
    }

    /**
     * 确保 market_keyword 表存在（已有数据库不会自动新建，按 ensureTable 模式补建）
     */
    private void ensureMarketKeywordTable() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (tableExists(conn, "market_keyword")) {
                return;
            }
            try (java.sql.Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS market_keyword ("
                        + "id INTEGER PRIMARY KEY,"
                        + "keyword VARCHAR(256) UNIQUE NOT NULL,"
                        + "status VARCHAR(16) DEFAULT 'ACTIVE',"
                        + "crawl_interval_minutes INTEGER DEFAULT 30,"
                        + "last_crawl_at DATETIME,"
                        + "last_crawl_result_count INTEGER DEFAULT 0,"
                        + "created_at DATETIME DEFAULT CURRENT_TIMESTAMP,"
                        + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,"
                        + "deleted INTEGER DEFAULT 0"
                        + ")");
                st.execute("CREATE INDEX IF NOT EXISTS idx_market_keyword_status ON market_keyword(status)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_market_keyword_deleted ON market_keyword(deleted)");
                logger.info("Created missing table market_keyword");
            }
        } catch (Exception e) {
            logger.warn("ensureMarketKeywordTable skipped: {}", e.getMessage());
        }
    }

    private void ensureAutoReplyLogTable() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (tableExists(conn, "xianyu_auto_reply_log")) {
                return;
            }
            String dialect = databaseProvider != null ? databaseProvider.dialect() : "sqlite";
            String idDdl;
            String timeDdl;
            String boolDdl;
            if ("mysql".equalsIgnoreCase(dialect)) {
                idDdl = "BIGINT AUTO_INCREMENT PRIMARY KEY";
                timeDdl = "TIMESTAMP DEFAULT CURRENT_TIMESTAMP";
                boolDdl = "TINYINT(1) DEFAULT 0";
            } else if ("postgres".equalsIgnoreCase(dialect)) {
                idDdl = "BIGSERIAL PRIMARY KEY";
                timeDdl = "TIMESTAMP DEFAULT CURRENT_TIMESTAMP";
                boolDdl = "BOOLEAN DEFAULT FALSE";
            } else {
                idDdl = "INTEGER PRIMARY KEY";
                timeDdl = "DATETIME DEFAULT CURRENT_TIMESTAMP";
                boolDdl = "BOOLEAN DEFAULT FALSE";
            }
            try (java.sql.Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS xianyu_auto_reply_log ("
                        + "id " + idDdl + ", "
                        + "account_id INTEGER, "
                        + "rule_id INTEGER, "
                        + "rule_name VARCHAR(128), "
                        + "reply_type VARCHAR(16), "
                        + "keyword VARCHAR(256), "
                        + "buyer_message TEXT, "
                        + "reply_text TEXT, "
                        + "matched " + boolDdl + ", "
                        + "created_at " + timeDdl
                        + ")");
                logger.info("Created missing table xianyu_auto_reply_log");
            }
        } catch (Exception e) {
            logger.warn("ensureAutoReplyLogTable skipped: {}", e.getMessage());
        }
    }

    /**
     * 人工接管（对齐 Ydisks-Xianyu-Helper）旧库演进：
     * 给 xianyu_auto_reply_config 补 3 列，并建会话接管表 + 索引。全量脚本已含，此处仅兜底老库。
     */
    private void ensureManualTakeoverSchema() {
        ensureColumn("xianyu_auto_reply_config", "manual_takeover_enabled", "BOOLEAN DEFAULT FALSE");
        ensureColumn("xianyu_auto_reply_config", "manual_takeover_scope", "VARCHAR(16) DEFAULT 'ALL'");
        ensureColumn("xianyu_auto_reply_config", "manual_takeover_minutes", "INTEGER DEFAULT 30");
        try (java.sql.Connection conn = dataSource.getConnection()) {
            try (java.sql.Statement st = conn.createStatement()) {
                if (!tableExists(conn, "xianyu_conversation_takeover")) {
                    st.execute(buildConversationTakeoverDdl());
                    logger.info("Created missing table xianyu_conversation_takeover (dialect={})", dialect());
                }
                ensureIndex(conn, st, "xianyu_conversation_takeover", "idx_takeover_account_session",
                        "CREATE INDEX idx_takeover_account_session ON xianyu_conversation_takeover(account_id, session_id)");
                ensureIndex(conn, st, "xianyu_conversation_takeover", "idx_takeover_pause_until",
                        "CREATE INDEX idx_takeover_pause_until ON xianyu_conversation_takeover(pause_until)");
            }
        } catch (Exception e) {
            logger.warn("ensureManualTakeoverSchema skipped: {}", e.getMessage());
        }
    }

    /**
     * 商品分组 + 外部 Agent 回复配置的存量库升级：
     * xianyu_product 补 group_id 列，并补建 xianyu_product_group / xianyu_agent_config 两张表。
     */
    private void ensureAgentGroupSchema() {
        ensureColumn("xianyu_product", "group_id", "BIGINT");
        try (java.sql.Connection conn = dataSource.getConnection()) {
            try (java.sql.Statement st = conn.createStatement()) {
                if (!tableExists(conn, "xianyu_product_group")) {
                    st.execute(buildProductGroupDdl());
                    logger.info("Created missing table xianyu_product_group (dialect={})", dialect());
                }
                ensureIndex(conn, st, "xianyu_product_group", "idx_product_group_account",
                        "CREATE INDEX idx_product_group_account ON xianyu_product_group(account_id)");

                if (!tableExists(conn, "xianyu_agent_config")) {
                    st.execute(buildAgentConfigDdl());
                    logger.info("Created missing table xianyu_agent_config (dialect={})", dialect());
                }
                ensureIndex(conn, st, "xianyu_agent_config", "idx_agent_config_account",
                        "CREATE INDEX idx_agent_config_account ON xianyu_agent_config(account_id)");
            }
        } catch (Exception e) {
            logger.warn("ensureAgentGroupSchema skipped: {}", e.getMessage());
        }
    }

    /**
     * 收藏关注改造（2026-12）：xianyu_collect 补状态跟踪/降价监控列 + 建变动事件表。
     * 老库升级兜底：新列用 ensureColumn 幂等补，事件表按方言建。
     */
    private void ensureCollectSchema() {
        ensureColumn("xianyu_collect", "target_image", "VARCHAR(512)");
        ensureColumn("xianyu_collect", "current_price", "REAL");
        ensureColumn("xianyu_collect", "last_price", "REAL");
        ensureColumn("xianyu_collect", "original_price", "REAL");
        ensureColumn("xianyu_collect", "price_updated_at", "DATETIME");
        ensureColumn("xianyu_collect", "target_status", "VARCHAR(16) DEFAULT 'UNKNOWN'");
        ensureColumn("xianyu_collect", "follow_status", "VARCHAR(16)");
        ensureColumn("xianyu_collect", "source", "VARCHAR(16) DEFAULT 'MANUAL'");
        ensureColumn("xianyu_collect", "track_enabled", "INTEGER DEFAULT 1");
        ensureColumn("xianyu_collect", "last_tracked_at", "DATETIME");
        ensureColumn("xianyu_collect", "status_raw", "VARCHAR(64)");
        ensureColumn("xianyu_collect", "seller_id", "VARCHAR(64)");
        ensureColumn("xianyu_collect", "detail_url", "VARCHAR(512)");
        ensureColumn("xianyu_collect", "target_meta", "TEXT");
        // 收藏关注 G2/G3/G4 增强（2026-12）
        ensureColumn("xianyu_collect", "target_price", "REAL");
        ensureColumn("xianyu_collect", "group_name", "VARCHAR(32)");
        ensureColumn("xianyu_collect", "target_item_count", "INTEGER");
        try (java.sql.Connection conn = dataSource.getConnection()) {
            try (java.sql.Statement st = conn.createStatement()) {
                if (!tableExists(conn, "xianyu_collect_event")) {
                    st.execute(buildCollectEventDdl());
                    logger.info("Created missing table xianyu_collect_event (dialect={})", dialect());
                }
                ensureIndex(conn, st, "xianyu_collect", "idx_xianyu_collect_account_status",
                        "CREATE INDEX idx_xianyu_collect_account_status ON xianyu_collect(account_id, target_status)");
                ensureIndex(conn, st, "xianyu_collect", "idx_xianyu_collect_account_track",
                        "CREATE INDEX idx_xianyu_collect_account_track ON xianyu_collect(account_id, track_enabled, target_type)");
                ensureIndex(conn, st, "xianyu_collect_event", "idx_xianyu_collect_event_account",
                        "CREATE INDEX idx_xianyu_collect_event_account ON xianyu_collect_event(account_id, created_at)");
                ensureIndex(conn, st, "xianyu_collect_event", "idx_xianyu_collect_event_type",
                        "CREATE INDEX idx_xianyu_collect_event_type ON xianyu_collect_event(account_id, event_type, created_at)");
                // G2：价格历史表
                if (!tableExists(conn, "xianyu_collect_price_history")) {
                    st.execute(buildCollectPriceHistoryDdl());
                    logger.info("Created missing table xianyu_collect_price_history (dialect={})", dialect());
                }
                ensureIndex(conn, st, "xianyu_collect_price_history", "idx_xianyu_collect_price_hist_account",
                        "CREATE INDEX idx_xianyu_collect_price_hist_account ON xianyu_collect_price_history(account_id, collect_id, recorded_at DESC)");
            }
        } catch (Exception e) {
            logger.warn("ensureCollectSchema skipped: {}", e.getMessage());
        }
        // 存量库价格历史表建表时漏了 BaseEntity 的审计列，Mapper 会 SELECT created_at/updated_at/deleted，需幂等补齐
        ensureColumn("xianyu_collect_price_history", "created_at", "TIMESTAMP DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("xianyu_collect_price_history", "updated_at", "TIMESTAMP DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("xianyu_collect_price_history", "deleted", "INTEGER DEFAULT 0");
    }

    private String buildCollectEventDdl() {
        String d = dialect();
        boolean mysql = "mysql".equalsIgnoreCase(d);
        boolean pg = "postgres".equalsIgnoreCase(d);
        String id = mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY"
                : pg ? "BIGSERIAL PRIMARY KEY" : "INTEGER PRIMARY KEY";
        String acct = mysql ? "BIGINT NOT NULL" : "INTEGER NOT NULL";
        String ts = "sqlite".equalsIgnoreCase(d) ? "DATETIME DEFAULT CURRENT_TIMESTAMP" : "TIMESTAMP DEFAULT CURRENT_TIMESTAMP";
        return "CREATE TABLE IF NOT EXISTS xianyu_collect_event ("
                + "id " + id + ", "
                + "account_id " + acct + ", "
                + "collect_id BIGINT, "
                + "target_type VARCHAR(16), "
                + "target_id VARCHAR(64), "
                + "target_name VARCHAR(256), "
                + "event_type VARCHAR(32) NOT NULL, "
                + "old_value VARCHAR(128), "
                + "new_value VARCHAR(128), "
                + "message VARCHAR(512), "
                + "notified INTEGER DEFAULT 0, "
                + "created_at " + ts + ")"
                + (mysql ? " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4" : "");
    }

    private String buildCollectPriceHistoryDdl() {
        String d = dialect();
        boolean mysql = "mysql".equalsIgnoreCase(d);
        boolean pg = "postgres".equalsIgnoreCase(d);
        String id = mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY"
                : pg ? "BIGSERIAL PRIMARY KEY" : "INTEGER PRIMARY KEY";
        String acct = mysql ? "BIGINT NOT NULL" : "INTEGER NOT NULL";
        String ts = "sqlite".equalsIgnoreCase(d) ? "DATETIME DEFAULT CURRENT_TIMESTAMP" : "TIMESTAMP DEFAULT CURRENT_TIMESTAMP";
        return "CREATE TABLE IF NOT EXISTS xianyu_collect_price_history ("
                + "id " + id + ", "
                + "account_id " + acct + ", "
                + "collect_id BIGINT NOT NULL, "
                + "price REAL NOT NULL, "
                + "source VARCHAR(16), "
                + "recorded_at " + ts + ", "
                + "created_at " + ts + ", "
                + "updated_at " + ts + ", "
                + "deleted INTEGER DEFAULT 0)"
                + (mysql ? " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4" : "");
    }

    private String buildProductGroupDdl() {
        String d = dialect();
        boolean mysql = "mysql".equalsIgnoreCase(d);
        boolean pg = "postgres".equalsIgnoreCase(d);
        String id = mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY"
                : pg ? "BIGSERIAL PRIMARY KEY" : "INTEGER PRIMARY KEY";
        String acct = mysql ? "BIGINT NOT NULL" : "INTEGER NOT NULL";
        String bool = mysql ? "TINYINT(1)" : "BOOLEAN";
        String ts = "sqlite".equalsIgnoreCase(d) ? "DATETIME DEFAULT CURRENT_TIMESTAMP" : "TIMESTAMP DEFAULT CURRENT_TIMESTAMP";
        return "CREATE TABLE IF NOT EXISTS xianyu_product_group ("
                + "id " + id + ", "
                + "account_id " + acct + ", "
                + "name VARCHAR(64) NOT NULL, "
                + "sort INTEGER DEFAULT 100, "
                + "agent_config_id BIGINT, "
                + "reply_enabled " + bool + ", "
                + "remark VARCHAR(256), "
                + "created_at " + ts + ", "
                + "updated_at " + ts + ", "
                + "deleted INTEGER DEFAULT 0)";
    }

    private String buildAgentConfigDdl() {
        String d = dialect();
        boolean mysql = "mysql".equalsIgnoreCase(d);
        boolean pg = "postgres".equalsIgnoreCase(d);
        String id = mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY"
                : pg ? "BIGSERIAL PRIMARY KEY" : "INTEGER PRIMARY KEY";
        String bool = mysql ? "TINYINT(1) DEFAULT 1" : "BOOLEAN DEFAULT TRUE";
        String ts = "sqlite".equalsIgnoreCase(d) ? "DATETIME DEFAULT CURRENT_TIMESTAMP" : "TIMESTAMP DEFAULT CURRENT_TIMESTAMP";
        return "CREATE TABLE IF NOT EXISTS xianyu_agent_config ("
                + "id " + id + ", "
                + "account_id INTEGER, "
                + "group_id BIGINT, "
                + "name VARCHAR(64) NOT NULL, "
                + "protocol VARCHAR(16) NOT NULL DEFAULT 'CUSTOM', "
                + "base_url VARCHAR(512) NOT NULL, "
                + "api_key VARCHAR(1024), "
                + "app_id VARCHAR(128), "
                + "response_paths VARCHAR(256), "
                + "timeout_ms INTEGER DEFAULT 20000, "
                + "priority INTEGER DEFAULT 100, "
                + "enabled " + bool + ", "
                + "remark VARCHAR(256), "
                + "created_at " + ts + ", "
                + "updated_at " + ts + ", "
                + "deleted INTEGER DEFAULT 0)";
    }

    /** 按方言生成 xianyu_conversation_takeover 建表 SQL。 */
    private String buildConversationTakeoverDdl() {
        String d = databaseProvider != null ? databaseProvider.dialect() : "sqlite";
        String idDdl = "mysql".equalsIgnoreCase(d) ? "BIGINT AUTO_INCREMENT PRIMARY KEY"
                : "postgres".equalsIgnoreCase(d) ? "BIGSERIAL PRIMARY KEY"
                : "INTEGER PRIMARY KEY";
        boolean sqlite = "sqlite".equalsIgnoreCase(d);
        String tsType = sqlite ? "DATETIME" : "TIMESTAMP";
        String timeDdl = tsType + " DEFAULT CURRENT_TIMESTAMP";
        return "CREATE TABLE IF NOT EXISTS xianyu_conversation_takeover ("
                + "id " + idDdl + ", "
                + "account_id BIGINT NOT NULL, "
                + "session_id VARCHAR(128) NOT NULL, "
                + "pause_until " + tsType + " NOT NULL, "
                + "scope VARCHAR(16) DEFAULT 'ALL', "
                + "created_at " + timeDdl + ", "
                + "updated_at " + timeDdl + ", "
                + "deleted INTEGER DEFAULT 0"
                + ")";
    }

    private void ensureOpenAppTable() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (tableExists(conn, "open_app")) {
                return;
            }
            try (java.sql.Statement st = conn.createStatement()) {
                st.execute(createOpenAppSql());
                st.execute("CREATE INDEX idx_open_app_key ON open_app(app_key)");
                logger.info("Created missing table open_app and index idx_open_app_key (dialect={})", dialect());
            }
        } catch (Exception e) {
            logger.warn("ensureOpenAppTable skipped: {}", e.getMessage());
        }
    }

    /** open_app 建表 SQL（按方言分发） */
    private String createOpenAppSql() {
        String d = dialect();
        switch (d) {
            case "mysql":
                return "CREATE TABLE open_app ("
                        + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                        + "app_name VARCHAR(128) NOT NULL, "
                        + "app_key VARCHAR(64) NOT NULL UNIQUE, "
                        + "app_secret_enc VARCHAR(512), "
                        + "status VARCHAR(16) DEFAULT 'ENABLED', "
                        + "bound_account_ids TEXT, "
                        + "rate_limit_per_minute INTEGER DEFAULT 60, "
                        + "expire_at TIMESTAMP NULL, "
                        + "last_used_at TIMESTAMP NULL, "
                        + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                        + "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, "
                        + "deleted INTEGER DEFAULT 0"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";
            case "postgres":
                return "CREATE TABLE open_app ("
                        + "id BIGSERIAL PRIMARY KEY, "
                        + "app_name VARCHAR(128) NOT NULL, "
                        + "app_key VARCHAR(64) NOT NULL UNIQUE, "
                        + "app_secret_enc VARCHAR(512), "
                        + "status VARCHAR(16) DEFAULT 'ENABLED', "
                        + "bound_account_ids TEXT, "
                        + "rate_limit_per_minute INTEGER DEFAULT 60, "
                        + "expire_at TIMESTAMP, "
                        + "last_used_at TIMESTAMP, "
                        + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                        + "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                        + "deleted INTEGER DEFAULT 0"
                        + ")";
            default:
                return "CREATE TABLE open_app ("
                        + "id INTEGER PRIMARY KEY, "
                        + "app_name VARCHAR(128) NOT NULL, "
                        + "app_key VARCHAR(64) NOT NULL UNIQUE, "
                        + "app_secret_enc VARCHAR(512), "
                        + "status VARCHAR(16) DEFAULT 'ENABLED', "
                        + "bound_account_ids TEXT, "
                        + "rate_limit_per_minute INTEGER DEFAULT 60, "
                        + "expire_at DATETIME, "
                        + "last_used_at DATETIME, "
                        + "created_at DATETIME DEFAULT CURRENT_TIMESTAMP, "
                        + "updated_at DATETIME DEFAULT CURRENT_TIMESTAMP, "
                        + "deleted INTEGER DEFAULT 0"
                        + ")";
        }
    }

    // ======================== 新增模块迁移 ========================

    private void ensureMarketColumns() {
        // market_snapshot 表补齐（继承 BaseEntity，旧库/当前 schema 可能缺 updated_at/deleted）
        ensureColumn("market_snapshot", "raw_data", "TEXT");
        // 扩容 raw_data：MySQL TEXT 上限 65KB，改为 MEDIUMTEXT（16MB）避免大数据截断
        tryExpandColumnType("market_snapshot", "raw_data", "MEDIUMTEXT");
        ensureColumn("market_snapshot", "total_results", "INTEGER DEFAULT 0");
        ensureColumn("market_snapshot", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("market_snapshot", "deleted", "INTEGER DEFAULT 0");
        // task_id 允许为 NULL：市场情报抓取不关联监控任务，旧库 NOT NULL 会导致插入报
        // "Field 'task_id' doesn't have a default value"（MySQL 严格模式），启动时幂等迁移。
        makeColumnNullable("market_snapshot", "task_id");
        // price_history 表补齐（继承 BaseEntity，旧库/当前 schema 可能缺 updated_at/deleted）
        ensureColumn("price_history", "currency", "VARCHAR(8) DEFAULT 'CNY'");
        ensureColumn("price_history", "item_condition", "VARCHAR(32)");
        ensureColumn("price_history", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("price_history", "deleted", "INTEGER DEFAULT 0");
        // market_daily_stat 表补齐（继承 BaseEntity，旧库/当前 schema 可能缺 deleted）
        ensureColumn("market_daily_stat", "p25_price", "REAL");
        ensureColumn("market_daily_stat", "p75_price", "REAL");
        ensureColumn("market_daily_stat", "volume", "INTEGER DEFAULT 0");
        ensureColumn("market_daily_stat", "sampled_count", "INTEGER DEFAULT 0");
        ensureColumn("market_daily_stat", "deleted", "INTEGER DEFAULT 0");
    }

    private void ensureMonitorColumns() {
        // monitor_task 表补齐
        ensureColumn("monitor_task", "ai_prompt", "TEXT");
        ensureColumn("monitor_task", "ai_model_id", "BIGINT");
        ensureColumn("monitor_task", "cron_expression", "VARCHAR(64)");
        ensureColumn("monitor_task", "interval_minutes", "INTEGER DEFAULT 30");
        ensureColumn("monitor_task", "circuit_open", "INTEGER DEFAULT 0");
        ensureColumn("monitor_task", "circuit_open_until", "DATETIME");
        // monitor_result 表补齐（继承 BaseEntity，旧库可能缺审计列，导致 stats 查询 500）
        ensureColumn("monitor_result", "matched_keywords", "TEXT");
        ensureColumn("monitor_result", "ai_score", "REAL");
        ensureColumn("monitor_result", "ai_reason", "TEXT");
        // monitor_result 继承 BaseEntity，旧库可能缺审计列，stats 查询 500：Unknown column 'updated_at'
        ensureColumn("monitor_result", "created_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("monitor_result", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("monitor_result", "deleted", "INTEGER DEFAULT 0");
    }

    private void ensureBuyerProfileColumns() {
        // buyer_profile 表补齐
        ensureColumn("buyer_profile", "credibility_score", "REAL DEFAULT 50");
        ensureColumn("buyer_profile", "tags", "TEXT");
        ensureColumn("buyer_profile", "notes", "TEXT");
        ensureColumn("buyer_profile", "total_spent", "REAL DEFAULT 0");
        // ai_cs_session_state 表补齐（继承 BaseEntity，旧库 schema 可能缺 deleted/created_at/updated_at）
        ensureColumn("ai_cs_session_state", "lowest_offer", "REAL");
        ensureColumn("ai_cs_session_state", "current_offer", "REAL");
        ensureColumn("ai_cs_session_state", "created_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_session_state", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_session_state", "deleted", "INTEGER DEFAULT 0");
    }

    private void ensureCircuitBreakerColumns() {
        // circuit_breaker 表补齐
        ensureColumn("circuit_breaker", "half_open_max_success", "INTEGER DEFAULT 3");
        ensureColumn("circuit_breaker", "cooldown_seconds", "INTEGER DEFAULT 300");
        ensureColumn("circuit_breaker", "threshold_count", "INTEGER DEFAULT 5");
        ensureColumn("circuit_breaker", "last_failure_message", "TEXT");
    }

    private void ensureAdminUserColumns() {
        // admin_user 早期 schema 可能缺列，旧库 ALTER 补齐（幂等）
        ensureColumn("admin_user", "display_name", "VARCHAR(128)");
        ensureColumn("admin_user", "email", "VARCHAR(128)");
        ensureColumn("admin_user", "phone", "VARCHAR(32)");
        ensureColumn("admin_user", "role_level", "INTEGER DEFAULT 1");
    }

    private void ensureAiCsSessionStateColumns() {
        // ai_cs_session 表补齐
        ensureColumn("ai_cs_session", "product_id", "INTEGER");
        ensureColumn("ai_cs_session", "order_id", "INTEGER");
        // ai_cs_* 继承 BaseEntity 的表补齐（旧库 SQLite schema 缺 updated_at/deleted 会导致插入失败）
        ensureColumn("ai_cs_message", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_message", "deleted", "INTEGER DEFAULT 0");
        ensureColumn("ai_cs_session", "created_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_session", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_session", "deleted", "INTEGER DEFAULT 0");
        ensureColumn("ai_cs_policy", "created_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_policy", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_policy", "deleted", "INTEGER DEFAULT 0");
        ensureColumn("ai_cs_knowledge", "created_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_knowledge", "updated_at", "DATETIME DEFAULT CURRENT_TIMESTAMP");
        ensureColumn("ai_cs_knowledge", "deleted", "INTEGER DEFAULT 0");
    }

    /**
     * B9 批次日志框架：旧库启动时若 batch_job / batch_job_item 表缺失则按当前 dialect 建表兜底。
     * 新库已通过 schema*.sql 建好，这里只针对升级场景。
     */
    private void ensureBatchTables() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (!tableExists(conn, "batch_job")) {
                try (java.sql.Statement st = conn.createStatement()) {
                    st.execute(buildBatchJobDdl());
                    logger.info("Created missing table batch_job (B9 framework)");
                }
            }
            if (!tableExists(conn, "batch_job_item")) {
                try (java.sql.Statement st = conn.createStatement()) {
                    st.execute(buildBatchJobItemDdl());
                    logger.info("Created missing table batch_job_item (B9 framework)");
                }
            }
        } catch (Exception e) {
            logger.debug("ensureBatchTables skipped: {}", e.getMessage());
        }
    }

    /** 按 dialect 生成 batch_job 建表 SQL。 */
    private String buildBatchJobDdl() {
        String idType = databaseProvider != null && "postgres".equals(databaseProvider.dialect())
                ? "BIGSERIAL" : "INTEGER";
        String idPk = "postgres".equals(databaseProvider == null ? "sqlite" : databaseProvider.dialect())
                      || "mysql".equals(databaseProvider == null ? "sqlite" : databaseProvider.dialect())
                ? idType + " PRIMARY KEY AUTO_INCREMENT"
                : idType + " PRIMARY KEY AUTOINCREMENT";
        return "CREATE TABLE batch_job ("
                + "id " + idPk + ", "
                + "job_type VARCHAR(64) NOT NULL, "
                + "job_code VARCHAR(128), "
                + "trigger_source VARCHAR(16) DEFAULT 'SCHEDULER', "
                + "status VARCHAR(16) DEFAULT 'RUNNING', "
                + "total_count INTEGER DEFAULT 0, "
                + "success_count INTEGER DEFAULT 0, "
                + "failed_count INTEGER DEFAULT 0, "
                + "skipped_count INTEGER DEFAULT 0, "
                + "started_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "ended_at TIMESTAMP, "
                + "summary VARCHAR(512), "
                + "failure_summary VARCHAR(2000), "
                + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "deleted INTEGER DEFAULT 0"
                + ")";
    }

    /** 按 dialect 生成 batch_job_item 建表 SQL。 */
    private String buildBatchJobItemDdl() {
        String idType = databaseProvider != null && "postgres".equals(databaseProvider.dialect())
                ? "BIGSERIAL" : "INTEGER";
        String idPk = "postgres".equals(databaseProvider == null ? "sqlite" : databaseProvider.dialect())
                      || "mysql".equals(databaseProvider == null ? "sqlite" : databaseProvider.dialect())
                ? idType + " PRIMARY KEY AUTO_INCREMENT"
                : idType + " PRIMARY KEY AUTOINCREMENT";
        return "CREATE TABLE batch_job_item ("
                + "id " + idPk + ", "
                + "batch_id BIGINT NOT NULL, "
                + "item_key VARCHAR(128), "
                + "item_label VARCHAR(256), "
                + "status VARCHAR(16), "
                + "duration_ms BIGINT, "
                + "failure_reason VARCHAR(512), "
                + "detail TEXT, "
                + "started_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "ended_at TIMESTAMP, "
                + "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "deleted INTEGER DEFAULT 0"
                + ")";
    }

    private void ensureIndex(java.sql.Connection conn, java.sql.Statement st, String table, String indexName, String ddl) throws Exception {
        if (!indexExists(conn, table, indexName)) {
            st.execute(ddl);
        }
    }

    /**
     * 摘掉被新索引完全覆盖的历史索引（幂等，失败不阻断启动）。
     * <p>
     * 目前只有一处：{@code idx_xianyu_message_session(account_id, session_id)} 被
     * {@code idx_xianyu_message_session_time(account_id, session_id, message_time)} 覆盖。
     * 前缀相同的旧索引对新查询毫无增益，只增加每次 INSERT 的维护成本。
     */
    private void pruneRedundantIndexes() {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            dropIndexIfSuperseded(conn, "xianyu_message",
                    "idx_xianyu_message_session", "idx_xianyu_message_session_time");
            dropIndexIfSuperseded(conn, "xianyu_order",
                    "idx_xianyu_order_account", "idx_xianyu_order_account_order");
        } catch (Exception e) {
            logger.debug("pruneRedundantIndexes: {}", e.getMessage());
        }
    }

    /**
     * 仅当「旧索引存在且新索引也存在」时才删旧索引。
     * 这个前置条件很重要：若 schema 建新索引失败（如老库缺列），贸然删旧索引会让查询直接退化成全表扫描。
     */
    private void dropIndexIfSuperseded(java.sql.Connection conn, String table, String legacyIndex, String coveringIndex) {
        if (!indexExists(conn, table, legacyIndex) || !indexExists(conn, table, coveringIndex)) {
            return;
        }
        try (java.sql.Statement st = conn.createStatement()) {
            // 语法差异：SQLite / PostgreSQL 用 DROP INDEX IF EXISTS，MySQL 必须带 ON table
            String sql = (isSqlite() || "postgres".equals(dialect()))
                    ? "DROP INDEX IF EXISTS " + legacyIndex
                    : "DROP INDEX " + legacyIndex + " ON " + table;
            st.execute(sql);
            logger.info("已移除冗余索引 {}（被 {} 完全覆盖）", legacyIndex, coveringIndex);
        } catch (Exception e) {
            logger.debug("dropIndex {}: {}", legacyIndex, e.getMessage());
        }
    }

    private void ensureColumn(String table, String column, String ddl) {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            // 先查表是否存在；主 schema 没执行成功时空库对着不存在的表 ALTER TABLE 会炸，
            // 这里提前 return，避免刷屏 no such table。
            if (!tableExists(conn, table)) {
                logger.debug("ensureColumn {} on {}: table not exists, skip (schema may have failed)", column, table);
                return;
            }
            if (columnExists(conn, table, column)) {
                return;
            }
            try (java.sql.Statement st = conn.createStatement()) {
                st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + ddl);
                logger.info("Added column {} to {}", column, table);
            }
        } catch (Exception e) {
            logger.debug("ensureColumn {} on {}: {}", column, table, e.getMessage());
        }
    }

    /**
     * 扩容已有列的类型（仅对 MySQL 生效，其他数据库跳过）。
     * 用于把 TEXT 升级到 MEDIUMTEXT，避免大数据截断。
     */
    private void tryExpandColumnType(String table, String column, String newType) {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (!tableExists(conn, table) || !columnExists(conn, table, column)) return;
            String dialect = dialect();
            if (!"mysql".equals(dialect)) return;
            try (java.sql.Statement st = conn.createStatement()) {
                st.execute("ALTER TABLE " + table + " MODIFY COLUMN " + column + " " + newType);
                logger.info("Expanded column {}.{}` to {}", table, column, newType);
            }
        } catch (Exception e) {
            logger.debug("tryExpandColumnType {}.{}` to {}: {}", table, column, newType, e.getMessage());
        }
    }

    /**
     * 去掉列上的 NOT NULL 约束（方言感知：mysql/postgres 支持 ALTER；sqlite 旧库无法 ALTER，
     * 跳过——新库由 schema*.sql 建表时已不声明 NOT NULL）。
     */
    private void makeColumnNullable(String table, String column) {
        try (java.sql.Connection conn = dataSource.getConnection()) {
            if (!tableExists(conn, table) || !columnExists(conn, table, column)) return;
            String d = dialect();
            try (java.sql.Statement st = conn.createStatement()) {
                if ("mysql".equals(d)) {
                    st.execute("ALTER TABLE " + table + " MODIFY COLUMN " + column + " BIGINT NULL");
                    logger.info("Made column {}.{} nullable (mysql)", table, column);
                } else if ("postgres".equals(d)) {
                    st.execute("ALTER TABLE " + table + " ALTER COLUMN " + column + " DROP NOT NULL");
                    logger.info("Made column {}.{} nullable (postgres)", table, column);
                } else {
                    logger.debug("makeColumnNullable {}: sqlite 不支持 ALTER 去 NOT NULL，跳过", table);
                }
            }
        } catch (Exception e) {
            logger.debug("makeColumnNullable {}.{}: {}", table, column, e.getMessage());
        }
    }

    // tableExists / columnExists 已迁移到类顶部 dialect-aware 实现（information_schema / sqlite_master 分发）
}
