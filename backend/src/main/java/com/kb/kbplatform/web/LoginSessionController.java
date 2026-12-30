/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.LoginSession;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.LoginSessionRepository;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.BizException;
import com.kb.kbplatform.service.LoginSessionService;
import com.kb.kbplatform.service.RelayNotifier;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 登录设备 / 会话管理（N181）：用户查看自己当前在哪些设备登录，可下线单台设备或下线其他设备。
 * 撤销后该设备令牌在下一次请求即 401（AuthFilter 校验会话 revoked）。
 */
@RestController
@RequestMapping("/api/auth/sessions")
public class LoginSessionController {

    private static final int MAX_ROWS = 50;

    private final LoginSessionRepository sessionRepo;
    private final LoginSessionService sessionService;
    private final UserRepository userRepo;
    private final RelayNotifier relayNotifier;

    public LoginSessionController(LoginSessionRepository sessionRepo, LoginSessionService sessionService,
                                  UserRepository userRepo, RelayNotifier relayNotifier) {
        this.sessionRepo = sessionRepo;
        this.sessionService = sessionService;
        this.userRepo = userRepo;
        this.relayNotifier = relayNotifier;
    }

    /** GET /api/auth/sessions → 当前有效登录设备列表（最近活跃在前，current 标记当前设备） */
    @GetMapping
    public List<Map<String, Object>> list(@RequestAttribute("kbUser") TokenClaims claims) {
        User u = userRepo.findById(claims.userId()).orElse(null);
        long tv = u != null ? u.getTokenVersion() : claims.tokenVersion();
        List<LoginSession> rows = sessionRepo
                .findByUserIdAndRevokedFalseAndTokenVersionOrderByLastActiveAtDesc(claims.userId(), tv);
        String cur = claims.sessionId() == null ? "" : claims.sessionId();
        List<Map<String, Object>> out = new ArrayList<>();
        for (LoginSession s : rows) {
            if (out.size() >= MAX_ROWS) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("device", s.getDevice() == null || s.getDevice().isBlank() ? "未知设备" : s.getDevice());
            m.put("ip", s.getIp() == null ? "" : s.getIp());
            m.put("userAgent", s.getUserAgent() == null ? "" : s.getUserAgent());
            m.put("createdAt", s.getCreatedAt() == null ? "" : s.getCreatedAt().toString());
            m.put("lastActiveAt", s.getLastActiveAt() == null ? "" : s.getLastActiveAt().toString());
            m.put("current", cur.equals(String.valueOf(s.getId())));
            out.add(m);
        }
        return out;
    }

    /** DELETE /api/auth/sessions/others → 下线除当前设备外的全部设备；返回撤销条数 */
    @DeleteMapping("/others")
    public Map<String, Object> revokeOthers(@RequestAttribute("kbUser") TokenClaims claims) {
        Long keep = LoginSessionService.parseId(claims.sessionId());
        int n = sessionService.revokeOthers(claims.userId(), keep);
        if (n > 0) relayNotifier.userSessionsChanged(claims.userId());
        return Map.of("ok", true, "revoked", n);
    }

    /** DELETE /api/auth/sessions/{id} → 下线指定设备（仅限本人会话） */
    @DeleteMapping("/{id}")
    public Map<String, Object> revoke(@RequestAttribute("kbUser") TokenClaims claims, @PathVariable Long id) {
        LoginSession s = sessionRepo.findById(id).orElse(null);
        if (s == null || !Objects.equals(s.getUserId(), claims.userId())) {
            throw new BizException("该登录设备不存在或已下线");
        }
        boolean ok = sessionService.revokeOne(claims.userId(), id);
        if (ok) relayNotifier.userSessionsChanged(claims.userId());
        return Map.of("ok", true, "revoked", ok ? 1 : 0);
    }
}
