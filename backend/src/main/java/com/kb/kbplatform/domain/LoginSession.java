/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 登录会话（登录设备）：每次签发令牌（账密登录 / 第三方登录 / 扫码登录）记一条，
 * 令牌载荷第 7 段带本记录 id；用户在「登录设备」里下线某台设备 = 把该记录置 revoked，
 * AuthFilter 校验到 revoked 立即 401，该设备的旧令牌随之失效。
 * 改密 / 重置密码 / 禁用账号会递增 kb_user.token_version，旧会话因版本不匹配一并失效。
 */
@Entity
@Table(name = "kb_login_session", indexes = {
        @Index(name = "idx_login_session_user", columnList = "userId"),
        @Index(name = "idx_login_session_created", columnList = "createdAt")
})
public class LoginSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long userId;
    @Column(length = 64)
    private String username;
    private Long tokenVersion = 0L;      // 签发时的 tokenVersion：与用户当前版本不一致即视为失效
    @Column(length = 64)
    private String ip;
    @Column(length = 255)
    private String userAgent;
    @Column(length = 128)
    private String device;               // 友好设备名（如「Chrome 浏览器 · Windows」「Android App」）
    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime lastActiveAt = LocalDateTime.now();
    private boolean revoked = false;
    private LocalDateTime revokedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public Long getTokenVersion() { return tokenVersion; }
    public void setTokenVersion(Long tokenVersion) { this.tokenVersion = tokenVersion; }

    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }

    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }

    public String getDevice() { return device; }
    public void setDevice(String device) { this.device = device; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getLastActiveAt() { return lastActiveAt; }
    public void setLastActiveAt(LocalDateTime lastActiveAt) { this.lastActiveAt = lastActiveAt; }

    public boolean isRevoked() { return revoked; }
    public void setRevoked(boolean revoked) { this.revoked = revoked; }

    public LocalDateTime getRevokedAt() { return revokedAt; }
    public void setRevokedAt(LocalDateTime revokedAt) { this.revokedAt = revokedAt; }
}
