# 安全架构与鉴权说明

本文档汇总知识库平台的认证授权、账号防护、资源隔离、富文本净化与可靠性护栏设计。安全漏洞上报规范另见 [SECURITY.md](../SECURITY.md)。

---

## 一、账号与认证安全

- **扩展模块默认关闭**：新部署仅开启核心闭环（文档 / 共享文档 / AI 问答 / 考试与复习 / 搜索 / 个人中心），邮箱、资产、软件库、培训课程、答题闯关、积分与排行榜默认关闭，缩小默认攻击面；管理员在后台「功能开关」显式开启后生效。
- **自助注册默认关闭**：`POST /api/auth/register` 受后台 `SysSetting("auth_policy").allowRegister` 控制，**默认关闭（`false`）**；未开启时直接返回 `403`，桌面端与 Android 登录页同步隐藏注册入口。管理员可在后台「登录页设置」按需开启（公网环境与演示站强烈建议保持关闭）。开启后注册仍须通过 IP 限流与滑动拼图验证码。
- **不再硬编码任何默认密码**：源码与启动器不含可登录的弱口令。本地开发种子账号需通过环境变量 `KB_SEED_ADMIN_PASSWORD` / `KB_SEED_USER_PASSWORD` 显式提供；生产建议关闭种子（`kb.seed.enabled=false`），通过 `KB_ADMIN_USERNAME` + `KB_ADMIN_PASSWORD` 一次性引导首个管理员。
- **密码存储与强度策略**：PBKDF2-HMAC-SHA256（16 字节随机盐、210,000 次迭代，存储 `pbkdf2$迭代$盐$密钥`），校验时对迭代次数与长度做上下界保护；注册、改密、后台建号、重置与找回五条链路统一要求至少 8 位且字母/数字/符号至少占两类，拒绝常见弱口令与用户名衍生口令。
- **7 段自签令牌与登录设备管理**：
  - 令牌采用 HMAC-SHA256 自签（零第三方依赖），格式 `username|role|exp|userId|permissions|tokenVersion|sessionId`，默认 24 小时有效；
  - 每次登录写入 `kb_login_session`，用户可在 Web / 桌面 / Android 查看活跃设备并按设备下线或下线其他设备，会话记录保留 90 天每日定时清理；
  - 改密递增 `tokenVersion` 并撤销全部会话，三端改密成功后立即退出回登录页；旧 5 段令牌一律拒绝。
- **滑动拼图与风险限流**：
  - 缺口坐标仅存服务端，容差 ±6px，校验轨迹点数与时长；平时账密直登，同 IP 失败 ≥3 次或同账号失败 ≥2 次触发滑块（官方桌面 `KbDesktop/` 与原生 App `KbNativeShell` 走双维服务端限流，不弹拼图）；
  - 限流使用 Redis Lua 原子脚本（未配 Redis 自动降级本地内存），IP 限流位于验证码校验之后，防止共享出口被裸刷锁死。
- **邮箱自助找回密码**：`POST /api/auth/forgot-password` 需先完成滑块验证，并施加 IP（5 次/10 分钟）与邮箱（3 次/10 分钟）双限流；无论邮箱是否存在、是否验证或是否启用均返回同一提示，避免账号枚举；仅向 `enabled && emailVerified` 的账号发送，重置链接只使用服务端 `KB_PUBLIC_BASE_URL` 拼接，不采信请求 `Host` / `Origin` 头。
- **扫码登录安全**：二维码仅含 2 分钟有效随机 `ticket`，换取会话需创建端独有 `secret` 且服务端原子单次消费；App 端必须二次确认后才下发会话。
- **登录日志防泄露**：未知用户名登录失败（`success=false && userId=null`）自动首尾脱敏后再落库，避免访客把密码误填进用户名框造成明文泄露；登录日志 90 天定时清理。

---

## 二、权限模型与演示账号隔离

