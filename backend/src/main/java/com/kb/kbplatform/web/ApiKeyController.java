/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.domain.ApiKey;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.ApiKeyService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 个人 API 密钥：给脚本或外部系统调用接口用，按绑定账号的权限执行，可用作用域与 IP 白名单收紧。
 *
 * <pre>
 * GET    /api/me/api-keys        列表（只回显前缀，不含明文）
 * POST   /api/me/api-keys        新建 {name, scopes[], expiresInDays} → {key}（明文只此一次）
 * DELETE /api/me/api-keys/{id}   吊销
 * </pre>
 *
 * 三个接口都拒绝用密钥调用（只能用登录令牌）：密钥不能读、签发或吊销密钥。
 * 创建时作用域必须是调用者自己持有的权限码，未知或越权一律 400，不做静默丢弃——
 * 丢掉之后作用域为空，而「空」的意思是「与账号同权」。
 */
@RestController
@RequestMapping("/api/me/api-keys")
public class ApiKeyController {

    private final ApiKeyService svc;

    public ApiKeyController(ApiKeyService svc) {
        this.svc = svc;
    }

    /**
     * 用密钥调进来时禁止再管密钥。
     *
     * <p>否则一把只带 DOC_VIEW 的密钥可以 POST 一把「不带作用域」的新密钥——新密钥继承账号全部权限，
     * 作用域机制等于被自己绕过去了。管理密钥只能用人登录后的令牌（或网页端）操作。
     */
    private void rejectApiKeyChannel(HttpServletRequest req) {
        if (req != null && req.getAttribute("kbApiKey") != null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "API 密钥不能用于管理密钥，请用登录令牌");
        }
    }

    /** 作用域不合法一律 400：调用方必须知道自己建的是受限密钥，而不是一把「什么都没限制」的 */
    private static org.springframework.web.server.ResponseStatusException bad(String msg) {
        return new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, msg);
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestAttribute("kbUser") TokenClaims c, HttpServletRequest req) {
        // 读也要拦：列表带每把密钥的名称、前缀、作用域、白名单与到期时间，
        // 一把受限密钥能把自己的「兄弟」摸个遍，等于绕过作用域做了侦察。
        rejectApiKeyChannel(req);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ApiKey k : svc.list(c.userId())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", k.getId());
            m.put("name", k.getName());
            m.put("prefix", k.getKeyPrefix());
            m.put("scopes", k.getScopes());
            m.put("allowedIps", k.getAllowedIps());
            m.put("expiresAt", k.getExpiresAt());
            m.put("lastUsedAt", k.getLastUsedAt());
            m.put("revoked", k.isRevoked());
            m.put("createdAt", k.getCreatedAt());
            out.add(m);
        }
        return out;
    }

    @PostMapping
    public Map<String, Object> create(@RequestAttribute("kbUser") TokenClaims c,
                                      HttpServletRequest req,
                                      @RequestBody Map<String, Object> body) {
        rejectApiKeyChannel(req);
        String name = body.get("name") instanceof String s ? s : "";
        // 字段类型不对不能当成「没传」：没传的 expiresInDays 是永久密钥、没传的 allowedIps 是不限来源，
        // 调用方以为限了期/锁了 IP，实际什么都没限，这类 fail-open 必须报错。
        if (body.containsKey("expiresInDays") && body.get("expiresInDays") != null
                && !(body.get("expiresInDays") instanceof Number)) {
            throw bad("expiresInDays 必须是数字（天数）");
        }
        if (body.containsKey("allowedIps") && body.get("allowedIps") != null
                && !(body.get("allowedIps") instanceof List<?>)) {
            throw bad("allowedIps 必须是字符串数组");
        }
        Integer days = body.get("expiresInDays") instanceof Number n ? n.intValue() : null;
        // 同理：scopes 传成逗号字符串（GET 列表回显的就是 CSV）时不能被当成「没传」，
        // 那会悄悄建出一把与账号同权的密钥。
        if (body.containsKey("scopes") && body.get("scopes") != null
                && !(body.get("scopes") instanceof List<?>)) {
            throw bad("scopes 必须是权限码数组");
        }
        List<String> scopes = new ArrayList<>();
        if (body.get("scopes") instanceof List<?> l) {
            for (Object o : l) {
                String s = o instanceof String str ? str.trim() : "";
                if (s.isEmpty()) continue;
                String code = s.toUpperCase();
                // 非法作用域必须直接拒绝，不能悄悄丢掉：丢掉之后列表为空，
                // 而「空」在语义上是「与账号同权」——想建一把受限密钥，结果拿到一把全权的。
                if (!com.kb.kbplatform.security.Perm.valid(code)
                        || com.kb.kbplatform.security.Perm.DEMO_MODE.equals(code)) {
                    throw bad("未知的作用域：" + s);
                }
                if (!c.hasPerm(code)) throw bad("作用域超出你的权限：" + code);
                if (!scopes.contains(code)) scopes.add(code);
            }
            // 显式传空数组是「不限作用域」（与账号同权）的合法写法；传了内容却一个都没剩下才是错。
            if (!l.isEmpty() && scopes.isEmpty()) throw bad("作用域里没有有效的权限码");
        }
        List<String> allowedIps = new ArrayList<>();
        if (body.get("allowedIps") instanceof List<?> l) {
            for (Object o : l) if (o instanceof String s && !s.isBlank()) allowedIps.add(s);
        }
        String plain = svc.create(c.userId(), name, scopes, days, allowedIps);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("key", plain);   // 只在此刻返回，刷新后拿不回来
        return r;
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> revoke(@RequestAttribute("kbUser") TokenClaims c, HttpServletRequest req,
                                      @PathVariable Long id) {
        rejectApiKeyChannel(req);
        svc.revoke(c.userId(), id);
        return Map.of("ok", true);
    }
}
