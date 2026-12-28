/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.UploadedFile;
import com.kb.kbplatform.repository.DocumentRepository;
import com.kb.kbplatform.repository.SharedDocumentRepository;
import com.kb.kbplatform.repository.UploadedFileRepository;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.DocShareService;
import com.kb.kbplatform.service.FileService;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FileController.class);
    /** 编辑器内联上传登记名前缀：计入用户存储配额与账号注销清理，但不在「我的文件」列表刷屏展示 */
    private static final String INLINE_NAME_PREFIX = "[inline]";

    private final FileService svc;
    private final UploadedFileRepository fileRepo;
    private final DocumentRepository docRepo;
    private final DocShareService docShare;
    private final SharedDocumentRepository sharedDocRepo;
    private final com.kb.kbplatform.security.RateLimitService rateLimit;

    public FileController(FileService svc, UploadedFileRepository fileRepo, DocumentRepository docRepo,
                          com.kb.kbplatform.security.RateLimitService rateLimit,
                          DocShareService docShare, SharedDocumentRepository sharedDocRepo) {
        this.svc = svc;
        this.fileRepo = fileRepo;
        this.docRepo = docRepo;
        this.rateLimit = rateLimit;
        this.docShare = docShare;
        this.sharedDocRepo = sharedDocRepo;
    }

    /**
     * 图片/附件内联上传（需登录）。返回 wangEditor 兼容格式：
     * { "errno": 0, "data": { "url": "...", "alt": "", "href": "" } }
     *
     * 安全加固（2026-12-28）：纳入个人存储配额（assertUserStorage）并按 SHA-256 去重，
     * 落盘后以 [inline] 前缀写入 UploadedFile 参与配额累计与注销清理，同时在「我的文件」列表过滤不刷屏。
     */
    @PostMapping
    public Map<String, Object> upload(@RequestAttribute("kbUser") com.kb.kbplatform.security.TokenClaims c,
                                      @RequestParam("file") MultipartFile file) {
        if (c == null || !rateLimit.allow("upload:inline:" + c.userId(), 300, 24L * 60 * 60 * 1000)) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                    "上传过于频繁，请稍后再试（单账号每天 300 次）");
        }
        try {
            svc.validate(file);
            String hash = svc.sha256(file);
            // 内联与文件中心共用同哈希查询：优先复用内联记录，其次复用文件中心已落盘的记录（不新建 [inline] 行）。
            // 磁盘文件已不存在的旧记录只清理内联记录，绝不顺手删掉用户「我的文件」里的普通登记。
            java.util.List<UploadedFile> sameHash = fileRepo.findByOwnerIdAndHash(c.userId(), hash);
            UploadedFile dup = sameHash.stream()
                    .filter(f -> isInlineRecord(f) && svc.exists(f.getUrl()))
                    .findFirst()
                    .orElseGet(() -> sameHash.stream().filter(f -> svc.exists(f.getUrl())).findFirst().orElse(null));
            String url;
            if (dup != null) {
                url = dup.getUrl();
            } else {
                for (UploadedFile oldInline : sameHash) {
                    if (isInlineRecord(oldInline)) fileRepo.delete(oldInline);
                }
                // 落盘前先过个人存储配额闸门，防止单账号反复上传填满磁盘
                docShare.assertUserStorage(c.userId(), file.getSize());
                url = svc.upload(file);
                String orig = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
                String storedName = INLINE_NAME_PREFIX + orig;
                if (storedName.length() > 255) storedName = storedName.substring(0, 255);
                UploadedFile rec = new UploadedFile(
                        c.userId(), url, storedName, file.getSize(),
                        file.getContentType() == null ? "" : file.getContentType(),
                        hash);
                fileRepo.save(rec);
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("url", url);
            data.put("alt", "");
            data.put("href", "");
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("errno", 0);
            res.put("data", data);
            return res;
        } catch (ResponseStatusException e) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("errno", 1);
            res.put("message", e.getReason() == null ? "上传失败" : e.getReason());
            return res;
        } catch (Exception e) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("errno", 1);
            res.put("message", e.getMessage() == null ? "上传失败" : e.getMessage());
            return res;
        }
    }

    // ==================== 「我的文件」文件中心 ====================

    /** 上传到文件中心：落盘 + 登记归属（编辑器上传不走这里） */
    @PostMapping("/mine")
    public Map<String, Object> uploadMine(@RequestAttribute("kbUser") TokenClaims c,
                                          @RequestParam("file") MultipartFile file) {
        // 先校验再算摘要：伪造类型/超大文件不必浪费时间读一遍内容
        svc.validate(file);
        String hash = svc.sha256(file);
        // 去重只在「我的文件」的普通登记记录里找，不能命中隐藏的内联 [inline] 记录（否则上传后列表里看不到也删不掉）
        UploadedFile dup = fileRepo.findByOwnerIdAndHash(c.userId(), hash).stream()
                .filter(f -> !isInlineRecord(f))
                .findFirst().orElse(null);
        if (dup != null) {
            if (svc.exists(dup.getUrl())) {
                Map<String, Object> res = payload(dup);
                res.put("deduped", true);
                return res;
            }
            // 残留记录：物理文件已被「孤儿清理」之类的操作删掉。必须清掉再写新的，
            // 否则同一 (ownerId, hash) 会留下两条，而 findFirst 没有排序，
            // 后续上传可能一直命中这条死记录、返回一个 404 链接。
            fileRepo.delete(dup);
        }
        // 配额闸门放在落盘前：否则超标文件已经写进磁盘才报错，等于白占空间
        docShare.assertUserStorage(c.userId(), file.getSize());
        String url = svc.upload(file);
        // 用户原始文件名若以 [inline] 开头会被误判成内联记录而隐藏，落库前转义规避
        String orig = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (orig.startsWith(INLINE_NAME_PREFIX)) orig = "_" + orig;
        UploadedFile f = new UploadedFile(
                c.userId(), url,
                orig,
                file.getSize(),
                file.getContentType() == null ? "" : file.getContentType(),
                hash);
        fileRepo.save(f);
        return payload(f);
    }

    private Map<String, Object> payload(UploadedFile f) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("id", f.getId());
        res.put("url", f.getUrl());
        res.put("name", f.getName());
        res.put("size", f.getSize());
        res.put("contentType", f.getContentType());
        res.put("createdAt", f.getCreatedAt() == null ? "" : f.getCreatedAt().toString());
        return res;
    }

    private static boolean isInlineRecord(UploadedFile f) {
        return f.getName() != null && f.getName().startsWith(INLINE_NAME_PREFIX);
    }

    /** 我的文件列表（新的在前；过滤编辑器内联配图登记记录） */
    @GetMapping("/mine")
    public List<Map<String, Object>> listMine(@RequestAttribute("kbUser") TokenClaims c) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (UploadedFile f : fileRepo.findByOwnerIdOrderByCreatedAtDesc(c.userId())) {
            if (f.getName() != null && f.getName().startsWith(INLINE_NAME_PREFIX)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.getId());
            m.put("url", f.getUrl());
            m.put("name", f.getName());
            m.put("size", f.getSize());
            m.put("contentType", f.getContentType());
            m.put("createdAt", f.getCreatedAt() == null ? "" : f.getCreatedAt().toString());
            out.add(m);
        }
        return out;
    }

    /**
     * 删除我的文件。
     * 安全取舍：文档正文仍在引用该文件时**只解除登记、不删物理文件** ——
     * 否则用户随手在文件中心一删，某篇文档里的配图就变裂图了。
     */
    @Transactional(rollbackFor = Exception.class)
    @DeleteMapping("/mine/{id}")
    public Map<String, Object> deleteMine(@RequestAttribute("kbUser") TokenClaims c,
                                          @PathVariable Long id) {
        UploadedFile f = fileRepo.findById(id).orElse(null);
        if (f == null) throw new ResponseStatusException(NOT_FOUND, "文件不存在");
        if (!Objects.equals(f.getOwnerId(), c.userId())) {
            throw new ResponseStatusException(FORBIDDEN, "只能删除自己的文件");
        }
        if (f.getName() != null && f.getName().startsWith(INLINE_NAME_PREFIX)) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "正文内联配图请通过文档编辑或清理未引用资源处理");
        }
        // 定向 LIKE 查询替代 findAllContents 全量载入内存（2026-10-13 审查 M8，同 C4）
        boolean referenced = f.getUrl() != null
                && (docRepo.countContentLike("%" + f.getUrl() + "%") > 0
                    || sharedDocRepo.countContentLike("%" + f.getUrl() + "%") > 0);
        boolean objectDeleted = false;
        if (!referenced) {
            try {
                svc.deleteByUrl(f.getUrl());
                objectDeleted = true;
            } catch (Exception e) {
                // 物理删除失败不影响登记解除，但必须留下痕迹：此前 catch 里什么都不做，
                // 「记录没了、文件还能公开访问」这种问题只能靠外部测试发现（N71）
                log.warn("删除物理文件失败，记录已解除登记：id={} url={} err={}", id, f.getUrl(), e.getMessage());
            }
        }
        fileRepo.delete(f);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        // 被正文引用时按设计只解除登记；否则如实告知对象是否删掉，便于调用方判断链接还能不能用
        out.put("objectDeleted", objectDeleted);
        return out;
    }
}
