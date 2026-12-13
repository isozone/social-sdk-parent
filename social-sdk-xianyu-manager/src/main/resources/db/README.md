# 数据库初始化说明（单脚本 · 三方言）

本平台支持 **SQLite / MySQL8 / PostgreSQL** 三种数据库，**三选一**（不并存），默认 SQLite。

## 一、目录只有三个脚本

| 文件 | 方言 | 说明 |
|---|---|---|
| `schema-sqlite.sql` | SQLite | 默认，单机/开发/小规模 |
| `schema-mysql.sql` | MySQL 8 | 中大规模生产 |
| `schema-postgres.sql` | PostgreSQL 16 | 中大规模生产 |

**每份脚本都是全量脚本**，一份文件即全库结构：业务表 + 代理池表（`proxy_config` /
`proxy_account_binding` / `proxy_cool_down` / `proxy_audit_log`）+ 全部索引，语句全部幂等
（`CREATE TABLE/INDEX IF NOT EXISTS`）。

> 历史遗留的 `schema.sql`、`schema-proxy*.sql`、`proxy-bindings.sql`、`local_product.sql`、
> `patch-xianyu-account-columns-mysql.sql` 已全部合并进上述三份脚本并删除，**不要再新增分脚本**。

## 二、启动时的执行策略

由 `DatabaseInitializer` 在 `@PostConstruct` 里调度：

| 场景 | 判据 | 行为 |
|---|---|---|
| **首次启动** | 库里没有 `admin_user` 表（全量脚本的第一张表） | 逐条执行全量脚本，一次建全；成功后往 `schema_migration` 写一条 `install/full` 记录 |
| **非首次启动** | `admin_user` 已存在 | 只补建「脚本里有、库里没有」的表和索引（新模块升级路径） |

之后统一走两条列级演进链路，二者都幂等：

1. `DatabaseInitializer#ensure*()` —— 补列 / 补少量兜底表（如 `notify_digest_config`）；
2. `MigrationStep` Bean —— 被 `MigrationExecutor` 收集，按 `namespace/version` 记录到
   `schema_migration`，已跑过的自动跳过。

**为什么列级演进不写进全量脚本**：三方言的 `ALTER TABLE` 语法分叉严重（`ADD COLUMN IF NOT EXISTS`
只有 PG 支持，MySQL 要查 `information_schema`），写进脚本会让单脚本维护成本爆炸。
表结构走脚本、列变更走 `ensure*`/`MigrationStep`，是这套代码库的既定分工。

## 三、切换数据库

数据库类型只由显式配置 `bitefu.wall.db-type` 判断；`spring.profiles.active` 只负责加载对应配置文件。

### SQLite（默认）
```bash
java -jar xianyu-manager.jar
# 或显式：
java -jar xianyu-manager.jar --spring.profiles.active=sqlite
```

### MySQL8
```bash
docker run -d --name xianyu-mysql \
  -e MYSQL_ROOT_PASSWORD=xianyu123 \
  -e MYSQL_DATABASE=xianyu_manager \
  -p 3306:3306 mysql:8

java -jar xianyu-manager.jar \
  --spring.profiles.active=mysql \
  --DB_URL="jdbc:mysql://localhost:3306/xianyu_manager?characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true" \
  --DB_USERNAME=root \
  --DB_PASSWORD=xianyu123
```

### PostgreSQL
```bash
docker run -d --name xianyu-pg \
  -e POSTGRES_USER=xianyu \
  -e POSTGRES_PASSWORD=xianyu123 \
  -e POSTGRES_DB=xianyu_manager \
  -p 5432:5432 postgres:16

java -jar xianyu-manager.jar \
  --spring.profiles.active=postgres \
  --DB_URL=jdbc:postgresql://localhost:5432/xianyu_manager \
  --DB_USERNAME=xianyu \
  --DB_PASSWORD=xianyu123
```

## 四、环境变量

默认 SQLite 不读取 `DB_URL`，避免本机常驻 MySQL/PG 环境变量污染默认启动；只用 `DB_PATH` 指定本地库文件。

