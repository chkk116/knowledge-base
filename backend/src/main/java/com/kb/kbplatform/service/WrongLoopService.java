/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.Flashcard;
import com.kb.kbplatform.domain.Question;
import com.kb.kbplatform.domain.QuestionOption;
import com.kb.kbplatform.domain.SharedDocument;
import com.kb.kbplatform.repository.FlashcardRepository;
import com.kb.kbplatform.repository.PracticeLogRepository;
import com.kb.kbplatform.repository.QuestionOptionRepository;
import com.kb.kbplatform.repository.QuestionRepository;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 「错题 → 文档 → 复习卡」闭环。
 *
 * 这是本系统区别于通用知识库的地方：把**考试数据**与**文档内容**连起来，
 * 用错误率回答一个问题——「哪段文档没讲清楚」。
 *
 * 匹配策略（刻意做成可解释的轻量启发式，不上向量库）：
 *   1. 从题干 + 分类 + 解析里抽关键词（中文 2~6 字片段 + 英文/数字词）
 *   2. 文档标题命中权重 3、正文命中权重 1
 *   3. 得分归一化后取前 N 条，低于阈值的直接不返回（宁缺毋滥，避免乱推荐）
 *
 * 之所以不用向量检索：错题量小（几十~几百），启发式足够且可解释——
 * 用户看到「因为你答错了『索引失效』，所以推荐《数据库索引》」能理解，向量相似度不能。
 */
@Service
public class WrongLoopService {

    private static final int MAX_DOCS = 5;
    private static final double MIN_SCORE = 0.35;   // 归一化后的展示分门槛
    private static final double MIN_RAW = 3;        // 原始分门槛：标题命中1次 or 正文命中3次

