/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.security;

import com.kb.kbplatform.domain.ApiKey;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.service.ApiKeyService;
import com.kb.kbplatform.service.LoginSessionService;
import com.kb.kbplatform.service.OrgService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * AuthFilter 表格驱动测试（路径 + 方法 + 角色/权限 → HTTP 状态码与放行结果）。
 *
 * 直接使用真实 TokenUtil 签名/验签、真实 TokenClaims/Perm/IpAllowList/ApiKeyService.narrow 逻辑，
 * 仅 mock 数据访问层，确保全站门禁规则（公开白名单、路径规范化、管理细粒度权限、
 * 演示账号只读与敏感日志拦截、会话吊销、API Key 作用域收窄与 IP 白名单）均有自动化回归保护。
 */
class AuthFilterTest {

    private static final String SECRET = "unit-test-hmac-secret-at-least-32-bytes-long";
    private static final long TTL_MS = 3_600_000L;

    private static final long UID_USER = 10L;
    private static final long UID_ADMIN = 1L;
    private static final long UID_FULL_PERM = 11L;
    private static final long UID_DEMO = 12L;
    private static final long UID_DEPT_LEADER = 13L;
    private static final long UID_PERM = 20L;

    private UserRepository userRepo;
    private ApiKeyService apiKeyService;
    private OrgService orgService;
    private LoginSessionService loginSessionService;
    private AuthFilter filter;

    private record Actor(String label, String role, String perms, Long userId, boolean deptLeader) {
        static final Actor ANON = new Actor("ANON", null, "", null, false);
        static final Actor USER = new Actor("USER", "USER", "", UID_USER, false);
        static final Actor ADMIN = new Actor("ADMIN", "ADMIN", "", UID_ADMIN, false);
        static final Actor FULL_PERM_USER = new Actor(
                "FULL_PERM_USER", "USER", String.join(",", Perm.ADMIN_PERM_SET), UID_FULL_PERM, false);
        static final Actor DEMO = new Actor(
                "DEMO", "USER",
                "DEMO_MODE,ADMIN_VIEW,USER_MANAGE,DOC_REVIEW,SHARE_VIEW,AI_MANAGE,ASSET_MANAGE,LOGIN_LOG_VIEW,AUDIT_VIEW",
                UID_DEMO, false);
        static final Actor DEPT_LEADER = new Actor("DEPT_LEADER", "USER", "", UID_DEPT_LEADER, true);

        static Actor perm(String code) {
            return new Actor("PERM(" + code + ")", "USER", code, UID_PERM, false);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        apiKeyService = mock(ApiKeyService.class);
        orgService = mock(OrgService.class);
        loginSessionService = mock(LoginSessionService.class);
        filter = new AuthFilter(SECRET, userRepo, apiKeyService, orgService, loginSessionService);

        when(loginSessionService.isActive(anyString(), anyLong(), anyLong())).thenReturn(true);
        when(orgService.isDeptLeader(anyLong())).thenReturn(false);
        when(orgService.isDeptLeader(UID_DEPT_LEADER)).thenReturn(true);
    }

    private User enabledUser(long id, String username, String role, long tokenVersion) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setRole(role);
        u.setEnabled(true);
        u.setTokenVersion(tokenVersion);
        return u;
    }

    private record ExecResult(int status, boolean passedToChain, TokenClaims claims, String body) {}

