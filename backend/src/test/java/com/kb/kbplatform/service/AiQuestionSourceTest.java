package com.kb.kbplatform.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AiQuestionSourceTest {

    @Test
    void splitParagraphsAndNormalizeRefWorkOnClauses() {
        String html = "<h2>一、手卫生时机</h2><p>接触患者前、无菌操作前必须执行七步洗手法。</p>"
                + "<p>每步揉搓不少于十五秒，揉搓时间严格达标。</p>";
        String text = AiQuestionService.plainWithBreaks(html);
        List<String> parts = AiQuestionService.splitParagraphs(text, 120);
        assertEquals(1, parts.size());
        assertTrue(parts.get(0).contains("一、手卫生时机"));
        assertTrue(parts.get(0).contains("十五秒"));

        String longText = "第一条款要求所有人员在进入无菌区域之前必须完成标准洗手并穿戴整套防护用品。"
                + "第二条款强调发现异常感染迹象时应在两小时内逐级上报院感科并记录在案。";
        List<String> split = AiQuestionService.splitParagraphs(longText, 80);
        assertEquals(1, split.size());
        List<String> tighter = AiQuestionService.splitParagraphs(longText.repeat(3), 80);
        assertTrue(tighter.size() >= 3);

        assertEquals("D1-P3", AiQuestionService.normalizeRef(" [d1-p3] "));
        assertEquals("D2-P12", AiQuestionService.normalizeRef("D2-P12"));
        assertEquals("", AiQuestionService.normalizeRef("D1-99"));
        assertEquals("", AiQuestionService.normalizeRef("第一段"));
    }

    @Test
    void parseQuestionsResolvesExactRefAndRejectsHallucinatedRef() {
        AiQuestionService svc = new AiQuestionService(
                mock(AiModelClient.class), mock(WebClipService.class), mock(DocShareService.class));
        LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 30, 10, 0);
        Map<String, AiQuestionService.SourceSegment> refMap = new LinkedHashMap<>();
        refMap.put("D1-P2", new AiQuestionService.SourceSegment(
                7L, 42L, "手卫生规范", updatedAt, "每步揉搓不少于15秒。"));

        String raw = """
                [
                  {
                    "type": "SINGLE",
                    "content": "七步洗手法每步揉搓不少于多久？",
                    "analysis": "规范原文规定每步不少于15秒。",
                    "difficulty": 2,
                    "sourceRef": "[d1-p2]",
                    "options": [
                      {"label": "A", "content": "5秒", "isCorrect": false},
                      {"label": "B", "content": "15秒", "isCorrect": true}
                    ]
                  },
                  {
                    "type": "JUDGE",
                    "content": "可以省略干燥步骤。",
                    "analysis": "不可省略。",
                    "difficulty": 1,
                    "sourceRef": "D9-P99",
                    "options": [
                      {"label": "A", "content": "正确", "isCorrect": false},
                      {"label": "B", "content": "错误", "isCorrect": true}
                    ]
                  }
                ]
                """;
        List<String> warnings = new ArrayList<>();
        List<Map<String, Object>> out = svc.parseQuestions(raw, refMap, warnings);
        assertEquals(2, out.size());

        Map<String, Object> q1 = out.get(0);
        assertEquals("D1-P2", q1.get("sourceRef"));
        assertEquals(7L, q1.get("sourceShareId"));
        assertEquals(42L, q1.get("sourceDocId"));
        assertEquals("手卫生规范", q1.get("sourceDocTitle"));
        assertEquals("每步揉搓不少于15秒。", q1.get("sourceQuote"));
        assertEquals(updatedAt, q1.get("sourceDocUpdatedAt"));

        Map<String, Object> q2 = out.get(1);
        assertNull(q2.get("sourceDocId"));
        assertNull(q2.get("sourceQuote"));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("1 道题未返回有效出处编号")));
    }
}
