/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.LoginLog;
import com.kb.kbplatform.repository.LoginLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

/**
 * 登录日志：记录每次登录尝试（成功/失败）。best-effort——任何异常都吞掉，绝不影响登录主流程。
 */
@Service
public class LoginLogService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LoginLogService.class);

    /** 登录日志保留期：隐私政策已声明 90 天（外部复审 2026-10-09） */
    private static final int RETENTION_DAYS = 90;

    private final LoginLogRepository repo;

    public LoginLogService(LoginLogRepository repo) {
        this.repo = repo;
    }

    /**
     * 对不存在账号的失败登录名做脱敏：访客常会把密码误填进用户名框，
     * 若原样落库会导致登录日志暴露明文密码。已存在账号（userId != null）保留原名以便排查爆破。
     */
    private static String maskUnknownUsername(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        int len = s.length();
        if (len <= 2) return s.charAt(0) + "***";
        if (len <= 5) return s.charAt(0) + "***" + s.charAt(len - 1);
        return s.substring(0, 2) + "***" + s.charAt(len - 1);
    }

    /** 记录一次登录尝试 */
    public void record(Long userId, String username, boolean success, String reason, HttpServletRequest request) {
        try {
            LoginLog l = new LoginLog();
            l.setUserId(userId);
            String recorded = (username == null) ? "" : username;
            // "sso:" 开头是后端自写的渠道标签（SsoController 固定记录如 sso:wechat），非访客输入，无需脱敏
            if (!success && userId == null && !recorded.startsWith("sso:")) {
                recorded = maskUnknownUsername(recorded);
            }
            l.setUsername(recorded);
            l.setSuccess(success);
            l.setReason(success ? null : (reason == null ? "" : reason));
            l.setIp(clientIp(request));
            String ua = request != null ? request.getHeader("User-Agent") : null;
            if (ua != null && ua.length() > 255) ua = ua.substring(0, 255);
            l.setUserAgent(ua);
            repo.save(l);
        } catch (Exception ignored) {
            // 日志失败不影响登录
        }
    }

    /** 客户端 IP：统一解析口径（X-Real-IP → XFF 首段 → RemoteAddr），见 security.ClientIp */
    private String clientIp(HttpServletRequest request) {
        try {
            if (request == null) return null;
            return com.kb.kbplatform.security.ClientIp.resolve(request);
        } catch (Exception e) {
            return null;
        }
    }

    /** 每日 03:30 清理超期登录日志（隐私政策声明保留 90 天，外部复审 2026-10-09） */
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 30 3 * * ?")
    public void purgeExpired() {
        try {
            long n = repo.deleteByCreatedAtBefore(java.time.LocalDateTime.now().minusDays(RETENTION_DAYS));
            if (n > 0) log.info("[登录日志] 清理 {} 条超期记录（保留期 {} 天）", n, RETENTION_DAYS);
        } catch (Exception e) {
            log.warn("[登录日志] 清理失败", e);
        }
    }
}
