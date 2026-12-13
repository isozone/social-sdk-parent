package cn.net.rjnetwork.xianyu.manager.account.service;

import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualShipTask;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;

/**
 * Single-manager, explicitly opted-in account IDs only. An AUTH_WAIT row is
 * issued on first creation of a local paid-order task, never by a retry.
 * A successful QR transaction can authorize the existing scheduler; it cannot
 * send anything, resolve an uncertain result, or claim an external receipt.
 */
@Service
public final class DeliveryRecovery {
    public static final String WAIT = "AUTH_WAIT";
    public record Summary(long accountId, String state, long waiting, long review, long awaitingAck) {}
    private record Epoch(String subject, Object login) {}
    private record Account(String status, Epoch epoch) {}
    private final JdbcTemplate db;
    private final Set<Long> scope;
    private final Map<Long,Epoch> verified = new HashMap<>();

    public DeliveryRecovery(JdbcTemplate db,
            @Value("${xianyu.manager.owned-qr:false}") boolean owned,
            @Value("${xianyu.manager.recovery-accounts:}") String ids) {
        this.db = db;
        var selected = new TreeSet<Long>();
        if (!ids.isBlank()) {
            if (!owned) throw new IllegalArgumentException("recovery-accounts requires owned-qr");
            for (var part : ids.split(",", -1)) {
                long id = Long.parseLong(part.trim());
                if (id <= 0 || !selected.add(id) || selected.size() > 20)
                    throw new IllegalArgumentException("Invalid recovery account scope");
            }
        }
        scope = Collections.unmodifiableSet(selected);
    }

    // For direct construction in legacy unit tests. Spring always injects
    // the configured bean before the application serves work.
    public static DeliveryRecovery disabled() { return new DeliveryRecovery(null,false,""); }

    public Set<Long> scope() { return scope; }
    public boolean scoped(Long id) { return id != null && scope.contains(id); }
    public boolean protectedTask(VirtualShipTask task) {
        return WAIT.equals(task.getStatus()) || scoped(task.getAccountId());
    }
    public void refuseReplay(VirtualShipTask task) {
        if (protectedTask(task)) throw new IllegalStateException("请先核对原始订单、已发记录和回执；受保护任务禁止重发");
    }

    private Account account(long id) {
        return db.query("SELECT status,user_id,last_login_at FROM xianyu_account WHERE id=? AND deleted=0",
                rs -> rs.next() ? new Account(rs.getString(1),new Epoch(rs.getString(2),rs.getObject(3))) : null, id);
    }

    // Package-private; called only after OwnedQrAttempts verifies the original
    // subject, active account, same principal, generation and committed row.
    synchronized void accepted(long id, String subject) {
        if (!scoped(id)) return;
        verified.remove(id);
        var current = account(id);
        if (current != null && "ACTIVE".equals(current.status) && subject != null && !subject.isBlank()
                && subject.equals(current.epoch.subject) && current.epoch.login != null)
            verified.put(id,current.epoch);
    }

    synchronized void revoke(Long id) { if (scoped(id)) verified.remove(id); }

    private String state(long id, Account current) {
        if (current == null || !"ACTIVE".equals(current.status) && !"OFFLINE".equals(current.status)) {
            verified.remove(id);
            return current != null && "COOKIE_EXPIRED".equals(current.status) ? "REAUTH" : "LOCKED";
        }
        if (!current.epoch.equals(verified.get(id))) verified.remove(id);
        if ("OFFLINE".equals(current.status)) return "UNKNOWN";
        return verified.containsKey(id) ? "READY" : "REAUTH";
    }

