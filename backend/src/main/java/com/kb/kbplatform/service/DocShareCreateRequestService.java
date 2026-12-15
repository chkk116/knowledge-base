/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.DocShare;
import com.kb.kbplatform.domain.DocShareCreateRequest;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.DocShareCreateRequestRepository;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.TokenClaims;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** 团队空间创建申请：已拥有达到上限（默认 2 个）团队空间的用户提交，系统完全管理员（ADMIN 角色）审批/驳回；
 *  审批通过后由服务自动创建空间，申请人成为该空间所有者。 */
@Service
public class DocShareCreateRequestService {

    private final DocShareCreateRequestRepository repo;
    private final com.kb.kbplatform.repository.DocShareRepository shareRepo;
    private final DocShareService docShareService;
    private final UserRepository userRepo;
    private final AuditService audit;
    private final NotificationService notificationService;

    public DocShareCreateRequestService(DocShareCreateRequestRepository repo,
                                         com.kb.kbplatform.repository.DocShareRepository shareRepo,
                                         DocShareService docShareService,
                                         UserRepository userRepo, AuditService audit,
                                         NotificationService notificationService) {
        this.repo = repo;
        this.shareRepo = shareRepo;
        this.docShareService = docShareService;
        this.userRepo = userRepo;
        this.audit = audit;
        this.notificationService = notificationService;
    }

    /** 同一账号最多几条待审批的创建申请 */
    private static final int MAX_PENDING = 3;

