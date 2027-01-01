package cn.net.rjnetwork.xianyu.manager.account.task;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountSessionGuard;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AccountHealthTask {
    private static final Logger LOG = LoggerFactory.getLogger(AccountHealthTask.class);
    private final AccountMapper accounts;
    private final AccountSessionGuard guard;

    public AccountHealthTask(AccountMapper accounts, AccountSessionGuard guard) {
        this.accounts = accounts;
        this.guard = guard;
    }

    public void checkAccountHealth() {
        // 巡检 ACTIVE / OFFLINE / RENEW_FAILED / COOKIE_EXPIRED：
        // 前两者是常规健康检查；后两者是"续期失败软状态 / 假过期"自愈入口——
        // 真实复核为 VERIFIED 时自动翻回 ACTIVE，否则维持现状（见 AccountSessionGuard.observe）。
        for (XianyuAccount account : accounts.selectList(new LambdaQueryWrapper<XianyuAccount>()
                .in(XianyuAccount::getStatus, "ACTIVE", "OFFLINE", "RENEW_FAILED", "COOKIE_EXPIRED"))) {
            if (!AccountSessionGuard.checkable(account)) continue;
            XianyuLoginApiService.LoginStatusResult reply = null;
            try {
                String value = account.getCookieHeader();
                if (value != null && !value.isBlank()) reply = check(value);
            } catch (RuntimeException ignored) {
                // A transport exception is not evidence of an expired session.
            }
            try {
                guard.observe(account, reply);
            } catch (RuntimeException ignored) {
                LOG.warn("账号健康状态写入失败，保留上次状态");
            }
        }
    }

    XianyuLoginApiService.LoginStatusResult check(String value) {
        return new XianyuLoginApiService(value).checkLoginStatus(value);
    }
}
