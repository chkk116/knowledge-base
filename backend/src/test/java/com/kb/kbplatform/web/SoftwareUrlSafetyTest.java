package com.kb.kbplatform.web;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 软件库下载地址协议与路径白名单校验测试。
 */
class SoftwareUrlSafetyTest {

    @Test
    void acceptsRelativeUploadsAndHttpUrls() {
        assertEquals(URI.create("/uploads/software/202612/app.exe"),
                SoftwareController.parseSafeDownloadUri("/uploads/software/202612/app.exe"));
        assertEquals(URI.create("https://example.com/releases/app-1.0.zip"),
                SoftwareController.parseSafeDownloadUri("https://example.com/releases/app-1.0.zip"));
        assertEquals(URI.create("http://intranet.local:8080/pkg.msi"),
                SoftwareController.parseSafeDownloadUri("http://intranet.local:8080/pkg.msi"));
    }

    @Test
    void rejectsDangerousSchemesAndTraversal() {
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri(""));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("javascript:alert(1)"));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("data:text/html,hi"));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("file:///etc/passwd"));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("//evil.com/app.exe"));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("/uploads/../secret.exe"));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("/other/app.exe"));
        assertThrows(ResponseStatusException.class, () -> SoftwareController.parseSafeDownloadUri("https://example.com/bad url.exe"));
    }
}
