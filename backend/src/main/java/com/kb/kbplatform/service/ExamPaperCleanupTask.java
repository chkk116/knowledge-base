/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 已删除试卷的定期清理。
 *
 * 2026-12-06 N147 起，删试卷只打 status=DELETED 标记（保留考生成绩）。标记的卷会一直
 * 堆在库里，且管理端「已删除」页签越积越长，所以给个保留期，超期后物理删除试卷行与组卷关联。
 * **考试记录与作答明细不动**——学员的历史成绩要一直可查。
 *
 * 关闭：kb.exam.deleted-cleanup-enabled=false，或 retention-days <= 0。
 */
@Component
public class ExamPaperCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(ExamPaperCleanupTask.class);

    private final ExamService examService;

    @Value("${kb.exam.deleted-cleanup-enabled:true}")
    private boolean enabled;

    @Value("${kb.exam.deleted-retention-days:90}")
    private int retentionDays;

    public ExamPaperCleanupTask(ExamService examService) {
        this.examService = examService;
    }

    /** 每天 03:40 执行（错开文档 03:00、空间 03:20 两个清理任务） */
    @Scheduled(cron = "${kb.exam.deleted-cleanup-cron:0 40 3 * * *}")
    public void run() {
        if (!enabled) return;
        if (retentionDays <= 0) {
            log.info("[试卷清理] 保留期非正（{}天），跳过", retentionDays);
            return;
        }
        try {
            int n = examService.purgeDeletedPapers(retentionDays);
            if (n > 0) log.info("[试卷清理] 已彻底删除 {} 份超期试卷（保留期 {} 天，成绩记录保留）", n, retentionDays);
        } catch (Exception e) {
            log.warn("[试卷清理] 执行失败：{}", e.getMessage());
        }
    }
}
