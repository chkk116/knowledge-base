/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.security;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

/**
 * 富文本（文档正文 / 评论）XSS 净化工具。
 * 采用 jsoup 白名单，仅放行常见排版标签与必要属性，避免存储型 XSS。
 */
public final class HtmlSanitizer {

    private HtmlSanitizer() {}

    // 注意：jsoup 1.18 的 preserveRelativeLinks 只控制“是否改写为绝对地址”，并不会真正保留
    // 相对链接——当 clean 时不传 baseUri，相对路径（如 /uploads/...）会因“无协议”被删除（标签保留、src 被剥离）。
    // 因此这里用匿名子类覆写 isSafeAttribute，对本系统上传的相对路径 /uploads/ 开头的 img.src 强制放行。
    private static final Safelist WHITELIST = new Safelist(Safelist.relaxed()) {
        @Override
        public boolean isSafeAttribute(String tagName, Element el, Attribute attr) {
            String key = attr.getKey();
            String val = attr.getValue();
            if (val == null) return super.isSafeAttribute(tagName, el, attr);
            // 放行本站上传的图片 / 站内表情包相对路径，避免被净化剥离导致裂图；
            // audio（语音条）的 src 同样是 /uploads/ 相对路径，一并放行
            // img / audio / video / source 的 src 都可能是本站上传的相对路径，一并放行
            if (("img".equals(tagName) || "audio".equals(tagName) || "video".equals(tagName) || "source".equals(tagName))
                    && ("src".equals(key) || ("video".equals(tagName) && "poster".equals(key)))
                    && (val.startsWith("/uploads/") || val.startsWith("/emojis/"))) {
                return true;
            }
            // 限制 data: 协议仅允许图片类型，杜绝 data:image/svg+xml 等可含脚本的向量
            if ("img".equals(tagName) && "src".equals(key) && val.startsWith("data:")) {
                return val.matches("^data:image/(png|jpe?g|gif|webp|bmp);base64,.*");
            }
            // 放行站内相对链接（如 /post/123、/#anchor），避免文章内跳转失效；
            // 注意禁止协议相对地址（//evil.com）——否则会被浏览器当作 https://evil.com 用于钓鱼/跳转
            // 反斜杠必须排除：浏览器会把 /\evil.com 归一化成 //evil.com 当协议相对地址跳转，
            // 单看「以 / 开头且不是 //」拦不住，等于给钓鱼链接留了口子。
            if ("a".equals(tagName) && "href".equals(key) && val.indexOf('\\') < 0
                    && ((val.startsWith("/") && !val.startsWith("//")) || val.startsWith("#"))) {
                return true;
            }
            return super.isSafeAttribute(tagName, el, attr);
        }
    }
            .addAttributes("span", "style")
            .addAttributes("p", "style")
            // wangEditor 输出：删除线 <s>、分割线 <hr>、高亮 <mark>、待办 div[data-w-e-type=todo] > disabled checkbox
            // input 仅在 sanitize() 后处理里保留「type=checkbox 且 disabled」的待办复选框，其余一律移除
            .addTags("s", "del", "mark", "hr", "input", "label")
            // 图块节点（思维导图/流程图/电子表格）以 <div data-type="xxx-block" data="..." locked="" title="..."> 存储：
            // 放行这四个属性，否则种子/快照会被剥成 <div></div>（块丢失、前端无法识别专属文档）。
            // 属性值是纯字符串（JSON/枚举），无脚本执行面。
            .addAttributes("div", "style", "data-type", "data", "locked", "title", "data-w-e-type")
            // TipTap 待办清单：ul[data-type=taskList] > li[data-type=taskItem][data-checked=true|false] > label > input[type=checkbox]
            .addAttributes("ul", "data-type")
            .addAttributes("li", "data-type", "data-checked")
            .addAttributes("input", "type", "disabled", "checked")
            // 表格导入产物标记：供 Office 导出 auto 区分单表 Excel 与单表 Word，纯布尔值无脚本面
            .addAttributes("table", "data-sheet-import")
            .addAttributes("a", "target", "rel")
            .addAttributes("img", "style", "class", "width", "height", "loading", "decoding")
            // 语音条 <audio controls src>：src 相对路径经上方覆写放行，其余按协议白名单
            .addTags("audio")
            .addAttributes("audio", "src", "controls", "style", "preload")
            .addProtocols("audio", "src", "http", "https")
            // 视频 <video controls src poster>：科普/培训文档会插入讲解视频。
            // src 为本站 /uploads 相对路径时由上方覆写放行；poster 走 http(s) 协议白名单。
            .addTags("video")
            .addTags("source")
            // 图注：媒体配图的语义化容器（纯排版，无脚本面）
            .addTags("figure", "figcaption")
            .addAttributes("figure", "style")
            .addAttributes("figcaption", "style")
            .addAttributes("video", "src", "controls", "style", "preload", "poster", "width", "height", "muted", "loop")
            .addAttributes("source", "src", "type")
            .addProtocols("video", "src", "http", "https")
            .addProtocols("video", "poster", "http", "https")
            .addProtocols("img", "src", "data", "http", "https")  // 允许 data:/http(s): 以及经上方覆写放行的 /uploads 相对路径
            .preserveRelativeLinks(true);

