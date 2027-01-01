package cn.net.rjnetwork.xianyu.manager.account.service;

import cn.net.rjnetwork.xianyu.api.XianyuLoginApiService.LoginStatusResult;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Observations can pause work, but must never replace credentials or clear a manual hold. */
@Service
public class AccountSessionGuard {
    @org.springframework.beans.factory.annotation.Autowired
    private DeliveryRecovery recovery = DeliveryRecovery.disabled();
    private static final Logger LOG = LoggerFactory.getLogger(AccountSessionGuard.class);
    private final AccountMapper accounts;
    private final ApplicationEventPublisher events;

    public AccountSessionGuard(AccountMapper accounts, ApplicationEventPublisher events) {
        this.accounts = accounts;
        this.events = events;
    }

    public enum Result {
        VERIFIED("ACTIVE", null),
        UNKNOWN("OFFLINE", "暂时无法确认登录状态，已暂停同步，等待下次检查"),
        MISSING("OFFLINE", "尚未完成授权，请本人在官方页面登录"),
        EXPIRED("COOKIE_EXPIRED", "平台确认登录失效，请本人重新登录原账号"),
        CHALLENGE("FROZEN", "平台要求本人验证，验证完成前暂停同步"),
        MISMATCH("FROZEN", "登录账号与原账号不一致，已暂停同步，请核对账号");

        public final String status;
        public final String reason;
        Result(String status, String reason) {
            this.status = status;
            this.reason = reason;
        }
    }

    /**
     * 定时任务放行判据。ACTIVE 正常放行；RENEW_FAILED 是"续期管道失败但 cookie 可能仍活"的软状态，
     * 平台未确认登录失效，业务任务（消息/订单/钱包同步）应当继续跑，不能因自动续期失败就误停业务。
     * COOKIE_EXPIRED / FROZEN / OFFLINE / DISABLED 一律不放行。
     */
    public static boolean allowsScheduledWork(XianyuAccount account) {
        if (account == null) return false;
        String s = account.getStatus();
        return "ACTIVE".equals(s) || "RENEW_FAILED".equals(s);
    }

    /** A long queue must not dispatch an older login after a pause or account switch. */
    public static boolean stillCurrent(XianyuAccount queued, XianyuAccount current) {
        return allowsScheduledWork(queued) && allowsScheduledWork(current)
                && queued.getId() != null && queued.getId().equals(current.getId())
                && queued.getUserId() != null && !queued.getUserId().isBlank()
                && queued.getUserId().equals(current.getUserId())
                && Objects.equals(queued.getLastLoginAt(), current.getLastLoginAt())
                && Objects.equals(queued.getUpdatedAt(), current.getUpdatedAt());
    }

    public static boolean checkable(XianyuAccount account) {
        if (account == null) return false;
        String s = account.getStatus();
        // 巡检范围：ACTIVE / OFFLINE / RENEW_FAILED / COOKIE_EXPIRED。
        // RENEW_FAILED 与 COOKIE_EXPIRED 加入巡检后，健康任务会真实复核登录态：
        //   - VERIFIED → 自动翻回 ACTIVE（自愈假过期）
        //   - EXPIRED  → 维持（已是 COOKIE_EXPIRED，无变化）
        //   - UNKNOWN  → observe 里对"过期/软状态"做保持处理，不误降为 OFFLINE
        return "ACTIVE".equals(s) || "OFFLINE".equals(s)
                || "RENEW_FAILED".equals(s) || "COOKIE_EXPIRED".equals(s);
    }

    public static Result classify(String expectedUser, LoginStatusResult reply) {
        if (reply == null) return Result.UNKNOWN;
        if (reply.loggedIn) {
            if (reply.userId == null || reply.userId.isBlank()) return Result.UNKNOWN;
            if (expectedUser != null && !expectedUser.isBlank() && !expectedUser.equals(reply.userId)) {
                return Result.MISMATCH;
            }
            return Result.VERIFIED;
        }
        String message = Objects.toString(reply.message, "");
        // Match the SDK's leading structured code only. Diagnostic prose, an
        // exception or a failed status check containing "login" proves nothing.
        if (!message.startsWith("Not logged in: ")) return Result.UNKNOWN;
        String code = message.substring("Not logged in: ".length()).split("::", 2)[0]
                .trim().toUpperCase(Locale.ROOT);
        return switch (code) {
            case "FAIL_SYS_USER_VALIDATE", "USER_VALIDATE", "FAIL_SYS_USER_VALIDATE_REQUIRED" -> Result.CHALLENGE;
            case "FAIL_SYS_LOGIN", "FAIL_SYS_SESSION_EXPIRED", "SESSION_EXPIRED",
                    "MTOP.PERMISSION.LOGIN-ERROR" -> Result.EXPIRED;
            default -> Result.UNKNOWN;
        };
    }

