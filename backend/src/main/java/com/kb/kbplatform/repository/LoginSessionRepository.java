/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.repository;

import com.kb.kbplatform.domain.LoginSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface LoginSessionRepository extends JpaRepository<LoginSession, Long> {

    /** 当前有效会话（未撤销 + 与用户当前 tokenVersion 一致），最近活跃在前 */
    List<LoginSession> findByUserIdAndRevokedFalseAndTokenVersionOrderByLastActiveAtDesc(Long userId, Long tokenVersion);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update LoginSession s set s.revoked = true, s.revokedAt = :now where s.userId = :userId and s.revoked = false")
    int revokeAllByUserId(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update LoginSession s set s.revoked = true, s.revokedAt = :now where s.userId = :userId and s.id <> :keepId and s.revoked = false")
    int revokeOthers(@Param("userId") Long userId, @Param("keepId") Long keepId, @Param("now") LocalDateTime now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update LoginSession s set s.revoked = true, s.revokedAt = :now where s.id = :id and s.userId = :userId and s.revoked = false")
    int revokeOne(@Param("id") Long id, @Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update LoginSession s set s.lastActiveAt = :now where s.id = :id")
    int touch(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from LoginSession s where s.createdAt < :before")
    int deleteByCreatedAtBefore(@Param("before") LocalDateTime before);
}
