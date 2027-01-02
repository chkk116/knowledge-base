/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.DocShare;
import com.kb.kbplatform.repository.DocShareRepository;
import com.kb.kbplatform.repository.SharedDocumentRagRow;
import com.kb.kbplatform.repository.SharedDocumentRepository;
import com.kb.kbplatform.security.HtmlSanitizer;
import com.kb.kbplatform.util.YjsTextExtractor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 共享文档（DocShare 空间）接入 RAG 的检索服务。
 *
 * <p>与公开文章库刻意分开：两套表各自 IDENTITY、id 会撞号，现有 Meili / 向量索引都没有空间维度，
 * 直接塞进全局索引会让任何登录用户命中别人的团队文档。这里走独立的「按用户检索 + 数据库当前权限
 * 逐条复核」，索引与数据库权限不一致时以数据库为准（fail-closed）。</p>
 *
 * <p>正文来源：content 是 HTML 兼容快照（保存快照时才写），协同实时正文在 yjsState 二进制里，
 * 两者都取，取更长的那份参与关键词匹配。</p>
 */
@Service
public class SharedDocRagService {

    private static final Logger log = LoggerFactory.getLogger(SharedDocRagService.class);
    /** 单次问答最多扫描的共享文档数：防止万级文档时把大量 Yjs 二进制拉进堆内存 */
    private static final int MAX_SCAN = 500;
    private static final int FRAG_LEN = 400;

    private final DocShareRepository shareRepo;
    private final SharedDocumentRepository docRepo;
    private final DocShareService docShareService;

    public SharedDocRagService(DocShareRepository shareRepo,
                               SharedDocumentRepository docRepo,
                               DocShareService docShareService) {
        this.shareRepo = shareRepo;
        this.docRepo = docRepo;
        this.docShareService = docShareService;
    }

    /**
     * 检索当前用户可读的共享文档。
     *
     * @param userId   登录用户 id；为 null 一律返回空（内部无用户上下文的调用不得读取私有文档）
     * @param keywords 已拆好的检索词
     * @param limit    最多返回几条
     */
    public List<Map<String, Object>> search(String q, Long userId, List<String> keywords, int limit) {
        return searchScoped(q, userId, keywords, List.of(), List.of(), limit);
    }

