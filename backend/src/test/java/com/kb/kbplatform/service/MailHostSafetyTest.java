package com.kb.kbplatform.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 邮箱自定义服务器主机与端口安全校验测试（SSRF 防护）。
 */
class MailHostSafetyTest {

    @Test
    void validatesPortRangeAndFormat() {
        assertEquals(993, MailAccountService.parseMailPort(null, 993, "IMAP 端口"));
        assertEquals(993, MailAccountService.parseMailPort("", 993, "IMAP 端口"));
        assertEquals(465, MailAccountService.parseMailPort("465", 587, "SMTP 端口"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.parseMailPort("abc", 993, "IMAP 端口"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.parseMailPort(0, 993, "IMAP 端口"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.parseMailPort(65536, 993, "IMAP 端口"));
    }

    @Test
    void blocksInternalAndMalformedMailHosts() {
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("127.0.0.1", "IMAP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("localhost", "IMAP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("169.254.169.254", "IMAP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("10.0.0.1", "SMTP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("192.168.1.1", "SMTP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("[::1]", "IMAP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("[::ffff:127.0.0.1]", "IMAP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("imap.example.com:993", "IMAP 服务器"));
        assertThrows(ResponseStatusException.class, () -> MailAccountService.assertExternalMailHost("user@evil.com", "IMAP 服务器"));
    }
}