    private ExecResult dispatch(String method, String uri, Actor actor) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.setRemoteAddr("203.0.113.10");
        if (actor.userId() != null) {
            User u = enabledUser(actor.userId(), actor.label().toLowerCase(), actor.role(), 1L);
            when(userRepo.findById(actor.userId())).thenReturn(Optional.of(u));
            String token = TokenUtil.generate(
                    SECRET, actor.userId(), u.getUsername(), actor.role(), actor.perms(), TTL_MS, 1L, "sess-1");
            req.addHeader("Authorization", "Bearer " + token);
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, res, chain);
        boolean passed = chain.getRequest() != null;
        return new ExecResult(res.getStatus(), passed, (TokenClaims) req.getAttribute("kbUser"), res.getContentAsString());
    }

    // ==================== 1. 路径规范化 / 私有目录 / CORS 预检 ====================

    static Stream<Arguments> pathGuardMatrix() {
        return Stream.of(
                // 含 % / ; / // / /./ / /.. 一律 400 拦死，防止 Spring 路径解码绕过 /api/admin 前缀判定
                Arguments.of("GET", "/api/%61dmin/ai/models", Actor.ADMIN, 400),
                Arguments.of("GET", "/api;x=1/admin/users", Actor.ADMIN, 400),
                Arguments.of("GET", "/api//admin/users", Actor.ADMIN, 400),
                Arguments.of("GET", "/api/./admin/users", Actor.ADMIN, 400),
                Arguments.of("GET", "/api/docs/../admin/users", Actor.ADMIN, 400),
                // 私信私有附件目录：即便管理员直接访问 /uploads/dm/** 也一律 404
                Arguments.of("GET", "/uploads/dm/2026/secret.png", Actor.ANON, 404),
                Arguments.of("GET", "/uploads/dm/2026/secret.png", Actor.USER, 404),
                Arguments.of("GET", "/uploads/dm/2026/secret.png", Actor.ADMIN, 404),
                // CORS 预检必须匿名放行
                Arguments.of("OPTIONS", "/api/admin/users", Actor.ANON, 200),
                Arguments.of("OPTIONS", "/api/docs", Actor.ANON, 200)
        );
    }

    @ParameterizedTest(name = "{0} {1} [{2}] -> {3}")
    @MethodSource("pathGuardMatrix")
    @DisplayName("路径规范化、私信目录隔离与 CORS 预检矩阵")
    void pathGuardsAndPreflight(String method, String path, Actor actor, int expectedStatus) throws Exception {
        ExecResult r = dispatch(method, path, actor);
        assertEquals(expectedStatus, r.status());
        assertEquals(expectedStatus == 200, r.passedToChain());
    }

    // ==================== 2. 公开白名单 vs 私有内容接口（精确路径 + 方法） ====================

    static Stream<Arguments> publicAndPrivateMatrix() {
        return Stream.of(
                // 公开静态与配置接口
                Arguments.of("GET", "/uploads/2026/pic.png", Actor.ANON, 200),
                Arguments.of("GET", "/api/thumb", Actor.ANON, 200),
                Arguments.of("GET", "/api/public/login-config", Actor.ANON, 200),
                Arguments.of("POST", "/api/public/login-config", Actor.ANON, 401),
                Arguments.of("POST", "/api/public/shared/abc123", Actor.ANON, 200),
                Arguments.of("GET", "/api/public/shared/abc123", Actor.ANON, 200),
                Arguments.of("DELETE", "/api/public/shared/abc123", Actor.ANON, 401),
                Arguments.of("GET", "/error", Actor.ANON, 200),
                // 登录/注册/验证码/找回密码/扫码/SSO 精确放行
                Arguments.of("POST", "/api/auth/login", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/register", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/captcha", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/captcha/slide", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/sso/options", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/sso/ldap/login", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/sso/ticket/exchange", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/sso/oidc/start", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/sso/oidc/start", Actor.ANON, 401),
                Arguments.of("GET", "/api/auth/sso/wechat/callback", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/sso/qq/callback", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/sso/github/callback", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/sso/github/callback", Actor.ANON, 401),
                Arguments.of("GET", "/api/auth/sso/gitee/callback", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/sso/wps/callback", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/qr/ticket", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/qr/status", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/qr/show", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/qr/confirm", Actor.ANON, 401),
                Arguments.of("POST", "/api/auth/qr/scan", Actor.ANON, 401),
                Arguments.of("POST", "/api/auth/reset-password", Actor.ANON, 200),
                Arguments.of("GET", "/api/auth/reset-password/check", Actor.ANON, 200),
                Arguments.of("POST", "/api/auth/forgot-password", Actor.ANON, 200),
                Arguments.of("GET", "/api/mail/oauth/callback", Actor.ANON, 200),
                Arguments.of("GET", "/api/software/42/download", Actor.ANON, 200),
                Arguments.of("POST", "/api/software/42/download", Actor.ANON, 401),
                Arguments.of("GET", "/api/software", Actor.ANON, 401),
                // N104 私有系统口径：站内业务接口匿名一律 401，普通登录用户 200
                Arguments.of("GET", "/api/docs", Actor.ANON, 401),
                Arguments.of("GET", "/api/docs", Actor.USER, 200),
                Arguments.of("GET", "/api/search", Actor.ANON, 401),
                Arguments.of("GET", "/api/search", Actor.USER, 200),
                Arguments.of("GET", "/api/courses", Actor.ANON, 401),
                Arguments.of("GET", "/api/exams", Actor.ANON, 401),
                Arguments.of("GET", "/api/users/1", Actor.ANON, 401),
                Arguments.of("GET", "/api/dm/conversations", Actor.ANON, 401),
                Arguments.of("GET", "/api/auth/me", Actor.ANON, 401),
                Arguments.of("GET", "/api/auth/me", Actor.USER, 200),
                Arguments.of("POST", "/api/docs", Actor.USER, 200)
        );
    }

    @ParameterizedTest(name = "{0} {1} [{2}] -> {3}")
    @MethodSource("publicAndPrivateMatrix")
    @DisplayName("公开白名单与站内接口访问矩阵")
    void publicAndPrivateRoutes(String method, String path, Actor actor, int expectedStatus) throws Exception {
        ExecResult r = dispatch(method, path, actor);
        assertEquals(expectedStatus, r.status());
        assertEquals(expectedStatus == 200, r.passedToChain());
    }

    // ==================== 3. 管理接口细粒度权限矩阵（路径 + 方法 + 角色/权限 → 状态码） ====================

    static Stream<Arguments> adminPermissionMatrix() {
        return Stream.of(
                // 仅需登录即可读的全局配置（写仍须权限）
                Arguments.of("GET", "/api/admin/features/map", Actor.ANON, 401),
                Arguments.of("GET", "/api/admin/features/map", Actor.USER, 200),
                Arguments.of("GET", "/api/admin/settings/watermark", Actor.USER, 200),
                Arguments.of("GET", "/api/admin/settings/appearance", Actor.USER, 200),
                Arguments.of("PUT", "/api/admin/settings/watermark", Actor.USER, 403),
                Arguments.of("PUT", "/api/admin/settings/watermark", Actor.perm("SITE_SETTINGS_MANAGE"), 200),
                Arguments.of("PUT", "/api/admin/settings/watermark", Actor.perm("CORE_MAINTAIN"), 200),

                // 用户 / 角色 / 部门（USER_MANAGE + 部门负责人旁路）
                Arguments.of("GET", "/api/admin/users", Actor.USER, 403),
                Arguments.of("GET", "/api/admin/users", Actor.perm("USER_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/users", Actor.ADMIN, 200),
                Arguments.of("GET", "/api/admin/users", Actor.DEPT_LEADER, 403),
                Arguments.of("GET", "/api/admin/roles", Actor.perm("USER_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/roles", Actor.USER, 403),
                Arguments.of("GET", "/api/admin/departments", Actor.USER, 403),
                Arguments.of("GET", "/api/admin/departments", Actor.perm("USER_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/departments/5/members", Actor.DEPT_LEADER, 200),

                // 文章审核（DOC_REVIEW） vs 帖子管理（POST_MANAGE） vs 黑名单（BLACKLIST_MANAGE）
                Arguments.of("GET", "/api/admin/docs/pending", Actor.perm("DOC_REVIEW"), 200),
                Arguments.of("GET", "/api/admin/docs/pending", Actor.perm("POST_MANAGE"), 403),
                Arguments.of("POST", "/api/admin/docs/9/approve", Actor.perm("DOC_REVIEW"), 200),
                Arguments.of("POST", "/api/admin/docs/9/reject", Actor.perm("DOC_REVIEW"), 200),
                Arguments.of("POST", "/api/admin/docs/9/approve", Actor.perm("POST_MANAGE"), 403),
                Arguments.of("GET", "/api/admin/docs/blocked", Actor.perm("BLACKLIST_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/docs/blocked", Actor.perm("POST_MANAGE"), 403),
                Arguments.of("POST", "/api/admin/docs/9/unblock", Actor.perm("BLACKLIST_MANAGE"), 200),
                Arguments.of("POST", "/api/admin/docs/9/unblock", Actor.perm("POST_MANAGE"), 403),
                Arguments.of("GET", "/api/admin/docs", Actor.perm("POST_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/docs", Actor.perm("DOC_REVIEW"), 403),

                // 共享空间管理（SHARE_VIEW / SHARE_DELETE / 审批与直设容量仅完全管理员）
                Arguments.of("GET", "/api/admin/doc-shares", Actor.perm("SHARE_VIEW"), 200),
                Arguments.of("GET", "/api/admin/doc-shares", Actor.USER, 403),
                Arguments.of("DELETE", "/api/admin/doc-shares/3", Actor.perm("SHARE_DELETE"), 200),
                Arguments.of("DELETE", "/api/admin/doc-shares/3", Actor.perm("SHARE_VIEW"), 403),
                Arguments.of("PUT", "/api/admin/doc-shares/3", Actor.perm("SHARE_VIEW"), 403),
                Arguments.of("PUT", "/api/admin/doc-shares/3", Actor.perm("SHARE_CAPACITY"), 403),
                Arguments.of("PUT", "/api/admin/doc-shares/3", Actor.ADMIN, 200),
                Arguments.of("PUT", "/api/admin/doc-shares/3/security", Actor.perm("SHARE_VIEW"), 403),
                Arguments.of("PUT", "/api/admin/doc-shares/3/security", Actor.ADMIN, 200),
                Arguments.of("GET", "/api/admin/doc-shares/capacity-requests", Actor.perm("SHARE_VIEW"), 403),
                Arguments.of("GET", "/api/admin/doc-shares/capacity-requests", Actor.ADMIN, 200),
                Arguments.of("POST", "/api/admin/doc-shares/create-requests/1/approve", Actor.perm("SHARE_VIEW"), 403),
                Arguments.of("POST", "/api/admin/doc-shares/create-requests/1/approve", Actor.ADMIN, 200),

                // AI 管理（GET 认 AI_MANAGE；反馈处理写认 AI_MANAGE；其余写防 SSRF 仅完全管理员）
                Arguments.of("GET", "/api/admin/ai/models", Actor.perm("AI_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/ai/models", Actor.USER, 403),
                Arguments.of("POST", "/api/admin/ai/models", Actor.perm("AI_MANAGE"), 403),
                Arguments.of("POST", "/api/admin/ai/models", Actor.ADMIN, 200),
                Arguments.of("POST", "/api/admin/ai/models", Actor.FULL_PERM_USER, 200),
                Arguments.of("POST", "/api/admin/ai/feedback/actions", Actor.perm("AI_MANAGE"), 200),
                Arguments.of("POST", "/api/admin/ai/feedback/actions", Actor.USER, 403),

                // 站点设置细分（新码 | CORE_MAINTAIN 双兼容）
                Arguments.of("PUT", "/api/admin/features/ai_chat", Actor.perm("SITE_FEATURE_MANAGE"), 200),
                Arguments.of("PUT", "/api/admin/features/ai_chat", Actor.perm("CORE_MAINTAIN"), 200),
                Arguments.of("PUT", "/api/admin/features/ai_chat", Actor.perm("SITE_SETTINGS_MANAGE"), 403),
                Arguments.of("PUT", "/api/admin/settings/auth_policy", Actor.perm("SITE_SETTINGS_MANAGE"), 200),
                Arguments.of("PUT", "/api/admin/settings/auth_policy", Actor.perm("SITE_FEATURE_MANAGE"), 403),
                Arguments.of("PUT", "/api/admin/sso/ldap", Actor.perm("SSO_MANAGE"), 200),
                Arguments.of("PUT", "/api/admin/sso/ldap", Actor.perm("CORE_MAINTAIN"), 200),
                Arguments.of("PUT", "/api/admin/sso/ldap", Actor.perm("SITE_SETTINGS_MANAGE"), 403),
                Arguments.of("PUT", "/api/admin/mail/config", Actor.perm("SITE_SETTINGS_MANAGE"), 200),
                Arguments.of("PUT", "/api/admin/mail/config", Actor.perm("CORE_MAINTAIN"), 200),
                Arguments.of("GET", "/api/admin/notify/webhooks", Actor.perm("SITE_SETTINGS_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/system/status", Actor.perm("SYSTEM_STATUS_VIEW"), 200),
                Arguments.of("GET", "/api/admin/system/status", Actor.perm("CORE_MAINTAIN"), 200),
                Arguments.of("GET", "/api/admin/reports", Actor.perm("CORE_MAINTAIN"), 200),
                Arguments.of("GET", "/api/admin/reports", Actor.perm("SITE_SETTINGS_MANAGE"), 403),

                // 操作审计与登录日志：严格认各自独立权限码，绝不回退 ADMIN_VIEW
                Arguments.of("GET", "/api/admin/audit", Actor.perm("AUDIT_VIEW"), 200),
                Arguments.of("GET", "/api/admin/audit", Actor.perm("ADMIN_VIEW"), 403),
                Arguments.of("GET", "/api/admin/audit", Actor.ADMIN, 200),
                Arguments.of("GET", "/api/admin/login-logs", Actor.perm("LOGIN_LOG_VIEW"), 200),
                Arguments.of("GET", "/api/admin/login-logs", Actor.perm("ADMIN_VIEW"), 403),
                Arguments.of("GET", "/api/admin/login-logs", Actor.ADMIN, 200),

                // ADMIN_VIEW 只读管理接口（写操作回归仅完全管理员）
                Arguments.of("GET", "/api/admin/files/orphans", Actor.perm("ADMIN_VIEW"), 200),
                Arguments.of("DELETE", "/api/admin/files/orphans", Actor.perm("ADMIN_VIEW"), 403),
                Arguments.of("DELETE", "/api/admin/files/orphans", Actor.ADMIN, 200),
                Arguments.of("GET", "/api/admin/search/test", Actor.perm("ADMIN_VIEW"), 200),
                Arguments.of("GET", "/api/admin/blacklist", Actor.perm("ADMIN_VIEW"), 200),

                // 其他细粒度模块权限码与未开放细粒度的纯管理员接口
                Arguments.of("GET", "/api/admin/assets", Actor.perm("ASSET_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/software", Actor.perm("SOFTWARE_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/avatars/pending", Actor.perm("AVATAR_REVIEW"), 200),
                Arguments.of("GET", "/api/admin/stats/overview", Actor.perm("STATS_VIEW"), 200),
                Arguments.of("GET", "/api/admin/categories", Actor.perm("TAXONOMY_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/tags", Actor.perm("TAXONOMY_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/announcements", Actor.perm("ANNOUNCEMENT_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/courses", Actor.perm("COURSE_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/exams", Actor.perm("EXAM_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/banned-words", Actor.perm("BANNED_WORDS_MANAGE"), 200),
                Arguments.of("GET", "/api/admin/integrations", Actor.perm("CORE_MAINTAIN"), 403),
                Arguments.of("GET", "/api/admin/integrations", Actor.ADMIN, 200),
                Arguments.of("GET", "/api/admin/integrations", Actor.FULL_PERM_USER, 200)
        );
    }

    @ParameterizedTest(name = "{0} {1} [{2}] -> {3}")
    @MethodSource("adminPermissionMatrix")
    @DisplayName("管理接口细粒度权限与角色矩阵")
    void adminPermissions(String method, String path, Actor actor, int expectedStatus) throws Exception {
        ExecResult r = dispatch(method, path, actor);
        assertEquals(expectedStatus, r.status());
        assertEquals(expectedStatus == 200, r.passedToChain());
    }

    // ==================== 4. 演示账号（DEMO_MODE）只读、写白名单与敏感日志硬拦截 ====================

    static Stream<Arguments> demoModeMatrix() {
        return Stream.of(
                // 正常只读浏览放行
                Arguments.of("GET", "/api/docs", 200, false),
                Arguments.of("GET", "/api/admin/users", 200, false),
                Arguments.of("GET", "/api/admin/assets", 200, false),
                Arguments.of("GET", "/api/admin/ai/models", 200, false),
                // AI 体验写白名单放行
                Arguments.of("POST", "/api/ai/ask", 200, false),
                Arguments.of("POST", "/api/ai/ask/stream", 200, false),
                Arguments.of("POST", "/api/ai/conversations", 200, false),
                Arguments.of("PUT", "/api/ai/preferences", 200, false),
                // 业务写操作拦截（含 demo:true）
                Arguments.of("POST", "/api/docs", 403, true),
                Arguments.of("PUT", "/api/auth/profile", 403, true),
                Arguments.of("POST", "/api/auth/change-password", 403, true),
                Arguments.of("DELETE", "/api/admin/users/2", 403, true),
                // 批量导出、检索测试、登录日志与审计日志硬拦截（即使演示角色误勾了 LOGIN_LOG_VIEW / AUDIT_VIEW）
                Arguments.of("GET", "/api/me/export", 403, true),
                Arguments.of("GET", "/api/admin/assets/export", 403, true),
                Arguments.of("GET", "/api/admin/search/test", 403, true),
                Arguments.of("GET", "/api/admin/login-logs", 403, true),
                Arguments.of("GET", "/api/admin/audit", 403, true),
                // 无权限的纯管理员接口先走普通权限 403（不带 demo:true）
                Arguments.of("GET", "/api/admin/integrations", 403, false)
        );
    }

    @ParameterizedTest(name = "{0} {1} [DEMO] -> {2} (demoFlag={3})")
    @MethodSource("demoModeMatrix")
    @DisplayName("演示账号（DEMO_MODE）写拦截、白名单与敏感日志拦截矩阵")
    void demoAccountIsolation(String method, String path, int expectedStatus, boolean expectDemoFlag) throws Exception {
        ExecResult r = dispatch(method, path, Actor.DEMO);
        assertEquals(expectedStatus, r.status());
        assertEquals(expectedStatus == 200, r.passedToChain());
        if (expectDemoFlag) {
            assertTrue(r.body().contains("\"demo\":true"), "预期返回 demo:true 标记，实际：" + r.body());
        } else if (expectedStatus == 403) {
            assertFalse(r.body().contains("\"demo\":true"), "无权限接口应返普通 403，实际：" + r.body());
        }
    }

    // ==================== 5. 令牌吊销、会话下线、禁 URL 传参、API Key 作用域与 IP 白名单 ====================

    @Test
    @DisplayName("禁止通过 URL ?token= 传参认证（防日志泄露）")
    void rejectsQueryParamToken() throws Exception {
        User u = enabledUser(UID_USER, "user", "USER", 1L);
        when(userRepo.findById(UID_USER)).thenReturn(Optional.of(u));
        String token = TokenUtil.generate(SECRET, UID_USER, "user", "USER", "", TTL_MS, 1L, "s1");

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/notifications/stream");
        req.setQueryString("token=" + token);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, res, chain);

        assertEquals(401, res.getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    @DisplayName("改密（tokenVersion 变更）、禁用账号、已下线会话与过期令牌在受保护接口均返 401")
    void revokedOrInvalidTokensRejected() throws Exception {
        User activeV2 = enabledUser(UID_USER, "u", "USER", 2L);
        when(userRepo.findById(UID_USER)).thenReturn(Optional.of(activeV2));

        // 1) tokenVersion 不匹配（旧令牌 version=1）
        String staleVer = TokenUtil.generate(SECRET, UID_USER, "u", "USER", "", TTL_MS, 1L, "s1");
        assertEquals(401, runWithBearer("GET", "/api/docs", staleVer).status());

        // 2) 7 段令牌会话已被下线
        when(loginSessionService.isActive("revoked-sess", UID_USER, 2L)).thenReturn(false);
        String revokedSess = TokenUtil.generate(SECRET, UID_USER, "u", "USER", "", TTL_MS, 2L, "revoked-sess");
        assertEquals(401, runWithBearer("GET", "/api/docs", revokedSess).status());

        // 3) 兼容旧版 6 段令牌（无 sessionId）：不查 loginSessionService，仍按 tokenVersion 放行
        String legacy6 = TokenUtil.generate(SECRET, UID_USER, "u", "USER", "", TTL_MS, 2L);
        assertEquals(200, runWithBearer("GET", "/api/docs", legacy6).status());
        verify(loginSessionService, never()).isActive(eq(""), anyLong(), anyLong());

        // 4) 已过期令牌：受保护接口 401，公开接口降级匿名放行（kbUser=null）
        String expired = TokenUtil.generate(SECRET, UID_USER, "u", "USER", "", -1000L, 2L, "s1");
        assertEquals(401, runWithBearer("GET", "/api/docs", expired).status());
        ExecResult pub = runWithBearer("GET", "/api/public/login-config", expired);
        assertEquals(200, pub.status());
        assertNull(pub.claims());

        // 5) 账号被禁用
        activeV2.setEnabled(false);
        String validForDisabled = TokenUtil.generate(SECRET, UID_USER, "u", "USER", "", TTL_MS, 2L, "s1");
        assertEquals(401, runWithBearer("GET", "/api/docs", validForDisabled).status());
    }

    @Test
    @DisplayName("X-API-Key：无效密钥返 401、IP 白名单拦截返 403、作用域收窄后不再继承 ADMIN 或部门负责人旁路")
    void apiKeyScopingAndIpAllowList() throws Exception {
        // 1) 无效密钥不能静默降级，受保护接口必须 401
        when(apiKeyService.match("kb_bad")).thenReturn(null);
        assertEquals(401, runWithApiKey("GET", "/api/docs", "kb_bad", "203.0.113.9").status());

        // 2) 有效 ADMIN 密钥但作用域收窄为 DOC_REVIEW + 限制 IP 10.0.0.0/8
        User admin = enabledUser(UID_ADMIN, "admin", "ADMIN", 1L);
        when(userRepo.findById(UID_ADMIN)).thenReturn(Optional.of(admin));
        when(orgService.effectivePermissionsString(admin)).thenReturn("DOC_REVIEW,USER_MANAGE");
        ApiKey key = new ApiKey();
        key.setUserId(UID_ADMIN);
        key.setKeyPrefix("kb_test1");
        key.setScopes("DOC_REVIEW");
        key.setAllowedIps("10.0.0.0/8");
        when(apiKeyService.match("kb_scoped_admin")).thenReturn(key);

        // 来源 IP 不在白名单 → 403
        ExecResult blockedIp = runWithApiKey("GET", "/api/admin/docs/pending", "kb_scoped_admin", "8.8.8.8");
        assertEquals(403, blockedIp.status());
        assertTrue(blockedIp.body().contains("IP"));

        // 白名单内 IP：作用域内 DOC_REVIEW 放行，但 ADMIN 专属 /api/admin/integrations 与 USER_MANAGE 均 403
        assertEquals(200, runWithApiKey("GET", "/api/admin/docs/pending", "kb_scoped_admin", "10.1.2.3").status());
        assertEquals(403, runWithApiKey("GET", "/api/admin/integrations", "kb_scoped_admin", "10.1.2.3").status());
        assertEquals(403, runWithApiKey("GET", "/api/admin/users", "kb_scoped_admin", "10.1.2.3").status());

        // 3) 部门负责人使用收窄 API Key 访问 /api/admin/departments 不能走 deptLeader 旁路
        User leader = enabledUser(UID_DEPT_LEADER, "leader", "USER", 1L);
        when(userRepo.findById(UID_DEPT_LEADER)).thenReturn(Optional.of(leader));
        when(orgService.effectivePermissionsString(leader)).thenReturn("");
        ApiKey leaderKey = new ApiKey();
        leaderKey.setUserId(UID_DEPT_LEADER);
        leaderKey.setKeyPrefix("kb_lead");
        leaderKey.setScopes("");
        when(apiKeyService.match("kb_leader")).thenReturn(leaderKey);
        assertEquals(403, runWithApiKey("GET", "/api/admin/departments", "kb_leader", "10.1.2.3").status());
    }

    private ExecResult runWithBearer(String method, String uri, String token) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, res, chain);
        return new ExecResult(res.getStatus(), chain.getRequest() != null,
                (TokenClaims) req.getAttribute("kbUser"), res.getContentAsString());
    }

    private ExecResult runWithApiKey(String method, String uri, String key, String remoteIp) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.setRemoteAddr(remoteIp);
        req.addHeader("X-API-Key", key);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(req, res, chain);
        return new ExecResult(res.getStatus(), chain.getRequest() != null,
                (TokenClaims) req.getAttribute("kbUser"), res.getContentAsString());
    }
}