    /**
     * 限定范围的共享文档检索（可选按空间 id / 共享文档 id 收敛）。
     * 无论前端传入什么 id，均以当前用户实时可读空间与文档级权限复核为准（fail-closed）。
     */
    public List<Map<String, Object>> searchScoped(String q, Long userId, List<String> keywords,
                                                  List<Long> allowedShareIds, List<Long> allowedDocIds,
                                                  int limit) {
        if (userId == null || limit <= 0) return List.of();
        List<String> kws = keywords == null || keywords.isEmpty() ? List.of(q == null ? "" : q) : keywords;
        Set<Long> shareFilter = (allowedShareIds == null || allowedShareIds.isEmpty())
                ? Set.of() : new HashSet<>(allowedShareIds);
        Set<Long> docFilter = (allowedDocIds == null || allowedDocIds.isEmpty())
                ? Set.of() : new HashSet<>(allowedDocIds);
        boolean explicitScope = !shareFilter.isEmpty() || !docFilter.isEmpty();
        try {
            // 不复用 listMine（它带 ensurePersonalSpace 的写副作用）；直接查「我创建或参与的空间」再逐条复核
            Map<Long, String> readable = new LinkedHashMap<>();
            for (DocShare s : shareRepo.findByOwnerIdOrMemberUserIdOrderByUpdatedAtDesc(userId)) {
                if (s.getDeletedAt() != null || "ARCHIVED".equals(s.getStatus())) continue;
                if (!shareFilter.isEmpty() && !shareFilter.contains(s.getId())) continue;
                if (!docShareService.canReadSpace(s.getId(), userId, false)) continue;
                readable.put(s.getId(), s.getName() == null ? "" : s.getName());
            }
            if (readable.isEmpty()) return List.of();

            List<SharedDocumentRagRow> rows = docRepo.findRagRowsByShareIdIn(
                    readable.keySet(), PageRequest.of(0, MAX_SCAN));

            // 先做内存里的关键词筛选，再只对最终入选的候选查数据库权限：
            // 未命中（不会送进模型）的文档根本不需要文档级复核，避免扫描 500 篇触发上千次查询
            record Candidate(SharedDocumentRagRow row, String title, String text, int score) {}
            List<Candidate> candidates = new ArrayList<>();
            List<Candidate> scopedFallback = new ArrayList<>();
            for (SharedDocumentRagRow row : rows) {
                if (row.getId() == null || row.getShareId() == null) continue;
                // 只认本次确认可读的空间：防止 docId 跨空间串数据
                if (!readable.containsKey(row.getShareId())) continue;
                if (!docFilter.isEmpty() && !docFilter.contains(row.getId())) continue;

                String title = row.getTitle() == null ? "" : row.getTitle();
                String html = HtmlSanitizer.toText(row.getContent() == null ? "" : row.getContent());
                String yjs = YjsTextExtractor.extract(row.getYjsState());
                String text = yjs.length() > html.length() ? yjs : html;
                String hay = (title + " " + text).toLowerCase(Locale.ROOT);
                int score = 0;
                for (String kw : kws) {
                    String k = kw == null ? "" : kw.trim().toLowerCase(Locale.ROOT);
                    if (!k.isEmpty() && hay.contains(k)) score++;
                }
                if (score > 0) {
                    candidates.add(new Candidate(row, title, text, score));
                } else if (explicitScope && scopedFallback.size() < limit * 2) {
                    // 用户显式指定空间或文档后，泛化提问（「帮我总结」「有哪些要点」）即便无字面命中也应兜底带入
                    scopedFallback.add(new Candidate(row, title, text, 0));
                }
            }
            candidates.sort((a, b) -> Integer.compare(b.score(), a.score()));
            if (explicitScope && candidates.size() < limit && !scopedFallback.isEmpty()) {
                candidates.addAll(scopedFallback);
            }

            List<Map<String, Object>> picked = new ArrayList<>();
            int checked = 0;
            // 被文档级权限拒绝的候选不能无限复核下去（每条最多 4 次查询），给次数设上界
            int maxChecks = Math.max(limit * 3, limit + 2);
            for (Candidate c : candidates) {
                if (picked.size() >= limit || checked >= maxChecks) break;
                checked++;
                SharedDocumentRagRow row = c.row();
                // 文档级权限可收窄空间权限，且索引/缓存与数据库可能不一致 —— 送入模型前用当前状态复核
                String perm = docShareService.docPermission(row.getShareId(), row.getId(), userId, false);
                if (!isReadablePerm(perm)) continue;
                Map<String, Object> s = new LinkedHashMap<>();
                int hit = hitPos(c.text(), kws);
                s.put("id", row.getId());
                s.put("title", c.title());
                s.put("snippet", window(c.text(), hit, FRAG_LEN));
                // fullText 是喂给模型的上下文，给更长的窗口；只算一次命中位置，避免重复扫描
                s.put("fullText", window(c.text(), hit, FRAG_LEN * 3));
                s.put("docType", "share");
                s.put("shareId", row.getShareId());
                s.put("docId", row.getId());
                s.put("spaceName", readable.get(row.getShareId()));
                picked.add(s);
            }
            return picked;
        } catch (Exception e) {
            // 检索失败不阻断公开文章检索，也绝不放行任何未复核的私有内容
            log.warn("共享文档检索失败，本次忽略共享来源", e);
            return List.of();
        }
    }

    private static boolean isReadablePerm(String perm) {
        return "READ".equals(perm) || "WRITE".equals(perm) || "ADMIN".equals(perm) || "OWNER".equals(perm);
    }

    /** 找最早命中的关键词位置，供 snippet 与 fullText 两个窗口复用 */
    private int hitPos(String text, List<String> keywords) {
        if (text == null || text.isEmpty()) return -1;
        String lower = text.toLowerCase(Locale.ROOT);
        int hit = -1;
        for (String kw : keywords) {
            String k = kw == null ? "" : kw.trim().toLowerCase(Locale.ROOT);
            if (k.isEmpty()) continue;
            int i = lower.indexOf(k);
            if (i >= 0 && (hit < 0 || i < hit)) hit = i;
        }
        return hit;
    }

    /** 取覆盖关键词的窗口，避免把整篇长文塞进提示词 */
    private String window(String text, int hit, int maxLen) {
        if (text == null || text.isEmpty()) return "";
        if (hit < 0) return text.substring(0, Math.min(maxLen, text.length()));
        int from = Math.max(0, hit - maxLen / 3);
        int to = Math.min(text.length(), from + maxLen);
        return (from > 0 ? "…" : "") + text.substring(from, to) + (to < text.length() ? "…" : "");
    }
}
