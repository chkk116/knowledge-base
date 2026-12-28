/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.PasswordUtil;
import com.kb.kbplatform.security.Perm;
import com.kb.kbplatform.service.OrgService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.security.SecureRandom;

/**
 * 账号管理（仅管理员调用）：增删改、启用/禁用、角色（权限）分配。
 * 角色校验集中在此处，控制器只负责“是否为管理员”的门禁。
 */
@Service
public class AdminService {

    private final UserRepository userRepo;
    private final OrgService orgService;

    private final com.kb.kbplatform.service.AccountDeletionService deletionService;

    public AdminService(UserRepository userRepo, OrgService orgService, com.kb.kbplatform.service.AccountDeletionService deletionService) {
        this.deletionService = deletionService;
        this.userRepo = userRepo;
        this.orgService = orgService;
    }

    /** 按 id 取单个用户（不存在抛 404）。
     *  旧实现是 listUsers() = findAll() 全表加载后 stream 过滤取一条，改用主键直查。 */
    public User getUser(Long id) {
        return userRepo.findById(id).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "用户不存在"));
    }

    /** 审计用：按 id 取用户名（不存在返回 null） */
    public String usernameOf(Long id) {
        return userRepo.findById(id).map(User::getUsername).orElse(null);
    }

    /** 取用户详情（安全视图，不含密码），含已分配角色 id 列表，供管理后台编辑表单预填 */
    public java.util.Map<String, Object> getUserDetail(Long id) {
        User u = getUser(id);
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("displayName", u.getDisplayName());
        m.put("role", u.getRole());
        m.put("enabled", u.isEnabled());
        m.put("permissions", u.getPermissions() == null ? "" : u.getPermissions());
        m.put("storageQuota", u.getStorageQuota());
        m.put("departmentId", u.getDepartmentId());
        m.put("roleIds", orgService.getUserRoleIds(id));
        m.put("email", u.getEmail());
        m.put("gender", u.getGender() == null ? "" : u.getGender());
        m.put("position", u.getPosition() == null ? "" : u.getPosition());
        m.put("employeeNo", u.getEmployeeNo() == null ? "" : u.getEmployeeNo());
        m.put("personalSpaceEnabled", !Boolean.FALSE.equals(u.getPersonalSpaceEnabled()));
        m.put("createdAt", u.getCreatedAt() == null ? "" : u.getCreatedAt().toString());
        return m;
    }

    /** 管理员用户检索 + 排序 + 分页。
     *  sort=newest 按注册时间倒序；sort=points 按积分倒序；sort=role 按角色升序。
     *  role 为空表示不按角色过滤；enabled 为 null 表示不按启用态过滤（false=仅禁用）。
     *  其余/缺省按注册时间倒序。 */
    public Page<User> searchUsers(String keyword, String role, Boolean enabled, String sort, int page, int size) {
        return searchUsers(keyword, role, enabled, sort, page, size, false);
    }

    /** includeDeleted=true 时才把自助注销（用户名改成 deleted_ 前缀的软删除账号）列出来 */
    public Page<User> searchUsers(String keyword, String role, Boolean enabled, String sort, int page, int size, boolean includeDeleted) {
        return searchUsers(keyword, role, enabled, sort, page, size, includeDeleted, null);
    }

    /** N166：带 departmentId 的重载——传了部门 id 就只回该部门直属成员 */
    public Page<User> searchUsers(String keyword, String role, Boolean enabled, String sort, int page, int size,
                                  boolean includeDeleted, Long departmentId) {
        Sort s;
        if ("points".equals(sort)) {
            s = Sort.by(Sort.Direction.DESC, "points");
        } else if ("role".equals(sort)) {
            s = Sort.by(Sort.Direction.ASC, "role").and(Sort.by(Sort.Direction.DESC, "createdAt"));
        } else {
            s = Sort.by(Sort.Direction.DESC, "createdAt");
        }
        if (size <= 0 || size > 100) size = 15;
        if (page < 0) page = 0;
        String kw = keyword == null ? "" : keyword.trim();
        return userRepo.search(kw,
                role == null || role.isBlank() ? null : role.trim().toUpperCase(),
                enabled, departmentId, !includeDeleted, PageRequest.of(page, size, s));
    }

    @Transactional(rollbackFor = Exception.class)
    public User createUser(CreateReq r) {
        String weak = com.kb.kbplatform.security.PasswordPolicy.check(r.password, r.username);
        if (weak != null) {
            throw new IllegalArgumentException(weak);
        }
        // 与注册同源校验：用户名含竖线会破坏令牌载荷分段，导致该账号永远无法登录（F17）
        String username = com.kb.kbplatform.security.UsernamePolicy.normalize(r.username);
        if (userRepo.findByUsername(username).isPresent()) {
            throw new IllegalArgumentException("用户名已存在");
        }
        User u = new User();
        u.setUsername(username);
        u.setPassword(PasswordUtil.encode(r.password));
        u.setRole(normalizeRole(r.role));
        u.setPermissions(normalizePerms(r.permissions));
        u.setDisplayName(r.displayName == null || r.displayName.isBlank()
                ? username : r.displayName.trim());
        // 邮箱：可空；填了必须像个邮箱（不做 DNS 校验，内网域名也要允许）
        if (r.email != null && !r.email.isBlank()) {
            String mail = r.email.trim();
            if (mail.length() > 200 || !mail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
                throw new IllegalArgumentException("邮箱格式不正确：" + mail);
            }
            u.setEmail(mail);
        }
        if (r.gender != null) {
            String g = r.gender.trim();
            if (!g.isEmpty() && !java.util.Set.of("男", "女", "保密").contains(g)) {
                throw new IllegalArgumentException("性别只能是 男 / 女 / 保密");
            }
            u.setGender(g.isEmpty() ? null : g);
        }
        if (r.position != null) u.setPosition(r.position.trim().isEmpty() ? null : r.position.trim());
        if (r.employeeNo != null) u.setEmployeeNo(r.employeeNo.trim().isEmpty() ? null : r.employeeNo.trim());
        if (r.personalSpaceEnabled != null) u.setPersonalSpaceEnabled(r.personalSpaceEnabled);
        u.setEnabled(r.enabled == null || r.enabled);
        // 创建时管理员就能分配配额，之前只在 updateUser 里处理，建号时填的配额被静默丢掉
        if (r.storageQuota != null) {
            if (r.storageQuota < 0) throw new IllegalArgumentException("存储配额不能为负数");
            u.setStorageQuota(r.storageQuota == 0L ? null : r.storageQuota);
        }
        User saved = userRepo.save(u);
        // 新用户尚未登录、无旧 token；分配角色/部门不触发 tokenVersion 自增
        if (r.roleIds != null) orgService.setUserRoles(saved.getId(), r.roleIds);
        if (r.departmentId != null) orgService.setUserDepartment(saved.getId(), r.departmentId);
        return saved;
    }

    /** 用户名是否已存在（批量导入的 dryRun 也要能查重，不能只看 createUser 的抛错） */
    public boolean usernameExists(String username) {
        if (username == null || username.isBlank()) return false;
        return userRepo.findByUsername(username.trim()).isPresent();
    }

    /** 审计/控制器用：按 id 取用户（不存在抛异常） */
    public User requireUser(Long id) {
        return userRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    }

    @Transactional(rollbackFor = Exception.class)
    public User updateUser(Long id, UpdateReq r) {
        User u = userRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        // 身份类字段（角色 / 权限 / 启用状态）一旦变更，必须让该用户的旧 token 立即失效。
        // 因为 AuthFilter 的鉴权完全读取 token 内的 role/permissions 快照，不回查数据库；
        // 若不递增 tokenVersion，被降权/撤销权限的用户在 token 剩余有效期内仍保有原权限。
        boolean identityChanged = false;

        if (r.displayName != null && !r.displayName.isBlank()) {
            u.setDisplayName(r.displayName.trim());
        }
        if (r.role != null && !r.role.isBlank()) {
            String oldRole = u.getRole();
            u.setRole(normalizeRole(r.role));
            // 角色改为 ADMIN 时清空细粒度权限（ADMIN 隐式拥有全部，无需冗余存储）
            if ("ADMIN".equals(u.getRole())) u.setPermissions("");
            if (!java.util.Objects.equals(oldRole, u.getRole())) identityChanged = true;
        }
        if (r.permissions != null) {
            String oldPerms = u.getPermissions() == null ? "" : u.getPermissions();
            String newPerms = normalizePerms(r.permissions);
            u.setPermissions(newPerms);
            if (!oldPerms.equals(newPerms)) identityChanged = true;
        }
        // 资料字段：允许清空（传空串即清），故不能用 isBlank 判断；仅在做有效性校验时校验非空值
        if (r.email != null) {
            String mail = r.email.trim();
            if (!mail.isEmpty() && !mail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
                throw new IllegalArgumentException("邮箱格式不正确");
            }
            u.setEmail(mail.isEmpty() ? null : mail);
        }
        if (r.gender != null) {
            String g = r.gender.trim();
            if (!g.isEmpty() && !java.util.Set.of("男", "女", "保密").contains(g)) {
                throw new IllegalArgumentException("性别只能是 男 / 女 / 保密");
            }
            u.setGender(g.isEmpty() ? null : g);
        }
        if (r.bio != null) {
            String bio = r.bio.trim();
            u.setBio(bio.isEmpty() ? null : bio);
        }
        // 职位 / 工号：空串表示清空
        if (r.position != null) {
            String p = r.position.trim();
            u.setPosition(p.isEmpty() ? null : p);
        }
        if (r.employeeNo != null) {
            String e = r.employeeNo.trim();
            u.setEmployeeNo(e.isEmpty() ? null : e);
        }
        if (r.password != null && !r.password.isBlank()) {
            String weak2 = com.kb.kbplatform.security.PasswordPolicy.check(r.password, null);
            if (weak2 != null) throw new IllegalArgumentException(weak2);
            u.setPassword(PasswordUtil.encode(r.password));
            u.setTokenVersion(u.getTokenVersion() + 1);   // 管理员改用户密码后，旧 token 立即失效
        }
        if (r.enabled != null) {
            boolean oldEnabled = u.isEnabled();
            u.setEnabled(r.enabled);
            if (oldEnabled != u.isEnabled()) identityChanged = true;
        }
        if (r.storageQuota != null) {
            // 负数会让账号永久超出配额、上传全失败且看不出原因；0 表示恢复系统默认 5GB
            if (r.storageQuota < 0) throw new IllegalArgumentException("存储配额不能为负数");
            u.setStorageQuota(r.storageQuota == 0L ? null : r.storageQuota);
        }
        if (r.personalSpaceEnabled != null) {
            u.setPersonalSpaceEnabled(r.personalSpaceEnabled);
        }
        // 部门 / 角色变更同样影响有效权限，需令旧 token 失效（显式传 clearDepartment=true 时支持清空所属部门）
        if (Boolean.TRUE.equals(r.clearDepartment) && r.departmentId != null) {
            // 两个字段互相矛盾：原来会静默走「指定部门」分支把清空意图丢掉，直接拒绝让调用方改对
            throw new IllegalArgumentException("清空所属部门与指定部门不能同时提交");
        }
        if (Boolean.TRUE.equals(r.clearDepartment)) {
            if (u.getDepartmentId() != null) {
                orgService.setUserDepartment(u.getId(), null);
                identityChanged = true;
            }
        } else if (r.departmentId != null) {
            Long oldDept = u.getDepartmentId();
            if (!java.util.Objects.equals(oldDept, r.departmentId)) {
                orgService.setUserDepartment(u.getId(), r.departmentId);   // 同事务内即更新托管实体 u
                identityChanged = true;
            }
        }
        if (r.roleIds != null) {
            java.util.List<Long> old = orgService.getUserRoleIds(u.getId());
            if (!new java.util.HashSet<>(old).equals(new java.util.HashSet<>(r.roleIds))) {
                orgService.setUserRoles(u.getId(), r.roleIds);
                identityChanged = true;
            }
        }
        if (identityChanged) {
            u.setTokenVersion(u.getTokenVersion() + 1);   // 角色/权限/启用状态变更 → 旧 token 立即失效
        }
        return userRepo.save(u);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long id) {
        deleteUser(id, null);
    }

    /** 管理员删除用户（带执行管理员 id）：被删者名下团队空间所有者转给执行删除的管理员 */
    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long id, Long actorAdminId) {
        User u = userRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        // 演示账号是公共演示入口，管理员误删会让演示功能整体失效（外部复审 2026-10-09）；
        // 如确需删除，先在用户管理中移除其 DEMO_MODE 权限标记
        if (com.kb.kbplatform.security.Perm.isDemo(u.getPermissions())) {
            throw new IllegalArgumentException("演示账号不支持删除；如需处理请先移除其 DEMO_MODE 权限标记");
        }
        // 走统一注销链路：软删除 + 个人数据清理 + 授权失效（直接 deleteById 会残留角色/权限，
        // 且让唯一管理员计数虚高——外部复审 2026-10-09）
        deletionService.deleteByAdmin(u, actorAdminId);
    }

    /** 管理员重置密码：生成 10 位随机密码并写回（原密码失效），返回明文供管理员转交用户（无 SMTP 故不发邮件） */
    @Transactional(rollbackFor = Exception.class)
    public String resetPassword(Long id) {
        User u = userRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        String raw = genRandomPassword();
        u.setPassword(PasswordUtil.encode(raw));
        u.setTokenVersion(u.getTokenVersion() + 1);   // 管理员重置密码后，旧 token 立即失效
        userRepo.save(u);
        return raw;
    }

    /** 生成 10 位不含易混淆字符的随机密码 */
    private static String genRandomPassword() {
        final String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder(10);
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    @Transactional(rollbackFor = Exception.class)
    public User toggleUser(Long id, boolean enabled) {
        User u = userRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        u.setEnabled(enabled);
        return userRepo.save(u);
    }

    private String normalizeRole(String role) {
        if (role == null) return "USER";
        String r = role.trim().toUpperCase();
        return "ADMIN".equals(r) ? "ADMIN" : "USER";
    }

    /** 规范化权限码串：仅保留白名单内的码，去重、去空、逗号分隔；非法内容丢弃 */
    private String normalizePerms(String perms) {
        if (perms == null || perms.isBlank()) return "";
        // Set 精确去重（外部审查 2026-10-11：原 sb.indexOf 子串匹配会把 "STATS_VIEW" 与
        // "STATS_VIEW_EXTENDED" 之类误判为已存在；用有序 Set 顺便保持原顺序）
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        for (String p : perms.split(",")) {
            String t = p.trim().toUpperCase();
            if (Perm.WHITELIST.contains(t)) seen.add(t);
        }
        return String.join(",", seen);
    }

    // ---- 请求 DTO ----
    public static class CreateReq {
        public String username;
        public String password;
        public String role;
        public String displayName;
        public String email;         // 邮箱（批量导入/新建用户可填）
        public String gender;        // 性别（男 / 女 / 保密，可空）
        public Boolean enabled;
        public String permissions;   // 细粒度权限码（逗号分隔），仅 ADMIN 操作者可下发
        public Long storageQuota;    // 个人存储总容量（字节）；null = 系统默认 5GB
        public java.util.List<Long> roleIds;   // 分配的角色 id 列表（kb_role.id）
        public Long departmentId;                // 所属部门 id（kb_department.id）
        public String position;                  // 职位（可选）
        public String employeeNo;                // 工号（可选）
        public Boolean personalSpaceEnabled;     // 是否自动创建个人空间（批量导入默认 false）
    }

    public static class UpdateReq {
        public String displayName;
        public String role;
        public String password;
        public Boolean enabled;
        public String permissions;   // 细粒度权限码（逗号分隔）
        public Long storageQuota;    // 个人存储总容量（字节）；0 = 恢复系统默认 5GB
        public java.util.List<Long> roleIds;   // 角色 id 列表（整体替换）
        public Long departmentId;                // 所属部门 id
        public Boolean clearDepartment;          // 显式清空所属部门（与局部更新的 departmentId=null 区分）
        public Boolean personalSpaceEnabled;     // 是否允许自动创建个人空间
        // 以下为「可编辑的资料字段」（2026-09-13 起管理员也能直接改，此前仅用户自己在个人资料页可改）
        public String email;                     // 邮箱，空串表示清空
        public String gender;                     // 男 / 女 / 保密，空串表示清空
        public String bio;                        // 个人简介，空串表示清空
        public String position;                   // 职位，空串表示清空
        public String employeeNo;                 // 工号，空串表示清空
    }
}
