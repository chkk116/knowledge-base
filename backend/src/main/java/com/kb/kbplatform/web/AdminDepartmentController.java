/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.Department;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.OrgService;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@RestController
@RequestMapping("/api/admin/departments")
public class AdminDepartmentController {

    private final OrgService orgService;

    public AdminDepartmentController(OrgService orgService) {
        this.orgService = orgService;
    }

    private void requirePerm(TokenClaims c, String code) {
        if (c == null || !c.hasPerm(code)) {
            throw new ResponseStatusException(FORBIDDEN, "需要「" + code + "」权限");
        }
    }

    /** 部门负责人（非 USER_MANAGE）只能管自己部门及下级的成员，不能动全公司结构 */
    private void requireUserManageOrLeader(TokenClaims c, Long deptId) {
        if (c != null && c.hasPerm("USER_MANAGE")) return;
        if (c != null && orgService.canManageDept(c.userId(), deptId)) return;
        throw new ResponseStatusException(FORBIDDEN, "需要「USER_MANAGE」权限或是该部门的负责人");
    }

    /** 部门列表（按排序号升序，前端按 parentId 自组装成树）。
     *  部门负责人只能看到自己负责的部门及其下级。 */
    @GetMapping
    public List<Department> list(@RequestAttribute("kbUser") TokenClaims c) {
        if (c != null && c.hasPerm("USER_MANAGE")) return orgService.listDepartments();
        if (c != null && orgService.isDeptLeader(c.userId())) {
            return orgService.listDepartmentsForLeader(c.userId());
        }
        throw new ResponseStatusException(FORBIDDEN, "需要「USER_MANAGE」权限");
    }

    /** 新建部门 */
    @PostMapping
    public Department create(@RequestAttribute("kbUser") TokenClaims c,
                             @RequestBody OrgService.DeptReq r) {
        requirePerm(c, "USER_MANAGE");
        return orgService.createDepartment(r);
    }

    /** 修改部门 */
    @PutMapping("/{id}")
    public Department update(@RequestAttribute("kbUser") TokenClaims c,
                            @PathVariable Long id,
                            @RequestBody OrgService.DeptReq r) {
        requirePerm(c, "USER_MANAGE");
        return orgService.updateDepartment(id, r);
    }

    /** 删除部门（存在子部门或仍有成员时不可删） */
    @DeleteMapping("/{id}")
    public java.util.Map<String, Object> delete(@RequestAttribute("kbUser") TokenClaims c,
                                                @PathVariable Long id) {
        requirePerm(c, "USER_MANAGE");
        orgService.deleteDepartment(id);
        return java.util.Map.of("ok", true);
    }

    /**
     * 移动部门（拖拽改层级与排序）：body { parentId, sortOrder }。
     * 服务端校验防成环与层级上限，前端拖拽只是交互入口。
     */
    @PutMapping("/{id}/move")
    public Department move(@RequestAttribute("kbUser") TokenClaims c,
                           @PathVariable Long id,
                           @RequestBody java.util.Map<String, Object> body) {
        requirePerm(c, "USER_MANAGE");
        Long parentId = lng(body == null ? null : body.get("parentId"));
        Integer sortOrder = intOf(body == null ? null : body.get("sortOrder"));
        return orgService.moveDepartment(id, parentId, sortOrder);
    }

    private static Long lng(Object o) {
        if (o == null || String.valueOf(o).isBlank() || "null".equals(String.valueOf(o))) return null;
        try { return Long.valueOf(String.valueOf(o).trim()); } catch (NumberFormatException e) { return null; }
    }

    private static Integer intOf(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try { return Integer.valueOf(String.valueOf(o).trim()); } catch (NumberFormatException e) { return null; }
    }

    /** 某部门的直属成员列表（N166：部门管理页按需拉取，返回安全脱敏视图） */
    @GetMapping("/{id}/members")
    public List<java.util.Map<String, Object>> members(@RequestAttribute("kbUser") TokenClaims c,
                                                       @PathVariable Long id) {
        requireUserManageOrLeader(c, id);
        return orgService.listDepartmentMemberViews(id);
    }

    /** 加成员时的候选用户搜索（部门负责人没有 USER_MANAGE，不能走 /admin/users）：
     *  只返回选人需要的字段；部门负责人仅能检索未分配部门或所辖部门子树内的启用用户。 */
    @GetMapping("/{id}/candidates")
    public List<java.util.Map<String, Object>> candidates(@RequestAttribute("kbUser") TokenClaims c,
                                                           @PathVariable Long id,
                                                           @RequestParam(required = false, defaultValue = "") String keyword) {
        requireUserManageOrLeader(c, id);
        boolean fullManage = c != null && c.hasPerm("USER_MANAGE");
        return orgService.searchCandidates(id, keyword, c == null ? null : c.userId(), fullManage);
    }

    /** 批量加入成员：{ userIds: [..] }（管理员可跨部门调配；部门负责人仅可调配无部门或所辖部门子树内的成员） */
    @PostMapping("/{id}/members")
    public java.util.Map<String, Object> addMembers(@RequestAttribute("kbUser") TokenClaims c,
                                                    @PathVariable Long id,
                                                    @RequestBody java.util.Map<String, List<Long>> body) {
        requireUserManageOrLeader(c, id);
        boolean fullManage = c != null && c.hasPerm("USER_MANAGE");
        int n = orgService.assignMembers(id, body == null ? null : body.get("userIds"),
                c == null ? null : c.userId(), fullManage);
        return java.util.Map.of("ok", true, "count", n);
    }

    /** 调动成员：把本部门某成员调到 targetDeptId（源/目标部门都需有管理权限） */
    @PostMapping("/{id}/members/{userId}/transfer")
    public java.util.Map<String, Object> transferMember(@RequestAttribute("kbUser") TokenClaims c,
                                                        @PathVariable Long id,
                                                        @PathVariable Long userId,
                                                        @RequestBody java.util.Map<String, Object> body) {
        requireUserManageOrLeader(c, id);
        Long targetId = lng(body == null ? null : body.get("targetDeptId"));
        if (targetId == null) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "请选择目标部门");
        }
        // 目标部门也要在管理范围内：负责人不能把人调到自己管不到的部门
        requireUserManageOrLeader(c, targetId);
        orgService.transferMember(id, userId, targetId);
        return java.util.Map.of("ok", true);
    }

    /** 移出单个成员 */
    @DeleteMapping("/{id}/members/{userId}")
    public java.util.Map<String, Object> removeMember(@RequestAttribute("kbUser") TokenClaims c,
                                                      @PathVariable Long id,
                                                      @PathVariable Long userId) {
        requireUserManageOrLeader(c, id);
        orgService.removeMember(id, userId);
        return java.util.Map.of("ok", true);
    }
}
