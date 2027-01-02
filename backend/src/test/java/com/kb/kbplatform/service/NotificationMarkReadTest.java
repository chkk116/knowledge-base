/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.Notification;
import com.kb.kbplatform.repository.DocSubscriptionRepository;
import com.kb.kbplatform.repository.NotificationRepository;
import com.kb.kbplatform.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * N194 回归测试：通知刚创建后（仍在 60s 去重滑动窗口内）立即调用 markRead，
 * 必须真正落库 read=true 并推送最新未读数，且绝不误触发企微/钉钉 Webhook 或通知邮件。
 */
class NotificationMarkReadTest {

    @Test
    @SuppressWarnings("unchecked")
    void markReadPersistsImmediatelyWithinDedupWindowAndDoesNotResendExternalChannels() {
        NotificationRepository repo = mock(NotificationRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        SseSessionRegistry sse = mock(SseSessionRegistry.class);
        DocSubscriptionRepository subRepo = mock(DocSubscriptionRepository.class);
        WebhookNotifier webhook = mock(WebhookNotifier.class);
        MailService mailService = mock(MailService.class);
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);
        RuntimeFlags flags = mock(RuntimeFlags.class);
        when(flags.redisEnabled()).thenReturn(false);
        KvStore kv = new KvStore(redisProvider, flags);

        NotificationService svc = new NotificationService(repo, userRepo, sse, subRepo, webhook, mailService, kv);

        Notification saved = new Notification();
        saved.setId(101L);
        saved.setUserId(7L);
        saved.setType("COMMENT");
        saved.setActor("系统");
        saved.setSummary("收到一条新通知");
        saved.setRead(false);

        when(repo.save(any(Notification.class))).thenAnswer(inv -> {
            Notification arg = inv.getArgument(0);
            saved.setRead(arg.isRead());
            return saved;
        });
        when(repo.findById(101L)).thenReturn(Optional.of(saved));
        when(repo.countByUserIdAndReadFalse(7L)).thenAnswer(inv -> saved.isRead() ? 0L : 1L);

        // 1. 创建通知（消耗 60s 滑动窗口配额）
        svc.notifyUser(7L, "COMMENT", "收到一条新通知", 55L);
        verify(webhook, times(1)).pushAsync(anyString(), anyString(), anyString());

        // 2. 60s 内立即单条标已读：必须持久化 read=true 并把未读数推为 0，且不能再次触发 webhook / 邮件
        svc.markRead(101L, 7L);
        assertTrue(saved.isRead(), "单条通知标已读必须落库 read=true");
        assertEquals(0L, svc.unreadCount(7L));
        verify(sse).pushUnread(7L, 0L);
        verify(webhook, times(1)).pushAsync(anyString(), anyString(), anyString());
        verify(mailService, never()).sendNotification(any(), any());
    }
}
