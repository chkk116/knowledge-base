/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * App 扫一扫登录（Web / 桌面）的票据服务 —— 2026-11-29。
 *
 * 流程（三端）：
 * <pre>
 *   Web/桌面（未登录）  POST /api/auth/qr/ticket    → { ticket, code, expireAt }
 *   展示二维码（内容 KBQR:&lt;ticket&gt;）或 8 位短码
 *   App（已登录）扫一扫 → POST /api/auth/qr/scan     { ticket|code } → 返回发起端设备/IP/时间，状态切为 SCANNED
 *   App 用户显式决策    → POST /api/auth/qr/confirm  { ticket|code } → CONFIRMED（下发一次性 token）
 *                      → POST /api/auth/qr/reject   { ticket|code } → REJECTED（立即作废并通知发起端）
 *   Web/桌面轮询        GET /api/auth/qr/status?ticket=… → PENDING | SCANNED | CONFIRMED(带 token) | REJECTED | EXPIRED
 * </pre>
 *
 * 为什么放内存而不是建表：本项目定位是单机 / 内网单实例部署，票据生命周期只有 2 分钟，
 * 建表还得处理生产 `KB_DDL_AUTO=validate` 的手工 ALTER；重启丢票据的代价只是「重新扫一次」。
 *
 * 安全要点：
 * - 二维码内容只有随机 ticket（32 字节 base64url），**不含任何令牌**，被拍照也无法登录；
 * - 短码 8 位、去掉了 0/O/1/I 等易混字符，配合 2 分钟有效期与 IP 限流，猜中概率可忽略；
 * - token 只在「第一次」状态查询时下发，随后票据立即作废（一次性），避免被别的轮询者截走；
 * - 确认接口要求 App 已登录（AuthFilter 覆盖），攻击者必须先有账号才可能确认。
 */
@Service
public class QrLoginService {

    /** 票据有效期：2 分钟。太短用户来不及扫，太长等于把「免密登录窗口」开太大。 */
    public static final long TTL_MS = 120_000L;

    /** 同时存活的票据上限（防内存被刷爆）：超出淘汰最早到期的一张。 */
    private static final int MAX_ALIVE = 5000;

    /** 短码字符集：去掉 0/O/1/I/L 等手输易混字符 */
    private static final char[] CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, Ticket> byTicket = new ConcurrentHashMap<>();
    private final Map<String, String> codeToTicket = new ConcurrentHashMap<>();

    private final AuthService authService;
    private final UserRepository userRepo;

    public QrLoginService(AuthService authService, UserRepository userRepo) {
        this.authService = authService;
        this.userRepo = userRepo;
    }

    /** 一张登录票据；并发字段用 Atomic 保证可见性与先到先得 */
    private static final class Ticket {
        final String ticket;
        final String code;
        final long createdAt;
        final long expireAt;
        /** 只回给申请票据的那个客户端：光知道 ticket 不足以换取会话，截图/拍照都换不到 token */
        final String secret;
        /** 申请票据的出口 IP：桌面端把二维码交给浏览器渲染时，用它确认「同一个网络里的人」 */
        final String ip;
        /** 发起登录的客户端/浏览器与系统描述（在 App 确认页展示给用户辨认是否本人操作） */
        final String clientName;
        /** 扫码人（进入 SCANNED 待确认态；仅提示用，真正签发看 userId） */
        final java.util.concurrent.atomic.AtomicReference<Long> scannedBy = new java.util.concurrent.atomic.AtomicReference<>();
        /** 绑定的账号：并发确认时只有 CAS 成功的那一个生效，避免两个 App 同时确认后"后写覆盖" */
        final java.util.concurrent.atomic.AtomicReference<Long> userId = new java.util.concurrent.atomic.AtomicReference<>();
        /** 用户在 App 上主动点了「拒绝」 */
        final java.util.concurrent.atomic.AtomicBoolean rejected = new java.util.concurrent.atomic.AtomicBoolean(false);
        /** 一次性消费：并发轮询只有 CAS 成功的那一个能签发会话 */
        final java.util.concurrent.atomic.AtomicBoolean consumed = new java.util.concurrent.atomic.AtomicBoolean(false);

