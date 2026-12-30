/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.security.HtmlSanitizer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xwpf.usermodel.*;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文档导入服务：把上传的文档文件（.md/.txt/.html/.docx/.pdf）解析为 HTML，
 * 组装成「帖子」（Document）并发布。docx 内嵌图片会被提取到 kb.upload.dir，
 * 以 /uploads/... 形式写入 <img src>，经 HtmlSanitizer 净化后保留。
 *
 * 说明：本服务仅在后端解析，前端只需把文件 POST 到 /api/docs/import 即可，
 * 返回创建好的 Document（含 id），前端可直接跳转查看。
 */
@Service
public class DocumentImportService {

    private static final Logger log = LoggerFactory.getLogger(DocumentImportService.class);

    private static final Set<String> SUPPORTED =
            Set.of("md", "markdown", "txt", "text", "html", "htm", "docx", "xlsx", "xls", "wps", "et", "pdf");

    private static final Pattern HEX_COLOR = Pattern.compile("[0-9A-Fa-f]{6}");

    /** 单次导入表格的行 / 列上限（超出时在正文顶部给出明确提示，不再静默截断 — N176） */
    private static final int MAX_IMPORT_ROWS = 2000;
    private static final int MAX_IMPORT_COLS = 50;

    private final Path uploadRoot;
    private final Parser mdParser;
    private final HtmlRenderer mdRenderer;

