package com.kb.kbplatform.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SsoOriginSafetyTest {

    @Test
    void normalizeProtoAcceptsOnlyHttpAndHttps() {
        assertEquals("https", SsoController.normalizeProto("https", "http"));
        assertEquals("https", SsoController.normalizeProto(" HTTPS ", "http"));
        assertEquals("http", SsoController.normalizeProto("http", "https"));
        assertEquals("http", SsoController.normalizeProto("javascript", "http"));
        assertEquals("https", SsoController.normalizeProto("http,https", "https"));
        assertEquals("http", SsoController.normalizeProto(null, "http"));
    }

    @Test
    void isSafeOriginForHostRejectsSchemePathUserinfoAndMismatch() {
        assertTrue(SsoController.isSafeOriginForHost("https://kb.example.com", "kb.example.com"));
        assertTrue(SsoController.isSafeOriginForHost("http://192.168.1.10:5173", "192.168.1.10:5173"));
        assertTrue(SsoController.isSafeOriginForHost("HTTPS://KB.EXAMPLE.COM", "kb.example.com"));

        assertFalse(SsoController.isSafeOriginForHost("javascript://kb.example.com", "kb.example.com"));
        assertFalse(SsoController.isSafeOriginForHost("https://kb.example.com/evil", "kb.example.com"));
        assertFalse(SsoController.isSafeOriginForHost("https://user@kb.example.com", "kb.example.com"));
        assertFalse(SsoController.isSafeOriginForHost("https://kb.example.com?x=1", "kb.example.com"));
        assertFalse(SsoController.isSafeOriginForHost("https://kb.example.com#a", "kb.example.com"));
        assertFalse(SsoController.isSafeOriginForHost("https://evil.com", "kb.example.com"));
        assertFalse(SsoController.isSafeOriginForHost("", "kb.example.com"));
    }
}
