/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.CaptchaService;
import com.kb.kbplatform.security.RateLimitService;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.AuthService;
import com.kb.kbplatform.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.kb.kbplatform.service.BizException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;
    private final UserRepository userRepo;
    private final CaptchaService captchaService;
    private final RateLimitService rateLimit;
    private final com.kb.kbplatform.service.LoginLogService loginLogService;
    private final NotificationService notificationService;
    private final com.kb.kbplatform.service.AccountDeletionService deletionService;
    private final com.kb.kbplatform.service.PasswordResetService passwordResetService;
    private final com.kb.kbplatform.service.QrLoginService qrLoginService;
    private final com.kb.kbplatform.repository.SysSettingRepository settingRepo;
    private final com.kb.kbplatform.service.MailService mailService;
    private final String siteBaseUrl;

    private static final java.util.regex.Pattern EMAIL_RE =
            java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[A-Za-z]{2,}$");
    private static final String FORGOT_OK_MSG =
            "如果该邮箱已绑定并完成验证，重置链接已发送（30 分钟内有效，请留意垃圾箱）。";

    private static final tools.jackson.databind.json.JsonMapper AUTH_POLICY_JSON =
            tools.jackson.databind.json.JsonMapper.builder().build();

    public AuthController(AuthService authService, UserRepository userRepo,
                          CaptchaService captchaService, RateLimitService rateLimit,
                          com.kb.kbplatform.service.LoginLogService loginLogService,
                          NotificationService notificationService,
                          com.kb.kbplatform.service.AccountDeletionService deletionService,
                          com.kb.kbplatform.service.PasswordResetService passwordResetService,
                          com.kb.kbplatform.service.QrLoginService qrLoginService,
                          com.kb.kbplatform.repository.SysSettingRepository settingRepo,
                          com.kb.kbplatform.service.MailService mailService,
                          @org.springframework.beans.factory.annotation.Value("${KB_PUBLIC_BASE_URL:https://kb.example.com}") String siteBaseUrl) {
        this.authService = authService;
        this.userRepo = userRepo;
        this.captchaService = captchaService;
        this.rateLimit = rateLimit;
        this.loginLogService = loginLogService;
        this.notificationService = notificationService;
        this.deletionService = deletionService;
        this.passwordResetService = passwordResetService;
        this.qrLoginService = qrLoginService;
        this.settingRepo = settingRepo;
        this.mailService = mailService;
        String base = siteBaseUrl == null ? "" : siteBaseUrl.trim();
        this.siteBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** 是否允许外部自助注册（默认关闭，只有后台 auth_policy.allowRegister 显式为 true 才放行） */
    private boolean isSelfRegisterAllowed() {
        com.kb.kbplatform.domain.SysSetting s = settingRepo.findByKey("auth_policy").orElse(null);
        if (s == null || s.getValue() == null || s.getValue().isBlank()) return false;
        try {
            tools.jackson.databind.JsonNode n = AUTH_POLICY_JSON.readTree(s.getValue());
            tools.jackson.databind.JsonNode v = n == null ? null : n.get("allowRegister");
            return v != null && v.isBoolean() && v.booleanValue();
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- App 扫一扫登录 Web / 桌面（2026-11-29） ----------

    /**
     * 申请一张登录票据：Web / 桌面未登录时用它渲染二维码与短码。
     * 免登录（AuthFilter.isPublic 已放行），所以这里必须自己限流。
     */
    @PostMapping("/qr/ticket")
    public Map<String, Object> qrTicket(@RequestBody(required = false) Map<String, String> body,
                                        jakarta.servlet.http.HttpServletRequest request) {
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("qr:ticket:" + ip, 20, 60_000L)) {
            throw new BizException("请求过于频繁，请稍后再试");
        }
        String client = body == null ? null : body.get("client");
        String os = body == null ? null : body.get("os");
        String label = describeQrClient(client, os, request.getHeader("User-Agent"));
        return qrLoginService.create(ip, label);
    }

    /** 把发起端的客户端类型 / OS / User-Agent 转成简短可读名称，供 App 确认页展示 */
    private static String describeQrClient(String client, String os, String ua) {
        String safeOs = os == null ? "" : os.trim();
        if ("desktop".equalsIgnoreCase(client)) {
            return safeOs.isEmpty() ? "知识库桌面端" : "知识库桌面端 · " + safeOs;
        }
        String s = ua == null ? "" : ua;
        String browser = s.contains("Edg/") ? "Edge"
                : s.contains("Chrome/") ? "Chrome"
                : s.contains("Firefox/") ? "Firefox"
                : s.contains("Safari/") ? "Safari"
                : "网页浏览器";
        String sys = s.contains("Windows") ? "Windows"
                : s.contains("Mac OS X") ? "macOS"
                : s.contains("Android") ? "Android"
                : (s.contains("iPhone") || s.contains("iPad")) ? "iOS"
                : s.contains("Linux") ? "Linux"
                : "";
        return sys.isEmpty() ? browser : browser + " · " + sys;
    }

    /**
     * 轮询票据状态：PENDING / CONFIRMED（同时一次性下发会话）/ EXPIRED / UNKNOWN。
     * 免登录；返回结构与 `/api/auth/login` 一致，前端可直接复用 applySession。
     */
    @GetMapping("/qr/status")
    public Map<String, Object> qrStatus(@RequestParam(required = false) String ticket,
                                        @RequestParam(required = false) String secret,
                                        jakarta.servlet.http.HttpServletRequest request) {
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        // 前端约 1.5s 一次；2 分钟内约 80 次，留足余量给多标签页
        if (!rateLimit.allow("qr:status:" + ip, 240, 60_000L)) {
            throw new BizException("请求过于频繁，请稍后再试");
        }
        return qrLoginService.status(ticket, secret);
    }

    /**
     * 桌面端让浏览器加载二维码时用：同一出口 IP 才允许取，避免把票据做成链接发给别人钓鱼。
     * 只回展示用的内容，不下发 token。
     */
    @GetMapping("/qr/show")
    public Map<String, Object> qrShow(@RequestParam(required = false) String ticket,
                                      jakarta.servlet.http.HttpServletRequest request) {
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("qr:show:" + ip, 60, 60_000L)) {
            throw new BizException("请求过于频繁，请稍后再试");
        }
        return qrLoginService.show(ticket, ip);
    }

    /** App 扫到二维码 / 输完短码：进入 SCANNED 待确认态，返回发起端设备/IP/时间（需登录） */
    @PostMapping("/qr/scan")
    public Map<String, Object> qrScan(@RequestAttribute("kbUser") TokenClaims c,
                                      @RequestBody(required = false) Map<String, String> body,
                                      jakarta.servlet.http.HttpServletRequest request) {
        if (c == null) throw new BizException("请先登录 App 再扫码确认");
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("qr:scan:" + ip, 30, 60_000L)) {
            throw new BizException("操作过于频繁，请稍后再试");
        }
        String raw = body == null ? null : (body.get("ticket") != null ? body.get("ticket") : body.get("code"));
        return qrLoginService.scan(raw, c.userId());
    }

    /** App 用户在确认页点「拒绝」：立即拒绝并通知发起端（需登录） */
    @PostMapping("/qr/reject")
    public Map<String, Object> qrReject(@RequestAttribute("kbUser") TokenClaims c,
                                        @RequestBody(required = false) Map<String, String> body,
                                        jakarta.servlet.http.HttpServletRequest request) {
        if (c == null) throw new BizException("请先登录 App");
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("qr:reject:" + ip, 20, 60_000L)) {
            throw new BizException("操作过于频繁，请稍后再试");
        }
        String raw = body == null ? null : (body.get("ticket") != null ? body.get("ticket") : body.get("code"));
        Map<String, Object> r = qrLoginService.reject(raw, c.userId());
        loginLogService.record(c.userId(), c.username(), false, "扫码登录拒绝", request);
        return r;
    }

    /** App 已登录后确认：把当前账号绑定到这张票据（需登录；ticket 或 8 位短码都可） */
    @PostMapping("/qr/confirm")
    public Map<String, Object> qrConfirm(@RequestAttribute("kbUser") TokenClaims c,
                                         @RequestBody(required = false) Map<String, String> body,
                                         jakarta.servlet.http.HttpServletRequest request) {
        if (c == null) throw new BizException("请先登录 App 再扫码确认");
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("qr:confirm:" + ip, 20, 60_000L)) {
            throw new BizException("操作过于频繁，请稍后再试");
        }
        String raw = body == null ? null : (body.get("ticket") != null ? body.get("ticket") : body.get("code"));
        Map<String, Object> r = qrLoginService.confirm(raw, c.userId());
        // 确认动作也进登录日志：扫码登录原来在审计里完全看不到，和第三方扫码登录同一个口径
        loginLogService.record(c.userId(), c.username(), true, "扫码登录确认", request);
        return r;
    }

    // ---------- 密码重置链接（公开，无需登录） ----------

    /** 打开重置链接时校验 token 是否有效 */
    @GetMapping("/reset-password/check")
    public Map<String, Object> resetCheck(@RequestParam(required = false) String token,
                                          jakarta.servlet.http.HttpServletRequest request) {
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("reset:check:" + ip, 30, 60_000L)) {
            throw new BizException("请求过于频繁，请稍后再试");
        }
        return passwordResetService.check(token);
    }

    /** 用重置链接设置新密码 */
    @PostMapping("/reset-password")
    public Map<String, Object> resetPassword(@RequestBody ResetPwdReq r,
                                             jakarta.servlet.http.HttpServletRequest request) {
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        // 防止拿链接暴力试探：同 IP 10 分钟最多 10 次
        if (!rateLimit.allow("reset:pwd:" + ip, 10, 10L * 60 * 1000)) {
            throw new BizException("尝试过于频繁，请稍后再试");
        }
        if (r == null) throw new BizException("参数不合法");
        return passwordResetService.reset(r.token, r.password);
    }

    /**
     * 自助邮箱找回密码（公开）：滑块验证 + IP/邮箱双维限流 + 严格防账号枚举。
     * 重置链接一律使用服务端配置的 KB_PUBLIC_BASE_URL，绝不采信请求头 Host/Origin。
     */
    @PostMapping("/forgot-password")
    public Map<String, Object> forgotPassword(@RequestBody(required = false) ForgotPwdReq r,
                                              jakarta.servlet.http.HttpServletRequest request) {
        if (!mailService.isConfigured()) {
            throw new BizException("当前站点未启用邮件发信，请联系管理员在「用户管理」中生成一次性重置链接", "MAIL_DISABLED");
        }
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("forgot:ip:" + ip, 5, 10L * 60 * 1000)) {
            throw new BizException("请求过于频繁，请 10 分钟后再试");
        }
        if (r == null || !captchaService.consume(r.captchaToken)) {
            throw new BizException("请先完成滑动验证或刷新后重试", "CAPTCHA_REQUIRED");
        }
        String email = r.email == null ? "" : r.email.trim().toLowerCase(java.util.Locale.ROOT);
        if (email.isEmpty() || email.length() > 160 || !EMAIL_RE.matcher(email).matches()) {
            throw new BizException("请输入正确的邮箱地址");
        }
        // 单邮箱频控命中也返回同一句成功文案，避免被用作探测邮箱是否存在
        if (!rateLimit.allow("forgot:email:" + email, 3, 10L * 60 * 1000)) {
            return Map.of("ok", true, "message", FORGOT_OK_MSG);
        }
        userRepo.findByEmail(email)
                .filter(u -> u.isEnabled() && u.isEmailVerified())
                .ifPresent(u -> {
                    try {
                        Map<String, Object> link = passwordResetService.createLink(u.getId(), u.getId());
                        String token = java.net.URLEncoder.encode(
                                String.valueOf(link.get("token")), java.nio.charset.StandardCharsets.UTF_8);
                        String url = siteBaseUrl + "/reset-password?token=" + token;
                        mailService.sendResetLink(u, url);
                    } catch (Exception e) {
                        log.warn("自助找回密码发信失败（uid={}）：{}", u.getId(), e.getMessage());
                    }
                });
        return Map.of("ok", true, "message", FORGOT_OK_MSG);
    }

    public static class ForgotPwdReq {
        public String email;
        public String captchaToken;
    }

    public static class ResetPwdReq {
        public String token;
        public String password;
    }

    public static class LoginRequest {
        public String username;        public String password;
        public String captchaToken;   // 图形验证码令牌
        public String captcha;        // 用户输入的验证码
    }

    public static class RegisterRequest {
        /** 滑动验证码票据（与登录同一套：一次性，必须已完成滑动） */
        public String captchaToken;
        public String username;
        public String password;
        public String role;
        public String displayName;
    }

    /**
     * 登录风险判定用的失败计数。进程内即可：重启清零最坏就是"第一次可能少要一张验证码"，
     * 真正的闸门仍是 IP / 用户名双维限流。
     */
    private static final long RISK_WINDOW_MS = 10L * 60 * 1000;
    private final java.util.Map<String, java.util.ArrayDeque<Long>> loginFails =
            new java.util.concurrent.ConcurrentHashMap<>();
    private volatile long lastFailsSweep = System.currentTimeMillis();

    private void noteLoginFail(String ip, String uname) {
        noteFail("ip:" + ip);
        if (!uname.isEmpty()) noteFail("u:" + uname);
    }

    private void noteFail(String key) {
        java.util.ArrayDeque<Long> q = loginFails.computeIfAbsent(key, k -> new java.util.ArrayDeque<>());
        synchronized (q) {
            long now = System.currentTimeMillis();
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > RISK_WINDOW_MS) q.pollFirst();
        }
        sweepFailsIfDue();
    }

    /** 清理无人认领的失败记录：只有 clearFails（登录成功）会删 key，失败后再也不来的
     *  key（尤其是伪造用户名刷出来的 "u:xxx"）否则会常驻整个进程生命周期 = 无界内存增长。
     *  一分钟最多扫一次，代价可忽略。 */
    private void sweepFailsIfDue() {
        long now = System.currentTimeMillis();
        if (now - lastFailsSweep < 60_000L) return;
        lastFailsSweep = now;
        loginFails.entrySet().removeIf(e -> {
            java.util.ArrayDeque<Long> q = e.getValue();
            synchronized (q) {
                Long newest = q.peekLast();
                return newest != null && now - newest > RISK_WINDOW_MS;
            }
        });
    }

    private void clearFails(String ip, String uname) {
        // 不能直接 remove key：并发 noteFail 可能已经通过 computeIfAbsent 拿到同一个 deque，
        // key 被删后它往这个孤儿 deque 里写，失败就被吞掉了。清空内容、保留 deque 对象本身。
        clearFailsOf("ip:" + ip);
        if (!uname.isEmpty()) clearFailsOf("u:" + uname);
    }

    private void clearFailsOf(String key) {
        loginFails.computeIfPresent(key, (k, q) -> {
            synchronized (q) {
                q.clear();
            }
            return q;
        });
    }

    /** 同 IP 10 分钟内失败 ≥3 次、或同账号 ≥2 次，就要求先过滑块 */
    private boolean captchaRequired(String ip, String uname) {
        if (countFails("ip:" + ip) >= 3) return true;
        return !uname.isEmpty() && countFails("u:" + uname) >= 2;
    }

    private int countFails(String key) {
        java.util.ArrayDeque<Long> q = loginFails.get(key);
        if (q == null) return 0;
        synchronized (q) {
            long now = System.currentTimeMillis();
            while (!q.isEmpty() && now - q.peekFirst() > RISK_WINDOW_MS) q.pollFirst();
            return q.size();
        }
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody LoginRequest r,
                                     jakarta.servlet.http.HttpServletRequest request) {
        // 抗爆破第一道：IP + 用户名双维滑动窗口限流（滑动验证码为前端判定，脚本可绕过，
        // 服务端限流才是真闸门）。IP 10 次/10 分钟；单用户名 5 次/10 分钟。
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        String uname = r.username == null ? "" : r.username.trim().toLowerCase();
        // IP 维度限流放到验证码之后：否则任何人裸刷 10 次就能烧掉同一出口 IP 下所有用户的登录额度
        // （共享出口 / NAT 环境下一个脚本就能把整栋楼锁在门外）。
        // 原生 App / 官方桌面客户端一律不出滑块：原生端拖拼图体验差、误判率高，
        // 大厂 App 的做法同样是不用滑块——靠设备侧长期会话 + 服务端风控限流。
        // 这里的 UA 可伪造，但它只决定"要不要多要一张验证码"，真正的闸门是下面的双维限流。
        String userAgent = request.getHeader("User-Agent");
        boolean nativeApp = userAgent != null
                && (userAgent.contains("KbNativeShell") || userAgent.startsWith("KbDesktop/"));
        // 浏览器 / 桌面按风险触发：平时账密直接登录，同 IP 或同账号近期有失败才要滑块。
        if (!nativeApp && !captchaService.consume(r.captchaToken) && captchaRequired(ip, uname)) {
            throw new BizException("请先完成滑动验证或刷新后重试", "CAPTCHA_REQUIRED");
        }
        if (!rateLimit.allow("login:ip:" + ip, 10, 10L * 60 * 1000)) {
            throw new BizException("登录尝试过于频繁，请 10 分钟后再试");
        }
        // 用户名维度限流：放在验证码通过之后（外部审查 2026-10-11：原先在验证码前计数，
        // 攻击者刷验证码失败就能烧掉目标账号的登录窗口 = 变相远程锁号）。IP 维度仍在最前。
        if (!uname.isEmpty() && !rateLimit.allow("login:user:" + uname, 5, 10L * 60 * 1000)) {
            throw new BizException("该账号登录尝试过于频繁，请 10 分钟后再试");
        }
        // 登录日志：成功/失败都记（失败含原因）。用户名原样记录，便于排查爆破来源。
        String logName = r.username == null ? "" : r.username.trim();
        try {
            Map<String, Object> result = authService.login(r.username, r.password);
            // 登录成功就释放用户名维度的失败额度：否则正常换设备、反复重登会被自己锁住（实测第 6 次被拒）
            if (!uname.isEmpty()) rateLimit.reset("login:user:" + uname);
            clearFails(ip, uname);   // 登录成功就清掉风险计数，正常用户不会一直背着失败记录
            Object uid = result.get("id");
            loginLogService.record(uid instanceof Number ? ((Number) uid).longValue() : null,
                    logName, true, null, request);
            // 高危登录告警（2026-09-12 新增）：管理员账号经非浏览器客户端（python-urllib/curl/java 等
            // 脚本 UA）成功登录 → 立即通知全体管理员。判定：UA 为空或不含 Mozilla（所有主流浏览器
            // UA 都以 Mozilla/ 开头）——但官方桌面客户端 UA（KbDesktop/x.y，JDK HttpClient 非浏览器内核）
            // 属于正常原生客户端，不计入可疑脚本。告警失败不影响登录本身。
            try {
                User lu = (uid instanceof Number)
                        ? userRepo.findById(((Number) uid).longValue()).orElse(null) : null;
                String ua = request.getHeader("User-Agent");
                boolean officialDesktop = ua != null && ua.startsWith("KbDesktop/");
                boolean suspiciousClient = ua == null || (!ua.contains("Mozilla") && !officialDesktop);
                // 与 TokenClaims.isAdmin() 语义对齐（2026-09-21 ocr 评审）：真实 ADMIN 或权限覆盖全集的
                // 账号都按管理员告警——否则全权限角色拿到完整管理 API 却绕过告警，留下覆盖缺口。
                // effectivePerms 是逗号分隔字符串（AuthService 直接透传）；经 OrgService.effectivePermissions 的 Perm.valid 过滤，
                // 实际只含 WHITELIST 内的码，"*" 分支仅为防御（与 TokenClaims.hasPerm 的通配检查保持一致）。
                java.util.Set<String> have = new java.util.HashSet<>();
                for (String p : String.valueOf(result.get("permissions")).split(",")) {
                    String t = p.trim().toUpperCase();
                    if (!t.isEmpty()) have.add(t);
                }
                boolean coversAll = have.contains("*")
                        || have.containsAll(com.kb.kbplatform.security.Perm.WHITELIST);
                boolean adminLike = lu != null && ("ADMIN".equals(lu.getRole()) || coversAll);
                if (adminLike && suspiciousClient) {
                    // 统一走 ClientIp 解析口径（与登录日志一致），避免告警文本里出现可伪造的 XFF 首段
                    notificationService.notifySecurityAlert(logName,
                            com.kb.kbplatform.security.ClientIp.resolve(request), ua);
                }
            } catch (Exception alertEx) {
                // 告警只是旁路，登录主流程不受影响；但留痕便于排查"为什么没收到告警"
                log.warn("发送 SECURITY_ALERT 告警失败（不影响登录）: {}", alertEx.getMessage());
            }
            return result;
        } catch (RuntimeException e) {
            // 找得到账号则带上 userId；用户名不存在则记 null
            Long uid = userRepo.findByUsername(logName.toLowerCase()).map(User::getId).orElse(null);
            loginLogService.record(uid, logName, false, e.getMessage(), request);
            noteLoginFail(ip, uname);   // 累计失败，下一次登录就要滑块
            throw e;
        }
    }

    /** 获取登录滑动拼图：返回 { token, bg, piece, w, h, pieceW, pieceH, pieceY }（正确缺口坐标仅存服务端） */
    @GetMapping("/captcha")
    public Map<String, Object> captcha(jakarta.servlet.http.HttpServletRequest request) {
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("captcha:ip:" + ip, 60, 60L * 1000)) {
            throw new BizException("验证码请求过于频繁，请稍后再试");
        }
        return captchaService.generate();
    }

    /** 滑动成功后由前端回调：回传用户偏移 x，服务端校验对齐后才标记通过 */
    @PostMapping("/captcha/slide")
    public Map<String, Object> captchaSlide(@RequestBody Map<String, Object> body,
                                            jakarta.servlet.http.HttpServletRequest request) {
        // 统一客户端 IP 解析（X-Real-IP → XFF 首段 → RemoteAddr）；环回地址由 CaptchaService 免锁定。
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("slide:ip:" + ip, 30, 60L * 1000)) {
            return slideFail("验证过于频繁，请稍后再试");
        }
        String token = body.get("token") == null ? null : String.valueOf(body.get("token"));
        Object xObj = body.get("x");
        Integer x = (xObj instanceof Number) ? ((Number) xObj).intValue() : null;
        List<Map<String, Object>> traj = null;
        Object trajObj = body.get("trajectory");
        if (trajObj instanceof List) {
            try { traj = (List<Map<String, Object>>) trajObj; } catch (Exception ignore) {}
        }
        // IP 级锁定优先提示，避免脚本高频试探时只收到笼统的 false
        if (captchaService.isBlocked(ip)) {
            return slideFail("验证失败次数过多，账号已被临时锁定 10 分钟，请稍后再试");
        }
        boolean ok = captchaService.markPassed(token, x, traj, ip);
        if (!ok) {
            // 对齐失败 / 轨迹异常 / 票据超次：明确告知需重新拖动。返回 200 + ok:false（业务结果，非 HTTP 错误），
            // 避免浏览器把正常"没拼对"标红成 400 影响观感；前端按 data.ok 判定，提示文案见 error。
            return slideFail("滑动验证未通过，请重新拖动拼图完成验证");
        }
        return Map.of("ok", true);
    }

    /** 滑动验证失败的统一回包：HTTP 200 + { ok:false, error }，让前端按业务结果处理，不产生控制台 4xx 红字 */
    private Map<String, Object> slideFail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("error", msg);
        return m;
    }

    @GetMapping("/me")
    public Map<String, Object> me(@RequestAttribute("kbUser") TokenClaims claims) {
        String displayName = claims.username();
        String avatar = "";
        var u = userRepo.findByUsername(claims.username());
        if (u.isPresent()) {
            if (u.get().getDisplayName() != null && !u.get().getDisplayName().isBlank()) {
                displayName = u.get().getDisplayName();
            }
            avatar = u.get().getAvatar() == null ? "" : u.get().getAvatar();
        }
        String email = u.isPresent() && u.get().getEmail() != null ? u.get().getEmail() : "";
        String bio = u.isPresent() && u.get().getBio() != null ? u.get().getBio() : "";
        String gender = u.isPresent() && u.get().getGender() != null ? u.get().getGender() : "";
        boolean hideGender = u.isPresent() && u.get().isHideGender();
        String aiPersona = u.isPresent() && u.get().getAiPersona() != null ? u.get().getAiPersona() : "";
        String displayBadge = u.isPresent() && u.get().getDisplayBadge() != null ? u.get().getDisplayBadge() : "";
        List<String> wornBadges = u.isPresent() ? u.get().getWornList() : new ArrayList<>();
        // 注意：Map.of 最多支持 10 个键值对，此处字段超过 10 个，改用 LinkedHashMap 保持顺序且可扩展
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("username", claims.username());
        m.put("role", claims.role());
        m.put("permissions", u.isPresent() ? authService.effectivePermissions(u.get()) : "");
        m.put("id", u.isPresent() ? u.get().getId() : claims.userId());
        m.put("displayName", displayName);
        m.put("avatar", avatar);
        m.put("avatarPending", u.map(x -> x.getAvatarPending()).orElse(null));   // 头像审核中标记（null=无待审）
        m.put("email", email);
        m.put("emailVerified", u.isPresent() && u.get().isEmailVerified());
        m.put("emailNotifyEnabled", u.isPresent() && u.get().isEmailNotifyEnabled());
        m.put("bio", bio);
        m.put("gender", gender);
        m.put("hideGender", hideGender);
        m.put("points", u.isPresent() ? u.get().getPoints() : 0);
        m.put("createdAt", u.isPresent() && u.get().getCreatedAt() != null
                ? u.get().getCreatedAt().toString() : "");
        m.put("aiPersona", aiPersona);
        m.put("displayBadge", displayBadge);
        m.put("wornBadges", wornBadges);
        m.put("departmentId", u.isPresent() ? u.get().getDepartmentId() : null);
        m.put("departmentName", u.isPresent() ? authService.departmentNameOf(u.get().getDepartmentId()) : "");
        m.put("position", u.isPresent() && u.get().getPosition() != null ? u.get().getPosition() : "");
        m.put("employeeNo", u.isPresent() && u.get().getEmployeeNo() != null ? u.get().getEmployeeNo() : "");
        // 部门负责人标记：前端据此放开「部门管理」入口（只读结构 + 管本部门及下级成员）
        m.put("deptLeader", u.isPresent() && authService.isDeptLeader(u.get().getId()));
        return m;
    }

    public static class ProfileRequest {
        public String displayName;
        public String avatar;
        public String email;
        public String bio;
        public String gender;
        public Boolean hideGender;
        public Boolean emailNotifyEnabled;
    }

    /** 当前登录用户修改个人资料（昵称 / 头像 / 邮箱 / 简介 / 性别 / 隐藏性别） */
    @PutMapping("/profile")
    public Map<String, Object> profile(@RequestAttribute("kbUser") TokenClaims claims,
                                       @RequestBody ProfileRequest r) {
        User u = authService.updateProfile(claims.username(), r.displayName, r.avatar, r.email, r.bio,
                r.gender, r.hideGender, r.emailNotifyEnabled);
        String displayName = u.getDisplayName() == null || u.getDisplayName().isBlank()
                ? u.getUsername() : u.getDisplayName();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("username", u.getUsername());
        m.put("role", u.getRole());
        // 必须与 /auth/me 返回同样的身份字段：前端 setProfile() 会用这份响应整体覆盖
        // auth.user，缺 id/permissions 会导致「保存资料后后台权限全部丢失」（hasPerm 恒 false）。
        m.put("permissions", authService.effectivePermissions(u));
        m.put("id", u.getId());
        m.put("displayName", displayName);
        m.put("avatar", u.getAvatar() == null ? "" : u.getAvatar());
        m.put("avatarPending", u.getAvatarPending());   // 头像审核中标记
        m.put("avatarStatus", u.getAvatarStatus() == null ? "APPROVED" : u.getAvatarStatus());
        m.put("email", u.getEmail() == null ? "" : u.getEmail());
        m.put("emailVerified", u.isEmailVerified());
        m.put("emailNotifyEnabled", u.isEmailNotifyEnabled());
        m.put("bio", u.getBio() == null ? "" : u.getBio());
        m.put("gender", u.getGender() == null ? "" : u.getGender());
        m.put("hideGender", u.isHideGender());
        m.put("points", u.getPoints());
        m.put("createdAt", u.getCreatedAt() == null ? "" : u.getCreatedAt().toString());
        m.put("aiPersona", u.getAiPersona() == null ? "" : u.getAiPersona());
        m.put("displayBadge", u.getDisplayBadge() == null ? "" : u.getDisplayBadge());
        m.put("wornBadges", u.getWornList());
        m.put("departmentId", u.getDepartmentId());
        m.put("departmentName", authService.departmentNameOf(u.getDepartmentId()));
        m.put("position", u.getPosition() != null ? u.getPosition() : "");
        m.put("employeeNo", u.getEmployeeNo() != null ? u.getEmployeeNo() : "");
        m.put("deptLeader", authService.isDeptLeader(u.getId()));
        return m;
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody RegisterRequest r,
                                        jakarta.servlet.http.HttpServletRequest request) {
        // 安全闸门：自助注册默认关闭，未在后台显式开启一律拒绝（403），避免公网任意建号耗用 AI/存储资源
        if (!isSelfRegisterAllowed()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "管理员已关闭自助注册，请联系管理员开通账号");
        }
        // 抗刷：同一 IP 每小时最多注册 10 次，缓解批量注册与用户名枚举
        String ip = com.kb.kbplatform.security.ClientIp.resolve(request);
        if (!rateLimit.allow("register:" + ip, 10, 60L * 60 * 1000)) {
            throw new BizException("注册过于频繁，请稍后再试");
        }
        // 与登录同口径：必须消费一张已完成的滑动验证码票据。
        // 原先只靠 IP 限流，脚本换个出口就能批量建号（外部测试已实测）。
        if (!captchaService.consume(r.captchaToken)) {
            throw new BizException("请先完成滑动验证或刷新后重试", "CAPTCHA_REQUIRED");
        }
        authService.register(r.username, r.password, r.role, r.displayName);
        return Map.of("ok", true);
    }

    public static class ChangePasswordRequest {
        public String oldPassword;
        public String newPassword;
    }

    /** 当前登录用户修改密码（需校验原密码） */
    @PostMapping("/change-password")
    public Map<String, Object> changePassword(@RequestAttribute("kbUser") TokenClaims claims,
                                              @RequestBody ChangePasswordRequest r) {
        authService.changePassword(claims.username(), r.oldPassword, r.newPassword);
        return Map.of("ok", true);
    }

    /**
     * 自助注销当前账号（满足 Google Play「应用内账户删除」要求）。
     * 密码二次确认 + 软删除账号（PII 清除、公共内容匿名显示）+ 个人数据硬删，
     * 详见 AccountDeletionService（2026-10-07 外部审查：原实现仅删 user 行，关联数据残留）。
     */
    @DeleteMapping("/me")
    public Map<String, Object> deleteMe(@RequestAttribute("kbUser") TokenClaims claims,
                                        @RequestBody(required = false) Map<String, String> body) {
        User u = userRepo.findByUsername(claims.username()).orElse(null);
        if (u == null) return Map.of("ok", true);
        deletionService.deleteAccount(u, body == null ? null : body.get("password"));
        return Map.of("ok", true);
    }
}