    public DocumentImportService(@Value("${kb.upload.dir:./uploads}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
        List<?> mdExts = List.of(TablesExtension.create());
        // commonmark 扩展类型在编译期需为 Extension，这里用通配避免显式 import 冲突
        this.mdParser = Parser.builder().extensions((List) mdExts).build();
        this.mdRenderer = HtmlRenderer.builder().extensions((List) mdExts).build();
        try {
            Files.createDirectories(this.uploadRoot);
        } catch (IOException e) {
            log.warn("文档导入：创建上传目录失败 {}", e.getMessage());
        }
    }

    /** 解析上传文件为 {title, content(html)}，不落库；前端把内容填入编辑器供用户修改后再自行发布 */
    public Map<String, String> parseToDraft(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("上传文件为空");
        if (file.getSize() > 20L * 1024 * 1024) {
            throw new IllegalArgumentException("文档过大，不能超过 20MB");
        }
        String name = file.getOriginalFilename();
        String ext = extOf(name);
        if (ext == null || !SUPPORTED.contains(ext)) {
            throw new IllegalArgumentException("不支持的文档类型：" + (ext == null ? "(无扩展名)" : ext)
                    + "，支持 " + String.join(" / ", SUPPORTED));
        }
        try {
            return parseToDraft(name, file.getBytes(), java.util.function.UnaryOperator.identity());
        } catch (IOException e) {
            throw new RuntimeException("读取文档失败：" + e.getMessage(), e);
        }
    }

    /**
     * 按文件名 + 字节解析（zip 批量导入用）。
     * transform 在最终净化之前执行：相对图片地址必须先换成 /uploads/ 开头的绝对地址，
     * 否则 HtmlSanitizer 会因「无协议」把 src 剥掉，图片全裂。
     */
    public Map<String, String> parseToDraft(String filename, byte[] bytes,
                                            java.util.function.UnaryOperator<String> transform) throws IOException {
        if (bytes == null || bytes.length > 20L * 1024 * 1024) throw new IllegalArgumentException("文档过大，不能超过 20MB");
        String ext = extOf(filename);
        if (ext == null || !SUPPORTED.contains(ext)) {
            throw new IllegalArgumentException("不支持的文档类型：" + (ext == null ? "(无扩展名)" : ext));
        }
        String title = baseName(filename);
        String html = switch (ext) {
            case "md", "markdown" -> parseMarkdown(new String(bytes, StandardCharsets.UTF_8));
            case "txt", "text"    -> parseText(new String(bytes, StandardCharsets.UTF_8));
            case "html", "htm"    -> new String(bytes, StandardCharsets.UTF_8);
            case "docx"           -> parseDocx(bytes);
            case "xlsx", "xls"    -> parseSpreadsheet(bytes);
            case "wps"            -> parseWps(bytes);
            case "et"             -> parseEt(bytes);
            case "pdf"            -> parsePdf(bytes);
            default -> throw new IllegalArgumentException("不支持的类型：" + ext);
        };
        html = transform.apply(html);
        if (title.isBlank()) title = "导入的文档";
        Map<String, String> r = new HashMap<>();
        r.put("title", title);
        r.put("content", HtmlSanitizer.sanitize(html));
        return r;
    }

    // ---------------- Markdown ----------------
    private String parseMarkdown(String md) {
        Node node = mdParser.parse(md);
        return mdRenderer.render(node);
    }

    // ---------------- 纯文本 ----------------
    private String parseText(String txt) {
        StringBuilder sb = new StringBuilder();
        for (String line : txt.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            sb.append("<p>").append(escape(t)).append("</p>\n");
        }
        return sb.toString();
    }

    // ---------------- DOCX（Apache POI）----------------
    private String parseDocx(byte[] bytes) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (InputStream in = new ByteArrayInputStream(bytes);
             XWPFDocument doc = new XWPFDocument(in)) {
            for (IBodyElement el : doc.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    String h = paragraphToHtml(p, doc);
                    if (!h.isEmpty()) sb.append(h);
                } else if (el instanceof XWPFTable t) {
                    sb.append(tableToHtml(t));
                }
            }
        }
        return sb.toString();
    }

    private String paragraphToHtml(XWPFParagraph p, XWPFDocument doc) {
        StringBuilder inner = new StringBuilder();
        boolean hasText = false;
        if (p.getRuns() != null) {
            for (XWPFRun run : p.getRuns()) {
                String text = run.getText(0);
                if (text != null && !text.isEmpty()) {
                    hasText = true;
                    inner.append(applyRunStyle(escape(text), run));
                }
                try {
                    List<XWPFPicture> pics = run.getEmbeddedPictures();
                    if (pics != null) {
                        for (XWPFPicture pic : pics) {
                            String url = savePicture(pic.getPictureData());
                            if (url != null) inner.append("<img src=\"").append(url).append("\" alt=\"\"/>");
                        }
                    }
                } catch (Exception ignore) {
                    // 单张图片提取失败不影响整体导入，但留 debug 痕迹便于排查图片丢失
                    log.debug("DOCX 图片提取失败（已忽略）: {}", ignore.getMessage());
                }
            }
        }
        if (!hasText && inner.length() == 0) return ""; // 空段落不输出
        if (isListItem(p)) {
            return "<ul><li>" + inner + "</li></ul>\n";
        }
        return "<" + headingTag(p, doc) + ">" + inner + "</" + headingTag(p, doc) + ">\n";
    }

    private String tableToHtml(XWPFTable t) {
        StringBuilder sb = new StringBuilder("<table>\n<tbody>\n");
        for (XWPFTableRow row : t.getRows()) {
            sb.append("<tr>");
            for (XWPFTableCell cell : row.getTableCells()) {
                sb.append("<td>");
                StringBuilder cellHtml = new StringBuilder();
                for (XWPFParagraph cp : cell.getParagraphs()) {
                    cellHtml.append(escape(cp.getText())).append("<br/>");
                }
                sb.append(cellHtml).append("</td>");
            }
            sb.append("</tr>\n");
        }
        sb.append("</tbody>\n</table>\n");
        return sb.toString();
    }

    private String headingTag(XWPFParagraph p, XWPFDocument doc) {
        String styleId = p.getStyle();
        if (styleId != null && doc.getStyles() != null) {
            try {
                XWPFStyle style = doc.getStyles().getStyle(styleId);
                if (style != null && style.getName() != null
                        && style.getName().toLowerCase().contains("heading")) {
                    Matcher m = Pattern.compile("(\\d)").matcher(style.getName());
                    if (m.find()) {
                        int lvl = Integer.parseInt(m.group(1));
                        return "h" + Math.min(Math.max(lvl, 1), 6);
                    }
                    return "h2";
                }
            } catch (Exception ignore) {
                // 样式解析失败则按普通段落处理
                log.debug("导入容错跳过: {}", ignore.getMessage());
            }
        }
        return "p";
    }

    private boolean isListItem(XWPFParagraph p) {
        try {
            var ppr = p.getCTP().getPPr();
            return ppr != null && ppr.getNumPr() != null;
        } catch (Exception e) {
            return false;
        }
    }

    private String applyRunStyle(String text, XWPFRun run) {
        String s = text;
        try {
            String color = run.getColor();
            if (color != null && HEX_COLOR.matcher(color).matches()) {
                s = "<span style=\"color:#" + color + "\">" + s + "</span>";
            }
        } catch (Exception ignore) {
            log.debug("导入容错跳过: {}", ignore.getMessage());
        }
        try {
            if (run.isStrikeThrough()) s = "<s>" + s + "</s>";
        } catch (Exception ignore) {
            log.debug("导入容错跳过: {}", ignore.getMessage());
        }
        try {
            if (run.isItalic()) s = "<em>" + s + "</em>";
        } catch (Exception ignore) {
            log.debug("导入容错跳过: {}", ignore.getMessage());
        }
        try {
            if (run.isBold()) s = "<strong>" + s + "</strong>";
        } catch (Exception ignore) {
            log.debug("导入容错跳过: {}", ignore.getMessage());
        }
        return s;
    }

    /** 提取 docx 内嵌图片到上传目录，返回 /uploads/... 可访问 URL（失败返回 null） */
    private static final Set<String> IMG_EXT =
            Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp");

    private String savePicture(XWPFPictureData data) {
        if (data == null) return null;
        try {
            byte[] bytes = data.getData();
            if (bytes == null || bytes.length == 0) return null;
            // 仅允许已知图片扩展名：docx 内嵌文件名可能携带 ../ 或异常后缀，
            // 若不过滤会造成路径穿越或把非图片二进制落盘到 /uploads
            String ext = data.suggestFileExtension();
            if (ext == null) ext = "png";
            ext = ext.toLowerCase().replaceAll("[^a-z0-9]", "");
            if (!IMG_EXT.contains(ext)) return null;
            LocalDate d = LocalDate.now();
            Path dateDir = uploadRoot.resolve(String.format("%d/%02d/%02d",
                    d.getYear(), d.getMonthValue(), d.getDayOfMonth()));
            Files.createDirectories(dateDir);
            String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
            Files.write(dateDir.resolve(name), bytes);
            return String.format("/uploads/%d/%02d/%02d/%s",
                    d.getYear(), d.getMonthValue(), d.getDayOfMonth(), name);
        } catch (Exception e) {
            log.warn("提取 docx 图片失败：{}", e.getMessage());
            return null;
        }
    }

    // ---------------- Excel / WPS 表格（.xlsx / .xls / .et）----------------

    /**
     * 单元格显示值：公式单元格优先取公式计算结果（N186：原先 formatCellValue(cell) 不带 evaluator，
     * 对公式只回公式文本或空串，导致「公式变纯文本、计算值丢失」）；求值异常时回退缓存计算值。
     */
    private static String cellDisplayText(Cell cell, DataFormatter formatter,
                                          org.apache.poi.ss.usermodel.FormulaEvaluator evaluator) {
        if (cell == null) return "";
        if (cell.getCellType() == org.apache.poi.ss.usermodel.CellType.FORMULA) {
            try {
                String v = formatter.formatCellValue(cell, evaluator).trim();
                if (!v.isEmpty()) return v;
            } catch (Exception ignored) { /* 回退缓存值 */ }
            try {
                org.apache.poi.ss.usermodel.CellType cached = cell.getCachedFormulaResultType();
                switch (cached) {
                    case NUMERIC:
                        return java.math.BigDecimal.valueOf(cell.getNumericCellValue())
                                .stripTrailingZeros().toPlainString();
                    case STRING:
                        return cell.getStringCellValue() == null ? "" : cell.getStringCellValue().trim();
                    case BOOLEAN:
                        return String.valueOf(cell.getBooleanCellValue());
                    default:
                        return "";
                }
            } catch (Exception ignored) { /* 落到公式文本 */ }
        }
        return formatter.formatCellValue(cell).trim();
    }

    private String parseSpreadsheet(byte[] bytes) throws IOException {
        StringBuilder sb = new StringBuilder();
        StringBuilder notes = new StringBuilder();
        DataFormatter formatter = new DataFormatter(Locale.CHINA);
        try (InputStream in = new ByteArrayInputStream(bytes);
             Workbook wb = WorkbookFactory.create(in)) {
            // 公式计算求值器：xlsx 公式单元格导入时取计算结果，避免降级为公式纯文本、计算值丢失（N186）
            org.apache.poi.ss.usermodel.FormulaEvaluator formulaEvaluator = wb.getCreationHelper().createFormulaEvaluator();
            int sheetCount = wb.getNumberOfSheets();
            for (int si = 0; si < sheetCount; si++) {
                Sheet sheet = wb.getSheetAt(si);
                if (sheet == null) continue;
                int rawLastRow = sheet.getLastRowNum();
                int lastRow = Math.min(rawLastRow, MAX_IMPORT_ROWS - 1);
                if (lastRow < 0) continue;
                boolean rowTruncated = rawLastRow >= MAX_IMPORT_ROWS;
                boolean colTruncated = false;
                List<List<String>> rows = new ArrayList<>();
                int maxCol = 0;
                for (int r = sheet.getFirstRowNum(); r <= lastRow; r++) {
                    Row row = sheet.getRow(r);
                    if (row == null) continue;
                    int rawLastCell = Math.max(row.getLastCellNum(), (short) 0);
                    if (!colTruncated && rawLastCell > MAX_IMPORT_COLS) {
                        // 格式刷到右侧的空单元格不算截断：超出列区间有非空内容才提示
                        for (int c = MAX_IMPORT_COLS; c < Math.min(rawLastCell, 16384); c++) {
                            Cell extra = row.getCell(c);
                            if (extra != null && !formatter.formatCellValue(extra).trim().isEmpty()) {
                                colTruncated = true;
                                break;
                            }
                        }
                    }
                    int lastCell = Math.min(rawLastCell, MAX_IMPORT_COLS);
                    List<String> line = new ArrayList<>(lastCell);
                    boolean nonEmpty = false;
                    for (int c = 0; c < lastCell; c++) {
                        Cell cell = row.getCell(c);
                        String val = cellDisplayText(cell, formatter, formulaEvaluator);
                        if (!val.isEmpty()) nonEmpty = true;
                        line.add(val);
                    }
                    if (!nonEmpty) continue;
                    while (!line.isEmpty() && line.get(line.size() - 1).isEmpty()) {
                        line.remove(line.size() - 1);
                    }
                    maxCol = Math.max(maxCol, line.size());
                    rows.add(line);
                }
                if (rows.isEmpty() || maxCol == 0) continue;
                if (sheetCount > 1 && sheet.getSheetName() != null && !sheet.getSheetName().isBlank()) {
                    sb.append("<h2>").append(escape(sheet.getSheetName())).append("</h2>\n");
                }
                sb.append("<table data-sheet-import=\"1\">\n<thead>\n<tr>");
                List<String> head = rows.get(0);
                for (int c = 0; c < maxCol; c++) {
                    sb.append("<th>").append(escape(c < head.size() ? head.get(c) : "")).append("</th>");
                }
                sb.append("</tr>\n</thead>\n<tbody>\n");
                for (int ri = 1; ri < rows.size(); ri++) {
                    List<String> line = rows.get(ri);
                    sb.append("<tr>");
                    for (int c = 0; c < maxCol; c++) {
                        String val = c < line.size() ? line.get(c) : "";
                        sb.append("<td>").append(escape(val).replace("\n", "<br/>")).append("</td>");
                    }
                    sb.append("</tr>\n");
                }
                sb.append("</tbody>\n</table>\n");
                if (rowTruncated || colTruncated) {
                    String sname = sheet.getSheetName();
                    String sheetLabel = (sname == null || sname.isBlank())
                            ? ("第 " + (si + 1) + " 个工作表") : ("「" + escape(sname) + "」");
                    if (rowTruncated) {
                        long totalRows = Math.max(0L, (long) rawLastRow - (long) sheet.getFirstRowNum() + 1L);
                        int importedRows = rows.size();
                        notes.append("<p><strong>【导入提示】</strong>工作表").append(sheetLabel)
                                .append("原表约 ").append(totalRows).append(" 行，超过单次导入上限 ")
                                .append(MAX_IMPORT_ROWS).append(" 行，已导入 ").append(importedRows)
                                .append(" 个非空行；请拆分文件后分批导入。</p>\n");
                        log.warn("表格导入截断：工作表 {} 原表约 {} 行，已导入 {} 个非空行", sname, totalRows, importedRows);
                    }
                    if (colTruncated) {
                        notes.append("<p><strong>【导入提示】</strong>工作表").append(sheetLabel)
                                .append("列数超过单次导入上限 ").append(MAX_IMPORT_COLS)
                                .append(" 列，已仅导入前 ").append(MAX_IMPORT_COLS).append(" 列。</p>\n");
                    }
                }
            }
        }
        if (notes.length() > 0) sb.insert(0, notes);
        return sb.length() == 0 ? "<p>（空表格）</p>" : sb.toString();
    }

    /** WPS 文字（.wps）：新版 OOXML 容器按 docx 解析，旧版专有二进制给清晰指引 */
    private String parseWps(byte[] bytes) throws IOException {
        if (bytes.length >= 2 && bytes[0] == 'P' && bytes[1] == 'K') {
            try {
                return parseDocx(bytes);
            } catch (Exception e) {
                throw new IllegalArgumentException("无法直接解析此 WPS 文件，请在 WPS 中「另存为 .docx」后再导入");
            }
        }
        throw new IllegalArgumentException("暂不支持旧版二进制 .wps 格式，请在 WPS 中「另存为 .docx」后再导入");
    }

    /** WPS 表格（.et）：尝试用 POI 识别（支持新版 OOXML 与兼容 XLS），否则提示另存为 .xlsx */
    private String parseEt(byte[] bytes) throws IOException {
        try {
            return parseSpreadsheet(bytes);
        } catch (Exception e) {
            throw new IllegalArgumentException("无法直接解析此 WPS 表格文件，请在 WPS 表格中「另存为 .xlsx」后再导入");
        }
    }

    // ---------------- PDF（Apache PDFBox）----------------
    private String parsePdf(byte[] bytes) throws IOException {
        StringBuilder sb = new StringBuilder();
        // PDFBox 3.0 起 PDDocument.load(InputStream/byte[]) 已移除，改用 Loader.loadPDF(...)
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(doc);
            for (String line : text.split("\\r?\\n")) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                sb.append("<p>").append(escape(t)).append("</p>\n");
            }
        }
        return sb.toString();
    }

    // ---------------- 工具 ----------------
    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String extOf(String fn) {
        if (fn == null) return null;
        int i = fn.lastIndexOf('.');
        if (i < 0 || i == fn.length() - 1) return null;
        return fn.substring(i + 1).toLowerCase();
    }

    private static String baseName(String fn) {
        if (fn == null) return "";
        int i = fn.lastIndexOf('.');
        return (i < 0 ? fn : fn.substring(0, i)).trim();
    }
}
