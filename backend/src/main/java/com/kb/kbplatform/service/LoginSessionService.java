/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.LoginSession;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.LoginSessionRepository;
import com.kb.kbplatform.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录会话（登录设备）管理：签发令牌时记一条会话，AuthFilter 逐请求校验会话未被撤销，
 * 用户可在三端「登录设备」里查看并下线指定设备 / 其他设备。
 * 记录失败一律 best-effort 吞掉，绝不影响登录主流程。
 */
@Service
public class LoginSessionService {

    private static final Logger log = LoggerFactory.getLogger(LoginSessionService.class);

    /** 会话/设备记录保留期：与登录日志一致 90 天（隐私政策已声明） */
    private static final int RETENTION_DAYS = 90;

    private final LoginSessionRepository repo;

    /** lastActiveAt 节流：同一会话 60 秒内只写一次库，避免每个 API 请求都 UPDATE */
    private final ConcurrentHashMap<Long, Long> lastTouch = new ConcurrentHashMap<>();

    public LoginSessionService(LoginSessionRepository repo) {
        this.repo = repo;
    }

    /** 签发令牌时创建会话记录，返回会话 id（字符串，直接写进令牌第 7 段）；失败返回空串 */
    public String create(User u) {
        if (u == null || u.getId() == null) return "";
        try {
            HttpServletRequest req = currentRequest();
            String ip = null;
            String ua = null;
            if (req != null) {
                try { ip = ClientIp.resolve(req); } catch (Exception ignored) {}
                ua = req.getHeader("User-Agent");
            }
            if (ua != null && ua.length() > 255) ua = ua.substring(0, 255);
            LoginSession s = new LoginSession();
            s.setUserId(u.getId());
            s.setUsername(u.getUsername() == null ? "" : u.getUsername());
            s.setTokenVersion(u.getTokenVersion());
            s.setIp(ip);
            s.setUserAgent(ua);
            s.setDevice(deviceLabel(ua));
            s.setCreatedAt(LocalDateTime.now());
            s.setLastActiveAt(s.getCreatedAt());
            s.setRevoked(false);
            repo.save(s);
            return s.getId() == null ? "" : String.valueOf(s.getId());
        } catch (Exception e) {
            log.warn("[会话] 记录登录设备失败（不影响登录）: {}", e.getMessage());
            return "";
        }
    }

    /**
     * AuthFilter 逐请求校验：令牌带会话 id 时，要求会话存在、未撤销、属于本人且 tokenVersion 一致。
     * 令牌不带会话 id（旧版令牌 / API Key 通道）时返回 true，由原有 tokenVersion 校验兜底。
     */
    public boolean isActive(String sid, long userId, long tokenVersion) {
        Long id = parseId(sid);
        if (id == null) return true;
        try {
            LoginSession s = repo.findById(id).orElse(null);
            if (s == null || s.isRevoked()) return false;
            if (!Objects.equals(s.getUserId(), userId)) return false;
            if (s.getTokenVersion() == null || s.getTokenVersion() != tokenVersion) return false;
            touch(id);
            return true;
        } catch (Exception e) {
            // 数据库抖动时按有效处理，避免把所有人误踢下线；真正的安全闸门 tokenVersion 校验已在前面
            log.warn("[会话] 校验失败（按有效处理）: {}", e.getMessage());
            return true;
        }
    }

    /** 节流更新最近活跃时间（60 秒一次） */
    private void touch(Long id) {
        long now = System.currentTimeMillis();
        Long prev = lastTouch.get(id);
        if (prev != null && now - prev < 60_000L) return;
        lastTouch.put(id, now);
        try {
            repo.touch(id, LocalDateTime.now());
        } catch (Exception e) {
            log.debug("[会话] 更新活跃时间失败: {}", e.getMessage());
        }
    }

    /** 撤销单条会话（仅限本人）：返回是否实际撤销 */
    @Transactional
    public boolean revokeOne(Long userId, Long id) {
        boolean ok = repo.revokeOne(id, userId, LocalDateTime.now()) > 0;
        lastTouch.remove(id);
        return ok;
    }

    /** 撤销除 keepId 外的全部会话；keepId 为空则撤销全部。返回撤销条数 */
    @Transactional
    public int revokeOthers(Long userId, Long keepId) {
        LocalDateTime now = LocalDateTime.now();
        int n = keepId != null ? repo.revokeOthers(userId, keepId, now) : repo.revokeAllByUserId(userId, now);
        lastTouch.keySet().removeIf(k -> true);
        return n;
    }

    /** 撤销某用户全部会话（注销账号 / 改密等场景兜底用） */
    @Transactional
    public int revokeAll(Long userId) {
        lastTouch.clear();
        return repo.revokeAllByUserId(userId, LocalDateTime.now());
    }

    /** 每日 03:45 清理超期会话记录（保留期 90 天，与登录日志一致） */
    @Transactional
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 45 3 * * ?")
    public void purgeExpired() {
        try {
            long n = repo.deleteByCreatedAtBefore(LocalDateTime.now().minusDays(RETENTION_DAYS));
            if (n > 0) log.info("[会话] 清理 {} 条超期登录设备记录（保留期 {} 天）", n, RETENTION_DAYS);
        } catch (Exception e) {
            log.warn("[会话] 清理失败", e);
        }
    }

    /** 会话 id 解析：非数字返回 null */
    public static Long parseId(String sid) {
        if (sid == null || sid.isBlank()) return null;
        try {
            return Long.parseLong(sid.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 由 User-Agent 解析友好设备名（与登录日志不同，面向用户展示） */
    public static String deviceLabel(String ua) {
        if (ua == null || ua.isBlank()) return "未知设备";
        String s = ua;
        String client;
        if (s.contains("KbDesktop/")) client = "桌面客户端";
        else if (s.contains("KbNativeShell")) client = "Android App";
        else if (s.contains("Edg/")) client = "Edge 浏览器";
        else if (s.contains("OPR/")) client = "Opera 浏览器";
        else if (s.contains("Chrome/")) client = "Chrome 浏览器";
        else if (s.contains("Firefox/")) client = "Firefox 浏览器";
        else if (s.contains("Safari/")) client = "Safari 浏览器";
        else if (s.contains("okhttp") || s.contains("Java-http-client") || s.contains("curl/") || s.contains("python")) client = "脚本/客户端";
        else client = "其他客户端";
        String os;
        if (s.contains("iPhone") || s.contains("iPad")) os = "iOS";
        else if (s.contains("Android")) os = "Android";
        else if (s.contains("Windows")) os = "Windows";
        else if (s.contains("Mac OS X") || s.contains("Macintosh")) os = "macOS";
        else if (s.contains("Linux")) os = "Linux";
        else os = "";
        if (os.isEmpty() || client.contains(os)) return client;
        return client + " · " + os;
    }

    private static HttpServletRequest currentRequest() {
        try {
            RequestAttributes ra = RequestContextHolder.getRequestAttributes();
            if (ra instanceof ServletRequestAttributes sra) return sra.getRequest();
        } catch (Exception ignored) {}
        return null;
    }
}