        Ticket(String ticket, String code, long createdAt, long expireAt, String secret, String ip, String clientName) {
            this.ticket = ticket;
            this.code = code;
            this.createdAt = createdAt;
            this.expireAt = expireAt;
            this.secret = secret;
            this.ip = ip;
            this.clientName = clientName;
        }
    }

    /** 申请一张票据：返回 ticket（二维码用）、code（手输用）、expireAt（毫秒时间戳） */
    public Map<String, Object> create(String creatorIp) {
        return create(creatorIp, "网页 / 桌面端");
    }

    /** 申请一张票据（携带发起端客户端信息，便于 App 确认页对齐 Google Prompt 展示来源设备） */
    public Map<String, Object> create(String creatorIp, String clientName) {
        purgeExpired();
        String ticket = randomToken();
        String code = randomCode();
        long now = System.currentTimeMillis();
        long expireAt = now + TTL_MS;
        String secret = randomToken();
        String safeClient = (clientName == null || clientName.isBlank()) ? "网页 / 桌面端" : clientName.trim();
        if (safeClient.length() > 64) safeClient = safeClient.substring(0, 64);
        byTicket.put(ticket, new Ticket(ticket, code, now, expireAt, secret, creatorIp == null ? "" : creatorIp, safeClient));
        codeToTicket.put(code, ticket);
        purgeOverflow();

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket", ticket);
        m.put("code", code);
        m.put("expireAt", expireAt);
        m.put("secret", secret);   // 只给创建者，轮询时必须带上
        m.put("scanContent", "KBQR:" + ticket);   // App 扫码页认这个前缀
        return m;
    }