    /** 有 SHARE_CREATE 权限但已达团队空间上限的用户提交创建申请 */
    @Transactional(rollbackFor = Exception.class)
    public DocShareCreateRequest submit(TokenClaims c, Map<String, Object> body) {
        Long uid = resolveUserId(c);
        String name = str(body.get("requestedName"));
        if (name == null || name.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写拟创建的空间名称");
        // 放宽权限后必须防刷：同一用户最多 3 条待审批申请（超过只会堆给管理员，没有意义）
        long pending = repo.countByApplicantIdAndStatus(uid, "PENDING");
        if (pending >= MAX_PENDING)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "你已有 " + pending + " 条待审批的创建申请，请等待管理员处理");
        // 解析附带成员（逗号分隔的 id 字符串，或 List）
        List<Long> members = parseMembers(body.get("requestedMembers"));
        DocShareCreateRequest r = new DocShareCreateRequest();
        r.setApplicantId(uid);
        r.setApplicantName(c.username());
        r.setRequestedName(name.trim());
        r.setRequestedDescription(str(body.get("requestedDescription")));
        r.setRequestedColor(str(body.get("requestedColor")));
        r.setRequestedMembers(members == null || members.isEmpty() ? null : joinIds(members));
        r.setRequestedMemberPermission(normalizePerm(str(body.get("requestedMemberPermission"))));
        r.setReason(body.get("reason") == null ? "" : String.valueOf(body.get("reason")).trim());
        r.setStatus("PENDING");
        r.setCreatedAt(LocalDateTime.now());
        DocShareCreateRequest saved = repo.save(r);
        // 插入后再数一次并强制落库：并发提交时上面的检查都会读到旧值（READ_COMMITTED），
        // 这里靠「写后再校验」兜底，超限就抛异常回滚，最多放进来几条而不是无限刷
        repo.flush();
        if (repo.countByApplicantIdAndStatus(uid, "PENDING") > MAX_PENDING) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "你已有 " + MAX_PENDING + " 条待审批的创建申请，请等待管理员处理");
        }
        audit.log(c.userId(), c.username(), "APPLY_SHARE_CREATE", "SHARE_SPACE", null, name.trim(),
                "申请创建团队空间「" + name.trim() + "」" + (r.getReason() != null && !r.getReason().isBlank() ? "，理由：" + r.getReason() : ""));
        notificationService.notifyShareRequestSubmit(uid, c.username(), "SHARE_CREATE_PENDING",
                "「" + c.username() + "」申请创建团队空间「" + name.trim() + "」，待你审批");
        return saved;
    }

    /** 申请人查看自己的创建申请（倒序） */
    public List<DocShareCreateRequest> listMine(TokenClaims c) {
        List<DocShareCreateRequest> rows = repo.findByApplicantIdOrderByCreatedAtDesc(resolveUserId(c));
        fillCreatedSpaceId(rows);
        return rows;
    }

    /**
     * 历史记录补上审批时建出来的空间 id（N157）。
     * createdSpaceId 是 @Transient，只在审批那一刻的响应里带；mine / 列表接口回的是库里的行，
     * 那个字段永远是 null，前端「去空间」就只能靠名字反查。
     * 这里按「申请人 + 申请时的空间名」反查他名下未被删除的 TEAM 空间（重名取最新建的那个）；
     * 空间后来被改名或删掉就保持 null，不瞎猜。
     */
    private void fillCreatedSpaceId(List<DocShareCreateRequest> rows) {
        if (rows == null || rows.isEmpty()) return;
        java.util.List<DocShareCreateRequest> todo = new ArrayList<>();
        java.util.Set<Long> ownerIds = new java.util.LinkedHashSet<>();
        for (DocShareCreateRequest r : rows) {
            if (!"APPROVED".equals(r.getStatus()) || r.getCreatedSpaceId() != null) continue;
            if (r.getApplicantId() == null || r.getRequestedName() == null) continue;
            todo.add(r);
            ownerIds.add(r.getApplicantId());
        }
        if (todo.isEmpty()) return;
        // 一次查完所有相关申请人名下的 TEAM 空间（原先是每行一次查询，同一申请人会被重复查 N 遍）
        java.util.Map<Long, java.util.Map<String, Long>> latestByOwner = new java.util.HashMap<>();
        for (DocShare s : shareRepo.findByOwnerIdInAndType(ownerIds, "TEAM")) {
            if (s.getDeletedAt() != null || s.getName() == null) continue;
            // 同名的取**最新**（最大 id）那个：审批通过才会建新空间，同名旧空间可能早就在申请人名下
            latestByOwner.computeIfAbsent(s.getOwnerId(), k -> new java.util.HashMap<>())
                    .merge(s.getName(), s.getId(), Math::max);
        }
        for (DocShareCreateRequest r : todo) {
            java.util.Map<String, Long> byName = latestByOwner.get(r.getApplicantId());
            Long id = byName == null ? null : byName.get(r.getRequestedName());
            if (id != null) r.setCreatedSpaceId(id);
        }
    }

    /** 系统完全管理员查看全部待审批创建申请 */
    public List<DocShareCreateRequest> listPending(TokenClaims c) {
        requireAdmin(c);
        return repo.findByStatusOrderByCreatedAtDesc("PENDING");
    }

    /** 审批通过：自动创建团队空间（申请人成为所有者），容量沿用默认 2GB，并附带入成员 */
    @Transactional(rollbackFor = Exception.class)
    public DocShareCreateRequest approve(Long requestId, TokenClaims c) {
        requireAdmin(c);
        DocShareCreateRequest r = repo.findByIdLocked(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "申请不存在"));
        if (!"PENDING".equals(r.getStatus()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该申请已处理，不可重复审批");
        // 解析成员
        List<Long> members = null;
        if (r.getRequestedMembers() != null && !r.getRequestedMembers().isBlank()) {
            members = new ArrayList<>();
            for (String s : r.getRequestedMembers().split(",")) {
                try { members.add(Long.valueOf(s.trim())); } catch (NumberFormatException ignored) {}
            }
        }
        DocShare created = docShareService.create(
                r.getRequestedName(), r.getRequestedDescription(), r.getApplicantId(), "TEAM",
                DocShareService.DEFAULT_SPACE_CAPACITY_BYTES, r.getRequestedColor(),
                members, r.getRequestedMemberPermission());
        r.setStatus("APPROVED");
        r.setReviewerId(c.userId());
        r.setReviewerName(c.username());
        r.setReviewedAt(LocalDateTime.now());
        DocShareCreateRequest saved = repo.save(r);
        saved.setRequestedName(created.getName());
        // N157：审批响应把新建空间 id 一起带回去，管理员不用再去空间列表里反查
        saved.setCreatedSpaceId(created.getId());
        audit.log(c.userId(), c.username(), "APPROVE_SHARE_CREATE", "SHARE_SPACE", created.getId(), created.getName(),
                "批准「" + r.getApplicantName() + "」创建团队空间「" + created.getName() + "」");
        notificationService.notifyShareApproval(r.getApplicantId(), "SHARE_CREATE_APPROVED", c.username(),
                "您申请创建的团队空间「" + created.getName() + "」已通过审批并创建成功，可前往共享文档查看");
        return saved;
    }

    /** 驳回 */
    @Transactional(rollbackFor = Exception.class)
    public DocShareCreateRequest reject(Long requestId, TokenClaims c, String comment) {
        requireAdmin(c);
        DocShareCreateRequest r = repo.findByIdLocked(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "申请不存在"));
        if (!"PENDING".equals(r.getStatus()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该申请已处理，不可重复操作");
        r.setStatus("REJECTED");
        r.setReviewerId(c.userId());
        r.setReviewerName(c.username());
        r.setReviewComment(comment == null ? "" : comment.trim());
        r.setReviewedAt(LocalDateTime.now());
        DocShareCreateRequest saved = repo.save(r);
        audit.log(c.userId(), c.username(), "REJECT_SHARE_CREATE", "SHARE_SPACE", null, r.getRequestedName(),
                "驳回「" + r.getApplicantName() + "」创建团队空间「" + r.getRequestedName() + "」的申请"
                        + (comment != null && !comment.isBlank() ? "，理由：" + comment : ""));
        notificationService.notifyShareApproval(r.getApplicantId(), "SHARE_CREATE_REJECTED", c.username(),
                "您申请创建的团队空间「" + r.getRequestedName() + "」未通过审批"
                        + (comment != null && !comment.isBlank() ? "，理由：" + comment : ""));
        return saved;
    }

    // ---------- 帮助 ----------

    private List<Long> parseMembers(Object raw) {
        if (raw == null) return null;
        List<Long> out = new ArrayList<>();
        if (raw instanceof List<?> ls) {
            for (Object o : ls) {
                try { if (o != null) out.add(Long.valueOf(String.valueOf(o))); } catch (NumberFormatException ignored) {}
            }
        } else if (raw instanceof String s && !s.isBlank()) {
            for (String p : s.split(",")) {
                try { out.add(Long.valueOf(p.trim())); } catch (NumberFormatException ignored) {}
            }
        }
        return out.isEmpty() ? null : new ArrayList<>(new LinkedHashSet<>(out));
    }

    private String joinIds(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(ids.get(i));
        }
        return sb.toString();
    }

    private String normalizePerm(String p) {
        if (p == null) return "WRITE";
        String t = p.trim().toUpperCase();
        return switch (t) {
            case "READ" -> "READ";
            case "ADMIN" -> "ADMIN";
            default -> "WRITE";
        };
    }

    private Long resolveUserId(TokenClaims c) {
        if (c == null || c.username() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        return userRepo.findByUsername(c.username()).map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录"));
    }

    /** 刻意仅真实 ADMIN（非 isAdmin() 全集语义）：团队空间创建审批属资源管理决策，见类头注释；
     *  不随 AuthFilter 的 isAdmin 门放宽（2026-09-21 ocr 评审后确认为刻意例外）。 */
    private void requireAdmin(TokenClaims c) {
        if (c == null || !c.isAdmin())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要系统管理员（完全管理员）权限");
    }

    private String str(Object o) { return o == null ? null : String.valueOf(o); }
}
