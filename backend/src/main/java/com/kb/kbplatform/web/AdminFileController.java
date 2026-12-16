/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.Software;
import com.kb.kbplatform.repository.DocumentRepository;
import com.kb.kbplatform.repository.SoftwareRepository;
import com.kb.kbplatform.repository.UploadedFileRepository;
import com.kb.kbplatform.security.Perm;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.FileService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@RestController
@RequestMapping("/api/admin/files")
public class AdminFileController {

    private static final Pattern AUDIO_EXT = Pattern.compile("\\.(mp3|wav|ogg|webm|m4a|flac|aac)$", Pattern.CASE_INSENSITIVE);

    private final FileService fileSvc;
    private final DocumentRepository docRepo;
    private final UserRepository userRepo;
    private final UploadedFileRepository fileRepo;
    private final SoftwareRepository softwareRepo;

    public AdminFileController(FileService fileSvc, DocumentRepository docRepo, UserRepository userRepo,
                              UploadedFileRepository fileRepo, SoftwareRepository softwareRepo) {
        this.fileSvc = fileSvc;
        this.docRepo = docRepo;
        this.userRepo = userRepo;
        this.fileRepo = fileRepo;
        this.softwareRepo = softwareRepo;
    }

    /** 孤儿文件列表（仅管理员）：未被任何文档/用户头像引用的上传文件。
     *  服务端分页 + 类型/关键字过滤：孤儿集需要全量扫描（目录遍历 + 正文正则），
     *  但响应体按页截断，前端不再一次性接收整个列表。 */
    @GetMapping("/orphans")
    public Map<String, Object> orphans(@RequestAttribute("kbUser") TokenClaims c,
                                       @RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int size,
                                       @RequestParam(defaultValue = "all") String kind,
                                       @RequestParam(required = false) String q) {
        requireAdminView(c);
        Set<String> used = new HashSet<>(userRepo.findAllUploadAvatars());
        used.addAll(userRepo.findAllPendingUploadAvatars());   // 待审头像同样占用上传目录，避免被当孤儿清掉
        // 「我的文件」在册文件也算在用：用户传上来还没插进文档时，正文/头像里都搜不到它，
        // 只按"文档引用 + 头像"判定会把它当孤儿删掉，而登记记录还在 → 文件中心裂图。
        used.addAll(fileRepo.findAllUrls());
        // 软件库在架条目的安装包与图标同样在用：不计入的话在架安装包会被当成孤儿，
        // 在孤儿清理页一键清掉（N161：ChromeSetup 的 exe 就在第一条）
        for (Software sw : softwareRepo.findAll()) {
            if (sw.getFileUrl() != null && !sw.getFileUrl().isBlank()) used.add(sw.getFileUrl());
            if (sw.getIconUrl() != null && !sw.getIconUrl().isBlank()) used.add(sw.getIconUrl());
        }
        List<Map<String, Object>> all = fileSvc.findOrphans(docRepo.findAllContents(), used);

        // 类型统计（过滤前）
        // 按扩展名分三类：原先把「非音频」全算图片，17 个 exe 安装包也被计成「图片（17）」
        long imageCount = all.stream().filter(f -> isImage(str(f.get("url")))).count();
        long audioCount = all.stream().filter(f -> isAudio(str(f.get("url")))).count();
        long otherCount = all.size() - imageCount - audioCount;

        // 过滤：类型（all/image/audio）+ 路径关键字
        String kw = (q == null) ? "" : q.trim().toLowerCase();
        List<Map<String, Object>> filtered = all.stream().filter(f -> {
            String url = str(f.get("url"));
            if ("image".equals(kind) && !isImage(url)) return false;
            if ("audio".equals(kind) && !isAudio(url)) return false;
            if ("other".equals(kind) && (isImage(url) || isAudio(url))) return false;
            return kw.isEmpty() || url.toLowerCase().contains(kw);
        }).toList();

        // 分页切片（参数钳制，防越界/超大页）
        int p = Math.max(1, page);
        int s = Math.min(Math.max(1, size), 200);
        int total = filtered.size();
        int from = Math.min((p - 1) * s, total);
        int to = Math.min(from + s, total);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", filtered.subList(from, to));
        result.put("total", total);
        result.put("page", p);
        result.put("size", s);
        result.put("imageCount", imageCount);
        result.put("audioCount", audioCount);
        result.put("otherCount", otherCount);
        return result;
    }

    private static final java.util.regex.Pattern IMAGE_EXT =
            java.util.regex.Pattern.compile("\\.(png|jpe?g|gif|webp|bmp|svg)(\\?|$)", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static boolean isImage(String url) {
        return url != null && IMAGE_EXT.matcher(url).find();
    }

    private static boolean isAudio(String url) {
        return url != null && AUDIO_EXT.matcher(url).find();
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    /** 删除单个孤儿文件（仅管理员） */
    @DeleteMapping("/orphan")
    public Map<String, Object> deleteOrphan(@RequestAttribute("kbUser") TokenClaims c,
                                            @RequestParam String url) {
        requireAdmin(c);
        fileSvc.deleteByUrl(url);
        return Map.of("ok", true);
    }

    private void requireAdmin(TokenClaims c) {
        if (c == null || !c.isAdmin()) {
            throw new ResponseStatusException(FORBIDDEN, "需要管理员权限");
        }
    }

    /** 只读浏览：ADMIN 或持有 ADMIN_VIEW（后台只读浏览权限，供演示账号查看） */
    private void requireAdminView(TokenClaims c) {
        if (c == null || (!c.isAdmin() && !c.hasPerm(Perm.ADMIN_VIEW))) {
            throw new ResponseStatusException(FORBIDDEN, "需要管理员权限");
        }
    }
}