    /**
     * 轮询状态：PENDING / SCANNED / CONFIRMED（一次性下发会话）/ REJECTED（一次性通知）/ EXPIRED / UNKNOWN。
     * 返回 status 之外的会话字段与 `/api/auth/login` 完全一致，前端可以走同一个 applySession。
     */
    public Map<String, Object> status(String ticket, String secret) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (ticket == null || ticket.isBlank()) {
            m.put("status", "UNKNOWN");
            return m;
        }
        Ticket t = byTicket.get(ticket);
        if (t == null) {
            m.put("status", "UNKNOWN");
            return m;
        }
        // 只认创建者：截图/拍照拿到 ticket 也换不到会话（secret 不在二维码里）
        if (secret == null || !t.secret.equals(secret)) {
            m.put("status", "UNKNOWN");
            return m;
        }
        if (t.rejected.get()) {
            if (t.consumed.compareAndSet(false, true)) {
                byTicket.remove(t.ticket);
                codeToTicket.remove(t.code);
            }
            m.put("status", "REJECTED");
            return m;
        }
        if (t.consumed.get() || t.expireAt < System.currentTimeMillis()) {
            m.put("status", "EXPIRED");
            return m;
        }
        Long uid = t.userId.get();
        if (uid == null) {
            m.put("status", t.scannedBy.get() != null ? "SCANNED" : "PENDING");
            m.put("code", t.code);
            m.put("expireAt", t.expireAt);
            return m;
        }
        // 已被 App 确认：签发会话并立刻作废。两个轮询同时到达时，只有一个 CAS 能成功，
        // 否则会各签一张 token，破坏「只下发一次」的约定。
        if (!t.consumed.compareAndSet(false, true)) {
            m.put("status", "EXPIRED");
            return m;
        }
        byTicket.remove(t.ticket);
        codeToTicket.remove(t.code);
        Map<String, Object> session = authService.issueSession(uid);
        m.put("status", "CONFIRMED");
        m.putAll(session);
        return m;
    }

    /**
     * 桌面端让浏览器渲染二维码时用：只回二维码内容与登录码，**不含 secret、不换 token**。
     * 只有票据创建端的同一出口 IP 才能取 —— 否则任何人都能把「自己的票据」做成链接发给别人，
     * 诱导对方扫码后由自己收走会话（扫码钓鱼）。
     */
    public Map<String, Object> show(String ticket, String requesterIp) {
        Ticket t = ticket == null ? null : byTicket.get(ticket);
        if (t == null || t.consumed.get() || t.expireAt < System.currentTimeMillis()) {
            throw new BizException("这张登录码已过期，请在电脑上点「重新获取」");
        }
        if (!t.ip.isEmpty() && !sameOrigin(t.ip, requesterIp)) {
            throw new BizException("这张登录码不是在本机发起的，为安全起见已拒绝展示；请回到发起登录的电脑上打开");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scanContent", "KBQR:" + t.ticket);
        m.put("code", t.code);
        m.put("expireAt", t.expireAt);
        return m;
    }

    /**
     * 是否来自「发起登录的那台机器」。IPv4 必须完全一致；IPv6 只比 /64——
     * 运营商和系统都会轮转隐私地址，同一台机器两次请求的完整地址可能不同，
     * 按整段比较会把正当用户挡在门外（12-02 报告里实测过同机被误判）。
     */
    private static boolean sameOrigin(String creatorIp, String requesterIp) {
        if (creatorIp == null || requesterIp == null) return false;
        if (creatorIp.equals(requesterIp)) return true;
        // 只对 IP 字面量做归一化，避免 getByName 去解析域名
        if (!isIpLiteral(creatorIp) || !isIpLiteral(requesterIp)) return false;
        try {
            byte[] a = java.net.InetAddress.getByName(creatorIp).getAddress();
            byte[] b = java.net.InetAddress.getByName(requesterIp).getAddress();
            if (a.length != b.length) return false;
            if (a.length == 4) return false;   // IPv4 不放松：NAT 后面的同网段不代表同一台机器
            for (int i = 0; i < 8; i++) if (a[i] != b[i]) return false;   // /64 前缀
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 只接受 IP 字面量：点分四段的 IPv4，或带冒号的 IPv6。否则交给 getByName 会走 DNS 解析 */
    private static boolean isIpLiteral(String ip) {
        if (ip == null || ip.isEmpty()) return false;
        boolean v4 = ip.matches("\\d{1,3}(\\.\\d{1,3}){3}");
        boolean v6 = ip.contains(":") && ip.matches("[0-9a-fA-F:.%]+");
        return v4 || v6;
    }

    /** 统一解析二维码内容（KBQR:<ticket>）或 8 位短码到有效票据 */
    private Ticket resolveActiveTicket(String ticketOrCode) {
        String raw = ticketOrCode == null ? "" : ticketOrCode.trim();
        if (raw.isEmpty()) throw new BizException("请提供登录码");
        if (raw.startsWith("KBQR:")) raw = raw.substring(5).trim();
        String ticket = raw.length() > 24 ? raw : codeToTicket.get(raw.toUpperCase());
        if (ticket == null) throw new BizException("登录码无效或已过期，请在网页 / 桌面端刷新后重试");

        Ticket t = byTicket.get(ticket);
        if (t == null || t.consumed.get() || t.rejected.get() || t.expireAt < System.currentTimeMillis()) {
            if (t != null && !t.rejected.get()) {
                byTicket.remove(ticket, t);
                codeToTicket.remove(t.code);
            }
            throw new BizException("登录码已过期或已失效，请在网页 / 桌面端刷新后重试");
        }
        return t;
    }

    /**
     * App 扫到码/输完短码后先调这里：把票据置为 SCANNED（发起端立刻提示「已在手机上扫描，请确认」），
     * 并返回发起端的设备/浏览器、IP、发起时间，供 App 展示类似 Google 的安全确认页。
     */
    public Map<String, Object> scan(String ticketOrCode, long userId) {
        Ticket t = resolveActiveTicket(ticketOrCode);
        User u = userRepo.findById(userId).orElse(null);
        if (u == null || !u.isEnabled()) {
            throw new BizException("账号已被禁用，请联系管理员");
        }
        if (!t.scannedBy.compareAndSet(null, userId)) {
            Long prev = t.scannedBy.get();
            if (prev == null || !prev.equals(userId)) {
                throw new BizException("这张登录码正被其他账号处理，请刷新后重试");
            }
        }
        if (t.userId.get() != null) {
            throw new BizException("这张登录码已被使用，请刷新后重试");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put("username", u.getUsername());
        m.put("displayName", u.getDisplayName() == null ? "" : u.getDisplayName());
        m.put("clientName", t.clientName);
        m.put("ip", t.ip);
        m.put("createdAt", t.createdAt);
        m.put("expireAt", t.expireAt);
        m.put("code", t.code);
        return m;
    }

    /** App 用户在确认页点了「不是我，拒绝」：立即标记拒绝并通知发起端，阻止本次登录 */
    public Map<String, Object> reject(String ticketOrCode, long userId) {
        Ticket t = resolveActiveTicket(ticketOrCode);
        Long prevScanner = t.scannedBy.get();
        if (prevScanner != null && !prevScanner.equals(userId)) {
            throw new BizException("无权操作此登录码");
        }
        if (t.userId.get() != null) {
            throw new BizException("本次登录已被确认，请立即到个人中心修改密码或下线设备");
        }
        t.rejected.set(true);
        codeToTicket.remove(t.code);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        return m;
    }

    /** App 确认：把当前登录用户绑定到票据（ticket 或短码都可） */
    public Map<String, Object> confirm(String ticketOrCode, long userId) {
        Ticket t = resolveActiveTicket(ticketOrCode);
        String ticket = t.ticket;
        User u = userRepo.findById(userId).orElse(null);
        if (u == null || !u.isEnabled()) {
            throw new BizException("账号已被禁用，请联系管理员");
        }
        // 绑定是"先到先得"：CAS 抢不到时，只有本来就是同一个账号才算幂等成功
        if (!t.userId.compareAndSet(null, userId)) {
            Long bound = t.userId.get();
            if (bound == null || !bound.equals(userId)) {
                throw new BizException("这张登录码已被其他账号使用，请刷新后重试");
            }
        }
        // 上面的过期检查和这次 CAS 之间票据可能刚好到期或被拒绝：
        // 复查一次，避免发起端拿不到令牌而 App 误报成功。
        if (t.rejected.get() || t.expireAt < System.currentTimeMillis()) {
            t.userId.compareAndSet(userId, null);
            byTicket.remove(ticket, t);
            codeToTicket.remove(t.code);
            throw new BizException("登录码已过期或已拒绝，请在网页 / 桌面端刷新后重试");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put("username", u.getUsername());
        return m;
    }

    /** 清掉已过期 / 已作废的票据（每次申请时顺带做，避免常驻定时任务） */
    private void purgeExpired() {
        long now = System.currentTimeMillis();
        byTicket.entrySet().removeIf(e -> {
            Ticket t = e.getValue();
            if (t.consumed.get() || t.expireAt < now) {
                codeToTicket.remove(t.code);
                return true;
            }
            return false;
        });
    }

    /** 超出上限时淘汰最早到期的一张（正常使用远达不到这个量） */
    private void purgeOverflow() {
        if (byTicket.size() <= MAX_ALIVE) return;
        byTicket.values().stream()
                .min(Comparator.comparingLong(t -> t.expireAt))
                .ifPresent(t -> {
                    byTicket.remove(t.ticket);
                    codeToTicket.remove(t.code);
                });
    }

    private static String randomToken() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** 8 位短码；与现存未过期票据撞码时重试（空间极大，几乎不会发生） */
    private String randomCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) sb.append(CODE_CHARS[RANDOM.nextInt(CODE_CHARS.length)]);
            String code = sb.toString();
            if (!codeToTicket.containsKey(code)) return code;
        }
        // 理论上到不了这里；真撞满了就直接抛，宁可让用户刷新也不发重复码
        throw new BizException("登录码生成失败，请稍后再试");
    }
}