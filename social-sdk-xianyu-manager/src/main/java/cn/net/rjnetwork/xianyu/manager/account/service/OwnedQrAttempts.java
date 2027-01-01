package cn.net.rjnetwork.xianyu.manager.account.service;

import cn.net.rjnetwork.xianyu.manager.account.dto.QrLoginRequest;
import cn.net.rjnetwork.xianyu.manager.account.dto.QrLoginResponse;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.auth.service.AuthService;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * First-party management QR lifecycle only. No browser ownership is inferred
 * from the dialog generation, no external browser can submit a login result.
 * Single instance: in-memory state intentionally fails closed after restart.
 */
@Service
public final class OwnedQrAttempts {
    @org.springframework.beans.factory.annotation.Autowired
    private DeliveryRecovery recovery = DeliveryRecovery.disabled();
    public record View(String sessionId, String status, String qrCodeDataUrl) {
        public boolean isOwned() { return true; }
    }
    private record Actor(long id, boolean administrator) {}
    private record Target(Long id, String subject, String state, LocalDateTime lastLogin, LocalDateTime revision) {}
    private static final Set<String> PENDING = Set.of("WAITING", "SCANNED", "VERIFICATION_REQUIRED");
    private static final long TTL = TimeUnit.MINUTES.toNanos(2);
    private static final int CAPACITY = 128;
    private final Map<String, Attempt> live = new HashMap<>();
    private record Generation(long owner, String dialog) {}
    private final Map<Generation, Long> recent = new HashMap<>();
    private final AccountService accounts;
    private final AccountMapper rows;
    private final AuthService identities;
    private final LongSupplier clock;
    private final boolean enabled;

    @org.springframework.beans.factory.annotation.Autowired
    public OwnedQrAttempts(AccountService accounts, AccountMapper rows, AuthService identities,
                           @Value("${xianyu.manager.owned-qr:false}") boolean enabled) {
        this(accounts, rows, identities, enabled, System::nanoTime);
    }

    OwnedQrAttempts(AccountService accounts, AccountMapper rows, AuthService identities,
                    boolean enabled, LongSupplier clock) {
        this.accounts = accounts;
        this.rows = rows;
        this.identities = identities;
        this.clock = clock;
        this.enabled = enabled;
    }

    public boolean enabled() { return enabled; }
    public java.util.List<DeliveryRecovery.Summary> recoveryStatus(Authentication principal) {
        if (!enabled || recovery == null || recovery.scope().isEmpty()) return java.util.List.of();
        Actor owner = actor(principal);
        if (owner == null || !owner.administrator) return java.util.List.of();
        return recovery.summaries();
    }


    private static final class Attempt {
        final String id = UUID.randomUUID().toString();
        final Actor actor;
        final String generation;
        final Target target;
        final long started;
        String source;
        boolean busy = true;
        boolean claimed;
        String claimedSubject;

        Attempt(Actor actor, String generation, Target target, long started) {
            this.actor = actor;
            this.generation = generation;
            this.target = target;
            this.started = started;
        }
    }

    private static ApiResponse<View> reject() {
        return ApiResponse.fail("ATTEMPT_UNAVAILABLE", "本次登录已不可用，请重新发起");
    }

    private Actor actor(Authentication principal) {
        if (principal == null || !principal.isAuthenticated() || principal instanceof AnonymousAuthenticationToken
                || principal.getName() == null || principal.getName().isBlank()) return null;
        var user = identities.findByUsername(principal.getName()).orElse(null);
        if (user == null || user.getId() == null || user.getId() <= 0 || !Integer.valueOf(0).equals(user.getDeleted())) return null;
        return new Actor(user.getId(), Integer.valueOf(9).equals(user.getRoleLevel()));
    }

    private Target target(Long id, Actor actor) {
        if (id == null) return null;
        // This application has no operator-to-row ownership map. Refuse an
        // existing-account replacement unless the current actor is an admin.
        if (!actor.administrator || id <= 0) throw new IllegalStateException();
        var row = rows.selectOne(new LambdaQueryWrapper<XianyuAccount>()
                .select(XianyuAccount::getId, XianyuAccount::getUserId, XianyuAccount::getStatus,
                        XianyuAccount::getLastLoginAt, XianyuAccount::getUpdatedAt)
                .eq(XianyuAccount::getId, id));
        if (row == null || !id.equals(row.getId()) || row.getUserId() == null || row.getUserId().isBlank()
                || !Set.of("ACTIVE", "OFFLINE", "RENEW_FAILED", "COOKIE_EXPIRED").contains(row.getStatus())) throw new IllegalStateException();
        return new Target(id, row.getUserId(), row.getStatus(), row.getLastLoginAt(), row.getUpdatedAt());
    }

    private boolean current(Attempt a) {
        long elapsed = clock.getAsLong() - a.started;
        return live.get(a.id) == a && !a.claimed && elapsed >= 0 && elapsed < TTL;
    }

    private synchronized void finish(Attempt a) {
        live.remove(a.id, a);
        if (a.source != null) accounts.forgetQrSession(a.source);
    }

    @Scheduled(fixedDelay = 30000)
    public synchronized void reap() {
        if (!enabled) return;
        long now = clock.getAsLong();
        recent.values().removeIf(start -> now - start >= TTL);
        for (var attempt : live.values().toArray(Attempt[]::new)) {
            if (!attempt.claimed && !current(attempt)) finish(attempt);
        }
    }

