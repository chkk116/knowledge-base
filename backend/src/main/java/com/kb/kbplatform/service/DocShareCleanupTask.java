/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.DocShare;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 共享空间回收站清理：删除空间改为软删后（2026-12-05 N146），超期数据需要有人物理清掉。
 *
 * 与 {@link RecycleCleanupTask}（文档回收站）同构：
 * - 每条独立事务：某条因关联数据删不掉时只跳过它，不影响其余；
 *   注意不能靠同类内 @Transactional 自调用（Spring AOP 不生效），所以走 TransactionTemplate。
 * - 每条写审计（actorName=「系统」），自动清理同样进审计流水。
 * - 关闭方式：kb.share-space.cleanup-enabled=false，或 retention-days &lt;= 0。
 */
@Component
public class DocShareCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(DocShareCleanupTask.class);
    private static final String SYSTEM_ACTOR = "系统";

    private final DocShareService shareService;
    private final AuditService auditService;
    private final TransactionTemplate tx;

    @Value("${kb.share-space.cleanup-enabled:true}")
    private boolean cleanupEnabled;

    @Value("${kb.share-space.retention-days:30}")
    private int retentionDays;

    public DocShareCleanupTask(DocShareService shareService, AuditService auditService, TransactionTemplate tx) {
        this.shareService = shareService;
        this.auditService = auditService;
        this.tx = tx;
    }

    /** 每天 03:20 执行（避开文档回收站清理的 03:00），cron 可通过 kb.share-space.cron 覆盖 */
    @Scheduled(cron = "${kb.share-space.cron:0 20 3 * * *}")
    public void run() {
        if (!cleanupEnabled) return;
        if (retentionDays <= 0) {
            log.info("[空间回收站] 保留期非正（{}天），跳过自动清理", retentionDays);
            return;
        }
        List<DocShare> expired;
        try {
            expired = shareService.listExpiredTrash(retentionDays);
        } catch (Exception e) {
            log.warn("[空间回收站] 查询超期空间失败：{}", e.getMessage());
            return;
        }
        if (expired == null || expired.isEmpty()) {
            log.info("[空间回收站] 无超期空间（保留期 {} 天）", retentionDays);
            return;
        }
        int ok = 0, fail = 0;
        for (DocShare s : expired) {
            final Long id = s.getId();
            final String name = s.getName();
            if (id == null) continue;
            try {
                tx.execute(status -> { shareService.purgeOne(id); return 1; });
                auditService.log(null, SYSTEM_ACTOR, "AUTO_PURGE_SHARE_SPACE", "SHARE_SPACE", id, name,
                        "空间回收站超期自动清理：彻底删除空间「" + clip(name) + "」（超过保留期 " + retentionDays + " 天）");
                ok++;
            } catch (Exception e) {
                fail++;
                log.warn("[空间回收站] 空间 {} 删除失败（可能仍被关联数据引用）：{}", id, e.getMessage());
            }
        }
        log.info("[空间回收站] 清理完成：成功 {}，失败 {}（保留期 {} 天）", ok, fail, retentionDays);
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() <= 40 ? s : s.substring(0, 40) + "…";
    }
}
