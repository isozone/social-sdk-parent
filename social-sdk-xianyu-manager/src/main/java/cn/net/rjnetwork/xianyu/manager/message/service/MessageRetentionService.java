package cn.net.rjnetwork.xianyu.manager.message.service;

import cn.net.rjnetwork.xianyu.manager.message.mapper.MessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 消息表保留策略（按天清理历史会话记录）。
 *
 * <p>为什么单独做一套、而不是塞进 {@code LogCleanupService}：</p>
 * <ul>
 *   <li><b>性质不同</b>：日志是可丢的运维痕迹，消息是业务数据（买家聊过什么、发过什么卡券）。
 *       把它挂到「保留 7 天的日志清理」下，等于默认删除用户数据。</li>
 *   <li><b>量级不同</b>：{@code LogCleanupService} 是单条 {@code DELETE ... WHERE time < ?} 一次删完，
 *       消息表动辄几十万行，一次大事务会把库锁死（SQLite 尤其明显），必须分批。</li>
 * </ul>
 *
 * <p>默认<b>关闭</b>（{@code retention-days: 0}）。需要控制体积时显式设置保留天数，
 * 清理会按 {@link #BATCH_SIZE} 分批提交，单轮最多跑 {@link #MAX_BATCH_PER_RUN} 批，
 * 剩下的留给下一轮 —— 宁可多跑几天，也不要在业务高峰把库压住。</p>
 *
 * <pre>
 * xianyu:
 *   message:
 *     retention-days: 90      # 保留最近 90 天；0 = 不清理（默认）
 *     retention-cron: "0 30 4 * * ?"
 * </pre>
 */
@Service
public class MessageRetentionService {

    private static final Logger log = LoggerFactory.getLogger(MessageRetentionService.class);

    /** 单批删除条数：够大以摊薄事务开销，够小以避免长时间持锁 */
    private static final int BATCH_SIZE = 2000;

    /** 单轮最多执行批次数（2000 × 50 = 10 万条/轮），防止一次清理跑成小时级任务 */
    private static final int MAX_BATCH_PER_RUN = 50;

    private final MessageMapper messageMapper;

    /** 保留天数，默认 0 表示不清理 */
    @Value("${xianyu.message.retention-days:0}")
    private int retentionDays;

    public MessageRetentionService(MessageMapper messageMapper) {
        this.messageMapper = messageMapper;
    }

    @Scheduled(cron = "${xianyu.message.retention-cron:0 30 4 * * ?}")
    public void scheduledCleanup() {
        if (retentionDays <= 0) {
            log.debug("[MSG-RETENTION] retention-days<=0，未启用消息清理");
            return;
        }
        int deleted = cleanup(retentionDays);
        if (deleted > 0) {
            log.info("[MSG-RETENTION] 已清理 {} 条早于 {} 天的消息", deleted, retentionDays);
        }
    }

    /**
     * 删除早于 {@code keepDays} 天的消息，分批提交。
     *
     * @return 实际删除条数
     */
    public int cleanup(int keepDays) {
        if (keepDays <= 0) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now().minusDays(keepDays);
        int total = 0;
        for (int round = 0; round < MAX_BATCH_PER_RUN; round++) {
            int n;
            try {
                n = messageMapper.deleteOlderThan(cutoff, BATCH_SIZE);
            } catch (Exception e) {
                // 常见原因：message_time 为 NULL 的历史脏数据、或表还没建
                log.warn("[MSG-RETENTION] 分批删除失败（已删 {} 条）：{}", total, e.getMessage());
                break;
            }
            total += n;
            if (n < BATCH_SIZE) {
                break; // 最后一批没删满，说明已清完
            }
        }
        return total;
    }

    /** 当前生效的保留天数（0 = 未启用），供管理端展示 */
    public int getRetentionDays() {
        return retentionDays;
    }
}
