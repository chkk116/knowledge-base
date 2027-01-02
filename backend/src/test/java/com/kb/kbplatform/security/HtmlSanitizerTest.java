/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HtmlSanitizerTest {

    @Test
    void keepsEditorFormattingMarksAndSafeTodoCheckbox() {
        String html = "<p>普通 <s>删除线</s> <mark>高亮</mark></p><hr>"
                + "<div data-w-e-type=\"todo\"><input type=\"checkbox\" disabled checked>待办任务</div>";
        String out = HtmlSanitizer.sanitize(html);
        assertTrue(out.contains("<s>删除线</s>"), out);
        assertTrue(out.contains("<mark>高亮</mark>"), out);
        assertTrue(out.contains("<hr>"), out);
        assertTrue(out.contains("data-w-e-type=\"todo\""), out);
        assertTrue(out.contains("type=\"checkbox\""), out);
        assertTrue(out.contains("disabled"), out);
        assertTrue(out.contains("checked"), out);
        assertTrue(out.contains("待办任务"), out);
    }

    @Test
    void stripsUnsafeInputsFormsAndUnknownEditorNodeTypes() {
        String html = "<div data-w-e-type=\"todo\">"
                + "<input type=\"text\" value=\"x\">"
                + "<input type=\"checkbox\" onclick=\"alert(1)\">"
                + "<input type=\"checkbox\" disabled onfocus=\"alert(1)\" checked>ok</div>"
                + "<div data-w-e-type=\"evil\">x</div>"
                + "<script>alert(1)</script><form><button>提交</button></form>";
        String out = HtmlSanitizer.sanitize(html);
        assertFalse(out.contains("type=\"text\""), out);
        assertFalse(out.contains("onclick"), out);
        assertFalse(out.contains("onfocus"), out);
        assertFalse(out.contains("evil"), out);
        assertFalse(out.contains("<script"), out);
        assertFalse(out.contains("<form"), out);
        assertFalse(out.contains("<button"), out);
        assertTrue(out.contains("type=\"checkbox\""), out);
        assertTrue(out.contains("disabled"), out);
        assertTrue(out.contains("checked"), out);
    }

    @Test
    void keepsTiptapTaskListStructureAndForcesCheckboxDisabled() {
        String html = "<ul data-type=\"taskList\">"
                + "<li data-type=\"taskItem\" data-checked=\"true\"><label><input type=\"checkbox\" checked=\"checked\"><span></span></label><div><p>已完成项</p></div></li>"
                + "<li data-type=\"taskItem\" data-checked=\"false\"><label><input type=\"checkbox\"><span></span></label><div><p>未完成项</p></div></li>"
                + "</ul>"
                + "<ul data-type=\"evilList\"><li data-type=\"evilItem\" data-checked=\"javascript:1\">x</li></ul>";
        String out = HtmlSanitizer.sanitize(html);
        assertTrue(out.contains("data-type=\"taskList\""), out);
        assertTrue(out.contains("data-type=\"taskItem\""), out);
        assertTrue(out.contains("data-checked=\"true\""), out);
        assertTrue(out.contains("data-checked=\"false\""), out);
        assertTrue(out.contains("<label>"), out);
        assertTrue(out.contains("type=\"checkbox\""), out);
        assertTrue(out.contains("disabled"), out);
        assertFalse(out.contains("evilList"), out);
        assertFalse(out.contains("evilItem"), out);
        assertFalse(out.contains("javascript:1"), out);
    }
}
