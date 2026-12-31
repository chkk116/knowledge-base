/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.security;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;

import com.kb.kbplatform.domain.ApiKey;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.service.ApiKeyService;

import java.io.IOException;

/**
 * 鉴权过滤器：对受保护接口校验 Bearer 令牌；公开接口直接放行；
 * /api/admin/** 要求 ADMIN 角色或对应细粒度权限（双重门禁，控制器内也会再校验一次）。
 * 通过 FilterConfig 注册并设置高优先级（-100）。
 */
public class AuthFilter implements Filter {

    private final String secret;
    private final UserRepository userRepo;
    private final ApiKeyService apiKeyService;
    private final com.kb.kbplatform.service.OrgService orgService;
    private final com.kb.kbplatform.service.LoginSessionService loginSessionService;

    public AuthFilter(String secret, UserRepository userRepo, ApiKeyService apiKeyService,
                      com.kb.kbplatform.service.OrgService orgService,
                      com.kb.kbplatform.service.LoginSessionService loginSessionService) {
        this.secret = secret;
        this.userRepo = userRepo;
        this.apiKeyService = apiKeyService;
        this.orgService = orgService;
        this.loginSessionService = loginSessionService;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse res = (HttpServletResponse) response;
        String path = req.getRequestURI();
        // 路径规范化止血：Spring MVC 路由匹配时会百分号解码并忽略 ; 矩阵参数，而本过滤器
        // 依赖原始字符串前缀判断——/api/%61dmin/ai/models、/api;x=1/admin/ai/models 可绕过
        // 管理接口鉴权（2026-10-06 外部安全审查）。含这些特征的原始 URI 直接 400。
        if (path.contains("%") || path.contains(";") || path.contains("//")
                || path.contains("/./") || path.contains("/..")) {
            res.sendError(HttpServletResponse.SC_BAD_REQUEST);
            return;
        }
        // 私信附件私有目录：/uploads 静态资源映射 + isPublic 白名单都不能放行，
        // 否则任意登录用户（甚至匿名）拿到文件名即可越权取图。必须走 /api/dm/attachment 鉴权。
        // 返回 404 而非 401/403，不暴露文件是否存在。
        if (path.startsWith("/uploads/dm/")) {
            res.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String method = req.getMethod();

        // CORS 预检（OPTIONS）必须直接放行：按规范预检不带凭证，浏览器只关心响应头。
        // 若不放行会被下面的鉴权判成 401 → 浏览器直接判定跨域请求失败（前端显示「服务器异常」）。
        // App 改为内置资源模式后页面源是 https://localhost，所有 JSON 请求都变成跨域并触发预检，
        // 表现为「App 里验证码怎么都过不了 + 服务器异常」（2026-10-06 定位）。
        if ("OPTIONS".equalsIgnoreCase(method)) {
            chain.doFilter(request, response);
            return;
        }

        boolean publicRequest = isPublic(path, method);

        // 静态 API 密钥通道（X-API-Key）：给外部系统用的最简接入，等价于「以该密钥绑定的账号登录」。
        // 放在 Authorization 之前先认：命中就直接拿这个账号的 role/权限码，后面的门禁一律照旧。
        // 带了密钥却不认时，受保护接口直接 401 而不是回落匿名——否则调用方会以为"降级成功"，
        // 排查时只看到一个莫名其妙的部分数据。
        String apiKey = req.getHeader("X-API-Key");
        TokenClaims claims = null;
        if (apiKey != null && !apiKey.isBlank()) {
            ApiKey k = apiKeyService.match(apiKey);   // 未吊销、未过期才返回
            User ku = k == null ? null : userRepo.findById(k.getUserId()).orElse(null);
            if (ku != null && ku.isEnabled() && !IpAllowList.allows(k.getAllowedIps(), ClientIp.resolveStrict(req))) {
                // 白名单不匹配要明确拒绝：静默降级会让调用方以为是权限问题
                res.setStatus(403);
                res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"ok\":false,\"error\":\"来源 IP 不在该密钥的允许范围内\"}");
                return;
            }
            if (ku != null && ku.isEnabled()) {
                // 权限必须取「有效权限」（直接授予 ∪ 角色授权）：只读 permissions 列的话，
                // 靠角色授权的账号用密钥调接口会全部 403，与它网页端能做的事不一致
                String effPerms = orgService.effectivePermissionsString(ku);
                TokenClaims account = new TokenClaims(ku.getId(), ku.getUsername(), ku.getRole(),
                        effPerms, Long.MAX_VALUE, ku.getTokenVersion(), "");
                // 作用域取交集；有作用域时不再继承管理员身份（否则「只读」密钥等于没限制）
                claims = ApiKeyService.narrow(account, k.getScopes());
                req.setAttribute("kbApiKey", "key:" + k.getKeyPrefix() + "…");
            } else if (!publicRequest) {
                send401(res);
                return;
            }
        }

        String auth = req.getHeader("Authorization");
        if (claims == null) {
            if (auth != null && auth.startsWith("Bearer ")) {
                try {
                    claims = TokenUtil.parse(secret, auth.substring(7).trim());
                } catch (IllegalArgumentException e) {
                    // 仅令牌格式、签名或过期错误按认证失败处理；公开接口降级为匿名。
                    if (!publicRequest) {
                        send401(res);
                        return;
                    }
                }
            } else if (!publicRequest) {
                // 不再接受 ?token= 查询参数（白盒 T4）：令牌出现在 URL 里会进反代/网关访问日志，
                // 运维、日志平台、备份都可能留存。前端早已改成 fetch + Authorization 头，
                // 旧标签页最多重连失败一次，刷新即可。
                send401(res);
                return;
            }
        }

        if (claims != null) {
            // 公开与受保护接口使用相同的实时吊销校验；数据库故障必须原样传播。
            User u = userRepo.findById(claims.userId()).orElse(null);
            if (u == null || !u.isEnabled() || u.getTokenVersion() != claims.tokenVersion()) {
                if (!publicRequest) {
                    send401(res);
                    return;
                }
                claims = null;
            } else if (claims.hasSession()
                    && !loginSessionService.isActive(claims.sessionId(), claims.userId(), claims.tokenVersion())) {
                // N181：令牌携带登录会话 id 时，会话被用户下线（或已清理）即 401；
                // 旧版 6 段令牌无会话段，仍走上面的 tokenVersion 校验兜底
                if (!publicRequest) {
                    send401(res);
                    return;
                }
                claims = null;
            }
        }
        if (!publicRequest && path.startsWith("/api/admin")) {
            // 功能开关状态/水印配置/外观配置（站点 Logo、资料页背景）只读接口对所有登录用户开放；写入仍需细粒度权限。
            boolean loginOnlyRead = "GET".equals(method)
                    && ("/api/admin/features/map".equals(path) || "/api/admin/settings/watermark".equals(path)
                        || "/api/admin/settings/appearance".equals(path));
            if (!loginOnlyRead) {
                String need = adminPermRequired(path, method);
                // 全权限覆盖视同 ADMIN，包括没有细粒度权限码的仅管理员接口。
                boolean roleOk = claims.isAdmin();
                // need 支持「A|B」形式（任一命中即通过）：用于新旧权限码兼容过渡
                boolean permOk = need != null
                        && java.util.Arrays.stream(need.split("\\|")).anyMatch(claims::hasPerm);
                // N169：部门负责人（deptLeader）没有 USER_MANAGE，但按设计要能管本部门及下级成员。
                // 这里放行 /api/admin/departments/** 到控制器，由控制器按「所辖部门范围」逐接口校验
                // （新建/编辑/删除/移动部门等结构操作控制器仍只认 USER_MANAGE，会返回 403）。
                boolean deptLeaderOk = need != null && need.contains("USER_MANAGE")
                        && path.startsWith("/api/admin/departments")
                        // 通过 API key 调用的不走这条旁路：作用域收窄后的密钥只保留交集权限，不能借账号的负责人身份绕过
                        && req.getAttribute("kbApiKey") == null
                        && orgService.isDeptLeader(claims.userId());
                if (!roleOk && !permOk && !deptLeaderOk) {
                    send403(res);
                    return;
                }
            }
        }
        // 演示账号（DEMO_MODE）：放行一切读取，但拦截所有会改动数据的写操作。
        // 判定放在权限校验之后，保证「没权限的接口」仍按 403 处理，演示提示只针对本可执行却被只读约束拦下的操作。
        if (!publicRequest && claims != null && claims.isDemo() && isWriteMethod(method)
                && !Perm.demoWriteAllowed(path)) {
            sendDemo403(res);
            return;
        }
        // 演示账号禁止「批量取数」：导出类与检索测试都是 GET，上面的写方法拦截覆盖不到。
        // 公开的演示凭据 + 导出接口 = 任何访客都能把数据拉走（2026-10-06 外部安全审查）。
        if (!publicRequest && claims != null && claims.isDemo() && isDemoBulkReadBlocked(path)) {
            // 与上面的演示号写拦截同口径：要带 demo:true，前端才能显示「演示账号不支持」而不是「没权限」
            sendDemo403(res);
            return;
        }
        if (claims != null) req.setAttribute("kbUser", claims);   // 供控制器读取当前用户
        chain.doFilter(request, response);
    }

