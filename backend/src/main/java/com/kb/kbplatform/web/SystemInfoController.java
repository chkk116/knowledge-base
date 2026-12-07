/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 系统信息 · 查看者（客户端）主机信息。
 * 浏览器无法读取用户本机计算机名，故组合两种来源推导「查看者所在机器的名称」：
 *   1) 服务端对客户端真实 IP 做反向 DNS（内网 AD 域通常能解析出机器名，最适合防泄密溯源）；
 *   2) 前端把浏览器导航所用的主机名（window.location.hostname）随请求带上，
 *      本机按名访问开发服务器（如 http://jifang:5173）时即为本机计算机名。
 * 仅要求已登录（AuthFilter 已拦截匿名）；返回查看者自己的 IP / 主机名，用于「显示主机名」防泄密水印。
 */
@RestController
@RequestMapping("/api/system")
public class SystemInfoController {

    /**
     * 客户端 IP：统一走 {@link com.kb.kbplatform.security.ClientIp#resolveStrict}，
     * 只认受信代理覆写的 X-Real-IP。
     *
     * 外部审查 2026-12-07：这里原来自己取 X-Forwarded-For 的**首段**，而
     * `$proxy_add_x_forwarded_for` 会把客户端自带的头原样保留，取首段等于让请求方自报 IP。
     * 本接口的用途是「显示查看者主机名/水印」，IP 可伪造就意味着水印能随便伪造。
     */
    private String clientIp(HttpServletRequest req) {
        return com.kb.kbplatform.security.ClientIp.resolveStrict(req);
    }

    /**
     * 严格解析 IP 字面量，**不触发 DNS**。
     *
     * 外部审查 2026-12-07：原先直接把请求头里的字符串丢给 `InetAddress.getByName`，
     * 任意字符串都会做一次域名解析，而且这一步没有超时——攻击者塞一个解析很慢的域名，
     * 每个请求就挂住一个线程，请求一多整个应用都被拖慢。这里只接受纯字面量 IPv4/IPv6，
     * 其余一律返回 null（调用方回退为原字符串）。
     */
    private static InetAddress parseIpLiteral(String s) {
        if (s == null) return null;
        String v = s.trim();
        if (v.isEmpty() || v.length() > 64) return null;
        try {
            if (v.indexOf(':') >= 0) {
                if (!v.matches("[0-9a-fA-F:.]+")) return null;   // 含非法字符 → 不是字面量
                return InetAddress.getByName(v);                  // 纯字面量不会发起 DNS 查询
            }
            String[] parts = v.split("\\.", -1);
            if (parts.length != 4) return null;
            byte[] b = new byte[4];
            for (int i = 0; i < 4; i++) {
                String p = parts[i];
                if (p.isEmpty() || p.length() > 3) return null;
                int n = Integer.parseInt(p);
                if (n < 0 || n > 255) return null;
                b[i] = (byte) n;
            }
            return InetAddress.getByAddress(b);
        } catch (Exception e) {
            return null;
        }
    }

    /** 是否为「真实主机名」（排除空、localhost、纯 IPv4 / IPv6） */
    private boolean isRealName(String s) {
        if (s == null || s.isBlank()) return false;
        s = s.trim();
        if (s.equalsIgnoreCase("localhost")) return false;
        if (s.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) return false;        // IPv4
        if (s.matches("^[0-9a-fA-F:]+$") && s.contains(":")) return false; // IPv6
        return true;
    }

    /** 反向 DNS 解析主机名：带 1.5s 超时，解析不出（返回原 IP）则回退为 IP，绝不阻塞请求 */
    private String reverseDns(String ip) {
        try {
            InetAddress addr = parseIpLiteral(ip);
            if (addr == null) return ip;   // 不是 IP 字面量：不做任何解析，原样返回
            if (addr.isLoopbackAddress()) return "localhost";
            CompletableFuture<String> f = CompletableFuture.supplyAsync(() -> {
                try {
                    String canonical = addr.getCanonicalHostName();
                    return (canonical == null || canonical.equals(ip)) ? ip : canonical;
                } catch (Exception e) {
                    return ip;
                }
            });
            String host = f.get(1500, TimeUnit.MILLISECONDS);
            return (host == null || host.isBlank()) ? ip : host;
        } catch (Exception e) {
            return ip;
        }
    }

    /** 浏览器导航所用的主机名是否就指向「当前客户端这台机器」（用于本机按名访问开发服务器的场景） */
    private boolean sameMachine(String browserHost, String clientIp) {
        if (!isRealName(browserHost)) return false;
        try {
            // 这里解析的是浏览器自报的主机名，同样属于「外部可控字符串」。
            // 与 reverseDns 不同的是它包在带 1.5s 超时的 future 里，不会阻塞请求线程；
            // 但仍会占用一个线程到解析结束，所以只在前面的判断都失败时才走到这一步。
            CompletableFuture<Boolean> f = CompletableFuture.supplyAsync(() -> {
                try {
                    InetAddress a = InetAddress.getByName(browserHost.trim());
                    String resolved = a.getHostAddress();
                    return resolved.equalsIgnoreCase(clientIp)
                        || resolved.replaceAll("^0+:0+:", "").equalsIgnoreCase(clientIp.replaceAll("^0+:0+:", ""));
                } catch (Exception e) {
                    return false;
                }
            });
            return Boolean.TRUE.equals(f.get(1500, TimeUnit.MILLISECONDS));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 推导查看者计算机名：
     *   - 回环地址（localhost 本机访问）：直接用浏览器导航主机名（即本机计算机名，如 jifang）；非主机名则标 localhost
     *   - 非回环：先反向 DNS 客户端真实 IP（部署/局域网内可得机器名）；
     *             反向 DNS 无 PTR 记录时，若浏览器按主机名访问且该主机名正好解析到本机 IP，则用该主机名（本机按名访问开发服务器）
     *   - 兜底：返回客户端 IP（仍能定位到具体机器）
     */
    private String resolveHost(String ip, String browserHost) {
        if (isLoopback(ip)) {
            return isRealName(browserHost) ? browserHost.trim() : "localhost";
        }
        String reverse = reverseDns(ip);
        if (isRealName(reverse)) return reverse;
        if (isRealName(browserHost) && sameMachine(browserHost, ip)) return browserHost.trim();
        return ip;
    }

    private boolean isLoopback(String ip) {
        InetAddress a = parseIpLiteral(ip);
        return a != null && a.isLoopbackAddress();
    }

    @GetMapping("/client-info")
    public Map<String, String> clientInfo(HttpServletRequest req,
                                          @RequestHeader(value = "X-Client-Host", required = false) String browserHost) {
        String ip = clientIp(req);
        String host = resolveHost(ip, browserHost);
        return Map.of("ip", ip, "host", host);
    }
}
