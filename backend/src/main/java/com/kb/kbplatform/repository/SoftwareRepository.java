/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.repository;

import com.kb.kbplatform.domain.Software;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SoftwareRepository extends JpaRepository<Software, Long> {

    Page<Software> findByNameContainingIgnoreCaseOrSummaryContainingIgnoreCase(
            String name, String summary, Pageable pageable);

    List<Software> findByEnabledTrueOrderBySortOrderAscUpdatedAtDesc();

    @Modifying
    @Query("update Software s set s.downloadCount = s.downloadCount + 1 where s.id = :id")
    int incrementDownload(@Param("id") Long id);
}
