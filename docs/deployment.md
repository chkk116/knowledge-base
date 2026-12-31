# 生产部署与运维指南

一套代码、同一份构建产物同时支持 **公网单机部署** 与 **企业内网自部署**；必需组件仅 **PostgreSQL 18 + 后端单 jar + 前端静态文件**，其余（Redis、Meilisearch、协同中继、AI 模型、桌面/移动客户端）全部按需开启。

---

## 一、部署形态对比

| 形态 | 适用场景 | 要点 |
|---|---|---|
| **公网单机部署** | 中小团队、跨地域协作 | Nginx 托管前端静态文件（含 `.gz/.br` 预压缩）+ 反向代理后端 jar 与 `/collab/` WebSocket，配好 HTTPS 与 PostgreSQL；务必保持「允许自助注册」为关闭状态 |
| **企业内网自部署** | 数据不出内网 | 同一套包直接落内网服务器；明文 HTTP 可运行（但浏览器会限制剪贴板 / 摄像头 / 桌面通知等安全上下文 API，建议内网配自签或企业 CA HTTPS） |

### 换域名 / 换环境三处必改
1. 前端构建时的 `VITE_BASE_URL`（Nginx 同源反代 `/api` 时留空最安全；前后端分离时填完整后端地址）
2. 环境变量 `KB_CORS_ORIGINS`（跨域 POST 必须命中，否则登录接口返回 403；同源反代时留空即可）
3. Nginx 配置的 `root` 静态目录与 `proxy_pass` 目标端口（模板见 [`deploy/nginx-example.conf`](../deploy/nginx-example.conf)）

---

## 二、后端打包与启动

### 1. 打包单 jar
```bash
cd backend
mvn -DskipTests package
# 产物：backend/target/kb-platform-0.0.1-SNAPSHOT.jar
```

### 2. 准备环境变量文件
以 [`deploy/env.prod`](../deploy/env.prod) 为模板（测试环境可用 [`deploy/env.test`](../deploy/env.test)），务必修改：
- `KB_TOKEN_SECRET`（至少 32 字节随机串，如 `openssl rand -hex 32`）
- `KB_AI_MASTER_KEY`（至少 32 字节随机串且须长期保持稳定，否则已加密存储的 AI / 邮箱密钥无法解密）
- `KB_UPLOAD_DIR`（**必须使用绝对路径**，避免因 systemd 工作目录变化导致历史附件 404）
- `KB_PUBLIC_BASE_URL`（对外访问完整地址，如 `https://kb.example.com`，用于邮件里的重置密码链接；漏配会回退示例域名导致链接不可用）
- 首次初始化管理员账号：设置 `KB_SEED_ENABLED=false`，并成对设置 `KB_ADMIN_USERNAME` 与 `KB_ADMIN_PASSWORD`（启动后自动创建管理员；建号完成后可从环境文件中移除明文密码）。

### 3. 启动命令（Linux / systemd）
```bash
set -a && source deploy/env.prod && set +a
java -jar backend/target/kb-platform-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

生产环境推荐使用 `systemd` 服务管理，通过 `EnvironmentFile=/opt/kb/env.prod` 注入环境变量并配置 `Restart=on-failure`。

> **部署顺序**：若本次升级包含新表或新列，请先执行对应 `db/*.sql` 迁移脚本，再重启后端 jar，最后替换前端 `dist` 静态文件。

---

## 三、数据库初始化与 `validate` 模式增量迁移

数据库为 **PostgreSQL 18 专用**（共享文档 `bytea` 字段与协同中继均依赖 PG 语义，不支持切换 MySQL）。

- **全新部署**：首次启动可临时设 `KB_DDL_AUTO=update` 自动建表，确认启动无误后切换回 `KB_DDL_AUTO=validate`（生产推荐只校验不自动改表）。
- **已有生产库升级（`KB_DDL_AUTO=validate`）**：请按版本顺序补齐增量 SQL（均含 `IF NOT EXISTS`，可重复执行）：

```bash
psql -h 127.0.0.1 -U kb -d kb -f db/v130_recycle_soft_delete.pg.sql   # 回收站软删列
psql -h 127.0.0.1 -U kb -d kb -f db/v131_software.pg.sql              # 软件库表 kb_software
psql -h 127.0.0.1 -U kb -d kb -f db/v132_user_org_fields.pg.sql       # 用户职位/工号/空间标志
psql -h 127.0.0.1 -U kb -d kb -f db/v133_doc_security.pg.sql          # 共享文档 4 项安全属性列
psql -h 127.0.0.1 -U kb -d kb -f db/v134_login_session.pg.sql         # 登录设备会话表 kb_login_session
psql -h 127.0.0.1 -U kb -d kb -f db/v135_space_security.pg.sql        # 共享空间 4 项安全属性列
psql -h 127.0.0.1 -U kb -d kb -f backend/migrations/003_question_source.sql  # kb_question 4 个来源与摘录可空列
```

---

## 四、前端与协同中继部署

### 前端构建
```bash
cd frontend
npm ci
npm run build   # 构建产物输出到 frontend/dist（自动生成 .gz/.br 并注入 Service Worker 清单）
```
将 `frontend/dist/` 内容部署至 Nginx 静态站点目录即可。

> **分包与瘦身约定**：`frontend/vite.config.js` 已将按需重型库（`xlsx`、`office`、`pdfjs`、`spreadsheet`、`export-media`、`tour`）与移动端 `changelog.js` 独立拆分出首屏 `vendor`（`vendor` 由约 1.65 MB / gzip 507 kB 降至约 63 kB / gzip 23 kB），并将 `Dev*.vue` 调试路由严格限定在 `import.meta.env.DEV`，生产构建不含任何调试页 chunk。

### 协同中继（`collab-relay/`）
- 单机部署时，后端默认通过 `CollabRelayLauncher` 自动拉起与托管 `collab-relay`（需本机安装 Node.js）。
- 独立进程 / systemd 托管时，关闭内嵌拉起（`kb.collab.enabled=false`）并单独运行：
  ```bash
  cd collab-relay && npm ci && npm start
  ```
- Nginx 将 HTTPS 同源 `/collab/` 路径反代至中继端口（默认 `1234`），详见 `deploy/nginx-example.conf`。

---

## 五、可选组件（Redis / Meilisearch）

- **Redis**：单实例默认使用进程内存存储限流计数、OAuth state 与练习会话；多实例或希望重启不丢状态时启用 Redis 并配置 `KB_REDIS_HOST` / `KB_REDIS_PORT` / `KB_REDIS_PASSWORD`。Redis 异常时自动降级回内存，不影响登录。
- **Meilisearch**：可选全文检索增强引擎（未启用时自动使用 PostgreSQL 检索）。容器编排与宝塔/Docker 落地细节见 [`deploy/README.md`](../deploy/README.md) 与 [`deploy/docker-compose.yml`](../deploy/docker-compose.yml)。

---

## 六、持续集成与代码质量工具

`.github/workflows/ci.yml` 在每次 push / PR 自动执行无外部依赖的四步校验：
- 前端：`npm ci` → `eslint src` → `node --test` → `vite build`
- 后端：`mvn test`（JDK 21）

| 层 | 工具 | 命令 |
|---|---|---|
| 前端 | ESLint 9（Vue essential） | `cd frontend && npm run lint`（自动修复：`npm run lint:fix`） |
| 前端 | Node 原生单测 | `cd frontend && node --test` |
| 后端 | Checkstyle | `cd backend && mvn checkstyle:checkstyle` |
| 后端 | SpotBugs | `cd backend && mvn spotbugs:check` |
