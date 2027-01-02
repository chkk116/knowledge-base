/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.DocShare;
import com.kb.kbplatform.domain.DocSharePermission;
import com.kb.kbplatform.domain.SharedDocPermission;
import com.kb.kbplatform.domain.SharedDocument;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.DocAnnotationRepository;
import com.kb.kbplatform.repository.DocSharePermissionRepository;
import com.kb.kbplatform.repository.DocShareRepository;
import com.kb.kbplatform.repository.SharedDocPermissionRepository;
import com.kb.kbplatform.repository.SharedDocVersionRepository;
import com.kb.kbplatform.repository.SharedDocumentRepository;
import com.kb.kbplatform.repository.SharedDocumentSummary;
import com.kb.kbplatform.repository.SharedLikeRepository;
import com.kb.kbplatform.repository.SpaceInviteRepository;
import com.kb.kbplatform.repository.UploadedFileRepository;
import com.kb.kbplatform.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 体验检查回归测试（#2/#4/#6）：
 * 1) 跨空间服务端搜索同时匹配标题、标签、正文（剥 HTML 解实体），并真实分页不截断 60 条；
 * 2) 文档级权限覆盖 NONE/不可读时绝不泄露；
 * 3) 最近文档覆盖全部可读空间（超过 4 个空间），按 updatedAt 倒序返回。
 */
class DocShareSearchRecentTest {

    private DocShareRepository shareRepo;
    private DocSharePermissionRepository permRepo;
    private SharedDocumentRepository docRepo;
    private SharedDocPermissionRepository docPermRepo;
    private UserRepository userRepo;
    private DocShareService svc;

