/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.repository;

import com.kb.kbplatform.domain.ExamPaper;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ExamPaperRepository extends JpaRepository<ExamPaper, Long> {
    List<ExamPaper> findAllByStatusOrderByCreatedAtDesc(String status);

    /** 全部试卷按创建时间倒序（管理端「全部试卷」列表） */
    List<ExamPaper> findAllByOrderByCreatedAtDesc();

    /** 全站模拟卷（正常最多一份；历史脏数据取最早那份） */
    List<ExamPaper> findByMockEnabledTrueOrderByIdAsc();

    /**
     * 条件删除：只有仍是「已删除」状态才真正删掉。
     * 用于回收站「彻底删除」，避免读到 DELETED 之后、删除之前被 restore 改成 DRAFT 仍被删掉
     * （先查后删的经典竞态）。返回受影响行数，0 表示状态已变。
     */
    @Modifying
    @Query("DELETE FROM ExamPaper p WHERE p.id = :id AND p.status = 'DELETED'")
    int deleteIfStillDeleted(@Param("id") Long id);
}
