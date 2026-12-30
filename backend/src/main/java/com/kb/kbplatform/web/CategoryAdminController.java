/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.Category;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.CategoryService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/categories")
public class CategoryAdminController {

    private final CategoryService svc;

    public CategoryAdminController(CategoryService svc) { this.svc = svc; }

    /** 管理员 / 分类标签管理权限：新建分类（可指定父级，形成分类树） */
    @PostMapping
    public Category create(@RequestAttribute("kbUser") TokenClaims c, @RequestBody Map<String, Object> body) {
        requirePerm(c);
        return svc.create(str(body.get("name")), lng(body.get("parentId")), str(body.get("slug")), intv(body.get("sortOrder")));
    }

    /** 管理员 / 分类标签管理权限：更新分类 */
    @PutMapping("/{id}")
    public Category update(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id,
                           @RequestBody Map<String, Object> body) {
        requirePerm(c);
        return svc.update(id, str(body.get("name")), lng(body.get("parentId")), str(body.get("slug")), intv(body.get("sortOrder")));
    }

    /** 管理员 / 分类标签管理权限：删除分类（有子分类时拒绝） */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("kbUser") TokenClaims c, @PathVariable Long id) {
        requirePerm(c);
        svc.delete(id);
        return Map.of("ok", true);
    }

    private void requirePerm(TokenClaims c) {
        if (c == null || (!c.isAdmin() && !c.hasPerm("TAXONOMY_MANAGE"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要分类标签管理权限");
        }
    }

    private String str(Object o) { return o == null ? null : String.valueOf(o); }
    private Long lng(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try { return Long.valueOf(s); } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "父分类 ID 格式不正确");
        }
    }
    private Integer intv(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try { return Integer.valueOf(s); } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "排序值必须是整数");
        }
    }
}
