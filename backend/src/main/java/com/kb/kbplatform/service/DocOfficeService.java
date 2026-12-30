/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kb.kbplatform.domain.SharedDocument;
import com.kb.kbplatform.util.YjsTextExtractor;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.Borders;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * 共享文档 Office / WPS 互操作导出服务：
 * - 将共享文档富文本 HTML（含标题、列表、引用、代码块、表格、图块数据及本地图片）导出为标准 .docx；
 * - 将电子表格块（sheet-block JSON）或文档表格/段落导出为标准 .xlsx；
 * Microsoft Office（Word / Excel）与 WPS Office（WPS 文字 / 表格）均可直接打开编辑并回传覆盖。
 */
@Service
public class DocOfficeService {

    private static final Logger log = LoggerFactory.getLogger(DocOfficeService.class);

    private final Path uploadRoot;
    // 与项目内 IntegrationService / MailService 等一致：直接用 Jackson 2 实例。
    // 本项目 Spring Boot 默认装配的是 Jackson 3（tools.jackson）ObjectMapper Bean，注入 com.fasterxml.jackson 类型会启动失败。
    private final ObjectMapper mapper = new ObjectMapper();

    public DocOfficeService(@Value("${kb.upload.dir:./uploads}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    /** 根据请求参数与文档类型自动决议输出格式（docx 或 xlsx） */
    public String resolveFormat(SharedDocument doc, String requested) {
        if (requested != null) {
            String f = requested.trim().toLowerCase(Locale.ROOT);
            if ("docx".equals(f) || "word".equals(f) || "wps".equals(f)) return "docx";
            if ("xlsx".equals(f) || "excel".equals(f) || "et".equals(f)) return "xlsx";
        }
        if (doc != null && "SHEET".equalsIgnoreCase(doc.getDocType())) {
            return "xlsx";
        }
        // N175：导入的 Excel/WPS 表格（xlsx/xls/et）落库为普通 HTML 表格，docType 不是 SHEET，
        // 之前 auto 一律给 docx，表格文档「一键打开」会开成 Word。按正文结构识别：只有表格
        // （以及多工作表时的表名 <h2>）而没有段落/列表/图片等文档元素时按表格导出。
        if (looksLikeSpreadsheet(doc)) {
            return "xlsx";
        }
        return "docx";
    }

    /** 正文是否「纯表格导入」结构：优先认导入标记 data-sheet-import，兼容旧导入的表名 <h2>/【导入提示】结构 */
    private boolean looksLikeSpreadsheet(SharedDocument doc) {
        if (doc == null) return false;
        String html = effectiveHtml(doc);
        if (html == null || html.isBlank() || !html.toLowerCase(Locale.ROOT).contains("<table")) return false;
        Document dom = Jsoup.parseBodyFragment(html);
        Element body = dom.body();
        List<Element> tables = body.select("table");
        if (tables.isEmpty()) return false;
        boolean marked = true;
        for (Element t : tables) {
            if (!"1".equals(t.attr("data-sheet-import"))) { marked = false; break; }
        }
        boolean hasNote = false;
        boolean hasHeading = false;
        for (Element el : body.children()) {
            String tag = el.tagName();
            if ("table".equals(tag)) continue;
            if ("h2".equals(tag)) { hasHeading = true; continue; }
            if ("p".equals(tag) && el.text().trim().startsWith("【导入提示】")) { hasNote = true; continue; }
            return false;
        }
        // 有导入标记时直接按表格导出；无标记的旧导入文档须带表名标题或导入提示，
        // 避免把只含一张表格的 Word / 手工表格文档误判成 Excel 而丢失标题与版式。
        return marked || hasNote || hasHeading;
    }

    // ==================== 导出 Word / WPS 文字（.docx） ====================

    public byte[] exportDocx(SharedDocument doc) {
        try (XWPFDocument word = new XWPFDocument();
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            // 1) 文档标题
            String title = doc.getTitle() == null || doc.getTitle().isBlank() ? "未命名文档" : doc.getTitle().trim();
            XWPFParagraph tp = word.createParagraph();
            tp.setSpacingAfter(240);
            tp.setBorderBottom(Borders.SINGLE);
            XWPFRun tr = tp.createRun();
            tr.setText(title);
            tr.setBold(true);
            tr.setFontSize(18);
            tr.setFontFamily("Microsoft YaHei");
            tr.setColor("1D2129");

            // 2) 解析正文 HTML（若正文仅为空壳但有 Yjs 协同态，则兜底抽出文本）
            String html = effectiveHtml(doc);
            Document dom = Jsoup.parseBodyFragment(html);
            appendChildren(word, dom.body());

            word.write(bos);
            return bos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("导出 Word 文档失败：" + e.getMessage(), e);
        }
    }

    private void appendChildren(XWPFDocument word, Element container) {
        for (Node node : container.childNodes()) {
            if (node instanceof TextNode tn) {
                String t = tn.text().trim();
                if (!t.isEmpty()) {
                    XWPFParagraph p = word.createParagraph();
                    p.setSpacingAfter(120);
                    XWPFRun r = p.createRun();
                    r.setFontFamily("Microsoft YaHei");
                    r.setFontSize(11);
                    r.setText(t);
                }
            } else if (node instanceof Element el) {
                appendElement(word, el);
            }
        }
    }

    private void appendElement(XWPFDocument word, Element el) {
        String tag = el.tagName().toLowerCase(Locale.ROOT);
        String dataType = el.attr("data-type");

        if ("sheet-block".equals(dataType)) {
            List<SheetGrid> grids = parseSheetBlockGrids(el.attr("data"), el.attr("title"));
            if (!grids.isEmpty()) {
                for (SheetGrid grid : grids) {
                    if (grids.size() > 1) {
                        addHeading(word, grid.name(), 3);
                    }
                    addGridTable(word, grid.rows());
                }
            } else {
                addMutedNote(word, "[电子表格：" + fallbackTitle(el.attr("title"), "未命名") + "]");
            }
            return;
        }
        if ("mindmap-block".equals(dataType)) {
            addMutedNote(word, "[思维导图：" + fallbackTitle(el.attr("title"), "未命名") + "]");
            return;
        }
        if ("flowchart-block".equals(dataType)) {
            addMutedNote(word, "[流程图：" + fallbackTitle(el.attr("title"), "未命名") + "]");
            return;
        }

        switch (tag) {
            case "h1" -> addHeadingElement(word, el, 1);
            case "h2" -> addHeadingElement(word, el, 2);
            case "h3" -> addHeadingElement(word, el, 3);
            case "h4", "h5", "h6" -> addHeadingElement(word, el, 4);
            case "p" -> {
                if (el.text().isBlank() && el.select("img").isEmpty()) return;
                XWPFParagraph p = word.createParagraph();
                p.setSpacingAfter(140);
                appendInline(p, el, InlineStyle.NORMAL);
            }
            case "blockquote" -> {
                XWPFParagraph p = word.createParagraph();
                p.setIndentationLeft(420);
                p.setBorderLeft(Borders.SINGLE);
                p.setSpacingBefore(100);
                p.setSpacingAfter(140);
                appendInline(p, el, InlineStyle.QUOTE);
            }
            case "pre" -> {
                String code = el.text();
                String[] lines = code.replace("\r\n", "\n").split("\n", -1);
                XWPFParagraph p = word.createParagraph();
                p.setIndentationLeft(240);
                p.setSpacingBefore(100);
                p.setSpacingAfter(140);
                p.setBorderLeft(Borders.SINGLE);
                for (int i = 0; i < lines.length; i++) {
                    XWPFRun r = p.createRun();
                    r.setFontFamily("Consolas");
                    r.setFontSize(9);
                    r.setColor("334155");
                    r.setText(lines[i]);
                    if (i < lines.length - 1) r.addBreak();
                }
            }
            case "ul", "ol" -> {
                boolean ordered = "ol".equals(tag);
                int idx = 1;
                for (Element li : el.children()) {
                    if (!"li".equalsIgnoreCase(li.tagName())) continue;
                    XWPFParagraph p = word.createParagraph();
                    p.setIndentationLeft(420);
                    p.setSpacingAfter(80);
                    XWPFRun bullet = p.createRun();
                    bullet.setFontFamily("Microsoft YaHei");
                    bullet.setFontSize(11);
                    bullet.setColor("4E5969");
                    Element checkbox = li.selectFirst("input[type=checkbox]");
                    if (checkbox != null) {
                        bullet.setText(checkbox.hasAttr("checked") ? "☑ " : "☐ ");
                    } else {
                        bullet.setText(ordered ? (idx++ + ". ") : "• ");
                    }
                    appendInline(p, li, InlineStyle.NORMAL);
                }
            }
            case "table" -> addHtmlTable(word, el);
            case "hr" -> {
                XWPFParagraph p = word.createParagraph();
                p.setBorderBottom(Borders.SINGLE);
                p.setSpacingBefore(100);
                p.setSpacingAfter(100);
            }
            case "img" -> {
                XWPFParagraph p = word.createParagraph();
                p.setAlignment(ParagraphAlignment.CENTER);
                p.setSpacingAfter(140);
                embedImage(p, el.attr("src"), el.attr("alt"));
            }
            case "div", "section", "article", "figure" -> appendChildren(word, el);
            case "figcaption" -> addMutedNote(word, el.text());
            default -> {
                if (!el.text().isBlank() || !el.select("img").isEmpty()) {
                    XWPFParagraph p = word.createParagraph();
                    p.setSpacingAfter(120);
                    appendInline(p, el, InlineStyle.NORMAL);
                }
            }
        }
    }

    private void addHeading(XWPFDocument word, String text, int level) {
        XWPFParagraph p = word.createParagraph();
        p.setSpacingBefore(level == 1 ? 260 : 200);
        p.setSpacingAfter(120);
        XWPFRun r = p.createRun();
        r.setFontFamily("Microsoft YaHei");
        r.setBold(true);
        r.setFontSize(switch (level) {
            case 1 -> 16;
            case 2 -> 14;
            case 3 -> 12;
            default -> 11;
        });
        r.setColor("1D2129");
        r.setText(text);
    }

    private void addHeadingElement(XWPFDocument word, Element el, int level) {
        XWPFParagraph p = word.createParagraph();
        p.setSpacingBefore(level == 1 ? 260 : 200);
        p.setSpacingAfter(120);
        int size = switch (level) {
            case 1 -> 16;
            case 2 -> 14;
            case 3 -> 12;
            default -> 11;
        };
        appendInline(p, el, new InlineStyle(true, false, false, false, false, size, "1D2129"));
    }

    private void addMutedNote(XWPFDocument word, String text) {
        if (text == null || text.isBlank()) return;
        XWPFParagraph p = word.createParagraph();
        p.setSpacingAfter(120);
        XWPFRun r = p.createRun();
        r.setFontFamily("Microsoft YaHei");
        r.setFontSize(10);
        r.setColor("86909C");
        r.setText(text.trim());
    }

    private record InlineStyle(boolean bold, boolean italic, boolean strike, boolean underline,
                               boolean code, int fontSize, String colorHex) {
        static final InlineStyle NORMAL = new InlineStyle(false, false, false, false, false, 11, "1D2129");
        static final InlineStyle QUOTE = new InlineStyle(false, true, false, false, false, 10, "4E5969");
    }

    private void appendInline(XWPFParagraph p, Element parent, InlineStyle style) {
        for (Node child : parent.childNodes()) {
            if (child instanceof TextNode tn) {
                String txt = tn.getWholeText();
                if (txt.isEmpty()) continue;
                XWPFRun r = p.createRun();
                applyStyle(r, style);
                r.setText(txt);
            } else if (child instanceof Element el) {
                String tag = el.tagName().toLowerCase(Locale.ROOT);
                switch (tag) {
                    case "br" -> p.createRun().addBreak();
                    case "img" -> embedImage(p, el.attr("src"), el.attr("alt"));
                    case "input" -> { /* 已在列表项前缀处理 */ }
                    case "strong", "b" -> appendInline(p, el,
                            new InlineStyle(true, style.italic, style.strike, style.underline, style.code, style.fontSize, style.colorHex));
                    case "em", "i" -> appendInline(p, el,
                            new InlineStyle(style.bold, true, style.strike, style.underline, style.code, style.fontSize, style.colorHex));
                    case "s", "del" -> appendInline(p, el,
                            new InlineStyle(style.bold, style.italic, true, style.underline, style.code, style.fontSize, style.colorHex));
                    case "u" -> appendInline(p, el,
                            new InlineStyle(style.bold, style.italic, style.strike, true, style.code, style.fontSize, style.colorHex));
                    case "code" -> appendInline(p, el,
                            new InlineStyle(style.bold, style.italic, style.strike, style.underline, true, Math.max(9, style.fontSize - 1), "B42318"));
                    case "a" -> {
                        InlineStyle linkStyle = new InlineStyle(style.bold, style.italic, style.strike, true, style.code, style.fontSize, "165DFF");
                        appendInline(p, el, linkStyle);
                        String href = el.attr("href").trim();
                        if (!href.isEmpty() && !href.equals(el.text().trim()) && (href.startsWith("http://") || href.startsWith("https://"))) {
                            XWPFRun urlRun = p.createRun();
                            urlRun.setFontFamily("Microsoft YaHei");
                            urlRun.setFontSize(9);
                            urlRun.setColor("86909C");
                            urlRun.setText(" (" + href + ")");
                        }
                    }
                    default -> {
                        String hex = extractColorHex(el.attr("style"));
                        InlineStyle next = hex == null ? style
                                : new InlineStyle(style.bold, style.italic, style.strike, style.underline, style.code, style.fontSize, hex);
                        appendInline(p, el, next);
                    }
                }
            }
        }
    }

    private static void applyStyle(XWPFRun r, InlineStyle s) {
        r.setFontFamily(s.code ? "Consolas" : "Microsoft YaHei");
        r.setFontSize(s.fontSize);
        r.setBold(s.bold);
        r.setItalic(s.italic);
        r.setStrikeThrough(s.strike);
        if (s.underline) r.setUnderline(org.apache.poi.xwpf.usermodel.UnderlinePatterns.SINGLE);
        if (s.colorHex != null && !s.colorHex.isEmpty()) r.setColor(s.colorHex);
    }

    private void addHtmlTable(XWPFDocument word, Element tableEl) {
        List<List<String>> rows = new ArrayList<>();
        int maxCols = 0;
        for (Element tr : tableEl.select("tr")) {
            List<String> cells = new ArrayList<>();
            for (Element td : tr.children()) {
                if (!"td".equalsIgnoreCase(td.tagName()) && !"th".equalsIgnoreCase(td.tagName())) continue;
                cells.add(td.text().trim());
            }
            if (!cells.isEmpty()) {
                maxCols = Math.max(maxCols, cells.size());
                rows.add(cells);
            }
        }
        if (rows.isEmpty() || maxCols == 0) return;
        addGridTable(word, rows);
    }

    private void addGridTable(XWPFDocument word, List<List<String>> rows) {
        int maxCols = 0;
        for (List<String> r : rows) maxCols = Math.max(maxCols, r.size());
        if (rows.isEmpty() || maxCols == 0) return;
        XWPFTable table = word.createTable(rows.size(), maxCols);
        // N188：POI createTable 生成的 tblGrid 只有 1 个 gridCol（且不写列宽），
        // python-docx 等严格解析器按 tblGrid 列数推断会报错；这里补齐 maxCols 个 gridCol 与列宽。
        org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl ctTbl = table.getCTTbl();
        org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblGrid tblGrid =
                ctTbl.getTblGrid() != null ? ctTbl.getTblGrid() : ctTbl.addNewTblGrid();
        while (tblGrid.sizeOfGridColArray() > 0) tblGrid.removeGridCol(0);
        int colWidth = Math.max(600, 9000 / maxCols);
        for (int i = 0; i < maxCols; i++) {
            tblGrid.addNewGridCol().setW(java.math.BigInteger.valueOf(colWidth));
        }
        org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr tblPr =
                ctTbl.getTblPr() != null ? ctTbl.getTblPr() : ctTbl.addNewTblPr();
        org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth tblW =
                tblPr.getTblW() != null ? tblPr.getTblW() : tblPr.addNewTblW();
        tblW.setType(org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.DXA);
        tblW.setW(java.math.BigInteger.valueOf(colWidth * maxCols));
        for (int r = 0; r < rows.size(); r++) {
            XWPFTableRow row = table.getRow(r);
            List<String> data = rows.get(r);
            for (int c = 0; c < maxCols; c++) {
                XWPFTableCell cell = row.getCell(c);
                org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr tcPr =
                        cell.getCTTc().getTcPr() != null ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
                org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth tcW =
                        tcPr.getTcW() != null ? tcPr.getTcW() : tcPr.addNewTcW();
                tcW.setType(org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.DXA);
                tcW.setW(java.math.BigInteger.valueOf(colWidth));
                if (r == 0) cell.setColor("F2F3F5");
                XWPFParagraph cp = cell.getParagraphs().isEmpty() ? cell.addParagraph() : cell.getParagraphs().get(0);
                cp.setSpacingAfter(40);
                XWPFRun cr = cp.createRun();
                cr.setFontFamily("Microsoft YaHei");
                cr.setFontSize(10);
                if (r == 0) cr.setBold(true);
                cr.setColor("1D2129");
                cr.setText(c < data.size() ? data.get(c) : "");
            }
        }
        // 表后留白段落
        word.createParagraph().setSpacingAfter(80);
    }

    private void embedImage(XWPFParagraph p, String src, String alt) {
        if (src == null || src.isBlank()) return;
        byte[] imgBytes = null;
        int poiType = org.apache.poi.common.usermodel.PictureType.PNG.ooxmlId;
        String fileName = "image.png";
        try {
            if (src.startsWith("/uploads/")) {
                String rel = src.substring("/uploads/".length());
                Path resolved = uploadRoot.resolve(rel).normalize();
                if (resolved.startsWith(uploadRoot) && Files.isRegularFile(resolved)) {
                    imgBytes = Files.readAllBytes(resolved);
                    fileName = resolved.getFileName().toString();
                    poiType = poiPictureType(fileName);
                }
            } else if (src.startsWith("data:image/")) {
                int comma = src.indexOf(',');
                if (comma > 0 && src.substring(0, comma).contains(";base64")) {
                    String mime = src.substring(11, src.indexOf(';', 11)).toLowerCase(Locale.ROOT);
                    if (!"svg+xml".equals(mime)) {
                        imgBytes = Base64.getDecoder().decode(src.substring(comma + 1));
                        poiType = poiPictureType("img." + mime);
                        fileName = "image." + ("jpeg".equals(mime) ? "jpg" : mime);
                    }
                }
            }
            if (imgBytes == null || imgBytes.length == 0 || imgBytes.length > 10 * 1024 * 1024) {
                if (alt != null && !alt.isBlank()) {
                    XWPFRun r = p.createRun();
                    r.setFontSize(10);
                    r.setColor("86909C");
                    r.setText("[图片：" + alt + "]");
                }
                return;
            }
            int widthPt = 420;
            int heightPt = 260;
            BufferedImage bi = ImageIO.read(new ByteArrayInputStream(imgBytes));
            if (bi != null && bi.getWidth() > 0 && bi.getHeight() > 0) {
                double maxW = 440.0;
                double w = bi.getWidth() * 0.75; // 96dpi px → pt
                double h = bi.getHeight() * 0.75;
                if (w > maxW) {
                    double scale = maxW / w;
                    w = maxW;
                    h = h * scale;
                }
                widthPt = (int) Math.max(40, Math.round(w));
                heightPt = (int) Math.max(30, Math.round(h));
            }
            XWPFRun run = p.createRun();
            run.addPicture(new ByteArrayInputStream(imgBytes), poiType, fileName,
                    Units.toEMU(widthPt), Units.toEMU(heightPt));
        } catch (Exception e) {
            log.debug("Word 导出跳过无法嵌入的图片 {}: {}", src, e.getMessage());
        }
    }

    private static int poiPictureType(String name) {
        String l = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return org.apache.poi.common.usermodel.PictureType.JPEG.ooxmlId;
        if (l.endsWith(".gif")) return org.apache.poi.common.usermodel.PictureType.GIF.ooxmlId;
        if (l.endsWith(".bmp")) return org.apache.poi.common.usermodel.PictureType.BMP.ooxmlId;
        return org.apache.poi.common.usermodel.PictureType.PNG.ooxmlId;
    }

    // ==================== 导出 Excel / WPS 表格（.xlsx） ====================

    public byte[] exportXlsx(SharedDocument doc) {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {

            CellStyle headStyle = buildHeaderStyle(wb);
            CellStyle bodyStyle = buildBodyStyle(wb);

            String html = effectiveHtml(doc);
            Document dom = Jsoup.parseBodyFragment(html);

            List<SheetGrid> grids = new ArrayList<>();
            // 1) 优先提取电子表格图块（sheet-block）
            for (Element sb : dom.select("[data-type=sheet-block]")) {
                grids.addAll(parseSheetBlockGrids(sb.attr("data"), sb.attr("title")));
            }
            // 2) 其次提取 HTML <table>
            if (grids.isEmpty()) {
                int tableIdx = 1;
                for (Element tbl : dom.select("table")) {
                    List<List<String>> rows = new ArrayList<>();
                    for (Element tr : tbl.select("tr")) {
                        List<String> line = new ArrayList<>();
                        for (Element td : tr.children()) {
                            if (!"td".equalsIgnoreCase(td.tagName()) && !"th".equalsIgnoreCase(td.tagName())) continue;
                            line.add(td.text().trim());
                        }
                        if (!line.isEmpty()) rows.add(line);
                    }
                    if (!rows.isEmpty()) {
                        Element prev = tbl.previousElementSibling();
                        String h2Name = (prev != null && "h2".equalsIgnoreCase(prev.tagName())) ? prev.text().trim() : "";
                        grids.add(new SheetGrid(!h2Name.isEmpty() ? h2Name : (tableIdx == 1 ? "表格数据" : ("表格" + tableIdx)), rows));
                        tableIdx++;
                    }
                }
                // 表格导入截断提示一并写回首个工作表末尾，避免导回 xlsx 后提示丢失
                List<String> importNotes = new ArrayList<>();
                for (Element p : dom.body().select("p")) {
                    String t = p.text().trim();
                    if (t.startsWith("【导入提示】")) importNotes.add(t);
                }
                if (!importNotes.isEmpty() && !grids.isEmpty()) {
                    List<List<String>> withNotes = new ArrayList<>(grids.get(0).rows());
                    withNotes.add(List.of(""));
                    for (String note : importNotes) withNotes.add(List.of(note));
                    grids.set(0, new SheetGrid(grids.get(0).name(), withNotes));
                }
            }
            // 3) 若既无电子表格块也无 HTML 表格，则按段落导出为单列表
            if (grids.isEmpty()) {
                List<List<String>> rows = new ArrayList<>();
                rows.add(List.of(doc.getTitle() == null || doc.getTitle().isBlank() ? "文档内容" : doc.getTitle().trim()));
                for (Element el : dom.body().children()) {
                    String t = el.text().trim();
                    if (!t.isEmpty()) rows.add(List.of(t));
                }
                if (rows.size() == 1 && !dom.body().text().isBlank()) {
                    rows.add(List.of(dom.body().text().trim()));
                }
                grids.add(new SheetGrid("文档内容", rows));
            }

            Set<String> usedNames = new HashSet<>();
            for (SheetGrid grid : grids) {
                String sheetName = uniqueSheetName(grid.name(), usedNames);
                Sheet sheet = wb.createSheet(sheetName);
                int maxCols = 1;
                for (List<String> r : grid.rows()) maxCols = Math.max(maxCols, r.size());
                int[] colWidths = new int[maxCols];
                Arrays.fill(colWidths, 12);

                for (int ri = 0; ri < grid.rows().size(); ri++) {
                    Row row = sheet.createRow(ri);
                    List<String> line = grid.rows().get(ri);
                    for (int ci = 0; ci < maxCols; ci++) {
                        String val = ci < line.size() ? line.get(ci) : "";
                        Cell cell = row.createCell(ci);
                        cell.setCellValue(val);
                        cell.setCellStyle(ri == 0 ? headStyle : bodyStyle);
                        int est = Math.min(48, Math.max(12, displayWidth(val) + 4));
                        if (est > colWidths[ci]) colWidths[ci] = est;
                    }
                }
                for (int ci = 0; ci < maxCols; ci++) {
                    sheet.setColumnWidth(ci, colWidths[ci] * 256);
                }
                if (grid.rows().size() > 1) {
                    sheet.createFreezePane(0, 1);
                }
            }

            wb.write(bos);
            return bos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("导出 Excel 表格失败：" + e.getMessage(), e);
        }
    }

    private CellStyle buildHeaderStyle(XSSFWorkbook wb) {
        CellStyle st = wb.createCellStyle();
        Font font = wb.createFont();
        font.setFontName("Microsoft YaHei");
        font.setBold(true);
        font.setFontHeightInPoints((short) 11);
        st.setFont(font);
        st.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
        st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        st.setVerticalAlignment(VerticalAlignment.CENTER);
        st.setBorderBottom(BorderStyle.THIN);
        st.setBorderTop(BorderStyle.THIN);
        st.setBorderLeft(BorderStyle.THIN);
        st.setBorderRight(BorderStyle.THIN);
        st.setWrapText(true);
        return st;
    }

    private CellStyle buildBodyStyle(XSSFWorkbook wb) {
        CellStyle st = wb.createCellStyle();
        Font font = wb.createFont();
        font.setFontName("Microsoft YaHei");
        font.setFontHeightInPoints((short) 10);
        st.setFont(font);
        st.setVerticalAlignment(VerticalAlignment.CENTER);
        st.setBorderBottom(BorderStyle.THIN);
        st.setBorderTop(BorderStyle.THIN);
        st.setBorderLeft(BorderStyle.THIN);
        st.setBorderRight(BorderStyle.THIN);
        st.setWrapText(true);
        return st;
    }

    private record SheetGrid(String name, List<List<String>> rows) {}

    /** 解析 x-data-spreadsheet JSON 工作簿数据为二维表格数组 */
    private List<SheetGrid> parseSheetBlockGrids(String rawJson, String fallbackName) {
        List<SheetGrid> out = new ArrayList<>();
        if (rawJson == null || rawJson.isBlank()) return out;
        try {
            JsonNode root = mapper.readTree(rawJson);
            List<JsonNode> sheets = new ArrayList<>();
            if (root.isArray()) {
                root.forEach(sheets::add);
            } else if (root.has("rows")) {
                sheets.add(root);
            } else if (root.has("data") && root.get("data").isArray()) {
                root.get("data").forEach(sheets::add);
            }
            int idx = 1;
            for (JsonNode sh : sheets) {
                JsonNode rowsNode = sh.get("rows");
                if (rowsNode == null || !rowsNode.isObject()) continue;
                int maxRow = -1;
                Iterator<String> rk = rowsNode.fieldNames();
                while (rk.hasNext()) {
                    String k = rk.next();
                    if (k.matches("\\d+")) maxRow = Math.max(maxRow, Integer.parseInt(k));
                }
                if (maxRow < 0) continue;
                List<List<String>> aoa = new ArrayList<>();
                for (int r = 0; r <= Math.min(maxRow, 1999); r++) {
                    JsonNode rowObj = rowsNode.get(String.valueOf(r));
                    JsonNode cells = rowObj == null ? null : rowObj.get("cells");
                    int maxCol = -1;
                    if (cells != null && cells.isObject()) {
                        Iterator<String> ck = cells.fieldNames();
                        while (ck.hasNext()) {
                            String k = ck.next();
                            if (k.matches("\\d+")) maxCol = Math.max(maxCol, Integer.parseInt(k));
                        }
                    }
                    List<String> line = new ArrayList<>();
                    for (int c = 0; c <= Math.min(maxCol, 50); c++) {
                        JsonNode cell = cells == null ? null : cells.get(String.valueOf(c));
                        JsonNode txt = cell == null ? null : cell.get("text");
                        line.add(txt == null || txt.isNull() ? "" : txt.asText(""));
                    }
                    aoa.add(line);
                }
                while (!aoa.isEmpty() && aoa.get(aoa.size() - 1).stream().allMatch(String::isEmpty)) {
                    aoa.remove(aoa.size() - 1);
                }
                if (!aoa.isEmpty()) {
                    String name = sh.hasNonNull("name") ? sh.get("name").asText() : fallbackTitle(fallbackName, "Sheet" + idx);
                    out.add(new SheetGrid(name, aoa));
                    idx++;
                }
            }
        } catch (Exception e) {
            log.debug("解析电子表格块失败：{}", e.getMessage());
        }
        return out;
    }

    private String effectiveHtml(SharedDocument doc) {
        String content = doc.getContent() == null ? "" : doc.getContent();
        String plain = Jsoup.parseBodyFragment(content).text().trim();
        boolean hasRich = !plain.isEmpty()
                || content.contains("<img")
                || content.contains("data-type=\"sheet-block\"")
                || content.contains("<table");
        if (hasRich) return content;
        if (doc.getYjsState() != null && doc.getYjsState().length > 0) {
            try {
                String extracted = YjsTextExtractor.extract(doc.getYjsState());
                if (extracted != null && !extracted.isBlank()) {
                    StringBuilder sb = new StringBuilder();
                    for (String line : extracted.split("\n")) {
                        String t = line.trim();
                        if (!t.isEmpty()) {
                            sb.append("<p>").append(com.kb.kbplatform.security.HtmlSanitizer.escapeHtml(t)).append("</p>");
                        }
                    }
                    return sb.toString();
                }
            } catch (Exception e) {
                log.debug("导出时提取 Yjs 文本失败：{}", e.getMessage());
            }
        }
        return content;
    }

    private static String extractColorHex(String style) {
        if (style == null || style.isBlank()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:^|;)\\s*color\\s*:\\s*#([0-9a-fA-F]{6})").matcher(style);
        return m.find() ? m.group(1).toUpperCase(Locale.ROOT) : null;
    }

    private static String fallbackTitle(String s, String def) {
        return s == null || s.isBlank() ? def : s.trim();
    }

    private static String uniqueSheetName(String raw, Set<String> used) {
        String clean = (raw == null ? "Sheet" : raw.replaceAll("[\\\\/?*\\[\\]:]", "_").trim());
        if (clean.isEmpty()) clean = "Sheet";
        if (clean.length() > 28) clean = clean.substring(0, 28);
        String cand = clean;
        int n = 2;
        while (!used.add(cand.toLowerCase(Locale.ROOT))) {
            cand = clean + "_" + (n++);
        }
        return cand;
    }

    private static int displayWidth(String s) {
        if (s == null) return 0;
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            w += (s.charAt(i) > 127) ? 2 : 1;
        }
        return w;
    }
}
