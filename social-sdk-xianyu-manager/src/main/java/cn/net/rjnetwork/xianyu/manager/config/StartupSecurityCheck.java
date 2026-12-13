package cn.net.rjnetwork.xianyu.manager.config;

import cn.net.rjnetwork.xianyu.manager.auth.mapper.AdminUserMapper;
import cn.net.rjnetwork.xianyu.manager.auth.model.AdminUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 启动安全体检。
 *
 * <p>这套系统把闲鱼登录 Cookie 加密落库、用 JWT 签发管理端会话，
 * 一旦沿用源码里的默认密钥，加密和签名都形同虚设（密钥在 GitHub 上是公开的）。
 * 本类在应用就绪后检查三项最容易出事的地方，集中打印一次告警：</p>
 *
 * <ol>
 *   <li>{@code jwt.secret} 仍是默认值 → 任何人都能伪造管理端 Token；</li>
 *   <li>{@code crypto.secret} 仍是默认值 → 库里加密的 Cookie 等于明文（且换密钥会导致旧密文解不开）；</li>
 *   <li>管理员密码仍是 admin123 → 管理端等于没有门锁。</li>
 * </ol>
 *
 * <p>只告警、不中断启动：自托管场景下开发者常常本地直接跑，
 * 因为密钥没配就起不来反而更糟。生产部署请把下面这些 ERROR 当成阻断项处理。</p>
 */
@Component
public class StartupSecurityCheck {

    private static final Logger log = LoggerFactory.getLogger(StartupSecurityCheck.class);

    /** 与 application.yml 里的默认值保持一字不差，否则检查会漏 */
    private static final String DEFAULT_JWT_SECRET = "defaultSecretKeyForDevelopmentOnlyChangeInProduction";
    private static final String DEFAULT_CRYPTO_SECRET = "defaultCryptoSecretKeyForDevelopmentOnly";
    private static final String DEFAULT_ADMIN_PASSWORD = "admin123";

    private final AdminUserMapper adminUserMapper;
    private final PasswordEncoder passwordEncoder;

    @Value("${jwt.secret:}")
    private String jwtSecret;

    @Value("${crypto.secret:}")
    private String cryptoSecret;

    public StartupSecurityCheck(AdminUserMapper adminUserMapper, PasswordEncoder passwordEncoder) {
        this.adminUserMapper = adminUserMapper;
        this.passwordEncoder = passwordEncoder;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void check() {
        StringBuilder risks = new StringBuilder();

        if (DEFAULT_JWT_SECRET.equals(jwtSecret)) {
            risks.append("  [严重] jwt.secret 仍为源码默认值 —— 任何人都能伪造管理端 Token\n")
                 .append("         修复：设置环境变量 XIANYU_JWT_SECRET=<32 位以上随机串> 后重启\n");
        }
        if (DEFAULT_CRYPTO_SECRET.equals(cryptoSecret)) {
            risks.append("  [严重] crypto.secret 仍为源码默认值 —— 加密 Cookie 等同明文\n")
                 .append("         修复：设置 XIANYU_CRYPTO_SECRET=<随机串> 后重启；")
                 .append("注意换密钥会导致已加密的 Cookie / 通道配置解不开，需重新录入\n");
        }
        if (usesDefaultAdminPassword()) {
            risks.append("  [高危] 管理员 admin 仍在使用默认密码 admin123\n")
                 .append("         修复：登录后在「个人中心」改密，或用 ADMIN_INIT_PASSWORD 重建账号\n");
        }

        if (risks.length() == 0) {
            log.info("[安全体检] 通过：密钥与管理员口令均非默认值");
            return;
        }
        log.error("\n========== 启动安全体检未通过 ==========\n{}"
                + "========================================\n"
                + "以上问题不阻断启动，但生产环境必须处理完再对外提供服务。", risks);
    }

    /** 管理员是否仍在使用内置默认口令（BCrypt 只能校验，不能反解，所以走 matches） */
    private boolean usesDefaultAdminPassword() {
        try {
            AdminUser admin = adminUserMapper.selectOne(new LambdaQueryWrapper<AdminUser>()
                    .eq(AdminUser::getUsername, "admin")
                    .last("LIMIT 1"));
            if (admin == null || admin.getPasswordHash() == null) {
                return false;
            }
            return passwordEncoder.matches(DEFAULT_ADMIN_PASSWORD, admin.getPasswordHash());
        } catch (Exception e) {
            // 表还没建好 / 查询异常时静默跳过，不要因为体检本身把启动日志刷成报错
            log.debug("[安全体检] 跳过管理员口令检查：{}", e.getMessage());
            return false;
        }
    }
}
