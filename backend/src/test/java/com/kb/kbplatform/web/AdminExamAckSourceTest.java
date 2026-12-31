package com.kb.kbplatform.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.Question;
import com.kb.kbplatform.domain.SharedDocument;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.AiQuestionService;
import com.kb.kbplatform.service.DocShareService;
import com.kb.kbplatform.service.ExamService;
import com.kb.kbplatform.service.QuestionImportService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AdminExamAckSourceTest {

    @Test
    void ackQuestionSourceUpdatesTimestampWithoutRebuildingOptions() {
        ExamService examSvc = mock(ExamService.class);
        DocShareService docShare = mock(DocShareService.class);
        AdminExamController ctrl = new AdminExamController(
                examSvc, mock(AiQuestionService.class), mock(QuestionImportService.class), docShare);

        Question q = new Question();
        q.setId(11L);
        q.setType("SINGLE");
        q.setSourceShareId(7L);
        q.setSourceDocId(42L);
        q.setSourceDocUpdatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));

        LocalDateTime latest = LocalDateTime.of(2026, 12, 31, 9, 0);
        SharedDocument doc = new SharedDocument();
        doc.setId(42L);
        doc.setShareId(7L);
        doc.setUpdatedAt(latest);

        when(examSvc.adminGetQuestion(11L)).thenReturn(q);
        when(docShare.getDoc(7L, 42L, 1L, true)).thenReturn(doc);

        AdminExamController.IdsReq req = new AdminExamController.IdsReq();
        req.ids = List.of(11L);
        TokenClaims admin = new TokenClaims(1L, "admin", "ADMIN", "*", 0L, 1L, "s1");

        Map<String, Object> res = ctrl.ackQuestionSource(admin, req);
        assertEquals(true, res.get("ok"));
        assertEquals(1, res.get("updated"));
        verify(examSvc).adminAckQuestionSourceTimestamp(11L, latest);
    }
}
