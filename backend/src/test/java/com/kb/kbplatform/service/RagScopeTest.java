/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.DocShare;
import com.kb.kbplatform.domain.Document;
import com.kb.kbplatform.repository.DocShareRepository;
import com.kb.kbplatform.repository.DocumentRepository;
import com.kb.kbplatform.repository.SharedDocumentRagRow;
import com.kb.kbplatform.repository.SharedDocumentRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

/**
 * AI 检索范围限定回归测试：
 * 1) 限定公开文章 docIds 时，只返回对应已发布文档，不混入全库检索结果，泛化提问也能命中；
 * 2) 限定共享空间 shareIds 时，仅扫描目标可读空间并复核文档级权限（拒绝 NONE/未授权空间）。
 */
class RagScopeTest {

    @Test
    void scopedPublicDocsOnlyReturnsPinnedPublishedDocs() {
        MeiliSearchClient meili = mock(MeiliSearchClient.class);
        DocumentRepository docRepo = mock(DocumentRepository.class);
        AiModelClient aiClient = mock(AiModelClient.class);
        RagIndexService ragIndex = mock(RagIndexService.class);
        SharedDocRagService sharedRag = mock(SharedDocRagService.class);

        Document published = new Document();
        published.setId(42L);
        published.setTitle("报销制度");
        published.setStatus("PUBLISHED");
        published.setContent("<p>出差住宿标准每天 500 元，需保留发票。</p>");
        when(docRepo.findByStatusAndIdIn("PUBLISHED", List.of(42L, 99L))).thenReturn(List.of(published));

        RagService svc = new RagService(meili, docRepo, true, aiClient, ragIndex, sharedRag);
        RagScope scope = new RagScope(List.of(), List.of(42L, 99L), List.of());

        List<Map<String, Object>> sources = svc.retrieve("帮我总结核心要点", 7L, scope);
        assertEquals(1, sources.size(), "未发布的 99 号文章不应出现，已发布的 42 号即使泛化提问也应保留");
        assertEquals(42L, sources.get(0).get("id"));
        assertTrue(String.valueOf(sources.get(0).get("snippet")).contains("500 元"));
        verify(meili, never()).search(any(), any());
        verify(sharedRag, never()).search(any(), any(), any(), eq(2));
    }

    @Test
    void scopedSharedSpaceEnforcesSpaceAndDocAcl() {
        DocShareRepository shareRepo = mock(DocShareRepository.class);
        SharedDocumentRepository sharedDocRepo = mock(SharedDocumentRepository.class);
        DocShareService docShareSvc = mock(DocShareService.class);

        DocShare s1 = new DocShare();
        s1.setId(10L);
        s1.setName("运维空间");
        s1.setStatus("ACTIVE");
        DocShare s2 = new DocShare();
        s2.setId(20L);
        s2.setName("财务空间");
        s2.setStatus("ACTIVE");
        when(shareRepo.findByOwnerIdOrMemberUserIdOrderByUpdatedAtDesc(7L)).thenReturn(List.of(s1, s2));
        when(docShareSvc.canReadSpace(10L, 7L, false)).thenReturn(true);
        when(docShareSvc.canReadSpace(20L, 7L, false)).thenReturn(true);

        SharedDocumentRagRow okRow = ragRow(101L, 10L, "Nginx 应急手册", "<p>执行 nginx -s reload</p>");
        SharedDocumentRagRow deniedRow = ragRow(102L, 10L, "机密密钥清单", "<p>执行 nginx -s reload 内部密钥</p>");
        when(sharedDocRepo.findRagRowsByShareIdIn(anyCollection(), any(Pageable.class)))
                .thenReturn(List.of(okRow, deniedRow));
        when(docShareSvc.docPermission(10L, 101L, 7L, false)).thenReturn("READ");
        when(docShareSvc.docPermission(10L, 102L, 7L, false)).thenReturn("NONE");

        SharedDocRagService sharedRag = new SharedDocRagService(shareRepo, sharedDocRepo, docShareSvc);
        List<Map<String, Object>> hits = sharedRag.searchScoped("总结本空间内容", 7L, List.of("总结"),
                List.of(10L), List.of(), 5);

        assertEquals(1, hits.size(), "文档级 NONE 权限应被 fail-closed 过滤，且只返回目标空间可读文档");
        assertEquals(101L, hits.get(0).get("docId"));
        assertEquals("运维空间", hits.get(0).get("spaceName"));
    }

    private static SharedDocumentRagRow ragRow(Long id, Long shareId, String title, String html) {
        return new SharedDocumentRagRow() {
            @Override public Long getId() { return id; }
            @Override public Long getShareId() { return shareId; }
            @Override public String getTitle() { return title; }
            @Override public String getContent() { return html; }
            @Override public byte[] getYjsState() { return null; }
        };
    }
}
