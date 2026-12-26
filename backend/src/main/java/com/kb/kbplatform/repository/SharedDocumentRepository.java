/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.repository;

import com.kb.kbplatform.domain.SharedDocument;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface SharedDocumentRepository extends JpaRepository<SharedDocument, Long> {

    List<SharedDocument> findByShareIdOrderByUpdatedAtDesc(Long shareId);

    /** 删除个人文件前检查是否被共享文档正文引用（ZIP 导入的图片也在其中） */
    @org.springframework.data.jpa.repository.Query("select count(s) from SharedDocument s where s.content like :pattern")
    long countContentLike(@org.springframework.data.repository.query.Param("pattern") String pattern);

    Optional<SharedDocument> findByIdAndShareId(Long id, Long shareId);

    /** 悲观写锁读一行：保存正文时要「先比 updated_at 再写」，中间不能被人插队，
     *  否则两端同时保存会双双通过校验（典型 check-then-act），后写的仍整篇覆盖先写的。 */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from SharedDocument d where d.id = :id and d.shareId = :shareId")
    Optional<SharedDocument> findByIdAndShareIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id,
                                                         @org.springframework.data.repository.query.Param("shareId") Long shareId);

    /** 外部分享：按公开令牌查文档（免登录只读） */
    Optional<SharedDocument> findByShareToken(String shareToken);

    /** 跨空间索引投影：只取筛选/展示所需字段，避免加载大型 Yjs 二进制快照。 */
    @Query("SELECT d.id AS id, d.shareId AS shareId, d.title AS title, d.content AS content, d.tags AS tags, " +
            "d.ownerId AS ownerId, d.createdAt AS createdAt, d.updatedAt AS updatedAt, " +
            "d.noCopy AS noCopy, d.noCapture AS noCapture, d.watermark AS watermark, d.noExport AS noExport " +
            "FROM SharedDocument d WHERE d.shareId IN :shareIds AND d.inbox = false ORDER BY d.updatedAt DESC")
    List<SharedDocumentSummary> findLibrarySummariesByShareIdIn(@org.springframework.data.repository.query.Param("shareIds") java.util.Collection<Long> shareIds);

    /**
     * 「全部文档」列表用：正文取前 2000 字（够 classifyContentType 识别 <img>/<video>/.pdf 等标记，
     * 长导语里标记在 200 字之后也不会误判为 TEXT），不把每篇全文拉进内存。
     * 完整正文由 findContentByIdIn 按需批量取（仅列表前若干篇），避免万级文档时 DB 返回体与堆内存爆掉。
     */
    @Query("SELECT d.id AS id, d.shareId AS shareId, d.title AS title, SUBSTRING(d.content, 1, 2000) AS content, " +
            "d.tags AS tags, d.ownerId AS ownerId, d.createdAt AS createdAt, d.updatedAt AS updatedAt, " +
            "d.noCopy AS noCopy, d.noCapture AS noCapture, d.watermark AS watermark, d.noExport AS noExport " +
            "FROM SharedDocument d WHERE d.shareId IN :shareIds AND d.inbox = false ORDER BY d.updatedAt DESC")
    List<SharedDocumentSummary> findLibraryMetaByShareIdIn(@org.springframework.data.repository.query.Param("shareIds") java.util.Collection<Long> shareIds);

    /**
     * 批量判定图块类型（N52）：导图/流程图/表格的数据在 yjs_state 里，content 常是空壳。
     * 用 encode(yjs_state,'escape') 转成文本后查节点类型名（ASCII 原样保留），避免把大字段拉回 Java 内存。
     * 返回 [id, "MINDMAP"|"FLOWCHART"|"SHEET"] 的行（未匹配的不返回）。
     */
    @Query(value = "SELECT d.id AS id, CASE " +
            "WHEN position('mindmapBlock' in encode(d.yjs_state, 'escape')) > 0 THEN 'MINDMAP' " +
            "WHEN position('flowchartBlock' in encode(d.yjs_state, 'escape')) > 0 THEN 'FLOWCHART' " +
            "WHEN position('sheetBlock' in encode(d.yjs_state, 'escape')) > 0 THEN 'SHEET' " +
            "END AS doc_type FROM kb_shared_document d WHERE d.id IN :ids AND d.yjs_state IS NOT NULL", nativeQuery = true)
    List<Object[]> findBlockDocTypesByIdIn(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    /** 列表正文检索：按 id 批量取完整正文（只对前 N 篇调用） */
    @Query("SELECT d.id AS id, d.content AS content FROM SharedDocument d WHERE d.id IN :ids")
    List<SharedDocumentSummary> findContentByIdIn(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    /**
     * RAG 检索专用：按可读空间批量取候选（含 Yjs 二进制正文），排除待整理箱。
     * Pageable 控制单次扫描上限，避免把万级文档的 Yjs 快照一次性拉进堆内存。
     */
    @Query("SELECT d.id AS id, d.shareId AS shareId, d.title AS title, d.content AS content, d.yjsState AS yjsState " +
            "FROM SharedDocument d WHERE d.shareId IN :shareIds AND d.inbox = false ORDER BY d.updatedAt DESC")
    List<SharedDocumentRagRow> findRagRowsByShareIdIn(
            @org.springframework.data.repository.query.Param("shareIds") java.util.Collection<Long> shareIds,
            Pageable pageable);

    /** 待整理箱（2026-10-15）：本人收进但未归档的文档，跨空间、按更新时间倒序 */
    List<SharedDocument> findByOwnerIdAndInboxTrueOrderByUpdatedAtDesc(Long ownerId);

    /** 待整理箱未整理数量（角标用） */
    long countByOwnerIdAndInboxTrue(Long ownerId);

    /** 某用户作为文档所有者占用的总存储字节数（content + yjs_state），用于个人配额(默认 200MB)核算；
     *  两列任一为 NULL 时用 COALESCE 归零，避免整行被 SUM 丢弃导致配额失效 */
    @Query(value = "SELECT COALESCE(SUM(COALESCE(LENGTH(content),0) + COALESCE(LENGTH(yjs_state),0)), 0) FROM kb_shared_document WHERE owner_id = ?1", nativeQuery = true)
    long sumSizeByOwnerId(Long ownerId);

    /** 某空间内全部文档占用的总存储字节数（content + yjs_state），用于空间容量上限核算；
     *  两列任一为 NULL 时用 COALESCE 归零，避免整行被 SUM 丢弃导致容量统计失真 */
    @Query(value = "SELECT COALESCE(SUM(COALESCE(LENGTH(content),0) + COALESCE(LENGTH(yjs_state),0)), 0) FROM kb_shared_document WHERE share_id = ?1", nativeQuery = true)
    long sumSizeByShareId(Long shareId);

    /** 批量聚合多个空间的已用字节数（列表页去 N+1 用），返回 [shareId, bytes]；
     *  用原生 SQL 直接对真实列 content/yjs_state 求和，size 是 @Transient 派生字段不可用于 JPQL */
    @Query(value = "SELECT share_id AS shareId, COALESCE(SUM(COALESCE(LENGTH(content),0) + COALESCE(LENGTH(yjs_state),0)), 0) AS bytes " +
            "FROM kb_shared_document WHERE share_id IN (:ids) GROUP BY share_id", nativeQuery = true)
    java.util.List<Object[]> sumSizeByShareIdIn(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);
}
