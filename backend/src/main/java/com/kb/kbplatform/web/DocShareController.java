/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.*;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.AuditService;
import com.kb.kbplatform.service.DocOfficeService;
import com.kb.kbplatform.service.DocShareCapacityRequestService;
import com.kb.kbplatform.service.DocShareCreateRequestService;
import com.kb.kbplatform.service.DocShareService;
import com.kb.kbplatform.service.DocumentImportService;
import com.kb.kbplatform.service.OcrService;
import com.kb.kbplatform.service.ZipImportService;
import java.net.URLEncoder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestController
@RequestMapping("/api/doc-shares")
public class DocShareController {

    private final DocShareService svc;
    private final UserRepository userRepo;
    private final AuditService audit;
    private final DocumentImportService importSvc;
    private final DocShareCapacityRequestService capacityReqSvc;
    private final DocShareCreateRequestService createReqSvc;
    private final OcrService ocrSvc;
    private final ZipImportService zipImportSvc;
    private final DocOfficeService officeSvc;

    public DocShareController(DocShareService svc, UserRepository userRepo, AuditService audit, DocumentImportService importSvc,
                              DocShareCapacityRequestService capacityReqSvc, DocShareCreateRequestService createReqSvc,
                              OcrService ocrSvc, ZipImportService zipImportSvc, DocOfficeService officeSvc) {
        this.svc = svc;
        this.userRepo = userRepo;
        this.audit = audit;
        this.importSvc = importSvc;
        this.capacityReqSvc = capacityReqSvc;
        this.createReqSvc = createReqSvc;
        this.ocrSvc = ocrSvc;
        this.zipImportSvc = zipImportSvc;
        this.officeSvc = officeSvc;
    }

    @GetMapping("/my")
    public List<DocShare> myShares(@RequestAttribute("kbUser") TokenClaims c) {
        Long uid = resolveUserId(c);
        return svc.listMine(uid, isSysAdmin(c));
    }