    public ApiResponse<View> begin(Authentication principal, String generation, QrLoginRequest request) {
        if (!enabled || generation == null || generation.length() != 36 ||
                request == null || request.getAccountName() == null || request.getAccountName().isBlank()) return reject();
        Attempt a = null;
        try {
            if (!UUID.fromString(generation).toString().equals(generation)) return reject();
            var owner = actor(principal);
            if (owner == null) return reject();
            var destination = target(request.getAccountId(), owner);
            synchronized (this) {
                reap();
                Generation key = new Generation(owner.id, generation);
                if (live.size() >= CAPACITY || recent.size() >= CAPACITY * 8 || recent.containsKey(key)) return reject();
                for (var previous : live.values().toArray(Attempt[]::new)) {
                    if (previous.actor.id == owner.id) {
                        if (previous.claimed || previous.generation.equals(generation)) return reject();
                        finish(previous);
                    } else if (destination != null && previous.target != null && previous.target.id.equals(destination.id)) {
                        return reject();
                    }
                }
                a = new Attempt(owner, generation, destination, clock.getAsLong());
                recent.put(key, a.started);
                live.put(a.id, a);
            }
            var created = accounts.createQrLoginSession(request);
            synchronized (this) {
                a.source = created == null ? null : created.getSessionId();
                if (!current(a) || a.source == null || a.source.isBlank() ||
                        created.getQrCodeDataUrl() == null || created.getQrCodeDataUrl().isBlank()) {
                    finish(a);
                    return reject();
                }
                a.busy = false;
                return ApiResponse.ok(new View(a.id, "WAITING", created.getQrCodeDataUrl()));
            }
        } catch (RuntimeException denied) {
            if (a != null) finish(a);
            return reject();
        }
    }

    private void checkTarget(Attempt a, Authentication principal) {
        if (!a.actor.equals(actor(principal)) ||
                (a.target != null && !a.target.equals(target(a.target.id, a.actor)))) throw new IllegalStateException();
    }

    // Called by AccountService at the local commit boundary only, never from HTTP.
    interface CommitCheck {
        void claim(Long targetId, String verifiedSubject);
    }

    private void claim(Attempt a, Authentication principal, Long id, String subject) {
        checkTarget(a, principal);
        synchronized (this) {
            if (!current(a) || !a.busy || subject == null || subject.isBlank() ||
                    (a.target == null ? id != null : !a.target.id.equals(id) || !a.target.subject.equals(subject))) {
                throw new IllegalStateException();
            }
            // No account merge or implicit duplicate from the add dialog. The
            // short-lived process guard spans concurrent local claims only.
            if (a.target == null) {
                boolean inProgress = live.values().stream().anyMatch(p -> p.claimed && subject.equals(p.claimedSubject));
                if (inProgress) throw new IllegalStateException();
            }
            a.claimed = true;
            a.claimedSubject = subject;
        }
        if (a.target == null) {
            Long count = rows.selectCount(new LambdaQueryWrapper<XianyuAccount>()
                    .eq(XianyuAccount::getUserId, subject));
            if (count == null || count != 0L) throw new IllegalStateException();
        }
        long elapsed = clock.getAsLong() - a.started;
        if (elapsed < 0 || elapsed >= TTL) throw new IllegalStateException();
    }

    public ApiResponse<View> poll(Authentication principal, String generation, String publicId, boolean cancel) {
        if (!enabled || publicId == null || generation == null) return reject();
        final Actor owner;
        try { owner = actor(principal); } catch (RuntimeException denied) { return reject(); }
        final Attempt a;
        synchronized (this) {
            a = live.get(publicId);
            if (a == null || !a.generation.equals(generation) || !a.actor.equals(owner) || !current(a)) return reject();
            if (cancel) {
                finish(a);
                return ApiResponse.ok(new View(publicId, "CANCELLED", null));
            }
            if (a.busy) return ApiResponse.ok(new View(publicId, "WAITING", null));
            a.busy = true;
        }
        try {
            checkTarget(a, principal);
            QrLoginResponse result = accounts.pollOwnedQrLoginStatus(a.source,
                    (id, subject) -> claim(a, principal, id, subject));
            synchronized (this) {
                if (live.get(a.id) != a || result == null || !a.source.equals(result.getSessionId())) throw new IllegalStateException();
                var status = result.getStatus();
                if (current(a) && PENDING.contains(status)) {
                    a.busy = false;
                    return ApiResponse.ok(new View(a.id, status, null));
                }
                finish(a);
                if ("SUCCESS".equals(status)) {
                    var row = result.getAccount();
                    if (!a.claimed || !result.isSuccess() || row == null || row.getId() == null ||
                            !"ACTIVE".equals(row.getStatus()) || !a.claimedSubject.equals(row.getUserId()) || (a.target != null &&
                            (!a.target.id.equals(row.getId()) || !a.target.subject.equals(row.getUserId())))) return reject();
                    if (recovery != null && a.target != null) recovery.accepted(a.target.id, a.claimedSubject);
                    return ApiResponse.ok(new View(a.id, "SUCCESS", null));
                }
                if ("EXPIRED".equals(status) || "CANCELLED".equals(status)) return ApiResponse.ok(new View(a.id, status, null));
                return reject();
            }
        } catch (RuntimeException denied) {
            finish(a);
            return reject();
        }
    }
}
