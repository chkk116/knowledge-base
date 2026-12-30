/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.Software;
import com.kb.kbplatform.repository.SoftwareRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.*;

/** 用户端：软件库浏览与下载（登录可见）。 */
@RestController
@RequestMapping("/api/software")
public class SoftwareController {

    private final SoftwareRepository repo;

    public SoftwareController(SoftwareRepository repo) {
        this.repo = repo;
    }

    /** 上架软件列表（前端按 category/platform 分组；这里一次返回，量级小） */
    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String category,
                                          @RequestParam(required = false) String platform,
                                          @RequestParam(required = false) String keyword) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Software s : repo.findByEnabledTrueOrderBySortOrderAscUpdatedAtDesc()) {
            if (category != null && !category.isBlank() && !category.equals(s.getCategory())) continue;
            if (platform != null && !platform.isBlank() && !platform.equalsIgnoreCase(s.getPlatform())) continue;
            if (!kw.isEmpty() && !(safe(s.getName()).toLowerCase().contains(kw)
                    || safe(s.getSummary()).toLowerCase().contains(kw))) continue;
            out.add(view(s));
        }
        return out;
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Software s = repo.findById(id).orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "软件不存在"));
        if (!Boolean.TRUE.equals(s.getEnabled())) throw new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "软件已下架");
        return view(s);
    }

    /** 下载：先校验地址协议并累加下载量，再 302 到文件地址 */
    @GetMapping("/{id}/download")
    @Transactional
    public ResponseEntity<Void> download(@PathVariable Long id) {
        Software s = repo.findById(id).orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "软件不存在"));
        if (!Boolean.TRUE.equals(s.getEnabled())) throw new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "软件已下架");
        URI target = parseSafeDownloadUri(s.getFileUrl());
        repo.incrementDownload(id);
        return ResponseEntity.status(302).location(target).build();
    }

    /** 允许站内 /uploads/... 相对路径或合法 http/https 绝对 URL，拒绝 javascript:/data:/file://// 与穿越 */
    public static URI parseSafeDownloadUri(String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty() || u.indexOf('\\') >= 0 || u.contains("..")) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "安装包地址无效");
        }
        if (u.startsWith("/")) {
            if (u.startsWith("//") || !u.startsWith("/uploads/")) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "站内安装包地址须以 /uploads/ 开头");
            }
            try {
                return URI.create(u);
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "安装包地址格式不正确");
            }
        }
        URI uri;
        try {
            uri = URI.create(u);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "安装包地址格式不正确");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ((!"http".equals(scheme) && !"https".equals(scheme)) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "安装包地址只支持 http/https 或 /uploads/ 路径");
        }
        return uri;
    }

    private Map<String, Object> view(Software s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("name", s.getName());
        m.put("summary", s.getSummary());
        m.put("description", s.getDescription());
        m.put("category", s.getCategory());
        m.put("platform", s.getPlatform());
        m.put("versionName", s.getVersionName());
        m.put("versionCode", s.getVersionCode());
        m.put("fileUrl", s.getFileUrl());
        m.put("fileSize", s.getFileSize());
        m.put("checksum", s.getChecksum());
        m.put("iconUrl", s.getIconUrl());
        m.put("publisher", s.getPublisher());
        m.put("downloadCount", s.getDownloadCount());
        m.put("updatedAt", s.getUpdatedAt() == null ? "" : s.getUpdatedAt().toString());
        return m;
    }

    private static String safe(String s) { return s == null ? "" : s; }
}