- **统一权限口径**：所有细粒度权限码集中登记在 `Perm.WHITELIST`；`role=ADMIN` 或权限码覆盖全集均视为管理员（后端 `TokenClaims.isAdmin()` 与 `collab-relay` 的 `Perm.isFullAdmin` 共享同一清单，启动时校验一致）。资源审批、集成中心等高敏入口仅认完全管理员。
- **演示账号（`DEMO_MODE`）硬隔离**：
  - `AuthFilter` 拦截演示账号的一切写操作（除限定体验白名单），同时**硬拦截全部批量导出（`*/export`）、检索测试（`/api/admin/search/test`）、登录日志（`/api/admin/login-logs`）与操作审计（`/api/admin/audit`）**；
  - `LoginLogController` 与 `AuditLogController` 在控制器层二次拒绝 `c.isDemo()`，即使角色配置误勾相关权限也无法读取访客 IP、UA 或操作记录。
- **代理来源 IP 与分页收敛**：仅直连本机或受信代理时读取 `X-Real-IP`，回退 `X-Forwarded-For` 时取最末受信追加段，防止伪造首段绕过限流；全局过滤器强制将分页 `size` 收敛至 `≤100`、`page≥0`。
- **禁止令牌/密钥进 URL**：SSE 通知流仅接受 `Authorization` 请求头，开放 API 仅接受 `X-API-Key` 请求头，杜绝敏感凭据落入网关与反代访问日志。

---

## 三、存储配额、文件隔离与内容安全

- **全链路存储配额闸门**：除「我的文件」（`POST /api/files/mine`）外，编辑器内联上传（`POST /api/files`）同样执行文件校验、SHA-256 去重与 `assertUserStorage` 个人配额拦截，落盘后计入个人已用空间并随账号注销一并清理（在「我的文件」列表中隐藏以防误删正文配图）。
- **上传文件访问与隔离模型**：
  - 公开文章与共享文档配图按 UUID 存在 `/uploads/` 下，响应头对 HTML/SVG 强制加 `Content-Security-Policy: sandbox` 防脚本执行；
  - 私信附件独立存放在私有目录 `uploads/dm/`，强制经 `GET /api/dm/attachment` 按会话归属鉴权读取，撤回同步删除磁盘文件；免登录缩略图接口 `/api/thumb` 同样拒绝 `dm/` 路径、反斜杠穿越与非图片扩展名，并统一加 `X-Content-Type-Options: nosniff`；
  - 敏感资料请置于受权限控制的协作空间，勿放入公开文章或文件中心。
- **邮件与参数边界**：邮件草稿只允许覆盖 DRAFT 状态邮件且正文限 1MB，防误改已发送/已接收邮件；各管理接口数字与权限枚举参数非法时统一返回 400，不静默降级。
- **邮件与客户端来源隔离**：站内邮件收发落库前经 `HtmlSanitizer` 白名单净化，Web 邮件页再经 `DOMParser` 白名单与零权限 `sandbox` iframe 双重隔离；绑定自定义 IMAP/SMTP 主机及每次连接前复核公网地址并规范端口，防内网端口探测与 DNS 重绑定；邮箱 OAuth 回调仅向同源页面 `postMessage`，`SsoController` 限定 `http/https` 协议、纯同主机 origin 与 32 位票据；Android `WebScreen` 仅在严格站内相对路径下注入 `#__kb_token` 且仅向同源页面同步 `localStorage`；软件库下载仅允许 `/uploads/` 或 `http/https`。
- **空间与文档双层安全属性**：
  - 协作空间与单篇共享文档均支持「禁止复制正文 / 防截屏与防录屏 / 强制个人水印 / 禁止导出与外部编辑器打开」四项安全属性；
  - 空间级安全属性由空间管理员（或系统管理员）配置，立即对空间内全部现有与新建文档生效，并与单篇文档安全属性按逻辑或叠加（`effective = space || doc`，仅内存合并绝不污染文档自身开关）；服务端在 Office 导出、整库 ZIP 导出与公开外链读取处统一强制执行，移动 Web（`MobileDocView`）只读视图同样完整应用四项限制。
