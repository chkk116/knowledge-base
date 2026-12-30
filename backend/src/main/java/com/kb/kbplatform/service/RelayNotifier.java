/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 协作中继（collab-relay）主动通知器（F04）。
 *
 * 背景：成员权限变更只改数据库，中继既有长连接不会失效（原来靠 15s 轮询兜底）。
 * 在事务提交后 POST /revoke，中继按 shareId/userId（可选 docId）重查有效权限，
 * 不直接信任通知携带的旧权限值，避免事务回滚或通知乱序扩大权限。
 *
 * 安全：请求体用 HMAC-SHA256(共享密钥, body) 签名放在 X-KB-Relay-Sign，中继验签后才执行。
 * 可靠性：提交后异步发送，失败记录告警；写入消息有实时复检，空闲读取连接有周期复检。
 * 通知失败时空闲连接的撤权存在复检间隔，不能承诺零延迟。
 */
@Component
public class RelayNotifier {

    private static final Logger log = LoggerFactory.getLogger(RelayNotifier.class);
    private final String relayUrl;
    private final String secret;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public RelayNotifier(@Value("${kb.collab.relay-url:http://127.0.0.1:1234}") String relayUrl,
                         com.kb.kbplatform.security.TokenSecretProvider secretProvider) {
        this.relayUrl = (relayUrl == null || relayUrl.isBlank()) ? "http://127.0.0.1:1234" : relayUrl.trim();
        this.secret = secretProvider.get();
    }

    /** 兼容空间权限调用方；perm 只是历史参数，授权以提交后的数据库状态为准。 */
    public void permissionChanged(long shareId, long userId, String perm) {
        notifyAfterCommit(shareId, userId, null);
    }

    public void documentPermissionChanged(long shareId, long docId, long userId) {
        notifyAfterCommit(shareId, userId, docId);
    }

    /** 空间状态变更（归档 / 恢复活跃 / 移入回收站）：触发该空间所有在线协同连接重查只读或踢下线。 */
    public void spaceChanged(long shareId) {
        dispatchAfterCommit("{\"shareId\":" + shareId + "}");
    }

    /** 用户登录设备被下线：触发该用户在所有空间的协同连接立即复检会话有效性。 */
    public void userSessionsChanged(long userId) {
        dispatchAfterCommit("{\"userId\":" + userId + "}");
    }

    private void notifyAfterCommit(long shareId, long userId, Long docId) {
        String body = "{\"shareId\":" + shareId + ",\"userId\":" + userId
                + (docId == null ? "" : ",\"docId\":" + docId) + "}";
        dispatchAfterCommit(body);
    }

    private void dispatchAfterCommit(String body) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { sendAsync(body); }
            });
        } else {
            sendAsync(body);
        }
    }

    // 包可见以便纯单测拦截发送；无需启动 HTTP 服务或读取任何部署凭据。
    void sendAsync(String body) {
        String sign = hmac(body);
        Thread.startVirtualThread(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(relayUrl + "/revoke"))
                        .timeout(Duration.ofSeconds(3))
                        .header("Content-Type", "application/json")
                        .header("X-KB-Relay-Sign", sign)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<Void> result = http.send(req, HttpResponse.BodyHandlers.discarding());
                if (result.statusCode() < 200 || result.statusCode() >= 300) {
                    log.warn("协作权限复检通知失败，HTTP {}，等待中继周期复检", result.statusCode());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("协作权限复检通知被中断，等待中继周期复检");
            } catch (Exception e) {
                log.warn("协作权限复检通知未送达，等待中继周期复检（{}）", e.getClass().getSimpleName());
            }
        });
    }

    /**
     * 让中继立刻把某文档的当前协同状态落库（保存版本快照前调用）。
     *
     * 中继是定时落库的，后端直接读 yjs_state 存快照可能拿到几秒前的旧状态，
     * 版本快照于是「内容是上一版」——回滚后表现为正文列恢复了、协同内容还是旧的。
     * 同步等待，最多 2 秒；中继未启用/不可达返回 false，调用方按「库里的状态就是最新的」继续。
     *
     * ⚠️ 调用时机：必须在事务内**首次加载该文档实体之前**调用。实体一旦进了持久化上下文，
     * 之后再 findById 只会拿到同一个旧实例（flush 成功了也读不到新状态）——要么把调用挪到
     * 第一次 SELECT 之前，要么 flush 后 EntityManager.refresh。{@code snapshotSharedDoc} 与
     * {@code restoreSharedDocVersion} 都已按这个顺序写。
     */
    public boolean flush(long shareId, long docId) {
        String body = "{\"shareId\":" + shareId + ",\"docId\":" + docId + "}";
        String sign = hmac(body);
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(relayUrl + "/flush"))
                    .timeout(Duration.ofSeconds(2))
                    .header("Content-Type", "application/json")
                    .header("X-KB-Relay-Sign", sign)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<Void> result = http.send(req, HttpResponse.BodyHandlers.discarding());
            int sc = result.statusCode();
            if (sc < 200 || sc >= 300) {
                // 不能静默：密钥漂移(403) 或中继内部错(500) 会让每次快照都拿到旧状态，
                // 现象是「偶发备份还是上一版」，日志里却查不到任何痕迹
                log.warn("协作中继拒绝落库请求（HTTP {}），按数据库中现有协同状态存快照", sc);
                return false;
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("协作中继落库请求未送达（{}），按数据库中现有协同状态存快照", e.getClass().getSimpleName());
            return false;
        }
    }

    private String hmac(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] out = mac.doFinal(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC 计算失败", e);
        }
    }
}
