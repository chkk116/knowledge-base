package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.DocShare;
import com.kb.kbplatform.domain.DocSharePermission;
import com.kb.kbplatform.domain.SharedDocument;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 空间安全属性与单文档安全属性合并生效逻辑单元测试。
 */
class DocShareSpaceSecurityTest {

    private DocShareRepository shareRepo;
    private DocSharePermissionRepository permRepo;
    private SharedDocumentRepository docRepo;
    private SharedDocPermissionRepository docPermRepo;
    private UserRepository userRepo;
    private SharedDocVersionRepository verRepo;
    private DocAnnotationRepository annoRepo;
    private UploadedFileRepository fileRepo;
    private RelayNotifier relayNotifier;
    private NotificationService notificationService;
    private SharedLikeRepository sharedLikeRepo;
    private SpaceInviteRepository inviteRepo;
    private DocShareService svc;

    private DocShare space;
    private DocShare plainSpace;
    private SharedDocument doc;
    private User owner;
    private User reader;
    private DocSharePermission readerPerm;

    @BeforeEach
    void setUp() {
        shareRepo = mock(DocShareRepository.class);
        permRepo = mock(DocSharePermissionRepository.class);
        docRepo = mock(SharedDocumentRepository.class);
        docPermRepo = mock(SharedDocPermissionRepository.class);
        userRepo = mock(UserRepository.class);
        verRepo = mock(SharedDocVersionRepository.class);
        annoRepo = mock(DocAnnotationRepository.class);
        fileRepo = mock(UploadedFileRepository.class);
        relayNotifier = mock(RelayNotifier.class);
        notificationService = mock(NotificationService.class);
        sharedLikeRepo = mock(SharedLikeRepository.class);
        inviteRepo = mock(SpaceInviteRepository.class);

        svc = new DocShareService(
                shareRepo, permRepo, docRepo, docPermRepo, userRepo,
                verRepo, annoRepo, fileRepo, mock(TransactionTemplate.class),
                relayNotifier, notificationService, sharedLikeRepo, inviteRepo
        );

        space = new DocShare();
        space.setId(10L);
        space.setName("机密研发空间");
        space.setOwnerId(1L);
        space.setType("TEAM");
        space.setStatus("ACTIVE");

        plainSpace = new DocShare();
        plainSpace.setId(20L);
        plainSpace.setName("公开协作空间");
        plainSpace.setOwnerId(1L);
        plainSpace.setType("TEAM");
        plainSpace.setStatus("ACTIVE");

        doc = new SharedDocument();
        doc.setId(100L);
        doc.setShareId(10L);
        doc.setTitle("架构白皮书");
        doc.setContent("<p>机密方案正文</p>");
        doc.setOwnerId(1L);
        doc.setShareToken("pub-token-123");

        owner = new User();
        owner.setId(1L);
        owner.setUsername("owner");
        owner.setDisplayName("空间主");

        reader = new User();
        reader.setId(2L);
        reader.setUsername("reader");
        reader.setDisplayName("普通成员");

        readerPerm = new DocSharePermission();
        readerPerm.setShareId(10L);
        readerPerm.setUserId(2L);
        readerPerm.setPermission("WRITE");

        when(shareRepo.findById(10L)).thenReturn(Optional.of(space));
        when(shareRepo.findById(20L)).thenReturn(Optional.of(plainSpace));
        when(shareRepo.save(any(DocShare.class))).thenAnswer(inv -> inv.getArgument(0));
        when(docRepo.findByIdAndShareId(100L, 10L)).thenReturn(Optional.of(doc));
        when(docRepo.findByShareIdOrderByUpdatedAtDesc(10L)).thenAnswer(inv -> new ArrayList<>(List.of(doc)));
        when(docRepo.findByShareToken("pub-token-123")).thenReturn(Optional.of(doc));
        when(docRepo.save(any(SharedDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(permRepo.findByShareIdAndUserId(10L, 2L)).thenReturn(Optional.of(readerPerm));
        when(permRepo.findByShareIdOrderByCreatedAtAsc(10L)).thenReturn(List.of(readerPerm));
        when(docPermRepo.findByDocIdAndUserId(100L, 2L)).thenReturn(Optional.empty());
        when(userRepo.findById(1L)).thenReturn(Optional.of(owner));
        when(userRepo.findById(2L)).thenReturn(Optional.of(reader));
    }

    @Test
    void spaceSecurity_mergesWithoutMutatingDocumentOwnFlags() {
        // 空间开启防截屏 + 水印，单文档本身全为 false
        DocShare updated = svc.updateSpaceSecurity(10L, false, true, true, false, 1L, false);
        assertTrue(updated.isNoCapture());
        assertTrue(updated.isWatermark());
        assertFalse(updated.isNoCopy());

        // 读取单文档：生效值为 true，但文档自身 docNo* 仍保持 false，且 spaceNo* 为 true
        SharedDocument fetched = svc.getDoc(10L, 100L, 2L, false);
        assertTrue(fetched.isNoCapture());
        assertTrue(fetched.isWatermark());
        assertFalse(fetched.isNoCopy());
        assertFalse(fetched.isDocNoCapture(), "不能把空间属性误写进文档自身字段");
        assertFalse(fetched.isDocWatermark());
        assertTrue(fetched.isSpaceNoCapture());
        assertTrue(fetched.isSpaceWatermark());

        // 列表查询同样合并空间安全属性
        List<SharedDocument> listed = svc.listDocs(10L, 2L, false);
        assertEquals(1, listed.size());
        assertTrue(listed.get(0).isNoCapture());
        assertTrue(listed.get(0).isSpaceNoCapture());

        // 单独给文档开启 noCopy=true 后，再关闭空间的 watermark=false，互不干扰
        svc.updateDocSecurity(10L, 100L, true, false, false, false, 1L, false);
        svc.updateSpaceSecurity(10L, false, false, false, false, 1L, false);

        SharedDocument after = svc.getDoc(10L, 100L, 2L, false);
        assertTrue(after.isNoCopy());
        assertTrue(after.isDocNoCopy());
        assertFalse(after.isSpaceNoCopy());
        assertFalse(after.isNoCapture());
        assertFalse(after.isWatermark());
    }

    @Test
    void spaceNoExport_blocksRegularMembersForOfficeAndZipExportButAllowsAdmin() {
        svc.updateSpaceSecurity(10L, false, false, false, true, 1L, false);

        // 普通可写成员调用 Office 导出被 403 拦截
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> svc.getDocForOfficeExport(10L, 100L, 2L, false));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());

        // 空间所有者仍可导出
        SharedDocument adminDoc = svc.getDocForOfficeExport(10L, 100L, 1L, false);
        assertEquals(100L, adminDoc.getId());
        assertTrue(adminDoc.isNoExport());

        // 整库 ZIP 导出：构造 listMine + summary 投影，验证普通成员因空间禁导出被拒绝
        when(shareRepo.findByOwnerIdAndTypeOrderByUpdatedAtDesc(2L, "PERSONAL")).thenReturn(List.of(plainSpace));
        when(shareRepo.findByOwnerIdOrMemberUserIdOrderByUpdatedAtDesc(2L)).thenReturn(new ArrayList<>(List.of(space)));
        when(permRepo.findByShareIdIn(List.of(10L))).thenReturn(List.of(readerPerm));
        when(userRepo.findAllById(any())).thenReturn(List.of(owner, reader));
        when(docRepo.sumSizeByShareIdIn(List.of(10L))).thenReturn(List.of());
        SharedDocumentSummary sum = new SharedDocumentSummary() {
            @Override public Long getId() { return 100L; }
            @Override public Long getShareId() { return 10L; }
            @Override public String getTitle() { return "架构白皮书"; }
            @Override public String getContent() { return "<p>内容</p>"; }
            @Override public String getTags() { return ""; }
            @Override public Long getOwnerId() { return 1L; }
            @Override public LocalDateTime getCreatedAt() { return LocalDateTime.now(); }
            @Override public LocalDateTime getUpdatedAt() { return LocalDateTime.now(); }
            @Override public Boolean getNoCopy() { return false; }
            @Override public Boolean getNoCapture() { return false; }
            @Override public Boolean getWatermark() { return false; }
            @Override public Boolean getNoExport() { return false; }
        };
        when(docRepo.findLibrarySummariesByShareIdIn(List.of(10L))).thenReturn(List.of(sum));
        when(docPermRepo.findByDocIdInAndUserId(List.of(100L), 2L)).thenReturn(List.of());
        when(docRepo.findBlockDocTypesByIdIn(any())).thenReturn(List.of());

        ResponseStatusException zipEx = assertThrows(ResponseStatusException.class,
                () -> svc.buildExportZip(2L, false));
        assertEquals(HttpStatus.FORBIDDEN, zipEx.getStatusCode());
    }

    @Test
    void spaceSecurity_appliesToPublicLinksAndUpdatesOnMove() {
        svc.updateSpaceSecurity(10L, true, true, false, false, 1L, false);

        Map<String, Object> meta = svc.publicMeta("pub-token-123");
        assertEquals(Boolean.TRUE, meta.get("noCopy"));
        assertEquals(Boolean.TRUE, meta.get("noCapture"));
        assertEquals(Boolean.TRUE, meta.get("watermark"));

        Map<String, Object> view = svc.publicView("pub-token-123", null);
        assertEquals(Boolean.TRUE, view.get("noCopy"));
        assertEquals(Boolean.TRUE, view.get("noCapture"));
        assertEquals(Boolean.TRUE, view.get("watermark"));

        // 将文档移出机密空间到普通空间后，自动卸掉原空间的继承限制
        SharedDocument moved = svc.moveDoc(10L, 100L, 20L, 1L, false);
        assertEquals(20L, moved.getShareId());
        assertFalse(moved.isNoCopy());
        assertFalse(moved.isNoCapture());
        assertFalse(moved.isSpaceNoCopy());
    }

    @Test
    void updateSpaceSecurity_rejectsNonAdminMember() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> svc.updateSpaceSecurity(10L, true, false, false, false, 2L, false));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }
}