    @BeforeEach
    void setUp() {
        shareRepo = mock(DocShareRepository.class);
        permRepo = mock(DocSharePermissionRepository.class);
        docRepo = mock(SharedDocumentRepository.class);
        docPermRepo = mock(SharedDocPermissionRepository.class);
        userRepo = mock(UserRepository.class);
        svc = new DocShareService(
                shareRepo, permRepo, docRepo, docPermRepo, userRepo,
                mock(SharedDocVersionRepository.class),
                mock(DocAnnotationRepository.class),
                mock(UploadedFileRepository.class),
                mock(TransactionTemplate.class),
                mock(RelayNotifier.class),
                mock(NotificationService.class),
                mock(SharedLikeRepository.class),
                mock(SpaceInviteRepository.class)
        );

        User u = new User();
        u.setId(10L);
        u.setUsername("alice");
        u.setDisplayName("Alice");
        u.setPersonalSpaceEnabled(true);
        when(userRepo.findById(10L)).thenReturn(Optional.of(u));
        when(userRepo.findAllById(any())).thenReturn(List.of(u));
        when(docRepo.sumSizeByShareIdIn(anyCollection())).thenReturn(List.of());
        when(docRepo.findBlockDocTypesByIdIn(anyCollection())).thenReturn(List.of());
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchMatchesTitleTagsAndHtmlBodyWithRealPaginationAndAcl() {
        DocShare s1 = space(1L, "个人空间", "PERSONAL", 10L);
        DocShare s2 = space(2L, "团队空间", "TEAM", 99L);
        when(shareRepo.findByOwnerIdAndTypeOrderByUpdatedAtDesc(10L, "PERSONAL")).thenReturn(List.of(s1));
        when(shareRepo.findByOwnerIdOrMemberUserIdOrderByUpdatedAtDesc(10L)).thenReturn(new ArrayList<>(List.of(s1, s2)));

        DocSharePermission teamRead = new DocSharePermission();
        teamRead.setShareId(2L);
        teamRead.setUserId(10L);
        teamRead.setPermission("READ");
        when(permRepo.findByShareIdIn(anyCollection())).thenReturn(List.of(teamRead));

        LocalDateTime base = LocalDateTime.of(2027, 1, 2, 12, 0);
        // 65 篇正文命中 + 1 篇标签命中 + 1 篇标题命中 + 1 篇被文档级权限拒绝
        List<SharedDocumentSummary> rows = new ArrayList<>();
        rows.add(summary(1001L, 1L, "Redis 缓存指南", "<p>简介</p>", "数据库", 10L, base.minusMinutes(10)));
        rows.add(summary(1002L, 2L, "部署清单", "<p>常规步骤</p>", "redis,运维", 99L, base.minusMinutes(5)));
        rows.add(summary(1003L, 2L, "私密文档", "<p>包含 <b>Redis &amp; 密码</b></p>", "redis", 99L, base));
        for (int i = 0; i < 65; i++) {
            rows.add(summary(2000L + i, 1L, "普通笔记 " + i,
                    "<p>这里讨论 <strong>Redis &amp; Sentinel</strong> 故障切换 #" + i + "</p>",
                    "笔记", 10L, base.minusHours(1).minusMinutes(i)));
        }
        when(docRepo.findLibrarySummariesByShareIdIn(anyCollection())).thenReturn(rows);

        // 1003 被文档级权限覆写为 NONE，不应被普通成员搜出
        SharedDocPermission deny = new SharedDocPermission();
        deny.setDocId(1003L);
        deny.setUserId(10L);
        deny.setPermission("NONE");
        when(docPermRepo.findByDocIdInAndUserId(anyCollection(), eq(10L))).thenReturn(List.of(deny));

        Map<String, Object> page0 = svc.searchLibraryDocs(10L, false, "redis", 0, 20);
        assertEquals(67, page0.get("totalElements"), "应统计全部 67 篇可读命中，不被 60 条上限截断");
        assertEquals(4, page0.get("totalPages"));
        assertEquals(true, page0.get("hasMore"));
        assertEquals(67, page0.get("totalIndexed"));

        List<Map<String, Object>> items0 = (List<Map<String, Object>>) page0.get("content");
        assertEquals(20, items0.size());
        // 排序：标题命中 > 标签命中 > 正文命中
        assertEquals(1001L, items0.get(0).get("id"));
        assertEquals("title", items0.get(0).get("matchedIn"));
        assertEquals(1002L, items0.get(1).get("id"));
        assertEquals("tags", items0.get(1).get("matchedIn"));
        assertEquals(2000L, items0.get(2).get("id"));
        assertEquals("content", items0.get(2).get("matchedIn"));
        assertTrue(String.valueOf(items0.get(2).get("snippet")).contains("Redis & Sentinel"),
                "摘要应剥离 HTML 并解码实体");

        // 最后一页：确认 60 条之后的内容依然可读且 1003 从未出现
        Map<String, Object> page3 = svc.searchLibraryDocs(10L, false, "redis", 3, 20);
        List<Map<String, Object>> items3 = (List<Map<String, Object>>) page3.get("content");
        assertEquals(7, items3.size());
        assertFalse((Boolean) page3.get("hasMore"));
        assertTrue(items0.stream().noneMatch(it -> Long.valueOf(1003L).equals(it.get("id"))));
        assertTrue(items3.stream().noneMatch(it -> Long.valueOf(1003L).equals(it.get("id"))));
    }

    @Test
    void recentLibraryDocsCoversMoreThanFourSpacesInUpdatedAtOrder() {
        List<DocShare> spaces = new ArrayList<>();
        for (long i = 1; i <= 6; i++) {
            spaces.add(space(i, "空间" + i, i == 1 ? "PERSONAL" : "TEAM", 10L));
        }
        when(shareRepo.findByOwnerIdAndTypeOrderByUpdatedAtDesc(10L, "PERSONAL")).thenReturn(List.of(spaces.get(0)));
        when(shareRepo.findByOwnerIdOrMemberUserIdOrderByUpdatedAtDesc(10L)).thenReturn(new ArrayList<>(spaces));
        when(permRepo.findByShareIdIn(anyCollection())).thenReturn(List.of());
        when(docPermRepo.findByDocIdInAndUserId(anyCollection(), eq(10L))).thenReturn(List.of());

        LocalDateTime now = LocalDateTime.of(2027, 1, 2, 16, 0);
        // 模拟仓库按 updatedAt DESC 返回：最新两篇分别在第 6 个和第 5 个空间
        List<SharedDocumentSummary> rows = List.of(
                summary(601L, 6L, "第6空间最新", "<p>new6</p>", "", 10L, now),
                summary(501L, 5L, "第5空间次新", "<p>new5</p>", "", 10L, now.minusMinutes(1)),
                summary(101L, 1L, "第1空间较旧", "<p>old1</p>", "", 10L, now.minusHours(1)),
                summary(201L, 2L, "第2空间较旧", "<p>old2</p>", "", 10L, now.minusHours(2))
        );
        when(docRepo.findLibraryMetaByShareIdIn(anyCollection())).thenReturn(rows);

        List<SharedDocument> recent = svc.recentLibraryDocs(10L, false, 3);
        assertEquals(3, recent.size());
        assertEquals(601L, recent.get(0).getId());
        assertEquals("空间6", recent.get(0).getSpaceName());
        assertEquals(501L, recent.get(1).getId());
        assertEquals("空间5", recent.get(1).getSpaceName());
        assertEquals(101L, recent.get(2).getId());
    }

    private static DocShare space(Long id, String name, String type, Long ownerId) {
        DocShare s = new DocShare();
        s.setId(id);
        s.setName(name);
        s.setType(type);
        s.setOwnerId(ownerId);
        s.setStatus("ACTIVE");
        return s;
    }

    private static SharedDocumentSummary summary(Long id, Long shareId, String title, String content,
                                                 String tags, Long ownerId, LocalDateTime updatedAt) {
        return new SharedDocumentSummary() {
            @Override public Long getId() { return id; }
            @Override public Long getShareId() { return shareId; }
            @Override public String getTitle() { return title; }
            @Override public String getContent() { return content; }
            @Override public String getTags() { return tags; }
            @Override public Long getOwnerId() { return ownerId; }
            @Override public LocalDateTime getCreatedAt() { return updatedAt.minusDays(1); }
            @Override public LocalDateTime getUpdatedAt() { return updatedAt; }
            @Override public Boolean getNoCopy() { return false; }
            @Override public Boolean getNoCapture() { return false; }
            @Override public Boolean getWatermark() { return false; }
            @Override public Boolean getNoExport() { return false; }
        };
    }
}
