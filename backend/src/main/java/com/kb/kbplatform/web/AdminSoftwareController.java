/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.Software;
import com.kb.kbplatform.repository.SoftwareRepository;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.AuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

/** 管理端：软件库 CRUD / 上下架（SOFTWARE_MANAGE）。文件上传复用 POST /api/files。 */
@RestController
@RequestMapping("/api/admin/software")
public class AdminSoftwareController {

    private final SoftwareRepository repo;
    private final AuditService audit;

    @Value("${kb.upload.dir:./uploads}")
    private String uploadDir;

    public AdminSoftwareController(SoftwareRepository repo, AuditService audit) {
        this.repo = repo;
        this.audit = audit;
    }

    /** 安装包允许的扩展名与大小上限（通用文件上传只收图/音/视频/PDF 且限 50MB，安装包走独立通道） */
    private static final Set<String> PKG_EXT = Set.of(
            "apk", "xapk", "aab", "exe", "msi", "msix", "dmg", "pkg", "deb", "rpm", "zip", "7z", "tar", "gz");
    private static final long MAX_PKG_BYTES = 500L * 1024 * 1024;   // 500MB

    /**
     * 上传安装包：直接落 uploads/software/yyyyMM/<uuid>.<ext>，返回可访问 URL。
     * 不复用 /api/files（那边白名单不含安装包类型，任何 apk/exe 都会被 400）。
     */
    @PostMapping("/upload")
    public java.util.Map<String, Object> upload(@RequestAttribute("kbUser") TokenClaims c,
                                                @RequestParam("file") MultipartFile file) {
        requirePerm(c, "SOFTWARE_MANAGE");
        if (file == null || file.isEmpty()) throw new ResponseStatusException(BAD_REQUEST, "文件为空");
        if (file.getSize() > MAX_PKG_BYTES) throw new ResponseStatusException(BAD_REQUEST, "安装包不能超过 500MB");
        String orig = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = orig.lastIndexOf('.');
        String ext = dot >= 0 ? orig.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (!PKG_EXT.contains(ext)) throw new ResponseStatusException(BAD_REQUEST, "仅支持安装包类型：" + PKG_EXT);
        LocalDate d = LocalDate.now();
        String ym = String.format("%d%02d", d.getYear(), d.getMonthValue());
        Path dir = Path.of(uploadDir).toAbsolutePath().normalize().resolve("software").resolve(ym);
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        try {
            Files.createDirectories(dir);
            file.transferTo(dir.resolve(name).toFile());
        } catch (Exception e) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR, "保存安装包失败：" + e.getMessage());
        }
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("url", "/uploads/software/" + ym + "/" + name);
        out.put("name", orig);
        out.put("size", file.getSize());
        return out;
    }

    private void requirePerm(TokenClaims c, String code) {
        if (c == null || !c.hasPerm(code)) throw new ResponseStatusException(FORBIDDEN, "需要「" + code + "」权限");
    }

    @GetMapping
    public Page<Software> list(@RequestAttribute("kbUser") TokenClaims c,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size,
                               @RequestParam(required = false) String keyword) {
        requirePerm(c, "SOFTWARE_MANAGE");
        Pageable p = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "sortOrder").and(Sort.by(Sort.Direction.DESC, "updatedAt")));
        if (keyword != null && !keyword.isBlank()) {
            return repo.findByNameContainingIgnoreCaseOrSummaryContainingIgnoreCase(keyword.trim(), keyword.trim(), p);
        }
        return repo.findAll(p);
    }

    @PostMapping
    public Software create(@RequestAttribute("kbUser") TokenClaims c, @RequestBody Software body) {
        requirePerm(c, "SOFTWARE_MANAGE");
        if (body.getName() == null || body.getName().isBlank()) throw new ResponseStatusException(BAD_REQUEST, "名称必填");
        if (body.getFileUrl() == null || body.getFileUrl().isBlank()) throw new ResponseStatusException(BAD_REQUEST, "安装包必填");
        SoftwareController.parseSafeDownloadUri(body.getFileUrl());
        if (body.getIconUrl() != null && !body.getIconUrl().isBlank()) {
            SoftwareController.parseSafeDownloadUri(body.getIconUrl());
        }
        body.setId(null);
        Software saved = repo.save(body);
        audit.log(c.userId(), c.username(), "SOFTWARE_CREATE", "SOFTWARE", saved.getId(), saved.getName(), "新建软件：" + saved.getName());
        return saved;
    }

    @PutMapping("/{id}")
    public Software update(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id, @RequestBody Software body) {
        requirePerm(c, "SOFTWARE_MANAGE");
        Software s = repo.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "软件不存在"));
        // 与新建同口径：传了空串也不能落库成空名称 / 空安装包（否则用户端下载直接 400 未配置文件）
        if (body.getName() != null && body.getName().isBlank()) throw new ResponseStatusException(BAD_REQUEST, "名称不能为空");
        if (body.getFileUrl() != null && body.getFileUrl().isBlank()) throw new ResponseStatusException(BAD_REQUEST, "安装包不能为空");
        if (body.getFileUrl() != null) SoftwareController.parseSafeDownloadUri(body.getFileUrl());
        if (body.getIconUrl() != null && !body.getIconUrl().isBlank()) {
            SoftwareController.parseSafeDownloadUri(body.getIconUrl());
        }
        if (body.getName() != null) s.setName(body.getName());
        if (body.getSummary() != null) s.setSummary(body.getSummary());
        if (body.getDescription() != null) s.setDescription(body.getDescription());
        if (body.getCategory() != null) s.setCategory(body.getCategory());
        if (body.getPlatform() != null) s.setPlatform(body.getPlatform());
        if (body.getVersionName() != null) s.setVersionName(body.getVersionName());
        if (body.getVersionCode() != null) s.setVersionCode(body.getVersionCode());
        if (body.getFileUrl() != null) s.setFileUrl(body.getFileUrl());
        if (body.getFileSize() != null) s.setFileSize(body.getFileSize());
        if (body.getChecksum() != null) s.setChecksum(body.getChecksum());
        if (body.getIconUrl() != null) s.setIconUrl(body.getIconUrl());
        if (body.getPublisher() != null) s.setPublisher(body.getPublisher());
        if (body.getEnabled() != null) s.setEnabled(body.getEnabled());
        if (body.getSortOrder() != null) s.setSortOrder(body.getSortOrder());
        Software saved = repo.save(s);
        audit.log(c.userId(), c.username(), "SOFTWARE_UPDATE", "SOFTWARE", id, saved.getName(), "编辑软件：" + saved.getName());
        return saved;
    }

    @PostMapping("/{id}/toggle")
    public Software toggle(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                           @RequestBody(required = false) java.util.Map<String, Object> body) {
        requirePerm(c, "SOFTWARE_MANAGE");
        Software s = repo.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "软件不存在"));
        boolean target = body != null && body.get("enabled") != null
                ? Boolean.parseBoolean(String.valueOf(body.get("enabled")))
                : !Boolean.TRUE.equals(s.getEnabled());
        s.setEnabled(target);
        repo.save(s);
        audit.log(c.userId(), c.username(), "SOFTWARE_TOGGLE", "SOFTWARE", id, s.getName(),
                (target ? "上架：" : "下架：") + s.getName());
        return s;
    }

    @DeleteMapping("/{id}")
    public java.util.Map<String, Object> delete(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        requirePerm(c, "SOFTWARE_MANAGE");
        Software s = repo.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "软件不存在"));
        repo.delete(s);
        audit.log(c.userId(), c.username(), "SOFTWARE_DELETE", "SOFTWARE", id, s.getName(), "删除软件：" + s.getName());
        return java.util.Map.of("ok", true);
    }
}