- **富文本与表格 XSS 防护**：
  - 富文本写入走前端 `sanitizeDocHtml()` + 服务端 `HtmlSanitizer` 双层白名单净化，剔除 `<script>`、`<iframe>`、`<svg>`、`on*` 事件属性与 `javascript:` 协议；编辑器格式标签 `s`/`mark`/`hr` 与待办容器 `div[data-w-e-type=todo]`、`ul[data-type=taskList] > li[data-type=taskItem]` 放行，`input` 仅保留 `type=checkbox` 的待办复选框并统一强制 `disabled`、清空其余属性，其余表单与输入元素全部移除；
  - 外站图片/音视频不自动发第三方请求，仅放行站内 `/uploads`、`/emojis` 与内联 `data:image`；
  - Excel 附件在线预览使用 `sheet_to_json` + Vue 纯文本插值渲染（禁用 `v-html`），在转换前先将 `!ref` 工作表范围收缩到 500 行 × 50 列，防止伪造超大 `!ref` 范围在截断前耗尽内存；
  - 协同表格块 `SpreadsheetBlock.vue` 对 `x-data-spreadsheet@1.1.9` 的 `editor.textlineEl.html` 注入 `textContent` 运行时保护，阻断编辑含 HTML 单元格时的脚本执行（核查构建产物中 `eval`/`new Function`/`document.write` 均为 0 处，且 `child()` 字符串插入走 `createTextNode`）。
- **自助注销与归属保护**：注销账号须密码二次确认，软删除用户并清空 PII、吊销全部会话、匿名显示历史内容，同时硬删 AI 会话、通知、收藏与个人上传文件；部门负责人、组织架构成员与团队空间所有者受归属保护，须由管理员交接后处理。

---

## 四、协同、检索、AI 与考试可靠性约定

- **协同中继令牌与会话校验**：`collab-relay` 拒绝旧版 5 段及以下令牌，校验登录会话 `kb_login_session` 未撤销且 `tokenVersion` 一致（表缺失时回退 `tokenVersion` 校验）；空间归档/恢复/软删与登录设备下线由后端即时通知中继断连重验，演示账号与归档空间强制只读。
- **协同文档三道保存护栏**：`baseUpdatedAt` 乐观锁冲突检测（409）、`baseRev`（`yjsRev`）代次校验、正文异常腰斩拦截；非协同写入清空旧 Yjs 状态并递增 `yjsRev` 保持正文权威；版本快照与回滚前先同步触发中继落库，且回滚不覆盖为空正文。
- **空间回收站与归档封存**：删除空间仅写入 `deleted_at` 软删标记并保留 30 天，公开外链、个人摘录、邀请加入与新人默认空间全部拦截已软删空间；期间可由所有者或系统管理员一键恢复，超期由定时任务逐条清理并记审计。归档空间（`status=ARCHIVED`）在 REST 与协同 WebSocket 层同时强制只读，禁止文档写操作。
- **检索与 AI 兜底**：AI 共享文档 RAG 显式跳过已软删与归档空间；范围限定检索（公开文章 / 空间 / 共享文档 id）均以当前用户实时可读权限复核为准（fail-closed，越权或已删条目不会返回）；Meilisearch 0 命中自动回退 PostgreSQL 检索；向量检索相关度下限默认 `0.30`（`kb.ai.rag.min-score`）；流式回答带首 token 看门狗（默认 90 秒）与总时长上限（默认 120 秒）。
- **考试严谨计次**：0 题试卷禁止发布；主动退出考试调用 `/abandon` 作废进行中记录不留 0 分脏数据；删卷仅软删，学员历史成绩永久保留。
- **接口约定**：业务失败返回 `HTTP 200 + {"ok":false,"error":"原因"}`（需弹滑块时附 `"code":"CAPTCHA_REQUIRED"`），HTTP `4xx/5xx` 仅用于鉴权失败或服务异常。对接方与监控脚本请以 `ok` 字段为准。