    /**
     * 演示账号禁止的批量与敏感日志读取接口：附件/资产/文档导出、检索测试、登录日志与操作审计日志。
     * 这些都是 GET，写方法拦截覆盖不到；演示凭据公开，若放行登录/审计日志会暴露访客 IP/UA 及误填用户名。
     */
    private boolean isDemoBulkReadBlocked(String path) {
        if (path == null) return false;
        return path.endsWith("/export")
                || path.startsWith("/api/admin/search/test")
                || path.startsWith("/api/admin/login-logs")
                || path.startsWith("/api/admin/audit");
    }

    /** 是否为会改动数据的写方法（GET/HEAD/OPTIONS 放行） */
    private boolean isWriteMethod(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method) || "DELETE".equals(method);
    }

    /** 公开（免登录）的接口 */
    private boolean isPublic(String path, String method) {
        if (path.startsWith("/uploads")) return true;   // 已上传的图片可公开访问
        if (path.startsWith("/api/thumb")) return true;  // 文章正文缩略图：被动图片资源，公开可读（路径穿越防护在 ThumbController 内）
        if (path.startsWith("/api/public/") && "GET".equals(method)) return true;  // 公开站点配置（登录页二维码等未认证页面读取）
        // 文档外部分享的正文读取（POST 带可选密码）：控制器内已按令牌限流
        if (path.startsWith("/api/public/shared/") && "POST".equals(method)) return true;
        if ("/api/auth/login".equals(path) && "POST".equals(method)) return true;
        if ("/api/auth/register".equals(path) && "POST".equals(method)) return true;
        // 软件库下载：Web 端是浏览器直接跳转（window.open），带不了 Authorization 头；
        // 只放行 GET 的 /api/software/{id}/download，且控制器只做 302 跳到已公开的 /uploads 文件
        if ("GET".equals(method) && path.matches("/api/software/\\d+/download")) return true;
        // 密码重置链接：用户未登录时打开链接，必须放行（精确匹配，禁止前缀放行）
        if ("/api/auth/reset-password".equals(path) && "POST".equals(method)) return true;
        if ("/api/auth/reset-password/check".equals(path) && "GET".equals(method)) return true;
        if ("/api/auth/forgot-password".equals(path) && "POST".equals(method)) return true;
        if ("/api/auth/captcha".equals(path) && "GET".equals(method)) return true;
        // 登录页靠它决定显示哪些企业登录入口（必须在未登录时就能读）
        if ("/api/auth/sso/options".equals(path) && "GET".equals(method)) return true;
        if ("/api/auth/captcha/slide".equals(path) && "POST".equals(method)) return true;  // 滑动成功回执，免登录
    // App 扫一扫登录：申请票据与轮询状态必须免登录（用户此刻还没登录）；确认接口要登录，故意不放行
        if ("/api/auth/qr/ticket".equals(path) && "POST".equals(method)) return true;
        if ("/api/auth/qr/status".equals(path) && "GET".equals(method)) return true;
        // 桌面端让浏览器渲染二维码：只回展示内容，同一 IP 才可取（见 QrLoginService.show）
        if ("/api/auth/qr/show".equals(path) && "GET".equals(method)) return true;
        // 企业身份源（LDAP/AD）登录：控制器内按账号限流。
        // 只放行这一个确定的 POST：整段 /api/auth/sso/ 前缀放行会让将来新增的写接口默认公开
        if ("/api/auth/sso/ldap/login".equals(path) && "POST".equals(method)) return true;
        // SSO 回调换令牌：此刻用户还没登录（票据本身就是登录凭证），不放行则所有第三方登录都会卡在 401。
        // 同样精确匹配；票据一次性、30 秒过期，controller 里 getAndDelete 保证并发只发一份 token
        if ("/api/auth/sso/ticket/exchange".equals(path) && "POST".equals(method)) return true;
        // OIDC 授权跳转与回调（GET）必须免登录
        if (path.startsWith("/api/auth/sso/oidc/") && "GET".equals(method)) return true;
        // 第三方扫码登录的 start / callback 必须免登录（用户此刻还没登录）
        // 同上：只放行 GET，将来在这些前缀下加写接口不会被意外公开
        if (path.startsWith("/api/auth/sso/wechat/") && "GET".equals(method)) return true;
        if (path.startsWith("/api/auth/sso/qq/") && "GET".equals(method)) return true;
        if (path.startsWith("/api/auth/sso/github/") && "GET".equals(method)) return true;
        if (path.startsWith("/api/auth/sso/gitee/") && "GET".equals(method)) return true;
        if (path.startsWith("/api/auth/sso/wps/") && "GET".equals(method)) return true;
        // 邮箱 OAuth 回调：浏览器整页跳回，不带 Authorization，靠 state（10 分钟一次性）认用户
        if ("/api/mail/oauth/callback".equals(path) && "GET".equals(method)) return true;
        // N104 私有系统口径（2026-11-28 用户拍板）：站内内容一律需登录。
        // 原先这里放行了 /api/search、/api/docs/*、/api/users/*、课程/试卷列表，
        // 导致未登录可直接读已发布正文/搜索/评论，与前端「未登录跳登录」矛盾。
        // 保留公开的只有：/api/public/*（站点配置/下载页/分享令牌）、登录注册验证码、
        // 以及下方明确的静态资源与 /error。前端公开路由（privacy/download/login/s/:token）
        // 均不依赖这些站内内容接口，收紧不影响它们。
        //
        // 注意：/uploads 与 /api/thumb 图片资源仍放行——img 标签无法带 Authorization 头，
        // 若收紧需改用带签名的 URL 或 Blob 取图，属另一轮改造，本轮不动（见记忆）。
        if ("/error".equals(path)) return true;
        return false;
    }

    /** 返回该 /api/admin 接口所需的最小细粒度权限码；null 表示仍需 ADMIN 角色（未开放细粒度授权）
     *  共享文档管理拆分：查看 SHARE_VIEW / 删除 SHARE_DELETE / 容量 SHARE_CAPACITY */
    private String adminPermRequired(String path, String method) {
        if (path.startsWith("/api/admin/users")) return "USER_MANAGE";
        // 角色/部门管理与用户管理同域（控制器内 requirePerm 也是 USER_MANAGE）：
        // 显式映射后，持有 DEMO_MODE 的演示账号（isAdmin()=false）也能打开这两个页面查看。
        if (path.startsWith("/api/admin/roles")) return "USER_MANAGE";
        if (path.startsWith("/api/admin/departments")) return "USER_MANAGE";
        if (path.startsWith("/api/admin/assets")) return "ASSET_MANAGE";
        if (path.startsWith("/api/admin/software")) return "SOFTWARE_MANAGE";
        if (path.equals("/api/admin/docs/blocked")) return "BLACKLIST_MANAGE";   // 黑名单独立权限码
        if (path.matches("/api/admin/docs/\\d+/unblock")) return "BLACKLIST_MANAGE";
        if (path.startsWith("/api/admin/docs")) {
            // 拆分：文章审核（待审核队列 + 通过/驳回）= DOC_REVIEW；其余帖子管理操作 = POST_MANAGE
            if (path.equals("/api/admin/docs/pending")) return "DOC_REVIEW";
            if (path.matches("/api/admin/docs/\\d+/(approve|reject)")) return "DOC_REVIEW";
            return "POST_MANAGE";
        }
        if (path.startsWith("/api/admin/avatars")) return "AVATAR_REVIEW";
        if (path.startsWith("/api/admin/stats")) return "STATS_VIEW";
        if (path.startsWith("/api/admin/categories")) return "TAXONOMY_MANAGE";
        if (path.startsWith("/api/admin/tags")) return "TAXONOMY_MANAGE";
        if (path.startsWith("/api/admin/announcements")) return "ANNOUNCEMENT_MANAGE";
        if (path.startsWith("/api/admin/courses")) return "COURSE_MANAGE";
        if (path.startsWith("/api/admin/exams")) return "EXAM_MANAGE";
        if (path.startsWith("/api/admin/doc-shares/capacity-requests"))
            return null;   // 扩容申请审批/驳回/列表：仅完全管理员（ADMIN 角色）
        if (path.startsWith("/api/admin/doc-shares")) {
            if ("DELETE".equals(method)) return "SHARE_DELETE";
            if ("PUT".equals(method)) return null;   // 直接设容量：仅完全管理员
            // 建空间申请 / 扩容申请的「审批、驳回」是写操作，不能按只读的 SHARE_VIEW 放行，
            // 与扩容审批一致收归 ADMIN 角色。
            if ("POST".equals(method) && (path.contains("/create-requests/") || path.contains("/capacity-requests/"))) {
                return null;
            }
            return "SHARE_VIEW";
        }
        // 站点设置细分：新码与总码 CORE_MAINTAIN 任一命中即可（"A|B" 由下面的判定拆开）
        if (path.startsWith("/api/admin/features")) return "SITE_FEATURE_MANAGE|CORE_MAINTAIN";
        if (path.startsWith("/api/admin/settings")) return "SITE_SETTINGS_MANAGE|CORE_MAINTAIN";
        if (path.startsWith("/api/admin/sso")) return "SSO_MANAGE|CORE_MAINTAIN";
        if (path.startsWith("/api/admin/reports")) return "CORE_MAINTAIN";
        if (path.startsWith("/api/admin/notify")) return "SITE_SETTINGS_MANAGE|CORE_MAINTAIN";
        if (path.startsWith("/api/admin/system")) return "SYSTEM_STATUS_VIEW|CORE_MAINTAIN";
        if (path.startsWith("/api/admin/banned-words")) return "BANNED_WORDS_MANAGE";
        // AI 模型管理：细粒度权限 AI_MANAGE（2026-10-06 起可在角色管理里授予）。
        // 列表接口对 Key 一律脱敏（keyMasked）；演示号（DEMO_MODE）的写请求仍被上方统一拦截。
        // ⚠️ 仅放行 GET：AI_MANAGE = 「能看模型配置，改不了」——该控制器写接口（增删改/测试连接）
        // 无自查，历史上一度依赖本过滤器的 admin 兜底，放宽后非 GET 必须回归 null（仅完全管理员），
        // 否则 AI_MANAGE 持有者可改凭证/把 Key 发往任意 baseUrl（SSRF）。
        // 反馈工作台的处理状态写接口：只写 done/ignored + 备注，不涉及模型凭证或任意 URL，
        // 无 SSRF 面，按 AI_MANAGE 放行写。必须精确匹配整个路径（不能放宽 /api/admin/ai 前缀）。
        if (path.equals("/api/admin/ai/feedback/actions")) return "AI_MANAGE";
        // 邮件设置：AdminMailController 内按 isAdmin / SITE_SETTINGS_MANAGE / CORE_MAINTAIN 放行，
        // 但过滤器原来没有映射 → 落到「仅 ADMIN」，Web 与 App 给这些账号开了入口却只换来 403
        if (path.startsWith("/api/admin/mail")) return "SITE_SETTINGS_MANAGE|CORE_MAINTAIN";
        if (path.startsWith("/api/admin/ai")) {
            return "GET".equalsIgnoreCase(method) ? "AI_MANAGE" : null;
        }
        // 原本仅 ADMIN 可访问的**只读**管理接口：映射到 ADMIN_VIEW，使演示账号（isAdmin()=false）
        // 也能打开查看。写操作仍由各控制器内的 isAdmin() 把守（且 AuthFilter 会拦演示号的写请求），
        // 因此这里只需在 GET 时放行。
        if ("GET".equals(method)) {
            // 操作审计 / 登录日志：**严格**按各自独立权限码判定（2026-10-06 二次调整）。
            // 不再回退 ADMIN_VIEW —— 否则「取消勾选也还能进」，权限形同虚设。
            if (path.startsWith("/api/admin/audit")) return "AUDIT_VIEW";
            if (path.startsWith("/api/admin/login-logs")) return "LOGIN_LOG_VIEW";
            if (path.startsWith("/api/admin/files")) return Perm.ADMIN_VIEW;
            if (path.startsWith("/api/admin/search")) return Perm.ADMIN_VIEW;
            if (path.startsWith("/api/admin/blacklist")) return Perm.ADMIN_VIEW;
        }
        return null;   // 其他管理接口仍仅 ADMIN 可访问
    }

    private void send401(HttpServletResponse res) throws IOException {
        res.setStatus(HttpStatus.UNAUTHORIZED.value());
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"error\":\"未登录或登录已过期\"}");
    }

    private void send403(HttpServletResponse res) throws IOException {
        res.setStatus(HttpStatus.FORBIDDEN.value());
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"error\":\"需要管理员权限\"}");
    }

    /** 演示账号写操作拒绝：403 + demo 标记，前端据此弹出「演示账户不能…」提示而非普通无权提示 */
    private void sendDemo403(HttpServletResponse res) throws IOException {
        res.setStatus(HttpStatus.FORBIDDEN.value());
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"error\":\"演示账户不能执行该操作\",\"demo\":true}");
    }
}
