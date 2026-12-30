package com.kb.kbplatform.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.kb.kbplatform.domain.MailAccount;
import com.kb.kbplatform.domain.MailMessage;
import com.kb.kbplatform.repository.MailAccountRepository;
import com.kb.kbplatform.repository.MailMessageRepository;
import com.kb.kbplatform.security.TokenClaims;
import com.kb.kbplatform.service.MailAccountService;
import com.kb.kbplatform.service.MailSendService;
import com.kb.kbplatform.service.MailSyncService;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class MailControllerDraftSafetyTest {

    @Test
    void saveDraftRejectsInvalidIdNonDraftOverwriteAndOversizedBody() {
        MailAccountRepository accRepo = mock(MailAccountRepository.class);
        MailMessageRepository msgRepo = mock(MailMessageRepository.class);
        MailController ctrl = new MailController(
                mock(MailAccountService.class),
                mock(MailSyncService.class),
                mock(MailSendService.class),
                accRepo,
                msgRepo);

        TokenClaims claims = new TokenClaims(1L, "alice", "USER", "", 0L, 1L, "sess1");
        MailAccount acc = new MailAccount();
        acc.setId(10L);
        acc.setUserId(1L);
        acc.setEmail("alice@example.com");
        when(accRepo.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(acc));

        // 非法数字 ID 返回 400（而非 500 NumberFormatException）
        ResponseStatusException badId = assertThrows(ResponseStatusException.class,
                () -> ctrl.saveDraft(claims, Map.of("accountId", "abc")));
        assertEquals(HttpStatus.BAD_REQUEST, badId.getStatusCode());

        // 传入 INBOX 邮件 ID 不得被覆盖为 DRAFT
        MailMessage inbox = new MailMessage();
        inbox.setId(99L);
        inbox.setUserId(1L);
        inbox.setFolder("INBOX");
        when(msgRepo.findByIdAndUserId(99L, 1L)).thenReturn(Optional.of(inbox));
        ResponseStatusException nonDraft = assertThrows(ResponseStatusException.class,
                () -> ctrl.saveDraft(claims, Map.of("accountId", 10L, "id", 99L, "body", "x")));
        assertEquals(HttpStatus.BAD_REQUEST, nonDraft.getStatusCode());

        // 超 1MB 正文返回 400
        String huge = "a".repeat(1_000_001);
        ResponseStatusException tooBig = assertThrows(ResponseStatusException.class,
                () -> ctrl.saveDraft(claims, Map.of("accountId", 10L, "body", huge)));
        assertEquals(HttpStatus.BAD_REQUEST, tooBig.getStatusCode());
    }
}