    /** 仅保留无害的排版类 style 属性，剔除 position/z-index/background-url 等可造成点击劫持或追踪信标的 CSS */
    private static final java.util.Set<String> SAFE_STYLE_PROPS = java.util.Set.of(
            "color", "background-color", "font-size", "font-weight", "font-style", "font-family",
            "text-align", "text-decoration", "line-height", "letter-spacing", "text-indent",
            "vertical-align", "white-space", "word-break", "text-transform", "list-style-type");

    private static String safeStyle(String style) {
        if (style == null || style.isBlank()) return "";
        String lower = style.toLowerCase();
        if (lower.contains("url(") || lower.contains("expression(")) return ""; // 整体含 url()/expression 直接作废
        StringBuilder sb = new StringBuilder();
        for (String decl : style.split(";")) {
            int idx = decl.indexOf(':');
            if (idx <= 0) continue;
            String prop = decl.substring(0, idx).trim().toLowerCase();
            String val = decl.substring(idx + 1).trim();
            if (!SAFE_STYLE_PROPS.contains(prop)) continue;
            if (val.contains("<") || val.contains(">")) continue;
            sb.append(prop).append(":").append(val).append(";");
        }
        return sb.toString();
    }

    /** 净化富文本 HTML，去除危险标签/属性；收紧 style、外链强制 noopener、正文图片注入懒加载 */
    public static String sanitize(String html) {
        if (html == null) return "";
        String clean = Jsoup.clean(html, WHITELIST);
        org.jsoup.nodes.Document doc = Jsoup.parse(clean);
        // TipTap 待办列表属性严格收敛：仅允许 ul[data-type=taskList]、li[data-type=taskItem][data-checked=true|false]
        doc.select("ul[data-type]").forEach(el -> {
            if (!"taskList".equals(el.attr("data-type"))) el.removeAttr("data-type");
        });
        doc.select("li[data-type]").forEach(el -> {
            if (!"taskItem".equals(el.attr("data-type"))) el.removeAttr("data-type");
        });
        doc.select("li[data-checked]").forEach(el -> {
            String v = el.attr("data-checked");
            if (!"true".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v)) {
                el.removeAttr("data-checked");
            } else {
                el.attr("data-checked", v.toLowerCase());
            }
        });
        // 待办复选框严格收敛：保留 wangEditor 的 disabled checkbox 及 TipTap taskItem 内的 checkbox（统一强制补 disabled），其余 input 一律移除
        doc.select("input").forEach(el -> {
            boolean isCheck = "checkbox".equalsIgnoreCase(el.attr("type"));
            boolean disabled = el.hasAttr("disabled");
            boolean inTaskItem = el.parents().stream()
                    .anyMatch(p -> "li".equals(p.tagName()) && "taskItem".equals(p.attr("data-type")));
            if (!isCheck || (!disabled && !inTaskItem)) { el.remove(); return; }
            boolean checked = el.hasAttr("checked");
            el.clearAttributes();
            el.attr("type", "checkbox");
            el.attr("disabled", "");
            if (checked) el.attr("checked", "");
        });
        // data-w-e-type 仅保留待办节点，避免把任意自定义类型透传进编辑器
        doc.select("div[data-w-e-type]").forEach(el -> {
            if (!"todo".equals(el.attr("data-w-e-type"))) el.removeAttr("data-w-e-type");
        });
        // 收紧 style：仅保留白名单排版属性，剔除危险 CSS（点击劫持 / 追踪信标）
        doc.select("[style]").forEach(el -> {
            String safe = safeStyle(el.attr("style"));
            if (safe.isEmpty()) el.removeAttr("style");
            else el.attr("style", safe);
        });
        // 外链强制 noopener，防 reverse tabnabbing
        doc.select("a[target=_blank]").forEach(a -> a.attr("rel", "noopener noreferrer"));
        doc.select("img").forEach(img -> {
            img.attr("loading", "lazy");
            img.attr("decoding", "async");
        });
        return doc.body().html();
    }

    /** 彻底去除所有标签，仅保留纯文本（用于不需要 HTML 的场景） */
    public static String toText(String html) {
        if (html == null) return "";
        return Jsoup.clean(html, Safelist.none());
    }

    /**
     * 生成通知/看板等“摘要预览”：优先保留原始富文本（含站内表情 {@code <img class="kb-emoji">}），
     * 仅当可见纯文本超过 max 时才退化为截断的纯文本（避免把表情 <img> 标签从中间切断导致裂图/裸标签）。
     */
    public static String preview(String html, int max) {
        if (html == null) return "";
        String clean = sanitize(html);
        String text = toText(clean);
        if (text.length() <= max) return clean;
        return text.substring(0, max) + "…";
    }

    /** 转义纯文本用于安全插入 HTML 属性/标题（防注入与标签截断） */
    public static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
