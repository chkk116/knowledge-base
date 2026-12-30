package com.kb.kbplatform.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.Question;
import com.kb.kbplatform.domain.QuestionOption;
import com.kb.kbplatform.domain.SharedDocument;
import com.kb.kbplatform.repository.FlashcardRepository;
import com.kb.kbplatform.repository.PracticeLogRepository;
import com.kb.kbplatform.repository.QuestionOptionRepository;
import com.kb.kbplatform.repository.QuestionRepository;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class WrongLoopWeakClausesTest {

    @Test
    @SuppressWarnings("unchecked")
    void weakClausesAggregatesExactProvenanceDetectsOutdatedAndScopesPermissions() {
        QuestionRepository qRepo = mock(QuestionRepository.class);
        QuestionOptionRepository optRepo = mock(QuestionOptionRepository.class);
        PracticeLogRepository logRepo = mock(PracticeLogRepository.class);
        FlashcardRepository cardRepo = mock(FlashcardRepository.class);
        DocShareService docShare = mock(DocShareService.class);

        WrongLoopService svc = new WrongLoopService(qRepo, optRepo, logRepo, cardRepo, docShare);

        LocalDateTime oldAt = LocalDateTime.of(2026, 12, 1, 10, 0);
        LocalDateTime newAt = LocalDateTime.of(2026, 12, 20, 10, 0);

        SharedDocument doc = new SharedDocument();
        doc.setId(42L);
        doc.setShareId(7L);
        doc.setTitle("手卫生规范");
        doc.setUpdatedAt(newAt);

        Question qExact = new Question();
        qExact.setId(101L);
        qExact.setType("SINGLE");
        qExact.setContent("七步洗手法每步至少多久？");
        qExact.setSourceShareId(7L);
        qExact.setSourceDocId(42L);
        qExact.setSourceQuote("每步揉搓不少于15秒。");
        qExact.setSourceDocUpdatedAt(oldAt);

        Question qUnlinked = new Question();
        qUnlinked.setId(102L);
        qUnlinked.setType("SINGLE");
        qUnlinked.setContent("老题目无出处");

        Question qPersonal = new Question();
        qPersonal.setId(103L);
        qPersonal.setCategory("个人-1");
        qPersonal.setCreatorId(1L);
        qPersonal.setSourceShareId(7L);
        qPersonal.setSourceDocId(42L);
        qPersonal.setSourceQuote("个人自测不应进入总表");

        QuestionOption optA = new QuestionOption();
        optA.setLabel("A");
        optA.setContent("5秒");
        QuestionOption optB = new QuestionOption();
        optB.setLabel("B");
        optB.setContent("15秒");
        optB.setCorrect(true);

        when(docShare.listAllDocs(1L, true, false)).thenReturn(List.of(doc));
        when(qRepo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(qExact, qUnlinked, qPersonal));
        when(logRepo.statsByQuestion()).thenReturn(Collections.singletonList(new Object[]{101L, 6L, 2L}));
        when(logRepo.wrongAnswerCountsByQuestion()).thenReturn(Collections.singletonList(new Object[]{101L, "A", 3L}));
        when(optRepo.findByQuestionIdOrderByLabelAsc(101L)).thenReturn(List.of(optA, optB));

        Map<String, Object> res = svc.weakClauses(1L, true, true, null, 0);
        assertEquals(1, res.get("totalClauses"));
        assertEquals(6L, res.get("totalAttempts"));
        assertEquals(0.67, res.get("overallWrongRate"));
        assertEquals(1, res.get("outdatedDocs"));
        assertEquals(1, res.get("unlinkedQuestions"));

        List<Map<String, Object>> items = (List<Map<String, Object>>) res.get("items");
        Map<String, Object> row = items.get(0);
        assertEquals("每步揉搓不少于15秒。", row.get("sourceQuote"));
        assertEquals(false, row.get("lowSample"));
        assertEquals(true, row.get("docOutdated"));
        assertEquals("A", row.get("topWrongAnswer"));
        assertEquals("A. 5秒", row.get("topWrongText"));

        // 非管理员无编辑权限查指定空间须 403
        when(docShare.myPermission(7L, 9L, false)).thenReturn("READ");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> svc.weakClauses(9L, false, false, 7L, 0));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());

        // relatedDocs 优先返回确切出处并标记原文已改版
        when(qRepo.findById(101L)).thenReturn(Optional.of(qExact));
        when(logRepo.existsByUserIdAndQuestionId(1L, 101L)).thenReturn(true);
        when(docShare.getDoc(7L, 42L, 1L, true)).thenReturn(doc);
        List<Map<String, Object>> rel = svc.relatedDocs(1L, true, 101L);
        assertEquals(1, rel.size());
        assertTrue(Boolean.TRUE.equals(rel.get(0).get("exact")));
        assertTrue(Boolean.TRUE.equals(rel.get(0).get("docOutdated")));
        assertEquals("每步揉搓不少于15秒。", rel.get(0).get("snippet"));

        // weakPoints 区分确切绑定题与低样本提示
        Map<String, Object> wp = svc.weakPoints(1L, true, 7L, 42L);
        assertEquals(2, wp.get("exactQuestions"));
        assertEquals(1, wp.get("outdatedCount"));
        List<Map<String, Object>> clauses = (List<Map<String, Object>>) wp.get("clauses");
        assertFalse(clauses.isEmpty());
    }
}