    private static final Pattern CJK = Pattern.compile("[\u4e00-\u9fa5]{2,6}");
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_]{3,}");
    /**
     * 停用词：题干里的「提问措辞」本身没有检索价值。
     * 实测教训：只去掉「下列/关于」时，"TCP 三次握手的主要作用是？" 会靠「主要」「作用」
     * 误命中无关文档——这类泛词必须一起过滤，否则精度很差。
     */
    private static final Set<String> STOP = Set.of(
            "下列", "以下", "哪个", "哪些", "关于", "说法", "正确", "错误", "的是", "不是", "可以", "应该",
            "如何", "什么", "简述", "说明", "请", "以及", "并且", "或者", "一个", "我们", "他们",
            "主要", "作用", "属于", "常见", "解决", "方案", "目的", "意义", "特点", "优点", "缺点",
            "描述", "陈述", "判断", "选择", "填空", "问答", "问题", "内容", "情况", "方式", "方法"
    );

    private final QuestionRepository qRepo;
    private final QuestionOptionRepository optRepo;
    private final PracticeLogRepository logRepo;
    private final FlashcardRepository cardRepo;
    private final DocShareService docShare;

    public WrongLoopService(QuestionRepository qRepo, QuestionOptionRepository optRepo,
                            PracticeLogRepository logRepo, FlashcardRepository cardRepo,
                            DocShareService docShare) {
        this.qRepo = qRepo;
        this.optRepo = optRepo;
        this.logRepo = logRepo;
        this.cardRepo = cardRepo;
        this.docShare = docShare;
    }

    /** 从文本抽关键词（按出现次数取前 8，去停用词） */
    static List<String> keywords(String... texts) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (String t : texts) {
            if (t == null || t.isBlank()) continue;
            Matcher m = CJK.matcher(t);
            while (m.find()) {
                String w = m.group();
                if (STOP.contains(w)) continue;
                freq.merge(w, 1, Integer::sum);
            }
            Matcher w2 = WORD.matcher(t);
            while (w2.find()) freq.merge(w2.group().toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        return freq.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .limit(8)
                .map(Map.Entry::getKey)
                .toList();
    }

    /** 错题 → 相关文档（优先返回题目记录的精确出处，无出处老题再回退关键词匹配） */
    public List<Map<String, Object>> relatedDocs(Long userId, boolean sysAdmin, Long questionId) {
        Question q = qRepo.findById(questionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "题目不存在"));
        // 只能在「自己做过的题」上查关联文档：否则可以拿题号挨个探测题库
        if (!logRepo.existsByUserIdAndQuestionId(userId, questionId)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        if (q.getSourceShareId() != null && q.getSourceDocId() != null) {
            try {
                SharedDocument exact = docShare.getDoc(q.getSourceShareId(), q.getSourceDocId(), userId, sysAdmin);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("shareId", exact.getShareId());
                row.put("docId", exact.getId());
                row.put("title", exact.getTitle() == null ? "未命名文档" : exact.getTitle());
                row.put("score", 1.0);
                row.put("exact", true);
                row.put("docOutdated", isDocOutdated(exact, q));
                String quote = q.getSourceQuote() == null ? "" : q.getSourceQuote().trim();
                row.put("snippet", quote.isEmpty() ? snippet(exact.getContent() == null ? "" : exact.getContent(), List.of()) : quote);
                out.add(row);
                return out;
            } catch (ResponseStatusException ignore) {
                // 无权限或来源文档已删除：不泄露出处标题/摘录，回落关键词匹配
            }
        }
        List<Map<String, Object>> guessed = matchDocs(userId, sysAdmin, q, docShare.listAllDocs(userId, sysAdmin, true));
        for (Map<String, Object> g : guessed) g.put("exact", false);
        return guessed;
    }

    /** 纯匹配：文档列表由调用方一次取好，批量场景（转卡）复用，避免每题重扫全库 */
    private List<Map<String, Object>> matchDocs(Long userId, boolean sysAdmin, Question q, List<SharedDocument> docs) {
        List<String> kws = keywords(q.getContent(), q.getCategory(), q.getAnalysis());
        if (kws.isEmpty()) return List.of();
        List<Map<String, Object>> scored = new ArrayList<>();
        double max = 0;
        for (SharedDocument d : docs) {
            String title = d.getTitle() == null ? "" : d.getTitle();
            String body = d.getContent() == null ? "" : d.getContent();
            double score = 0;
            for (String kw : kws) {
                if (title.contains(kw)) score += 3;
                else if (body.contains(kw)) score += 1;
            }
            if (score <= 0) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("shareId", d.getShareId());
            row.put("docId", d.getId());
            row.put("title", title);
            row.put("score", score);
            row.put("raw", score);   // 原始分：用于绝对门槛判断（归一化会把弱命中抬成 1.0）
            row.put("snippet", snippet(body, kws));
            scored.add(row);
            max = Math.max(max, score);
        }
        final double denom = max <= 0 ? 1 : max;
        return scored.stream()
                // 绝对门槛优先：标题命中(3分)或正文命中≥3次才够格，避免「一处弱命中」被归一化抬到 1.0
                .filter(r -> (double) r.get("raw") >= MIN_RAW)
                .peek(r -> r.put("score", Math.round(((double) r.get("score") / denom) * 100) / 100.0))
                .filter(r -> (double) r.get("score") >= MIN_SCORE)
                .sorted((a, b) -> Double.compare((double) b.get("score"), (double) a.get("score")))
                .limit(MAX_DOCS)
                .toList();
    }

    /** 命中的关键词前后取一段纯文本，给前端做「为什么推荐这段」 */
    private String snippet(String html, List<String> kws) {
        String text = html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        int at = -1;
        for (String kw : kws) {
            at = text.indexOf(kw);
            if (at >= 0) break;
        }
        if (at < 0) return text.length() > 80 ? text.substring(0, 80) + "…" : text;
        int from = Math.max(0, at - 30);
        int to = Math.min(text.length(), at + 70);
        return (from > 0 ? "…" : "") + text.substring(from, to) + (to < text.length() ? "…" : "");
    }

    /** 错题一键转复习卡：正=题干，背=正确答案 + 解析；同题只建一张（source 去重） */
    @Transactional
    public Map<String, Object> toCards(Long userId, boolean sysAdmin, List<Long> questionIds) {
        int created = 0, skipped = 0;
        // 文档列表只取一次（原来每题都全量扫一遍文档，100 题就是 100 次全表扫）
        List<SharedDocument> docs = docShare.listAllDocs(userId, sysAdmin, true);
        for (Long qid : questionIds) {
            if (qid == null) continue;
            String source = "wrong:" + qid;
            if (cardRepo.existsByUserIdAndSource(userId, source)) { skipped++; continue; }
            Question q = qRepo.findById(qid).orElse(null);
            if (q == null) { skipped++; continue; }
            // 只允许把「自己做过的题」转成卡：否则任何人可凭题号把整库答案套成复习卡
            if (!logRepo.existsByUserIdAndQuestionId(userId, qid)) { skipped++; continue; }

            String front = plain(q.getContent());
            StringBuilder back = new StringBuilder();
            List<QuestionOption> opts = optRepo.findByQuestionIdOrderByLabelAsc(qid);
            List<String> correct = opts.stream().filter(QuestionOption::isCorrect)
                    .map(o -> o.getLabel() + ". " + plain(o.getContent())).toList();
            if (!correct.isEmpty()) back.append("正确答案：").append(String.join("；", correct));
            if (q.getAnalysis() != null && !q.getAnalysis().isBlank()) {
                if (back.length() > 0) back.append("\n");
                back.append("解析：").append(plain(q.getAnalysis()));
            }
            if (back.length() == 0) back.append("（本题无解析）");

            // 优先使用题目记录的精确出处；无出处或无权读取再回退关键词匹配
            Long shareId = null, docId = null;
            if (q.getSourceShareId() != null && q.getSourceDocId() != null
                    && docShare.canReadSpace(q.getSourceShareId(), userId, sysAdmin)) {
                shareId = q.getSourceShareId();
                docId = q.getSourceDocId();
            } else {
                List<Map<String, Object>> hit = matchDocs(userId, sysAdmin, q, docs);
                if (!hit.isEmpty()) {
                    shareId = ((Number) hit.get(0).get("shareId")).longValue();
                    docId = ((Number) hit.get(0).get("docId")).longValue();
                }
            }
            Flashcard c = new Flashcard();
            c.setUserId(userId);
            c.setShareId(shareId);
            c.setDocId(docId);
            c.setFront(front.length() > 200 ? front.substring(0, 200) : front);
            c.setBack(back.toString());
            c.setSource(source);
            cardRepo.save(c);
            created++;
        }
        return Map.of("created", created, "skipped", skipped);
    }

    private static final int LOW_SAMPLE_THRESHOLD = 5;

    private record WrongPick(String answer, long count) {}

    private static boolean isDocOutdated(SharedDocument doc, Question q) {
        return doc != null && doc.getUpdatedAt() != null && q.getSourceDocUpdatedAt() != null
                && doc.getUpdatedAt().isAfter(q.getSourceDocUpdatedAt());
    }

    private Map<Long, long[]> questionStats() {
        Map<Long, long[]> stats = new HashMap<>();
        for (Object[] row : logRepo.statsByQuestion()) {
            if (row[0] == null) continue;
            long total0 = row[1] == null ? 0 : ((Number) row[1]).longValue();
            long ok0 = row[2] == null ? 0 : ((Number) row[2]).longValue();
            stats.put(((Number) row[0]).longValue(), new long[]{total0, ok0});
        }
        return stats;
    }

    private Map<Long, WrongPick> topWrongAnswers() {
        Map<Long, WrongPick> out = new HashMap<>();
        for (Object[] row : logRepo.wrongAnswerCountsByQuestion()) {
            if (row[0] == null || row[1] == null) continue;
            long qid = ((Number) row[0]).longValue();
            String ans = String.valueOf(row[1]).trim();
            long cnt = row[2] == null ? 0 : ((Number) row[2]).longValue();
            if (ans.isEmpty() || cnt <= 0) continue;
            WrongPick cur = out.get(qid);
            if (cur == null || cnt > cur.count()) out.put(qid, new WrongPick(ans, cnt));
        }
        return out;
    }

    /** 把选项标签（如 "B" 或 "A,C"）翻译成可读文本，方便作者一眼看出大家误解了哪句话 */
    private String resolveOptionText(Long qid, String answer) {
        if (answer == null || answer.isBlank()) return "";
        List<QuestionOption> opts = optRepo.findByQuestionIdOrderByLabelAsc(qid);
        if (opts.isEmpty()) return "";
        Map<String, String> byLabel = new HashMap<>();
        for (QuestionOption o : opts) {
            if (o.getLabel() != null) byLabel.put(o.getLabel().trim().toUpperCase(Locale.ROOT), plain(o.getContent()));
        }
        String[] parts = answer.split("[,，\\s]+");
        List<String> texts = new ArrayList<>();
        for (String p : parts) {
            String k = p.trim().toUpperCase(Locale.ROOT);
            String t = byLabel.get(k);
            if (t != null && !t.isEmpty()) texts.add(k + ". " + (t.length() > 36 ? t.substring(0, 36) + "…" : t));
        }
        return String.join("；", texts);
    }

    /**
     * 文档易错点：优先聚合精确绑定到本篇文档的题目与条款摘录；
     * 对于尚无 sourceDocId 的历史题目，保留关键词启发式结果并明确标记 exact=false。
     */
    public Map<String, Object> weakPoints(Long userId, boolean sysAdmin, Long shareId, Long docId) {
        SharedDocument doc = docShare.getDoc(shareId, docId, userId, sysAdmin);
        String title = doc.getTitle() == null ? "" : doc.getTitle();
        String tags = doc.getTags() == null ? "" : doc.getTags();
        List<String> kws = keywords(title, tags);

        List<Question> pool = qRepo.findAllByOrderByCreatedAtDesc();
        Map<Long, long[]> stats = questionStats();
        Map<Long, WrongPick> topWrong = topWrongAnswers();

        List<Map<String, Object>> exactSamples = new ArrayList<>();
        List<Map<String, Object>> guessedSamples = new ArrayList<>();
        Map<String, List<Question>> byQuote = new LinkedHashMap<>();
        int exactMatched = 0, guessedMatched = 0, outdatedCount = 0;
        long total = 0, wrong = 0, guessedTotal = 0, guessedWrong = 0;

        for (Question q : pool) {
            boolean isExact = docId.equals(q.getSourceDocId()) && shareId.equals(q.getSourceShareId());
            // 排除他人个人自测私有题（category 以 "个人-" 开头）
            String cat = q.getCategory() == null ? "" : q.getCategory();
            if (cat.startsWith("个人-") && !isExact) continue;
            if (cat.startsWith("个人-") && (q.getCreatorId() == null || !q.getCreatorId().equals(userId)) && !sysAdmin) continue;

            long[] st = stats.get(q.getId());
            long all = st == null ? 0 : st[0];
            long ok = st == null ? 0 : st[1];

            if (isExact) {
                exactMatched++;
                boolean outdated = isDocOutdated(doc, q);
                if (outdated) outdatedCount++;
                total += all;
                wrong += (all - ok);
                String quote = (q.getSourceQuote() == null || q.getSourceQuote().isBlank())
                        ? "（未记录段落摘录）" : q.getSourceQuote().trim();
                byQuote.computeIfAbsent(quote, k -> new ArrayList<>()).add(q);

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("questionId", q.getId());
                row.put("content", briefText(q.getContent(), 80));
                row.put("type", q.getType());
                row.put("sourceQuote", quote);
                row.put("docOutdated", outdated);
                row.put("attempts", all);
                row.put("wrongCount", Math.max(0, all - ok));
                row.put("wrongRate", all == 0 ? 0.0 : round2((all - ok) * 100.0 / all));
                row.put("lowSample", all < LOW_SAMPLE_THRESHOLD);
                row.put("exact", true);
                WrongPick wp = topWrong.get(q.getId());
                if (wp != null) {
                    row.put("topWrongAnswer", wp.answer());
                    row.put("topWrongCount", wp.count());
                    row.put("topWrongText", resolveOptionText(q.getId(), wp.answer()));
                }
                exactSamples.add(row);
            } else if (q.getSourceDocId() == null && !kws.isEmpty() && all > 0) {
                String text = q.getContent() == null ? "" : q.getContent();
                if (kws.stream().noneMatch(text::contains)) continue;
                guessedMatched++;
                guessedTotal += all;
                guessedWrong += (all - ok);
                if (guessedSamples.size() < 8) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("questionId", q.getId());
                    row.put("content", briefText(text, 70));
                    row.put("attempts", all);
                    row.put("wrongCount", Math.max(0, all - ok));
                    row.put("wrongRate", round2((all - ok) * 100.0 / all));
                    row.put("lowSample", all < LOW_SAMPLE_THRESHOLD);
                    row.put("exact", false);
                    WrongPick wp = topWrong.get(q.getId());
                    if (wp != null) {
                        row.put("topWrongAnswer", wp.answer());
                        row.put("topWrongCount", wp.count());
                    }
                    guessedSamples.add(row);
                }
            }
        }

        // 按原文条款汇总（给作者一眼看「哪一段最容易误解」）
        List<Map<String, Object>> clauses = new ArrayList<>();
        for (var e : byQuote.entrySet()) {
            long cAtt = 0, cWrong = 0;
            boolean anyOutdated = false;
            WrongPick bestWp = null;
            Long bestWpQid = null;
            for (Question q : e.getValue()) {
                long[] st = stats.get(q.getId());
                if (st != null) { cAtt += st[0]; cWrong += (st[0] - st[1]); }
                if (isDocOutdated(doc, q)) anyOutdated = true;
                WrongPick wp = topWrong.get(q.getId());
                if (wp != null && (bestWp == null || wp.count() > bestWp.count())) {
                    bestWp = wp;
                    bestWpQid = q.getId();
                }
            }
            Map<String, Object> cRow = new LinkedHashMap<>();
            List<Long> qIds = e.getValue().stream().map(Question::getId).toList();
            cRow.put("sourceQuote", e.getKey());
            cRow.put("questionIds", qIds);
            cRow.put("questionCount", e.getValue().size());
            cRow.put("attempts", cAtt);
            cRow.put("wrongCount", cWrong);
            cRow.put("wrongRate", cAtt == 0 ? 0.0 : round2(cWrong * 100.0 / cAtt));
            cRow.put("lowSample", cAtt < LOW_SAMPLE_THRESHOLD);
            cRow.put("docOutdated", anyOutdated);
            if (bestWp != null && bestWpQid != null) {
                cRow.put("topWrongAnswer", bestWp.answer());
                cRow.put("topWrongCount", bestWp.count());
                cRow.put("topWrongText", resolveOptionText(bestWpQid, bestWp.answer()));
            }
            clauses.add(cRow);
        }
        clauses.sort((a, b) -> {
            int cmpSample = Boolean.compare((boolean) a.get("lowSample"), (boolean) b.get("lowSample"));
            if (cmpSample != 0) return cmpSample;
            int cmpRate = Double.compare((double) b.get("wrongRate"), (double) a.get("wrongRate"));
            if (cmpRate != 0) return cmpRate;
            return Long.compare((long) b.get("attempts"), (long) a.get("attempts"));
        });
        exactSamples.sort((a, b) -> Double.compare((double) b.get("wrongRate"), (double) a.get("wrongRate")));

        long effTotal = exactMatched > 0 ? total : guessedTotal;
        long effWrong = exactMatched > 0 ? wrong : guessedWrong;
        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("shareId", shareId);
        ret.put("docId", docId);
        ret.put("docTitle", title);
        ret.put("exactQuestions", exactMatched);
        ret.put("guessedQuestions", guessedMatched);
        ret.put("relatedQuestions", exactMatched + guessedMatched);
        ret.put("attempts", effTotal);
        ret.put("wrongRate", effTotal == 0 ? 0.0 : round2(effWrong * 100.0 / effTotal));
        ret.put("outdatedCount", outdatedCount);
        ret.put("clauses", clauses);
        ret.put("samples", exactMatched > 0 ? exactSamples : guessedSamples);
        ret.put("guessedSamples", exactMatched > 0 ? guessedSamples : List.of());
        return ret;
    }

    /**
     * 跨空间「易错条款」总表：面向院感科 / 教务 / 制度维护者回答「哪一条规定最容易被误解」。
     * 权限：EXAM_MANAGE / 管理员可见全部可读空间；普通成员仅能聚合自己拥有 WRITE/ADMIN/OWNER 权限的空间文档。
     */
    public Map<String, Object> weakClauses(Long userId, boolean sysAdmin, boolean canManageAll,
                                           Long filterShareId, int minAttempts) {
        if (filterShareId != null && !canManageAll) {
            String perm = docShare.myPermission(filterShareId, userId, sysAdmin);
            if (!"OWNER".equals(perm) && !"ADMIN".equals(perm) && !"WRITE".equals(perm)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要该空间的编辑或管理权限才能查看易错条款");
            }
        }
        List<SharedDocument> readable = docShare.listAllDocs(userId, sysAdmin, false);
        Map<String, SharedDocument> docByKey = new HashMap<>();
        Map<Long, Boolean> spaceAllowed = new HashMap<>();
        for (SharedDocument d : readable) {
            if (filterShareId != null && !filterShareId.equals(d.getShareId())) continue;
            if (!canManageAll) {
                boolean ok = spaceAllowed.computeIfAbsent(d.getShareId(), sid -> {
                    String p = docShare.myPermission(sid, userId, sysAdmin);
                    return "OWNER".equals(p) || "ADMIN".equals(p) || "WRITE".equals(p);
                });
                if (!ok) continue;
            }
            docByKey.put(d.getShareId() + ":" + d.getId(), d);
        }

        List<Question> allQuestions = qRepo.findAllByOrderByCreatedAtDesc();
        Map<Long, long[]> stats = questionStats();
        Map<Long, WrongPick> topWrong = topWrongAnswers();

        int unlinkedQuestions = 0;
        Map<String, List<Question>> groups = new LinkedHashMap<>();
        Map<String, SharedDocument> groupDoc = new HashMap<>();
        Map<String, String> groupQuote = new HashMap<>();

        for (Question q : allQuestions) {
            String cat = q.getCategory() == null ? "" : q.getCategory();
            if (cat.startsWith("个人-")) continue;   // 个人自测不进组织级易错条款表
            if (q.getSourceShareId() == null || q.getSourceDocId() == null) {
                if (canManageAll && filterShareId == null) unlinkedQuestions++;
                continue;
            }
            String dk = q.getSourceShareId() + ":" + q.getSourceDocId();
            SharedDocument doc = docByKey.get(dk);
            if (doc == null) continue;
            String quote = (q.getSourceQuote() == null || q.getSourceQuote().isBlank())
                    ? "（未记录段落摘录）" : q.getSourceQuote().trim();
            String gk = dk + "\n" + quote;
            groups.computeIfAbsent(gk, k -> new ArrayList<>()).add(q);
            groupDoc.put(gk, doc);
            groupQuote.put(gk, quote);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        long sumAttempts = 0, sumWrong = 0;
        int outdatedDocs = 0;
        Set<String> outdatedDocSet = new HashSet<>();

        for (var e : groups.entrySet()) {
            String gk = e.getKey();
            SharedDocument doc = groupDoc.get(gk);
            String quote = groupQuote.get(gk);
            List<Question> qs = e.getValue();

            long cAtt = 0, cWrong = 0;
            boolean anyOutdated = false;
            WrongPick bestWp = null;
            Long bestWpQid = null;
            List<Map<String, Object>> qRows = new ArrayList<>();
            for (Question q : qs) {
                long[] st = stats.get(q.getId());
                long all = st == null ? 0 : st[0];
                long ok = st == null ? 0 : st[1];
                cAtt += all;
                cWrong += (all - ok);
                boolean out = isDocOutdated(doc, q);
                if (out) anyOutdated = true;
                WrongPick wp = topWrong.get(q.getId());
                if (wp != null && (bestWp == null || wp.count() > bestWp.count())) {
                    bestWp = wp;
                    bestWpQid = q.getId();
                }
                Map<String, Object> qr = new LinkedHashMap<>();
                qr.put("questionId", q.getId());
                qr.put("type", q.getType());
                qr.put("content", briefText(q.getContent(), 90));
                qr.put("attempts", all);
                qr.put("wrongRate", all == 0 ? 0.0 : round2((all - ok) * 100.0 / all));
                if (wp != null) qr.put("topWrongAnswer", wp.answer());
                qRows.add(qr);
            }
            if (minAttempts > 0 && cAtt < minAttempts) continue;

            sumAttempts += cAtt;
            sumWrong += cWrong;
            if (anyOutdated) outdatedDocSet.add(doc.getShareId() + ":" + doc.getId());

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("shareId", doc.getShareId());
            row.put("docId", doc.getId());
            row.put("docTitle", doc.getTitle() == null ? "未命名文档" : doc.getTitle());
            row.put("sourceQuote", quote);
            row.put("questionCount", qs.size());
            row.put("attempts", cAtt);
            row.put("wrongCount", cWrong);
            row.put("wrongRate", cAtt == 0 ? 0.0 : round2(cWrong * 100.0 / cAtt));
            row.put("lowSample", cAtt < LOW_SAMPLE_THRESHOLD);
            row.put("docOutdated", anyOutdated);
            if (bestWp != null && bestWpQid != null) {
                row.put("topWrongAnswer", bestWp.answer());
                row.put("topWrongCount", bestWp.count());
                row.put("topWrongText", resolveOptionText(bestWpQid, bestWp.answer()));
            }
            row.put("questions", qRows);
            rows.add(row);
        }
        outdatedDocs = outdatedDocSet.size();

        rows.sort((a, b) -> {
            int cmpSample = Boolean.compare((boolean) a.get("lowSample"), (boolean) b.get("lowSample"));
            if (cmpSample != 0) return cmpSample;
            int cmpRate = Double.compare((double) b.get("wrongRate"), (double) a.get("wrongRate"));
            if (cmpRate != 0) return cmpRate;
            return Long.compare((long) b.get("attempts"), (long) a.get("attempts"));
        });

        Map<String, Object> ret = new LinkedHashMap<>();
        ret.put("totalClauses", rows.size());
        ret.put("totalAttempts", sumAttempts);
        ret.put("overallWrongRate", sumAttempts == 0 ? 0.0 : round2(sumWrong * 100.0 / sumAttempts));
        ret.put("outdatedDocs", outdatedDocs);
        ret.put("unlinkedQuestions", unlinkedQuestions);
        ret.put("lowSampleThreshold", LOW_SAMPLE_THRESHOLD);
        ret.put("items", rows);
        return ret;
    }

    private String briefText(String html, int max) {
        String t = plain(html);
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    private static double round2(double pct) {
        return Math.round(pct) / 100.0;
    }

    private String plain(String html) {
        if (html == null) return "";
        return html.replaceAll("<[^>]+>", " ").replace("&nbsp;", " ")
                .replaceAll("\\s+", " ").trim();
    }
}