    // Preconditions are repeated in the UPDATE, not just inferred from an in-memory task.
    // No strings identifying the buyer, order content, messages or credentials are selected.
    private static final String SAFE = """
        status='AUTH_WAIT' AND deleted=0 AND retry_count=0 AND message_id IS NULL
        AND sent_at IS NULL AND processed_at IS NULL AND error_message IS NULL
        AND EXISTS (SELECT 1 FROM xianyu_order o
          JOIN xianyu_product p ON p.id=o.product_id AND p.account_id=o.account_id
          JOIN virtual_ship_config c ON c.account_id=o.account_id
          WHERE o.id=virtual_ship_task.order_id AND o.account_id=virtual_ship_task.account_id
          AND o.product_id=virtual_ship_task.product_id AND p.deleted=0 AND p.goods_type='VIRTUAL'
          AND o.deleted=0 AND o.type='SOLD' AND o.status='PAID' AND o.order_status='PAID'
          AND o.trade_status_enum IN ('paid','trade_paid') AND o.pre_refund_status IS NULL
          AND o.is_seller=1 AND o.require_virtual_ship=1 AND o.virtual_shipped_at IS NULL
          AND o.deliver_content IS NULL AND o.order_id IS NOT NULL AND TRIM(o.order_id)<>''
          AND c.deleted=0 AND c.enabled=TRUE
          AND NOT EXISTS (SELECT 1 FROM xianyu_order dup WHERE dup.account_id=o.account_id
                          AND dup.order_id=o.order_id AND dup.id<>o.id))
        AND NOT EXISTS (SELECT 1 FROM virtual_card_pool v WHERE v.used_order_id=virtual_ship_task.order_id)
        AND NOT EXISTS (SELECT 1 FROM ship_card sc WHERE sc.used_order_id=virtual_ship_task.order_id)
        AND NOT EXISTS (SELECT 1 FROM delivery_log l WHERE l.order_id=virtual_ship_task.order_id)
        AND NOT EXISTS (SELECT 1 FROM delivery_finalization f WHERE f.order_id=virtual_ship_task.order_id)
        """;

    public synchronized List<Summary> summaries() {
        var result = new ArrayList<Summary>();
        for (long id : scope) {
            var current = account(id);
            String state = state(id,current);
            if (current == null) continue;
            var counts = db.queryForObject("""
                SELECT COUNT(*) AS total,
                  COUNT(CASE WHEN status='SENT_PENDING_ACK' THEN 1 END) AS ack,
                  COUNT(CASE WHEN
                """ + SAFE + """
                  THEN 1 END) AS fresh
                FROM virtual_ship_task WHERE account_id=? AND deleted=0
                  AND (status IS NULL OR status NOT IN ('SUCCESS','SHIPPED','CANCELLED'))
                """, (rs,n) -> new long[]{rs.getLong(1),rs.getLong(2),rs.getLong(3)},id);
            result.add(new Summary(id,state,counts[2],counts[0]-counts[1]-counts[2],counts[1]));
        }
        return result;
    }

    /** Single durable claim, before business processing; crash = review, not replay. */
    public synchronized boolean claim(VirtualShipTask task) {
        if (!scoped(task.getAccountId()) || !WAIT.equals(task.getStatus())
                || task.getId()==null || task.getOrderId()==null || task.getProductId()==null
                || !Integer.valueOf(0).equals(task.getRetryCount()) || task.getMessageId()!=null
                || task.getErrorMessage()!=null || task.getSentAt()!=null || task.getProcessedAt()!=null
                || TransactionSynchronizationManager.isActualTransactionActive()) return false;
        long id = task.getAccountId();
        var current = account(id);
        if (!"READY".equals(state(id,current))) return false;
        int changed = db.update("""
            UPDATE virtual_ship_task SET status='PROCESSING',updated_at=CURRENT_TIMESTAMP
             WHERE id=? AND account_id=? AND order_id=? AND product_id=?
               AND (execute_at IS NULL OR execute_at<=?)
               AND EXISTS (SELECT 1 FROM xianyu_account a WHERE a.id=virtual_ship_task.account_id
                 AND a.status='ACTIVE' AND a.deleted=0 AND a.user_id=? AND a.last_login_at=?)
               AND
            """ + SAFE,task.getId(),id,task.getOrderId(),task.getProductId(),
                java.time.LocalDateTime.now(),current.epoch.subject,current.epoch.login);
        if (changed!=1) return false;
        task.setStatus("PROCESSING");
        return true;
    }

    // Filter exceptional rows out of routine batches before job accounting.
    // The atomic claim rechecks all evidence even if this snapshot went stale.
    public synchronized boolean eligible(VirtualShipTask task) {
        Long id=task.getAccountId();
        if (!scoped(id) || !WAIT.equals(task.getStatus()) || !"READY".equals(state(id, account(id)))) return false;
        Long matches = db.queryForObject("SELECT COUNT(*) FROM virtual_ship_task WHERE id=? AND account_id=? AND " + SAFE,
                Long.class, task.getId(), id);
        return matches != null && matches == 1;
    }

    public synchronized void checkBeforeDispatch(VirtualShipTask task) {
        if (!scoped(task.getAccountId())) return;
        long id=task.getAccountId();
        if (!"READY".equals(state(id,account(id)))) throw new IllegalStateException("授权状态变化，请人工核对");
    }
}
