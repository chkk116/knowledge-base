/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.service;

import java.util.List;

/**
 * AI 问答检索范围限定：允许用户将 RAG 检索收敛到指定的公开文章、共享空间或共享文档，
 * 避免全库检索带来噪音或跨业务域串答。
 */
public record RagScope(List<Long> shareIds, List<Long> docIds, List<Long> shareDocIds) {

    public static final RagScope EMPTY = new RagScope(List.of(), List.of(), List.of());

    public RagScope {
        shareIds = shareIds == null ? List.of() : List.copyOf(shareIds);
        docIds = docIds == null ? List.of() : List.copyOf(docIds);
        shareDocIds = shareDocIds == null ? List.of() : List.copyOf(shareDocIds);
    }

    public boolean isEmpty() {
        return shareIds.isEmpty() && docIds.isEmpty() && shareDocIds.isEmpty();
    }

    public boolean hasPublicDocs() {
        return !docIds.isEmpty();
    }

    public boolean hasSharedTarget() {
        return !shareIds.isEmpty() || !shareDocIds.isEmpty();
    }
}