    public Result observe(XianyuAccount snapshot, LoginStatusResult reply) {
        Result result = snapshot.getCookieHeader() == null || snapshot.getCookieHeader().isBlank()
                ? Result.MISSING : classify(snapshot.getUserId(), reply);
        if (!checkable(snapshot) || snapshot.getId() == null) return result;
        // 自愈：RENEW_FAILED / COOKIE_EXPIRED 状态下，只有"平台确认 VERIFIED"才允许翻回 ACTIVE；
        // 其余结果（UNKNOWN / EXPIRED）一律保持现状，避免瞬时传输异常把软状态/过期态误降为 OFFLINE，
        // 也避免 COOKIE_EXPIRED 在平台仍认登录时自己恢复不了（假过期兜底）。
        if ("RENEW_FAILED".equals(snapshot.getStatus()) || "COOKIE_EXPIRED".equals(snapshot.getStatus())) {
            if (result != Result.VERIFIED) return result;
            result = Result.VERIFIED;
        }
        boolean changed = !result.status.equals(snapshot.getStatus());
        boolean firstIdentity = result == Result.VERIFIED &&
                (snapshot.getUserId() == null || snapshot.getUserId().isBlank());
        if (!changed && !firstIdentity) return result;

        // A check might finish after reauthorization. Compare in memory only;
        // credentials never appear in a SQL predicate, log, or notification.
        XianyuAccount current = accounts.selectById(snapshot.getId());
        if (current == null || !Objects.equals(current.getId(), snapshot.getId())
                || !Objects.equals(current.getStatus(), snapshot.getStatus())
                || !Objects.equals(current.getUserId(), snapshot.getUserId())
                || !Objects.equals(current.getLastLoginAt(), snapshot.getLastLoginAt())
                || !Objects.equals(current.getUpdatedAt(), snapshot.getUpdatedAt())
                || !Objects.equals(current.getCookieHeader(), snapshot.getCookieHeader())) return Result.UNKNOWN;

        LambdaUpdateWrapper<XianyuAccount> patch = snapshotGuard(snapshot)
                .set(XianyuAccount::getStatus, result.status)
                .set(XianyuAccount::getLastError, result.reason)
                .set(XianyuAccount::getUpdatedAt, LocalDateTime.now());
        if (firstIdentity) patch.set(XianyuAccount::getUserId, reply.userId);
        if (accounts.update(null, patch) != 1) return Result.UNKNOWN;
        if (recovery != null && result != Result.UNKNOWN && result != Result.VERIFIED) {
            recovery.revoke(snapshot.getId());
        }
        if (changed && result != Result.VERIFIED) notifyPause(snapshot, result);
        return result;
    }

    static LambdaUpdateWrapper<XianyuAccount> snapshotGuard(XianyuAccount account) {
        var update = new LambdaUpdateWrapper<XianyuAccount>()
                .eq(XianyuAccount::getId, account.getId())
                .eq(XianyuAccount::getStatus, account.getStatus());
        if (account.getUpdatedAt() == null) update.isNull(XianyuAccount::getUpdatedAt);
        else update.eq(XianyuAccount::getUpdatedAt, account.getUpdatedAt());
        if (account.getLastLoginAt() == null) update.isNull(XianyuAccount::getLastLoginAt);
        else update.eq(XianyuAccount::getLastLoginAt, account.getLastLoginAt());
        if (account.getUserId() == null) update.isNull(XianyuAccount::getUserId);
        else update.eq(XianyuAccount::getUserId, account.getUserId());
        return update;
    }

    private void notifyPause(XianyuAccount account, Result result) {
        String name = account.getDisplayName() != null ? account.getDisplayName() : account.getAccountName();
        if (name == null || name.isBlank()) name = "闲鱼账号";
        String scenario = result == Result.EXPIRED ? "ACCOUNT_COOKIE_EXPIRED" : "ACCOUNT_OFFLINE";
        try {
            events.publishEvent(new NotifyEvent(scenario, account.getId(), name,
                    Map.of("accountName", name, "reason", result.reason, "controlUrl", "https://www.goofish.com/")));
        } catch (RuntimeException ignored) {
            LOG.warn("账号状态已暂停，通知未完成；请在账号列表核对");
        }
    }
}
