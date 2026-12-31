package com.kb.kbplatform.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.SysSettingRepository;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.CaptchaService;
import com.kb.kbplatform.security.RateLimitService;
import com.kb.kbplatform.service.AccountDeletionService;
import com.kb.kbplatform.service.AuthService;
import com.kb.kbplatform.service.BizException;
import com.kb.kbplatform.service.LoginLogService;
import com.kb.kbplatform.service.MailService;
import com.kb.kbplatform.service.NotificationService;
import com.kb.kbplatform.service.PasswordResetService;
import com.kb.kbplatform.service.QrLoginService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthForgotPasswordTest {

    @Test
    void forgotPasswordEnforcesMailEnabledCaptchaNoEnumerationAndUsesConfiguredBaseUrl() {
        UserRepository userRepo = mock(UserRepository.class);
        CaptchaService captcha = mock(CaptchaService.class);
        RateLimitService rate = mock(RateLimitService.class);
        PasswordResetService reset = mock(PasswordResetService.class);
        MailService mail = mock(MailService.class);
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getRemoteAddr()).thenReturn("203.0.113.10");
        when(rate.allow(anyString(), anyInt(), anyLong())).thenReturn(true);

        AuthController ctrl = new AuthController(
                mock(AuthService.class), userRepo, captcha, rate,
                mock(LoginLogService.class), mock(NotificationService.class),
                mock(AccountDeletionService.class), reset,
                mock(QrLoginService.class), mock(SysSettingRepository.class),
                mail, "https://kb.example.org/");

        AuthController.ForgotPwdReq body = new AuthController.ForgotPwdReq();
        body.email = "alice@example.cv";
        body.captchaToken = "tok";

        // 1) 未启用 SMTP → 明确拒绝
        when(mail.isConfigured()).thenReturn(false);
        assertThrows(BizException.class, () -> ctrl.forgotPassword(body, req));

        // 2) 未过滑块 → 拒绝
        when(mail.isConfigured()).thenReturn(true);
        when(captcha.consume("tok")).thenReturn(false);
        assertThrows(BizException.class, () -> ctrl.forgotPassword(body, req));

        // 3) 邮箱不存在或未验证 → 返回统一成功文案且不发信
        when(captcha.consume("tok")).thenReturn(true);
        when(userRepo.findByEmail("alice@example.cv")).thenReturn(Optional.empty());
        Map<String, Object> r1 = ctrl.forgotPassword(body, req);
        assertEquals(true, r1.get("ok"));
        verify(mail, never()).sendResetLink(any(), anyString());

        User unverified = new User();
        unverified.setId(5L);
        unverified.setEnabled(true);
        unverified.setEmail("alice@example.cv");
        unverified.setEmailVerified(false);
        when(userRepo.findByEmail("alice@example.cv")).thenReturn(Optional.of(unverified));
        Map<String, Object> r2 = ctrl.forgotPassword(body, req);
        assertEquals(r1.get("message"), r2.get("message"));
        verify(mail, never()).sendResetLink(any(), anyString());

        // 4) 已验证启用用户 → 使用服务端配置 base URL 发信（不信任 Host 头）
        User verified = new User();
        verified.setId(6L);
        verified.setEnabled(true);
        verified.setEmail("alice@example.cv");
        verified.setEmailVerified(true);
        when(userRepo.findByEmail("alice@example.cv")).thenReturn(Optional.of(verified));
        when(reset.createLink(6L, 6L)).thenReturn(Map.of("token", "abc123"));
        Map<String, Object> r3 = ctrl.forgotPassword(body, req);
        assertTrue(Boolean.TRUE.equals(r3.get("ok")));
        verify(mail).sendResetLink(eq(verified), contains("https://kb.example.org/reset-password?token=abc123"));
    }
}