    @PostMapping
    public DocShare create(@RequestAttribute("kbUser") TokenClaims c, @RequestBody Map<String, Object> body) {
        Long uid = resolveUserId(c);
        String type = str(body.get("type"));
        // 个人空间由系统自动创建/补建（审查 NM1）：接口不允许用户自带 type=PERSONAL，
        // 否则可借「个人空间不受限」分支绕过团队空间权限与数量限制
        if ("PERSONAL".equals(type)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "个人空间由系统自动创建，无需申请");
        }
        // 创建团队空间需要 SHARE_CREATE 权限（ADMIN 隐式拥有）
        if (c != null && !c.hasPerm("SHARE_CREATE")) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    // 文案要指路：只说「联系管理员开通」，用户不知道界面里就有申请入口（N37 复测反馈）
                    "无「创建团队空间」权限。可在这里提交创建申请，由管理员审批后自动建好空间（无需另外开通权限）");
        }
        // 团队空间创建上限：非完全管理员，已拥有达到上限（默认 2 个）团队空间则禁止直接创建，需走申请流程
        if (!"PERSONAL".equals(type) && !isSysAdmin(c) && svc.countUserTeamSpaces(uid) >= DocShareService.MAX_TEAM_SPACE_PER_USER) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "您已创建 " + DocShareService.MAX_TEAM_SPACE_PER_USER + " 个团队空间（已达上限），如需创建更多请在「新建团队空间」中提交申请，由管理员审批");
        }
        // type 缺省按 TEAM；capacity 为空间容量上限字节数，可空；members 为创建时直接带入的成员 id 列表
        List<Long> members = new java.util.ArrayList<>();
        Object raw = body.get("members");
        if (raw instanceof List<?> ls) {
            for (Object o : ls) {
                try { if (o != null) members.add(Long.valueOf(String.valueOf(o))); } catch (NumberFormatException ignored) {}
            }
        }
        DocShare saved = svc.create(str(body.get("name")), str(body.get("description")), uid,
                type, lng(body.get("capacity")), str(body.get("color")),
                members, str(body.get("memberPermission")),
                boolOpt(body, "noCopy"), boolOpt(body, "noCapture"),
                boolOpt(body, "watermark"), boolOpt(body, "noExport"));
        if (!"PERSONAL".equals(saved.getType())) {
            audit.log(c.userId(), c.username(), "CREATE_SHARE_SPACE", "SHARE_SPACE", saved.getId(), saved.getName(),
                    "创建团队空间「" + saved.getName() + "」，初始容量 " + (saved.getCapacity() != null ? DocShareService.formatSize(saved.getCapacity()) : "不限"));
        }
        return saved;
    }

    /** 选人搜索（创建/邀请成员）：用户名或昵称模糊匹配，排除自己，最多 20 条 */
    @GetMapping("/users")
    public List<Map<String, Object>> inviteUsers(@RequestAttribute("kbUser") TokenClaims c,
                                                 @RequestParam(required = false, defaultValue = "") String keyword) {
        return svc.searchInviteUsers(keyword, resolveUserId(c));
    }

    @GetMapping("/{id}")
    public DocShare get(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        return svc.get(id, resolveUserId(c), isSysAdmin(c));
    }

    @PutMapping("/{id}")
    public DocShare update(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                           @RequestBody Map<String, Object> body) {
        DocShare before = svc.get(id, resolveUserId(c), isSysAdmin(c));
        DocShare updated = svc.update(id, str(body.get("name")), str(body.get("description")), str(body.get("status")),
                lng(body.get("capacity")),
                boolOpt(body, "noCopy"), boolOpt(body, "noCapture"),
                boolOpt(body, "watermark"), boolOpt(body, "noExport"),
                resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_SPACE", "SHARE_SPACE", id, updated.getName(),
                "更新团队空间「" + before.getName() + "」信息");
        return updated;
    }

    /**
     * 管理员配置空间安全属性：禁止复制 / 防截屏录屏 / 强制水印 / 禁止导出与外部打开。
     * 开启后立即对空间内全部现有与新建文档统一生效（与单文档安全属性叠加）。
     * body 可部分传参：{ noCopy?, noCapture?, watermark?, noExport? }
     */
    @PutMapping("/{id}/security")
    public DocShare updateSpaceSecurity(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                        @RequestBody Map<String, Object> body) {
        Boolean noCopy = boolOpt(body, "noCopy");
        Boolean noCapture = boolOpt(body, "noCapture");
        Boolean watermark = boolOpt(body, "watermark");
        Boolean noExport = boolOpt(body, "noExport");
        DocShare updated = svc.updateSpaceSecurity(id, noCopy, noCapture, watermark, noExport,
                resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_SPACE_SECURITY", "SHARE_SPACE", id, updated.getName(),
                "更新空间安全属性（禁止复制=" + updated.isNoCopy()
                        + "，防截屏=" + updated.isNoCapture()
                        + "，水印=" + updated.isWatermark()
                        + "，禁止导出=" + updated.isNoExport() + "）");
        return updated;
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        // 不能用 svc.get()：它对回收站里的空间已经 404，会让「重复删除」变成 404 而不是幂等成功。
        // delete 自己会做归属校验，并把实体回传供审计
        DocShare s = svc.delete(id, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "DELETE_SHARE_SPACE", "SHARE_SPACE", id, s.getName(),
                "删除团队空间「" + s.getName() + "」（移入回收站，30 天内可恢复）");
        return Map.of("ok", true);
    }

    /** 回收站：已软删的空间（管理员看全部，普通用户看自己创建的） */
    @GetMapping("/trash")
    public List<DocShare> trash(@RequestAttribute("kbUser") TokenClaims c) {
        return svc.listTrash(resolveUserId(c), isSysAdmin(c));
    }

    /** 从回收站恢复空间（文档/版本/权限都还在，只是清了删除标记） */
    @PostMapping("/{id}/restore")
    public DocShare restore(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        DocShare d = svc.restore(id, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "RESTORE_SHARE_SPACE", "SHARE_SPACE", id, d.getName(),
                "从回收站恢复空间「" + d.getName() + "」");
        return d;
    }

    // ---- 成员 ----

    @GetMapping("/{id}/members")
    public List<DocSharePermission> members(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        return svc.listMembers(id, resolveUserId(c), isSysAdmin(c));
    }

    @PostMapping("/{id}/members")
    public DocSharePermission addMember(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                        @RequestBody Map<String, Object> body) {
        Long targetId = lng(body.get("userId"));
        String perm = str(body.get("permission"));
        DocSharePermission p = svc.addMember(id, targetId, perm, resolveUserId(c), isSysAdmin(c));
        String memberName = p.getDisplayName() != null && !p.getDisplayName().isBlank()
                ? p.getDisplayName() : (p.getUsername() != null ? p.getUsername() : String.valueOf(p.getUserId()));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_MEMBER", "SHARE_MEMBER", id, memberName,
                "邀请成员「" + memberName + "」加入空间，权限 " + perm);
        return p;
    }

    @PutMapping("/{id}/members/{userId}")
    public DocSharePermission updateMember(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                           @PathVariable Long userId, @RequestBody Map<String, Object> body) {
        String perm = str(body.get("permission"));
        DocSharePermission p = svc.updateMember(id, userId, perm, resolveUserId(c), isSysAdmin(c));
        String memberName = p.getDisplayName() != null && !p.getDisplayName().isBlank()
                ? p.getDisplayName() : (p.getUsername() != null ? p.getUsername() : String.valueOf(p.getUserId()));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_MEMBER", "SHARE_MEMBER", id, memberName,
                "调整成员「" + memberName + "」权限为 " + perm);
        return p;
    }

    @DeleteMapping("/{id}/members/{userId}")
    public Map<String, Object> removeMember(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                            @PathVariable Long userId) {
        svc.removeMember(id, userId, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_MEMBER", "SHARE_MEMBER", id, String.valueOf(userId),
                "移除空间成员 #" + userId);
        return Map.of("ok", true);
    }

    // ---- 文档 ----

    @GetMapping("/{id}/docs")
    public List<SharedDocument> listDocs(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        return svc.listDocs(id, resolveUserId(c), isSysAdmin(c));
    }

    /** 跨空间聚合的可读文档列表（个人与参与空间），不返回待整理箱项目。 */
    /**
     * @param withContent 是否一并返回正文（「全部文档」的正文检索用）。
     *                    默认 false：列表只要标题/标签，带上全部正文会让响应变重；
     *                    需要正文搜索时传 true，服务端会把正文截断到 20000 字符再下发。
     */
    @GetMapping("/docs/all")
    public List<SharedDocument> allDocs(@RequestAttribute("kbUser") TokenClaims c,
                                        @RequestParam(value = "withContent", defaultValue = "false") boolean withContent) {
        return svc.listAllDocsForList(resolveUserId(c), isSysAdmin(c), withContent);
    }

    /** 跨空间服务端全文检索（标题 / 标签 / 正文纯文本），返回分页结构与真实总数。 */
    @GetMapping("/docs/search")
    public Map<String, Object> searchDocs(@RequestAttribute("kbUser") TokenClaims c,
                                          @RequestParam(value = "q", defaultValue = "") String q,
                                          @RequestParam(value = "page", defaultValue = "0") int page,
                                          @RequestParam(value = "size", defaultValue = "20") int size) {
        return svc.searchLibraryDocs(resolveUserId(c), isSysAdmin(c), q, page, size);
    }

    /** 跨空间最近文档（覆盖全部可读空间，按 updatedAt 倒序取前 size 篇）。 */
    @GetMapping("/docs/recent")
    public List<SharedDocument> recentDocs(@RequestAttribute("kbUser") TokenClaims c,
                                           @RequestParam(value = "size", defaultValue = "6") int size) {
        return svc.recentLibraryDocs(resolveUserId(c), isSysAdmin(c), size);
    }

    /**
     * 整库导出：把当前用户可读的全部共享文档打包成 zip 下载。
     *
     * 权限走细粒度 DOC_EXPORT（ADMIN 隐式拥有；普通用户需在「角色管理」显式授予）。
     * 复用 listAllDocs 的逐条权限裁决，因此每个人只能导出自己有权看的部分。
     */
    @GetMapping(value = "/export", produces = "application/zip")
    public ResponseEntity<byte[]> export(@RequestAttribute("kbUser") TokenClaims c) {
        if (c == null || !c.hasPerm("DOC_EXPORT")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权导出文档库（需 DOC_EXPORT 权限）");
        }
        byte[] zip = svc.buildExportZip(resolveUserId(c), isSysAdmin(c));
        String fname = "kb-export-" + System.currentTimeMillis() + ".zip";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        try {
            headers.setContentDispositionFormData("attachment", URLEncoder.encode(fname, "UTF-8").replace("+", "%20"));
        } catch (Exception ignored) { /* 用默认文件名 */ }
        return new ResponseEntity<>(zip, headers, HttpStatus.OK);
    }

    @PostMapping("/{id}/docs")
    public SharedDocument createDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                    @RequestBody Map<String, Object> body,
                                    @RequestParam(value = "inbox", defaultValue = "false") boolean inbox) {
        // inbox=true：收进待整理箱（快速收纳，先落个人空间并打标记，不出现在空间文档列表）
        SharedDocument d = svc.createDoc(id, str(body.get("title")), str(body.get("content")), resolveUserId(c), isSysAdmin(c), inbox);
        audit.log(c.userId(), c.username(), "CREATE_SHARE_DOC", "SHARE_DOC", d.getId(), d.getTitle(),
                (inbox ? "收进待整理箱「" : "在空间中创建文档「") + d.getTitle() + "」");
        return d;
    }

    /** 待整理箱：本人收进但未归档的文档（跨空间） */
    @GetMapping("/inbox/list")
    public List<SharedDocument> inbox(@RequestAttribute("kbUser") TokenClaims c) {
        return svc.listInbox(resolveUserId(c));
    }

    /** 待整理箱未整理数量（角标） */
    @GetMapping("/inbox/count")
    public Map<String, Object> inboxCount(@RequestAttribute("kbUser") TokenClaims c) {
        return Map.of("count", svc.inboxCount(resolveUserId(c)));
    }

    /** 整理一条待整理项：补标题（可选）+ 归档到目标空间 */
    @PostMapping("/inbox/{docId}/archive")
    public SharedDocument archiveInbox(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long docId,
                                       @RequestBody Map<String, Object> body) {
        Long targetShareId = lng(body.get("targetShareId"));
        String title = str(body.get("title"));
        SharedDocument d = svc.archiveInbox(docId, targetShareId, title, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "ARCHIVE_INBOX_DOC", "SHARE_DOC", d.getId(), d.getTitle(),
                "整理待收纳文档「" + d.getTitle() + "」并归档");
        return d;
    }

    @DeleteMapping("/{id}/docs/{docId}")
    public Map<String, Object> deleteDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                         @PathVariable Long docId) {
        SharedDocument d = svc.getDoc(id, docId, resolveUserId(c), isSysAdmin(c));
        svc.deleteDoc(id, docId, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "DELETE_SHARE_DOC", "SHARE_DOC", docId, d.getTitle(),
                "删除空间文档「" + d.getTitle() + "」");
        return Map.of("ok", true);
    }

    /**
     * 从外部文档导入：复用 DocumentImportService 把 .md/.txt/.html/.docx/.pdf 解析为 HTML，
     * 再作为一篇新的共享文档落库。权限同创建文档（需写入权限）。
     */
    @PostMapping(value = "/{id}/docs/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public SharedDocument importDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                   @RequestParam("file") MultipartFile file) {
        Long uid = resolveUserId(c);
        Map<String, String> draft = importSvc.parseToDraft(file); // 解析 + 净化，超 20MB 或不支持类型会抛异常
        SharedDocument d = svc.createDoc(id, draft.get("title"), draft.get("content"), uid, isSysAdmin(c));
        audit.log(c.userId(), c.username(), "CREATE_SHARE_DOC", "SHARE_DOC", d.getId(), d.getTitle(),
                "从外部文件导入共享文档「" + d.getTitle() + "」（" + file.getOriginalFilename() + "）");
        return d;
    }

    /**
     * 压缩包批量导入：zip 内 Markdown / HTML / Word / PDF 逐篇导入，目录结构以完整相对路径作标题保留；
     * 包内相对引用的图片转存到 uploads 后改写地址。权限同单篇导入（空间写入权限）。
     */
    @PostMapping(value = "/{id}/docs/import-zip", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> importZip(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                         @RequestParam("file") MultipartFile file) {
        Long uid = resolveUserId(c);
        Map<String, Object> r = zipImportSvc.importZip(id, uid, isSysAdmin(c), file);
        audit.log(c.userId(), c.username(), "IMPORT_SHARE_ZIP", "SHARE_DOC", id, file.getOriginalFilename(),
                "批量导入压缩包（" + file.getOriginalFilename() + "）：新建 " + r.get("created")
                        + " 篇 / 跳过 " + r.get("skipped") + " 篇 / 转存图片 " + r.get("images") + " 张");
        return r;
    }

    /**
     * 图片 OCR 导入：图片经智谱 GLM-4V-Flash 识别出文字，转成段落 HTML 后
     * 作为一篇新的共享文档落库。权限同创建文档（需写入权限）。
     * 文件类型/大小校验与识别失败均抛 IllegalStateException → 400（带中文 error）。
     * persist=false 时只识别不落库（移动端多页扫描合并预览用，第四轮审查 H6：
     * 原先每页都建一篇文档、合并保存后再建一篇 → 每次遗留 N 篇孤儿文档）。
     */
    @PostMapping(value = "/{id}/docs/ocr", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public SharedDocument ocrDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                 @RequestParam("file") MultipartFile file,
                                 @RequestParam(value = "persist", defaultValue = "true") boolean persist) throws java.io.IOException {
        ocrSvc.validate(file.getContentType(), file.getSize());
        String text = ocrSvc.recognize(file.getBytes(), file.getContentType());
        if (text.isBlank()) {
            throw new IllegalStateException("未能从图片中识别出文字，请确认图片内容清晰");
        }
        String name = file.getOriginalFilename() == null ? "图片" : file.getOriginalFilename();
        int dot = name.lastIndexOf('.');
        String title = (dot > 0 ? name.substring(0, dot) : name) + "（OCR）";
        if (!persist) {
            SharedDocument preview = new SharedDocument();
            preview.setTitle(title);
            preview.setContent(ocrSvc.toParagraphHtml(text));
            return preview;
        }
        SharedDocument d = svc.createDoc(id, title, ocrSvc.toParagraphHtml(text), resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "CREATE_SHARE_DOC", "SHARE_DOC", d.getId(), d.getTitle(),
                "图片 OCR 导入共享文档「" + d.getTitle() + "」（" + name + "）");
        return d;
    }

    @GetMapping("/{id}/docs/{docId}")
    public SharedDocument getDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                 @PathVariable Long docId) {
        return svc.getDoc(id, docId, resolveUserId(c), isSysAdmin(c));
    }

    /**
     * 登录 + 文档可见：协同正文的 Yjs 二进制状态（base64）。
     * <p>桌面端用本地 y-crdt 绑定解析后渲染，拿到的是 relay 每 5s 落库一次的准实时内容；
     * 权限校验复用 {@link DocShareService#getDoc}，不额外放行。
     * <p>超过 {@value #MAX_YJS_BYTES} 字节不下发（state=null + tooLarge），前端据此回退 content 快照。
     */
    @GetMapping("/{id}/docs/{docId}/yjs")
    public Map<String, Object> docYjs(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                      @PathVariable Long docId) {
        SharedDocument d = svc.getDoc(id, docId, resolveUserId(c), isSysAdmin(c));
        byte[] st = d.getYjsState();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("docId", d.getId());
        m.put("yjsRev", d.getYjsRev());
        m.put("updatedAt", d.getUpdatedAt() == null ? "" : d.getUpdatedAt().toString());
        if (st == null || st.length == 0) {
            m.put("state", null);
        } else if (st.length > MAX_YJS_BYTES) {
            m.put("state", null);
            m.put("tooLarge", true);
        } else {
            m.put("state", java.util.Base64.getEncoder().encodeToString(st));
        }
        return m;
    }

    /** 协同正文下发上限（8MB 原始字节，base64 后约 10.7MB）；更大的文档回退快照。 */
    private static final int MAX_YJS_BYTES = 8 * 1024 * 1024;

    @PutMapping("/{id}/docs/{docId}")
    public SharedDocument updateDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                    @PathVariable Long docId, @RequestBody Map<String, Object> body) {
        SharedDocument before = svc.getDoc(id, docId, resolveUserId(c), isSysAdmin(c));
        // baseRev / baseUpdatedAt 均可选：新客户端带上打开时读到的代次与保存时间做乐观锁，
        // 老客户端不带则只走「内容骤减」护栏。
        Long baseRev = baseRevOf(body);
        // fromCollab：这次正文是协同编辑器自己保存的快照（内容本就来自 Yjs），
        // 不带这个标记的改动一律视为「非协同端改写正文」，由服务层作废旧协同态（N17/N23）。
        boolean fromCollab = body != null && Boolean.TRUE.equals(body.get("fromCollab"));
        SharedDocument d = svc.updateDoc(id, docId, str(body.get("title")), str(body.get("content")),
                resolveUserId(c), isSysAdmin(c), baseRev, baseUpdatedAtOf(body), fromCollab);
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", docId, d.getTitle(),
                "更新空间文档「" + before.getTitle() + "」");
        return d;
    }

    /** 老客户端不带 baseRev 时返回 null */
    private static Long baseRevOf(Map<String, Object> body) {
        if (body == null) return null;
        Object v = body.get("baseRev");
        if (v == null) return null;
        try {
            return Long.valueOf(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    /** 读取保存时间基线（保存时的乐观锁）。
     *
     *  字段缺失 → null（老客户端，跳过校验，行为与之前一致）；
     *  字段存在但解析不了 → 400，别静默跳过——客户端把时间弄错形状时，乐观锁会悄悄失效，
     *  而这正是它要防的整篇覆盖。
     */
    private static java.time.LocalDateTime baseUpdatedAtOf(Map<String, Object> body) {
        if (body == null || !body.containsKey("baseUpdatedAt")) return null;
        Object v = body.get("baseUpdatedAt");
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        // 后端返回 LocalDateTime，序列化可能带 6~7 位小数秒（2026-11-22T15:46:11.139591 / .1395911），
        // 前端也可能传空格分隔。小数位必须一起解析：只取到秒再比较会让每次正常保存都误判成冲突。
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.(\\d{1,9}))?")
                .matcher(s);
        if (!m.find()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "baseUpdatedAt 格式无法解析（应为 2026-11-22T15:46:11.139591 这类时间）：" + s);
        }
        try {
            int nanos = 0;
            if (m.group(7) != null) {
                String frac = (m.group(7) + "000000000").substring(0, 9);
                nanos = Integer.parseInt(frac);
            }
            return java.time.LocalDateTime.of(
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)),
                    m.group(6) == null ? 0 : Integer.parseInt(m.group(6)), nanos);
        } catch (Exception e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "baseUpdatedAt 不是合法时间：" + s);
        }
    }

    /** 更新文档多标签；标签只允许数组格式，空数组表示清除全部标签。 */
    @PutMapping("/{id}/docs/{docId}/tags")
    public SharedDocument updateDocTags(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                        @PathVariable Long docId, @RequestBody Map<String, Object> body) {
        Object raw = body.get("tags");
        if (!(raw instanceof List<?> values))
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "tags 必须是数组");
        List<String> tags = values.stream().map(v -> v == null ? null : String.valueOf(v)).toList();
        SharedDocument doc = svc.updateDocTags(id, docId, tags, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", docId, doc.getTitle(),
                "更新文档标签：「" + (doc.getTags() == null ? "" : doc.getTags()) + "」");
        return doc;
    }

    /**
     * 管理员配置单篇文档安全属性：禁止复制 / 防截屏录屏 / 强制水印 / 禁止导出与外部打开。
     * body 可部分传参：{ noCopy?, noCapture?, watermark?, noExport? }
     */
    @PutMapping("/{id}/docs/{docId}/security")
    public SharedDocument updateDocSecurity(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                            @PathVariable Long docId, @RequestBody Map<String, Object> body) {
        Boolean noCopy = boolOpt(body, "noCopy");
        Boolean noCapture = boolOpt(body, "noCapture");
        Boolean watermark = boolOpt(body, "watermark");
        Boolean noExport = boolOpt(body, "noExport");
        SharedDocument doc = svc.updateDocSecurity(id, docId, noCopy, noCapture, watermark, noExport,
                resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC_SECURITY", "SHARE_DOC", docId, doc.getTitle(),
                "更新文档安全属性（禁止复制=" + doc.isDocNoCopy()
                        + "，防截屏=" + doc.isDocNoCapture()
                        + "，水印=" + doc.isDocWatermark()
                        + "，禁止导出=" + doc.isDocNoExport() + "）");
        return doc;
    }

    /**
     * 导出共享文档为标准 Office / WPS 文件（.docx 或 .xlsx），供桌面端一键用 Word/Excel/WPS 打开编辑或 Web 端下载。
     * format=auto|docx|xlsx；受「禁止导出」属性约束（管理员/所有者除外）。
     */
    @GetMapping("/{id}/docs/{docId}/export/office")
    public ResponseEntity<byte[]> exportOffice(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                               @PathVariable Long docId,
                                               @RequestParam(value = "format", defaultValue = "auto") String format) {
        SharedDocument d = svc.getDocForOfficeExport(id, docId, resolveUserId(c), isSysAdmin(c));
        String fmt = officeSvc.resolveFormat(d, format);
        byte[] bytes = "xlsx".equals(fmt) ? officeSvc.exportXlsx(d) : officeSvc.exportDocx(d);
        String safeTitle = (d.getTitle() == null || d.getTitle().isBlank() ? ("doc-" + docId) : d.getTitle())
                .replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_").trim();
        if (safeTitle.length() > 60) safeTitle = safeTitle.substring(0, 60);
        String fname = safeTitle + "." + fmt;
        String mime = "xlsx".equals(fmt)
                ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                : "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(mime));
        try {
            String encoded = URLEncoder.encode(fname, "UTF-8").replace("+", "%20");
            headers.set(HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"document." + fmt + "\"; filename*=UTF-8''" + encoded);
        } catch (Exception ignored) {
            headers.setContentDispositionFormData("attachment", "document." + fmt);
        }
        headers.set("X-Office-Format", fmt);
        audit.log(c.userId(), c.username(), "EXPORT_SHARE_DOC_OFFICE", "SHARE_DOC", docId, d.getTitle(),
                "导出为 Office/WPS 文件（" + fmt.toUpperCase() + "）");
        return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
    }

    /**
     * 从外部 Office / WPS 文件覆盖同步回已有共享文档（自动留存历史备份并推进协同代次 yjsRev）。
     */
    @PostMapping(value = "/{id}/docs/{docId}/import-overwrite", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public SharedDocument importOverwriteDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                             @PathVariable Long docId,
                                             @RequestParam("file") MultipartFile file,
                                             @RequestParam(value = "updateTitle", defaultValue = "false") boolean updateTitle) {
        Map<String, String> draft = importSvc.parseToDraft(file);
        SharedDocument d = svc.overwriteDocFromImport(id, docId, draft.get("title"), draft.get("content"),
                updateTitle, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "IMPORT_OVERWRITE_SHARE_DOC", "SHARE_DOC", docId, d.getTitle(),
                "从外部 Office/WPS 文件覆盖同步共享文档「" + d.getTitle() + "」（" + file.getOriginalFilename() + "）");
        return d;
    }

    private static Boolean boolOpt(Map<String, Object> body, String key) {
        if (body == null || !body.containsKey(key) || body.get(key) == null) return null;
        Object v = body.get(key);
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(v));
    }

    /**
     * 文档双向链接：本文引用的（out）+ 引用本文的（back）。
     * 实时解析正文里的 [[文档名]]，只扫描当前用户可读的文档。
     */
    @GetMapping("/{id}/docs/{docId}/links")
    public Map<String, Object> docLinks(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                        @PathVariable Long docId) {
        return svc.docLinks(id, docId, resolveUserId(c), isSysAdmin(c));
    }

    /** 开启/更新外部分享链接：body { password?, expireDays?, noCopy? } */
    @PostMapping("/{id}/docs/{docId}/public-link")
    public Map<String, Object> savePublicLink(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                              @PathVariable Long docId, @RequestBody(required = false) Map<String, Object> body) {
        String pwd = body == null || body.get("password") == null ? null : String.valueOf(body.get("password"));
        Integer days = null;
        if (body != null && body.get("expireDays") != null) {
            try { days = Integer.valueOf(String.valueOf(body.get("expireDays")).trim()); } catch (NumberFormatException ignore) { }
        }
        boolean noCopy = body != null && Boolean.parseBoolean(String.valueOf(body.get("noCopy")));
        Map<String, Object> res = svc.savePublicLink(id, docId, resolveUserId(c), isSysAdmin(c), pwd, days, noCopy);
        audit.log(c.userId(), c.username(), "SHARE_DOC_PUBLIC", "SHARE_DOC", docId, null,
                "开启/更新外部分享链接" + (pwd != null && !pwd.isBlank() ? "（含密码）" : ""));
        return res;
    }

    /** 关闭外部分享链接 */
    @DeleteMapping("/{id}/docs/{docId}/public-link")
    public Map<String, Object> revokePublicLink(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                                @PathVariable Long docId) {
        svc.revokePublicLink(id, docId, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "SHARE_DOC_PUBLIC", "SHARE_DOC", docId, null, "关闭外部分享链接");
        return Map.of("ok", true);
    }

    /** 外部分享状态（管理端回显） */
    @GetMapping("/{id}/docs/{docId}/public-link")
    public Map<String, Object> publicLinkInfo(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                              @PathVariable Long docId) {
        return svc.publicLinkInfo(id, docId, resolveUserId(c), isSysAdmin(c));
    }

    /** 知识图谱：全部可读文档的节点 + [[标题]] 解析出的边 */
    @GetMapping("/graph")
    public Map<String, Object> graph(@RequestAttribute("kbUser") TokenClaims c) {
        return svc.linkGraph(resolveUserId(c), isSysAdmin(c));
    }

    /**
     * 正文 @提及：点选空间成员即发通知。
     * 不解析正文——共享文档的正文要靠「保存快照」才落库，解析正文会漏掉没保存的编辑。
     */
    @PostMapping("/{id}/docs/{docId}/mention")
    public Map<String, Object> mention(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                       @PathVariable Long docId, @RequestBody Map<String, Object> body) {
        Long targetUserId = null;
        Object raw = body.get("userId");
        if (raw != null) {
            try { targetUserId = Long.valueOf(String.valueOf(raw).trim()); } catch (NumberFormatException ignored) { /* 交给 service 报错 */ }
        }
        Map<String, Object> res = svc.mentionDoc(id, docId, targetUserId, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "MENTION_SHARE_DOC", "SHARE_DOC", docId, null,
                "在文档中提及用户：" + res.get("name"));
        return res;
    }

    /** 批量改标签：「全部文档」多选后使用。无写权限的逐条跳过，不整批回滚。 */
    @PostMapping("/docs/batch-tags")
    public Map<String, Object> batchTags(@RequestAttribute("kbUser") TokenClaims c, @RequestBody Map<String, Object> body) {
        List<Map<String, Object>> items = new ArrayList<>();
        if (body.get("docs") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("shareId", m.get("shareId"));
                    one.put("docId", m.get("docId"));
                    items.add(one);
                }
            }
        }
        if (items.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先选择文档");
        Map<String, Object> res = svc.batchUpdateTags(items, strList(body.get("add")), strList(body.get("remove")),
                resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", null, null,
                "批量更新标签：成功 " + res.get("ok") + " 篇");
        return res;
    }

    /** 请求体里的字符串数组 → List<String>（非法类型返回空表，交给上层判空） */
    private List<String> strList(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) if (o != null) out.add(String.valueOf(o));
        }
        return out;
    }

    // ---- 文档批注 / 摘录（私人笔记，仅本人可见） ----

    /** 某文档下我的批注列表 */
    @GetMapping("/{id}/docs/{docId}/annotations")
    public List<DocAnnotation> listAnnotations(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                               @PathVariable Long docId) {
        return svc.listAnnotations(id, docId, resolveUserId(c), isSysAdmin(c));
    }

    /** 新增摘录/批注：quote 为被引用的原文，note 为我的笔记（可为空） */
    @PostMapping("/{id}/docs/{docId}/annotations")
    public DocAnnotation createAnnotation(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                          @PathVariable Long docId, @RequestBody Map<String, Object> body) {
        DocAnnotation a = svc.createAnnotation(id, docId, str(body.get("quote")), str(body.get("note")),
                str(body.get("prefix")), str(body.get("suffix")), resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "CREATE_SHARE_DOC_ANNOTATION", "SHARE_DOC", docId, null,
                "新增文档摘录（" + a.getQuote().length() + " 字）");
        return a;
    }

    /** 修改我的笔记内容 */
    @PutMapping("/{id}/docs/{docId}/annotations/{annoId}")
    public DocAnnotation updateAnnotation(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                          @PathVariable Long docId, @PathVariable Long annoId,
                                          @RequestBody Map<String, Object> body) {
        return svc.updateAnnotation(id, docId, annoId, str(body.get("note")), resolveUserId(c));
    }

    @DeleteMapping("/{id}/docs/{docId}/annotations/{annoId}")
    public Map<String, Object> deleteAnnotation(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                                @PathVariable Long docId, @PathVariable Long annoId) {
        svc.deleteAnnotation(id, docId, annoId, resolveUserId(c));
        return Map.of("ok", true);
    }

    /** 「我的摘录」：跨文档聚合我的全部批注 */
    @GetMapping("/annotations/mine")
    public List<DocAnnotation> myAnnotations(@RequestAttribute("kbUser") TokenClaims c,
                                             @RequestParam(value = "limit", defaultValue = "100") int limit) {
        return svc.myAnnotations(resolveUserId(c), limit);
    }

    @PostMapping("/{id}/docs/{docId}/move")
    public SharedDocument moveDoc(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                                  @PathVariable Long docId, @RequestBody Map<String, Object> body) {
        Long targetId = lng(body.get("targetShareId"));
        Long uid = resolveUserId(c);
        boolean sys = isSysAdmin(c);
        // 移动文档原先不写审计：文档从空间 A 消失、在别的空间出现，审计里查不到是谁搬的（N163 排查时只看到最后一条改标签）
        SharedDocument moved = svc.moveDoc(id, docId, targetId, uid, sys);
        // moveDoc 内部已做权限校验并返回移动后的文档（标题不动），不用再多查一次 getDoc
        audit.log(c.userId(), c.username(), "MOVE_SHARE_DOC", "SHARE_DOC", docId, moved.getTitle(),
                "将空间文档「" + moved.getTitle() + "」从空间 #" + id + " 移到空间 #" + targetId);
        return moved;
    }

    // ---- 文档版本历史 ----
    @PostMapping("/{id}/docs/{docId}/versions")
    public Map<String, Object> saveDocVersion(@RequestAttribute("kbUser") TokenClaims c,
                                             @PathVariable Long id, @PathVariable Long docId) {
        svc.snapshotSharedDoc(id, docId, resolveUserId(c), isSysAdmin(c));
        return Map.of("ok", true);
    }

    @GetMapping("/{id}/docs/{docId}/versions")
    public List<SharedDocVersion> listDocVersions(@RequestAttribute("kbUser") TokenClaims c,
                                                 @PathVariable Long id, @PathVariable Long docId) {
        return svc.listSharedDocVersions(id, docId, resolveUserId(c), isSysAdmin(c));
    }

    @PostMapping("/{id}/docs/{docId}/versions/{vid}/restore")
    public SharedDocument restoreDocVersion(@RequestAttribute("kbUser") TokenClaims c,
                                           @PathVariable Long id, @PathVariable Long docId, @PathVariable Long vid) {
        SharedDocument d = svc.restoreSharedDocVersion(id, docId, vid, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", docId, d.getTitle(),
                "恢复共享文档「" + d.getTitle() + "」到历史版本 #" + vid);
        return d;
    }

    /** 删除某个历史版本（只移除快照，不影响文档当前内容） */
    @DeleteMapping("/{id}/docs/{docId}/versions/{vid}")
    public Map<String, Object> deleteDocVersion(@RequestAttribute("kbUser") TokenClaims c,
                                               @PathVariable Long id, @PathVariable Long docId, @PathVariable Long vid) {
        svc.deleteSharedDocVersion(id, docId, vid, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", docId, null,
                "删除共享文档历史版本 #" + vid);
        return Map.of("ok", true);
    }

    // ---- 文档级权限（在空间权限之上对单篇文档单独收窄/提升） ----

    /** 列出某文档的权限成员：空间成员 + 各自有效权限（含是否单独设置） */
    @GetMapping("/{id}/docs/{docId}/members")
    public List<Map<String, Object>> docMembers(@RequestAttribute("kbUser") TokenClaims c,
                                                @PathVariable Long id, @PathVariable Long docId) {
        return svc.listDocMembers(id, docId, resolveUserId(c), isSysAdmin(c));
    }

    /** 设置某文档对指定成员的有效权限（READ/WRITE/ADMIN）；与空间权限相同时等于清除单独设置 */
    @PutMapping("/{id}/docs/{docId}/members/{userId}")
    public Map<String, Object> setDocMember(@RequestAttribute("kbUser") TokenClaims c,
                                            @PathVariable Long id, @PathVariable Long docId, @PathVariable Long userId,
                                            @RequestBody Map<String, Object> body) {
        String perm = str(body.get("permission"));
        SharedDocPermission p = svc.setDocMember(id, docId, userId, perm, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", docId,
                "文档 #" + docId, "调整成员 #" + userId + " 权限为 " + perm);
        return Map.of("ok", true, "cleared", p == null);
    }

    /** 清除某文档对指定成员的单独权限（回退继承空间权限） */
    @DeleteMapping("/{id}/docs/{docId}/members/{userId}")
    public Map<String, Object> clearDocMember(@RequestAttribute("kbUser") TokenClaims c,
                                              @PathVariable Long id, @PathVariable Long docId, @PathVariable Long userId) {
        svc.clearDocMember(id, docId, userId, resolveUserId(c), isSysAdmin(c));
        audit.log(c.userId(), c.username(), "UPDATE_SHARE_DOC", "SHARE_DOC", docId,
                "文档 #" + docId, "清除成员 #" + userId + " 的单独权限");
        return Map.of("ok", true);
    }

    /** 个人存储用量（有效配额 = 管理员分配或默认 5GB），用于「我的用量」展示与创建拦截 */
    @GetMapping("/storage")
    public Map<String, Object> storage(@RequestAttribute("kbUser") TokenClaims c) {
        Long uid = resolveUserId(c);
        long used = svc.storageUsage(uid);
        return Map.of("used", used, "quota", svc.effectiveUserQuota(uid));
    }

    /** 单个空间的用量（已用 / 上限 / 所有者总配额），空间页顶部展示 */
    @GetMapping("/{id}/storage")
    public Map<String, Object> spaceStorage(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        return svc.spaceStorage(id, resolveUserId(c), isSysAdmin(c));
    }

    // ---- 创建上限配额（前端据此决定是否展示「申请」而非直接创建） ----
    @GetMapping("/my-quota")
    public Map<String, Object> myQuota(@RequestAttribute("kbUser") TokenClaims c) {
        Long uid = resolveUserId(c);
        long owned = svc.countUserTeamSpaces(uid);
        boolean admin = isSysAdmin(c);
        boolean canCreate = admin || owned < DocShareService.MAX_TEAM_SPACE_PER_USER;
        return Map.of(
                "teamLimit", DocShareService.MAX_TEAM_SPACE_PER_USER,
                "ownedTeamCount", owned,
                "isAdmin", admin,
                "canCreate", canCreate);
    }

    // ---- 团队空间创建申请（已达上限的 SHARE_CREATE 用户提交；审批在后台由完全管理员处理） ----
    @PostMapping("/create-requests")
    public DocShareCreateRequest submitCreateRequest(@RequestAttribute("kbUser") TokenClaims c,
                                                     @RequestBody Map<String, Object> body) {
        // 不要求 SHARE_CREATE：**没有权限的人正是最需要这条申请通道的人**。
        // 原来这里直接 403「请联系系统管理员开通」，但页面上没有任何申请入口，
        // 新手第一步就卡死（外部测试 N37）。申请只是提交一条待审批记录，管理员批准时才建空间，
        // 风险可控；重复提交由 service 里的待审条数上限拦住。
        if (c == null)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "未登录");
        return createReqSvc.submit(c, body);
    }

    @GetMapping("/create-requests/mine")
    public List<DocShareCreateRequest> myCreateRequests(@RequestAttribute("kbUser") TokenClaims c) {
        return createReqSvc.listMine(c);
    }

    // ---- 扩容申请（空间 OWNER/ADMIN 提交；审批在后台由完全管理员处理） ----
    @PostMapping("/{id}/capacity-requests")
    public DocShareCapacityRequest submitCapacityRequest(@RequestAttribute("kbUser") TokenClaims c,
                                                         @PathVariable Long id, @RequestBody Map<String, Object> body) {
        return capacityReqSvc.submit(id, c, lng(body.get("requestedCapacity")), str(body.get("reason")));
    }

    @GetMapping("/{id}/capacity-requests")
    public List<DocShareCapacityRequest> listCapacityRequests(@RequestAttribute("kbUser") TokenClaims c,
                                                             @PathVariable Long id) {
        return capacityReqSvc.listByShare(id, c);
    }

    private Long resolveUserId(TokenClaims c) {
        if (c == null || c.username() == null) throw new ResponseStatusException(UNAUTHORIZED, "请先登录");
        return userRepo.findByUsername(c.username()).map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "请先登录"));
    }

    /** 刻意仅真实 ADMIN（非 isAdmin() 全集语义）：共享空间的系统级审批/配额属资源管理决策，传给 DocShare*Service 的
     *  「完全管理员」旁路只认 ADMIN 角色，不随 AuthFilter 的 isAdmin 门放宽（2026-09-21 ocr 评审后确认为刻意例外）。 */
    /** 统一口径：role=ADMIN 或权限码覆盖管理员全集（见 TokenClaims.isAdmin），不再只看 role */
    private boolean isSysAdmin(TokenClaims c) { return c != null && c.isAdmin(); }

    private String str(Object o) { return o == null ? null : String.valueOf(o); }
    private Long lng(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try { return Long.valueOf(s); } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "数字参数格式不正确");
        }
    }
}
