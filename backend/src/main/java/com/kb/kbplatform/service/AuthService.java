/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.PointsLog;
import com.kb.kbplatform.domain.User;
import com.kb.kbplatform.repository.PointsLogRepository;
import com.kb.kbplatform.repository.UserRepository;
import com.kb.kbplatform.security.HtmlSanitizer;
import com.kb.kbplatform.security.PasswordUtil;
import com.kb.kbplatform.security.TokenUtil;
import com.kb.kbplatform.service.OrgService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.LinkedHashMap;

@Service
public class AuthService {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuthService.class);

    // 积分规则
    public static final int LOGIN_POINTS = 5;          // 每日登录
    public static final int PUBLISH_POINTS = 20;       // 每发布一篇
    public static final int HOT_POINTS = 50;           // 帖子成为热帖
    public static final int COURSE_CHAPTER_POINTS = 10; // 每完成一门课程的某一章节
    public static final int EXAM_PASS_POINTS = 30;      // 每次考试及格

    private final UserRepository userRepo;
    private final com.kb.kbplatform.repository.DocShareRepository docShareRepo;
    private final AuditService audit;
    private final SpaceAccessService spaceAccess;
    private final PointsLogRepository pointsLogRepo;
    private final OrgService orgService;

    private final com.kb.kbplatform.security.TokenSecretProvider secretProvider;
    private final NotificationService notificationService;
    private final LoginSessionService loginSessionService;

    @Value("${kb.security.token-ttl:86400000}")
    private long ttl;

    public AuthService(UserRepository userRepo, PointsLogRepository pointsLogRepo, OrgService orgService,
                        com.kb.kbplatform.security.TokenSecretProvider secretProvider,
                        NotificationService notificationService,
                        com.kb.kbplatform.repository.DocShareRepository docShareRepo,
                        AuditService audit, SpaceAccessService spaceAccess,
                        LoginSessionService loginSessionService) {
        this.userRepo = userRepo;
        this.docShareRepo = docShareRepo;
        this.audit = audit;
        this.spaceAccess = spaceAccess;
        this.pointsLogRepo = pointsLogRepo;
        this.orgService = orgService;
        this.secretProvider = secretProvider;
        this.notificationService = notificationService;
        this.loginSessionService = loginSessionService;
    }

    /**
     * 给指定用户累加积分并落库（无明细记录，按系统调整处理）。
     * 必须标注事务：内部自调用 awardPoints 不会触发 AOP，事务不被继承；而 addPointsRaw 是
     * @Modifying 更新查询，无事务会抛 "No active transaction for update or delete query"。
     */
    @Transactional(rollbackFor = Exception.class)
    public void addPoints(String username, int delta) {
        userRepo.findByUsername(username).ifPresent(u -> awardPoints(u.getId(), delta, "SYSTEM", "系统调整"));
    }

    /** 按用户 id 累加积分（无明细记录，按系统调整处理） */
    @Transactional(rollbackFor = Exception.class)
    public void addPointsByUserId(Long userId, int delta) {
        awardPoints(userId, delta, "SYSTEM", "系统调整");
    }

    /** 管理员手动调整积分：写入 ADJUST 类型明细，便于追溯 */
    @Transactional(rollbackFor = Exception.class)
    public void adjustPoints(Long userId, int delta, String reason) {
        awardPoints(userId, delta, "ADJUST", reason == null || reason.isBlank() ? "管理员调整" : reason);
    }

    /**
     * 统一的积分变动入口：原子更新积分余额并写入积分明细（PointsLog）。
     * 余额通过数据库增量 UPDATE 完成，避免并发 read-modify-write 互相覆盖导致积分少计。
     * @param type  变动类型 LOGIN / PUBLISH / HOT / ADJUST / SYSTEM
     * @param reason 变动说明（如「发布《标题》」）
     * @return 变动后的积分余额
     */
    @Transactional(rollbackFor = Exception.class)
    /** 幂等发放：ref 相同的 (userId, type) 只发一次，重复插入时静默返回 0 */
    public int awardPoints(Long userId, int delta, String type, String reason, String ref) {
        if (delta == 0) return 0;
        User u = userRepo.findById(userId).orElse(null);
        if (u == null) return 0;
        PointsLog entry = new PointsLog();
        entry.setUserId(u.getId());
        entry.setUsername(u.getUsername());
        entry.setDelta(delta);
        entry.setType(type);
        entry.setReason(reason == null ? "" : reason);
        entry.setCreatedAt(LocalDateTime.now());
        entry.setRef(ref);
        try {
            pointsLogRepo.save(entry);
        } catch (org.springframework.dao.DataIntegrityViolationException dup) {
            // 唯一约束拦截：这个 ref 已经发过分（并发提交的两条记录各自到这里，只有一条能成功）
            return 0;
        }
        userRepo.addPointsRaw(userId, delta);
        return userRepo.findPointsById(userId);
    }

    public int awardPoints(Long userId, int delta, String type, String reason) {
        if (delta == 0) return 0;
        User u = userRepo.findById(userId).orElse(null);
        if (u == null) return 0;
        userRepo.addPointsRaw(userId, delta);              // 数据库原子增量
        int newBalance = userRepo.findPointsById(userId);   // 标量查询取最新余额（绕过一级缓存）
        PointsLog log = new PointsLog();
        log.setUserId(u.getId());
        log.setUsername(u.getUsername());
        log.setDelta(delta);
        log.setType(type);
        log.setReason(reason == null ? "" : reason);
        log.setBalance(newBalance);
        log.setCreatedAt(LocalDateTime.now());
        pointsLogRepo.save(log);
        return newBalance;
    }

    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> login(String username, String password) {
        User u = userRepo.findByUsername(username)
                .orElseThrow(() -> new BizException("用户名或密码错误"));
        if (!u.isEnabled()) {
            throw new BizException("账号已被禁用，请联系管理员");
        }
        if (!PasswordUtil.matches(password, u.getPassword())) {
            throw new BizException("用户名或密码错误");
        }
        // 透明升级：存量用户仍为旧 salt:sha256 格式时，登录成功即重哈希为 PBKDF2（有工作因子，抗离线爆破）
        if (!PasswordUtil.isUpgraded(u.getPassword())) {
            u.setPassword(PasswordUtil.encode(password));
        }
        // 每日登录发分（当天已登录过则不再重复发，避免刷分）
        LocalDate today = LocalDate.now();
        int pointsNow = u.getPoints();
        // 条件更新抢占「今天已发」：并发登录只有一条能把 lastLoginDate 推到今天并拿到 1，
        // 其余请求直接跳过——原先是先查后发，两个并发登录可各领一次（实测可复现）
        if (userRepo.claimDailyLoginReward(u.getId(), today) == 1) {
            // awardPoints 返回原子增量后的新余额；u 里是进方法时的旧值（首登会少 5 分）
            pointsNow = awardPoints(u.getId(), LOGIN_POINTS, "LOGIN", "每日登录");
            u.setLastLoginDate(today);
        }
        // awardPoints 走原子 JPQL 增量，u 里还是旧余额：直接 save 会把刚加的分覆盖回去（审查 r20 critical）
        u.setPoints(pointsNow);
        userRepo.save(u);
        return sessionMap(u, pointsNow);
    }

    /**
     * 外部身份源（LDAP/AD、OIDC）认证通过后签发本站会话。
     * 用户不存在则自动建号（角色 USER、随机密码、禁用本地密码登录靠 PasswordUtil 的随机值兜底）；
     * 已存在则只同步显示名/邮箱，不改角色与密码。
     */
    public Map<String, Object> loginExternal(String username, String displayName, String email) {
        return loginExternal(username, displayName, email, null);
    }

    /**
     * 外部身份源登录（可带头像）。
     *
     * 头像只在该用户**还没有头像**时写入：用户自己上传/改过的不覆盖。
     * 第三方头像（GitHub/微信）放在 kb_user_identity.avatar，这里同步一份到 kb_user，
     * 否则前端 `user.avatar` 是空的，只能显示名字首字母。
     */
    public Map<String, Object> loginExternal(String username, String displayName, String email, String avatar) {
        if (username == null || username.isBlank()) throw new BizException("身份源未返回用户名");
        // 外部身份源（LDAP/OIDC/GitHub）返回的用户名可能带竖线、空格等非法字符：
        // 含竖线会让令牌载荷分段错位，建出来的账号每次请求都 401（永远登不进来）。
        // 这里先按站内规范归一化，非法直接拒绝，不建垃圾账号（白盒审计 T3）。
        username = com.kb.kbplatform.security.UsernamePolicy.normalize(username);
        User u = userRepo.findByUsername(username).orElse(null);
        if (u == null) {
            u = new User();
            u.setUsername(username);
            u.setPassword(com.kb.kbplatform.security.PasswordUtil.encode(java.util.UUID.randomUUID().toString()));
            u.setRole("USER");
            u.setEnabled(true);
            if (displayName != null && !displayName.isBlank()) u.setDisplayName(displayName);
            // 第三方（GitHub/Gitee）返回的邮箱视为已验证；若该邮箱已被别的账号占用则不写入，避免两个账号共用同一邮箱
            if (email != null && !email.isBlank() && !emailTakenByOther(email, null)) {
                u.setEmail(email);
                u.setEmailVerified(true);
            }
            if (avatar != null && !avatar.isBlank()) u.setAvatar(avatar);
            userRepo.save(u);
        } else {
            if (!u.isEnabled()) throw new BizException("账号已被禁用，请联系管理员");
            // 防撞库接管：OIDC 的 userField 可能配成用户可自助修改的字段、LDAP 域账号也可能与本地管理员重名，
            // 外部身份源按用户名免密匹配的链路一律不允许进入管理员账号
            if ("ADMIN".equals(u.getRole())) throw new BizException("管理员账号请使用账号密码登录");
            boolean dirty = false;
            if ((u.getDisplayName() == null || u.getDisplayName().isBlank())
                    && displayName != null && !displayName.isBlank()) { u.setDisplayName(displayName); dirty = true; }
            if ((u.getEmail() == null || u.getEmail().isBlank())
                    && email != null && !email.isBlank() && !emailTakenByOther(email, u.getId())) {
                u.setEmail(email);
                u.setEmailVerified(true);
                dirty = true;
            }
            if ((u.getAvatar() == null || u.getAvatar().isBlank())
                    && avatar != null && !avatar.isBlank()) { u.setAvatar(avatar); dirty = true; }
            if (dirty) userRepo.save(u);
        }
        return sessionMap(u, u.getPoints());
    }

    /**
     * 补头像（绑定过第三方的老用户首次登录时用）：只在用户当前没有头像时写入。
     * 用户自己换过头像就不动，避免每次扫码都把自定义头像冲掉。
     */
    public void fillAvatarIfEmpty(Long userId, String avatar) {
        if (userId == null || avatar == null || avatar.isBlank()) return;
        userRepo.findById(userId).ifPresent(u -> {
            if (u.getAvatar() == null || u.getAvatar().isBlank()) {
                u.setAvatar(avatar);
                userRepo.save(u);
            }
        });
    }

    /**
     * 补邮箱（第三方扫码登录的老用户用）：只在当前没有邮箱时写入，并标记为已验证。
     * 该邮箱已被其它账号占用时跳过，避免两个账号共用同一邮箱。
     */
    public void fillEmailIfEmpty(Long userId, String email) {
        if (userId == null || email == null || email.isBlank()) return;
        userRepo.findById(userId).ifPresent(u -> {
            if (u.getEmail() == null || u.getEmail().isBlank()) {
                if (emailTakenByOther(email, userId)) return;
                u.setEmail(email);
                u.setEmailVerified(true);
                userRepo.save(u);
            }
        });
    }

    /** 邮箱是否已被其它账号占用（selfId 为空表示新账号，任何命中都算占用） */
    private boolean emailTakenByOther(String email, Long selfId) {
        if (email == null || email.isBlank()) return false;
        return userRepo.findByEmail(email)
                .filter(x -> selfId == null || !x.getId().equals(selfId))
                .isPresent();
    }

    /**
     * 按用户 id 直接签发会话（2026-10-26）。
     *
     * 扫码登录用：`kb_user_identity` 里已经记了「微信/QQ 身份 → 本站用户」的绑定，
     * 拿到 openid 后要的是**给这个既有账号**发 token，而不是再按用户名找一遍
     * （按用户名找会在昵称变更、重名时错配到别人账号）。
     */
    public Map<String, Object> sessionForUser(Long userId) {
        User u = userRepo.findById(userId)
                .orElseThrow(() -> new BizException("绑定的账号不存在，请重新绑定"));
        if (!u.isEnabled()) throw new BizException("账号已被禁用，请联系管理员");
        return sessionMap(u, u.getPoints());
    }

    /**
     * 已确认身份后签发本站会话（App 扫一扫登录换取 token 用）。
     *
     * 与密码登录共用 `sessionMap`：token 里同样带 permissions 快照与 tokenVersion，
     * 所以改密/禁用后旧扫码 token 也会立即失效，不需要另立一套口径。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> issueSession(long userId) {
        User u = userRepo.findById(userId)
                .orElseThrow(() -> new BizException("账号不存在或已被删除"));
        if (!u.isEnabled()) throw new BizException("账号已被禁用，请联系管理员");
        return sessionMap(u, u.getPoints());
    }

    /** 签发令牌并组装前端需要的用户信息（登录 / 外部身份源 / 扫码登录共用，避免两套返回结构漂移） */
    private Map<String, Object> sessionMap(User u, int pointsNow) {
        // 最终有效权限 = 直接权限 ∪ 所有角色权限；ADMIN 角色在 TokenClaims 中隐式全权，无需展开。
        // 展开进 token 的 permissions 快照，使 AuthFilter 无需回查数据库即可按角色鉴权。
        String effectivePerms = orgService.effectivePermissionsString(u);
        // N181：每次签发令牌记一条登录会话（登录设备），会话 id 写进令牌第 7 段；
        // 记录失败返回空串，令牌退化为旧 6 段格式，不影响登录
        String sid = loginSessionService.create(u);
        String token = TokenUtil.generate(secretProvider.get(), u.getId(), u.getUsername(), u.getRole(), effectivePerms, ttl, u.getTokenVersion(), sid);
        String displayName = u.getDisplayName() == null || u.getDisplayName().isBlank()
                ? u.getUsername() : u.getDisplayName();
        // 注意：Map.of 最多支持 10 个键值对，此处字段超过 10 个（含 id），改用 LinkedHashMap 保持顺序且可扩展
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", token);
        m.put("username", u.getUsername());
        m.put("role", u.getRole());
        m.put("permissions", effectivePerms);
        m.put("id", u.getId());
        m.put("displayName", displayName);
        m.put("avatar", u.getAvatar() == null ? "" : u.getAvatar());
        m.put("email", u.getEmail() == null ? "" : u.getEmail());
        m.put("bio", u.getBio() == null ? "" : u.getBio());
        m.put("points", pointsNow);
        m.put("createdAt", u.getCreatedAt() == null ? "" : u.getCreatedAt().toString());
        m.put("aiPersona", u.getAiPersona() == null ? "" : u.getAiPersona());
        m.put("departmentId", u.getDepartmentId());
        m.put("departmentName", orgService.departmentNameOf(u.getDepartmentId()));
        // 与 /auth/me 同口径：登录响应也带这仨，否则刚登录时个人页/入口读不到职位、工号与部门负责人身份
        m.put("position", u.getPosition() == null ? "" : u.getPosition());
        m.put("employeeNo", u.getEmployeeNo() == null ? "" : u.getEmployeeNo());
        m.put("deptLeader", isDeptLeader(u.getId()));
        return m;
    }

    /** 取用户最终有效权限串（供 /auth/me、/auth/profile 回写前端权限快照，与登录令牌保持一致） */
    public String effectivePermissions(User u) {
        return orgService.effectivePermissionsString(u);
    }

    /** 部门名称（供 /auth/me、/auth/profile 回显）；无部门返回空串 */
    public String departmentNameOf(Long deptId) {
        return orgService.departmentNameOf(deptId);
    }

    /** 该用户是否是某个部门的负责人（部门负责人可管理本部门及下级成员） */
    public boolean isDeptLeader(Long userId) {
        return orgService.isDeptLeader(userId);
    }

    /** 用户名是否已被占用（第三方登录自动建号时用来避免撞名） */
    public boolean usernameExists(String username) {
        return username != null && userRepo.findByUsername(username).isPresent();
    }

    public void register(String username, String password, String role, String displayName) {
        String weak = com.kb.kbplatform.security.PasswordPolicy.check(password, username);
        if (weak != null) {
            throw new RuntimeException(weak);
        }
        // 用户名含竖线会让令牌载荷分段错位 → 该账号每次请求都 401（永远登不进来），必须在建号时拦住
        String name = com.kb.kbplatform.security.UsernamePolicy.normalize(username);
        if (userRepo.findByUsername(name).isPresent()) {
            throw new RuntimeException("用户名已存在");
        }
        User u = new User();
        u.setUsername(name);
        u.setPassword(PasswordUtil.encode(password));
        // 安全：注册接口不允许自定角色，普通用户只能注册为 USER；管理员账号由管理员后台创建
        u.setRole("USER");
        String dn = displayName == null || displayName.isBlank() ? name : displayName.trim();
        u.setDisplayName(HtmlSanitizer.toText(dn).trim());  // 昵称按纯文本存储，防 XSS
        userRepo.save(u);
        audit.log(u.getId(), name, "REGISTER", "USER", u.getId(), name, "新用户注册");
        // 个人版：注册即给一个「我的空间」（type=PERSONAL），
        // 个人用户不需要建团队、配权限，进去就能写东西；企业用户可另建团队空间。
        try {
            if (docShareRepo.findByOwnerIdAndTypeOrderByUpdatedAtDesc(u.getId(), "PERSONAL").isEmpty()) {
                com.kb.kbplatform.domain.DocShare sp = new com.kb.kbplatform.domain.DocShare();
                sp.setName("我的空间");
                sp.setDescription("个人资料，仅自己可见");
                sp.setOwnerId(u.getId());
                sp.setType("PERSONAL");
                sp.setStatus("ACTIVE");
                docShareRepo.save(sp);
            }
        } catch (Exception ignore) {
            // 建空间失败不能挡住注册（用户已创建成功），后续可补建
        }
        // 场景配置里指定了「新人默认空间」时，账号一建好就以只读成员身份加入。
        // 失败不影响注册结果，SpaceAccessService 内部已全量兜底。
        spaceAccess.joinDefaultSpace(u.getId(), name);
    }

    public User updateProfile(String username, String displayName, String avatar, String email, String bio,
                              String gender, Boolean hideGender, Boolean emailNotifyEnabled) {
        User u = userRepo.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("账号不存在"));
        // 昵称/简介按纯文本存储，去除一切 HTML 标签，防存储型 XSS
        if (displayName != null && !displayName.isBlank()) {
            u.setDisplayName(HtmlSanitizer.toText(displayName).trim());
        }
        if (avatar != null) {
            String av = avatar.trim();
            // 仅允许 http(s) 链接、data:image 或站内相对路径（本地上传 /uploads/、对象存储代理 /cos/、
            // 内置表情 /emojis/），杜绝 javascript: 等危险协议。
            // 注意别漏 /cos/：对象存储开着时上传返回的就是这个前缀，漏了会把用户头像当成非法值清空。
            boolean accept = av.isEmpty() || av.startsWith("http://") || av.startsWith("https://")
                    || av.startsWith("data:image/") || av.startsWith("/uploads/")
                    || av.startsWith("/cos/") || av.startsWith("/emojis/");
            if (accept) {
                if (av.isEmpty()) {
                    // 重置为默认头像无需审核：直接生效并清掉待审
                    u.setAvatar("");
                    u.setAvatarPending(null);
                    u.setAvatarStatus("APPROVED");
                } else {
                    // 头像审核流（方案 A）：新头像进待审区，通过前展示区继续用旧头像
                    boolean isNewPending = !av.equals(u.getAvatarPending());
                    u.setAvatarPending(av);
                    u.setAvatarStatus("PENDING");
                    // 仅在「新的待审头像」时通知一次，同一张图反复点保存不刷屏
                    if (isNewPending) {
                        notificationService.notifyAvatar(u.getId(), "AVATAR_PENDING",
                                "您的新头像已提交审核，通过前对外仍展示原头像，请勿重复提交");
                        // 提审同步通知全体管理员（与文章提审同一范式），管理员本人提交则跳过自己
                        notificationService.notifyAvatarReviewSubmit(u.getId(), u.getUsername());
                    }
                }
            } else {
                // 不受支持的地址：只忽略这一项，**不清空**当前头像。
                // 原来这里是 u.setAvatar("")，一旦上传返回的地址不在白名单里（例如相对路径 /cos/…），
                // 用户点头保存就静默把头像弄丢了，还没有任何提示。
                LOG.warn("拒绝不受支持的头像地址，保留原头像：user={} avatar={}", username, av.length() > 120 ? av.substring(0, 120) + "…" : av);
            }
        }
        if (email != null) {
            String e = email.trim();
            // 邮箱发生变化（包括解绑置空）则视为未验证，需重新走绑定验证码流程
            String cur = u.getEmail() == null ? "" : u.getEmail();
            if (!e.equals(cur)) {
                u.setEmail(e.isBlank() ? null : e);
                u.setEmailVerified(false);
            }
        }
        if (bio != null) {
            u.setBio(HtmlSanitizer.toText(bio));  // 纯文本存储，防 XSS
        }
        // 性别仅允许固定取值，杜绝任意串注入
        if (gender != null) {
            String g = gender.trim();
            u.setGender("男".equals(g) || "女".equals(g) || "保密".equals(g) ? g : "");
        }
        if (hideGender != null) {
            u.setHideGender(hideGender);
        }
        if (emailNotifyEnabled != null) {
            u.setEmailNotifyEnabled(emailNotifyEnabled);
        }
        return userRepo.save(u);
    }

    /** 当前登录用户修改密码：校验原密码后更新（新密码至少 6 位） */
    public void changePassword(String username, String oldPassword, String newPassword) {
        if (oldPassword == null || oldPassword.isBlank()) {
            throw new BizException("请填写原密码");
        }
        String weak = com.kb.kbplatform.security.PasswordPolicy.check(newPassword, username);
        if (weak != null) {
            throw new BizException(weak);
        }
        User u = userRepo.findByUsername(username)
                .orElseThrow(() -> new BizException("账号不存在"));
        if (!PasswordUtil.matches(oldPassword, u.getPassword())) {
            throw new BizException("原密码错误");
        }
        u.setPassword(PasswordUtil.encode(newPassword));
        u.setTokenVersion(u.getTokenVersion() + 1);   // 用户改密后，旧 token 立即失效
        userRepo.save(u);
        // 同步把登录设备记录标记为已撤销，避免「登录设备」列表残留改密前的旧会话
        loginSessionService.revokeAll(u.getId());
    }
}
