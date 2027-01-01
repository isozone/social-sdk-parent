package cn.net.rjnetwork.xianyu.manager.config;

import cn.net.rjnetwork.xianyu.manager.config.db.DatabaseProvider;
import com.alibaba.druid.pool.DruidDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import javax.sql.DataSource;
import java.io.File;
import java.sql.SQLException;
import java.util.Arrays;

/**
 * Druid 连接池配置 — 三选一适配 SQLite/MySQL8/PostgreSQL。
 * <p>连接初始化 SQL / maxActive / 验证查询由当前 {@link DatabaseProvider} 提供，
 * profile 决定方言（默认 sqlite，可选 mysql / postgres）。</p>
 */
@Configuration
@ConditionalOnClass(DruidDataSource.class)
@ConditionalOnProperty(prefix = "spring.datasource", name = "type", havingValue = "com.alibaba.druid.pool.DruidDataSource")
public class DruidConfig {

    private static final Logger log = LoggerFactory.getLogger(DruidConfig.class);

    @Autowired(required = false)
    private DatabaseProvider databaseProvider;

    @Bean
    @Primary
    public DataSource druidDataSource(
            @Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.driver-class-name}") String driverClassName,
            @Value("${spring.datasource.username:#{null}}") String username,
            @Value("${spring.datasource.password:#{null}}") String password) throws SQLException {

        ensureSqliteDatabaseDirectory(url);

        DruidDataSource ds = new DruidDataSource();
        ds.setUrl(url);
        ds.setDriverClassName(driverClassName);
        if (username != null && !username.isBlank()) ds.setUsername(username);
        if (password != null && !password.isBlank()) ds.setPassword(password);

        // ===== 池大小：SQLite WAL 模式 2 连接（嵌套事务各拿独立连接，最小化写锁竞争）；MySQL/PG 可更高 =====
        int maxActive = databaseProvider != null ? databaseProvider.maxActive() : 2;
        ds.setInitialSize(1);
        ds.setMinIdle(1);
        ds.setMaxActive(maxActive);
        ds.setMaxWait(30000);

        // ===== 心跳与空闲 =====
        ds.setTimeBetweenEvictionRunsMillis(60000);
        ds.setMinEvictableIdleTimeMillis(300000);
        ds.setMaxEvictableIdleTimeMillis(600000);
        String validationQuery = databaseProvider != null ? databaseProvider.validationQuery() : "SELECT 1";
        ds.setValidationQuery(validationQuery);
        ds.setTestWhileIdle(true);
        ds.setTestOnBorrow(false);
        ds.setTestOnReturn(false);
        ds.setKeepAlive(true);

        String dialect = databaseProvider != null ? databaseProvider.dialect().toLowerCase() : "sqlite";
        validateDialectMatchesUrl(dialect, url);

        // ===== 连接初始化 SQL（SQLite PRAGMA / MySQL/PG SET） =====
        if (databaseProvider != null) {
            String[] initSqls = databaseProvider.connectionInitSqls();
            if (initSqls != null && initSqls.length > 0) {
                ds.setConnectionInitSqls(Arrays.asList(initSqls));
            }
        }

        // ===== 过滤器 =====
        // wall filter 默认会拦 schema 里的行内注释（-- comment）和 AUTOINCREMENT/BIGSERIAL 等
        // 方言语法，导致 DatabaseInitializer 跑 schema 时 xianyu_account 建不出来，后续所有 FK
        // 引它的表连锁炸（Failed to open referenced table）。MySQL/PG 走网络但库是私有的，
        // 注入面与 SQLite 同源（管理后台/没外部写入），统一关 wall 只留 stat + slf4j。
        // 业务方真要 wall 时可在 application-*.yml 用 `spring.datasource.druid.filters` 覆盖。
        ds.setFilters("stat,slf4j");

        // ===== 连接泄漏检测 =====
        // SQLite 单连接启动初始化阶段容易被 removeAbandoned 误判，保持关闭。
        // Druid 自身告警 "removeAbandoned is true, not use in production"：该机制按时间
        // 强制回收连接，负载高或长事务时会误杀仍在使用的连接。连接生命周期由 Spring
        // 与 MyBatis 统一管理（try-with-resources / SqlSessionTemplate），不需要它兜底。
        ds.setRemoveAbandoned(false);
        ds.setRemoveAbandonedTimeout(1800);
        ds.setLogAbandoned(false);

        // ===== PSCache =====
        ds.setPoolPreparedStatements(true);
        ds.setMaxPoolPreparedStatementPerConnectionSize(20);

        log.info("DruidDataSource initialized dialect={}, maxActive={}, url={}", dialect, maxActive, url);
        return ds;
    }

    private void validateDialectMatchesUrl(String dialect, String url) {
        if (url == null || url.isBlank()) {
            return;
        }
        String lowerUrl = url.toLowerCase();
        boolean matched = switch (dialect) {
            case "sqlite" -> lowerUrl.startsWith("jdbc:sqlite:");
            case "mysql" -> lowerUrl.startsWith("jdbc:mysql:");
            case "postgres" -> lowerUrl.startsWith("jdbc:postgresql:");
            default -> false;
        };
        if (!matched) {
            throw new IllegalStateException("Database dialect mismatch: bitefu.wall.db-type=" + dialect
                    + " but spring.datasource.url=" + url
                    + ". Set bitefu.wall.db-type to sqlite/mysql/postgres together with the matching JDBC URL.");
        }
    }

    private void ensureSqliteDatabaseDirectory(String url) {
        if (url == null || !url.startsWith("jdbc:sqlite:")) {
            return;
        }
        String path = url.substring("jdbc:sqlite:".length());
        int queryIndex = path.indexOf('?');
        if (queryIndex >= 0) {
            path = path.substring(0, queryIndex);
        }
        if (path.isBlank() || ":memory:".equals(path) || path.startsWith("file:")) {
            return;
        }
        File dbFile = new File(path);
        File parent = dbFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            log.warn("Failed to create SQLite database directory: {}", parent.getAbsolutePath());
        }
    }
}