| 变量 | 默认值（SQLite） | 作用 |
|---|---|---|
| `DB_PATH` | `./data/xianyu-manager.db` | SQLite 数据库文件路径 |
| `DB_URL` | 仅 MySQL/PostgreSQL 配置文件使用 | JDBC URL |
| `DB_USERNAME` | 仅 MySQL/PostgreSQL 配置文件使用 | 用户名 |
| `DB_PASSWORD` | 仅 MySQL/PostgreSQL 配置文件使用 | 密码 |

## 五、手动执行（不进应用也能建库）

```bash
sqlite3 data/xianyu-manager.db < schema-sqlite.sql
mysql -h127.0.0.1 -uroot -p xianyu_manager < schema-mysql.sql
psql -h 127.0.0.1 -U xianyu -d xianyu_manager -f schema-postgres.sql
```

脚本幂等，重复执行安全。

## 六、内部实现

- **`DatabaseProvider` 接口**（`config/db/`）：方言抽象，定义 `schemaFile()` / `connectionInitSqls()` /
  `maxActive()` / `validationQuery()`。
- **三实现**：`SqliteProvider` / `MysqlProvider` / `PostgresProvider`，均通过
  `@ConditionalOnProperty(prefix="bitefu.wall", name="db-type")` 激活。
- **`DruidConfig`**：从 `DatabaseProvider` 拿连接初始化 SQL 与 maxActive，SQLite WAL 模式 2 连接，
  MySQL/PG 并发 20。
- **`DatabaseInitializer`**：首启全量 / 非首启增量补表 → `ensure*` 补列 → 默认管理员 → `MigrationExecutor`。
- **`MigrationExecutor`**：扫描所有 `MigrationStep` Bean，按 namespace/version 幂等执行并落
  `schema_migration`。

## 七、已实测

- SQLite：空库启动 → 全量脚本建表通过（含代理池 4 张表 + 退款幂等表）。
- MySQL8：Docker `mysql:8` 容器，`schema-mysql.sql` 全表建成。
- PostgreSQL：Docker `postgres:16` 容器，`schema-postgres.sql` 全表建成。
- SQLite 幂等性：同一份 `schema-sqlite.sql` 连续执行两次零报错（80 表 / 139 索引），
  `EXPLAIN QUERY PLAN` 确认消息相关查询全部命中预期索引。

## 八、索引设计要点

大部分索引是「按 `account_id` 过滤」，但 `xianyu_message` 是全库写入最频繁、增长最快的表，
它的索引直接决定会话列表和消息同步的响应速度，单独说明：

| 索引 | 支撑的查询 | 为什么是这个列序 |
|---|---|---|
| `idx_xianyu_message_msg_id (msg_id)` | 每条消息入库前的去重查询 | 这条查询**不带** `account_id`，所以 `msg_id` 必须在首列；缺了它就是全表扫，表越大越慢 |
| `idx_xianyu_message_session_time (account_id, session_id, message_time)` | 会话内取最新一条 / 历史分页（`ORDER BY message_time DESC, id DESC LIMIT n`） | `message_time` 必须在索引里，才能反向扫索引直接取前 n 条；否则要先按会话取出全部消息再排序 |
| `idx_xianyu_message_sender (account_id, sender_id, message_time)` | 按买家反查真实会话 | `sender_id` 有 bare/full 两种历史形态，用 `OR` 匹配，索引负责把范围压到单个买家 |
| `idx_xianyu_message_time (account_id, message_time)` | 按订单号 `LIKE '%id%'` 反查会话 | `LIKE` 前导通配走不了索引，靠 `account_id` + 时间倒序扫描，命中通常落在最近几条 |

旧的 `idx_xianyu_message_session(account_id, session_id)` 已被 `idx_xianyu_message_session_time`
完全覆盖（前缀相同、列更多），启动时会由 `DatabaseInitializer#pruneRedundantIndexes()` 自动摘掉 ——
前提是新索引确实建出来了，否则保留旧索引，避免查询退化成全表扫。
