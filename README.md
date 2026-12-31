# 知识库平台

<div align="center">

**轻量级自托管团队知识库 · AI 问答与培训考核一体平台**

[![License: AGPL-3.0](docs/badges/license-agpl3.svg)](#开源许可与商业授权)
[![Java 21](docs/badges/java.svg)](https://openjdk.org)
[![Spring Boot 4.x](docs/badges/spring-boot.svg)](https://spring.io/projects/spring-boot)
[![Vue 3](docs/badges/vue.svg)](https://vuejs.org)
[![PostgreSQL 18](docs/badges/postgresql.svg)](https://www.postgresql.org)

</div>

**一套代码，同时支持公网单机部署与企业内网自托管。**  
必需组件仅 **PostgreSQL 18 + 后端单 jar + 前端静态文件**，Redis、Meilisearch、协同中继、AI 模型均按需开启；Web 端开箱即用，并提供 **Windows 原生桌面端**（Kotlin / Compose Multiplatform）与 **Android 原生 App**（Jetpack Compose）。

---

## 核心特性

- **全形态协作编辑**：富文本 / 思维导图 / 流程图 / 电子表格一体，支持 Tiptap + Yjs 实时协同、Office / WPS 双向导入导出、四项防泄密安全属性（防复制 / 防截屏 / 个人水印 / 禁导出，空间与单篇文档叠加生效）、团队空间邀请链接、归档只读封存与 30 天空间回收站。
- **可溯源 AI 问答（RAG + Agent）**：兼容 OpenAI 协议（DeepSeek / GLM / GPT / 通义 / 本地 vLLM，后台填 Key 即用、AES-GCM 加密存储），公开文章与团队私有文档按权限检索、SSE 流式回答并内置多工具 Agent 工作台。
- **学习与考核闭环**：文档条款 → 带出处 AI 出题 → 在线考试 / 自建题库刷题 → 错题回溯原文与易错条款总表（筛选、原地编辑、已核对、导出 CSV、一键组复训卷）→ SM-2 间隔重复复习卡与学习计划。
- **企业级管控与三端同步**：细粒度权限码、组织架构与部门负责人管辖、登录设备管理与按设备下线、邮箱自助找回密码、自助注册默认关闭、全链路存储配额、Android 离线去阴影扫描/识表、批注脱敏签名与可搜索双层 PDF、站内私信、外部邮箱与软件库分发。

---

## 在线演示

- **演示地址**：<https://chkk116.cn>（公开只读演示环境，数据定期重置）

| 账号 | 密码 | 说明 |
|---|---|---|
| `demo` | `demo114514` | 公开只读演示账号：可浏览公开内容与只读示例页；全部写操作、数据导出、登录日志与操作审计均受演示模式拦截 |

> 演示数据定期重置，请勿存放真实资料；需要完整管理与写入权限请按下方步骤自行部署。

---

## 界面预览

<div align="center">

| | |
|---|---|
| ![知识库首页](docs/screenshots/01-home.png) | ![用户管理](docs/screenshots/02-admin-users.png) |
| *知识库首页* | *用户与权限管理* |
| ![AI 问答](docs/screenshots/04-ai-chat.png) | |
| *AI 问答（RAG）* | |

</div>

---

## 技术栈

<div align="center">

<a href="https://skillicons.dev">
  <img src="https://skillicons.dev/icons?i=java,spring,postgres,vue,ts,vite,pinia,nodejs,kotlin,nginx,md&perline=11" alt="技术栈图标"/>
</a>

</div>

| 层级 | 技术选型 |
|---|---|
| 前端 | Vue 3 (`<script setup>`) · Vite · Pinia · Vue Router · Element Plus · wangEditor / Tiptap |
| 后端 | Spring Boot 4 (Java 21) · Spring Data JPA · **PostgreSQL 18 专用** |
| 实时协同 | Tiptap + Yjs · Hocuspocus 中继（`collab-relay/`，Node ESM + `pg`） |
| 检索与 AI | PostgreSQL 检索（默认）/ Meilisearch（可选）· 标准 OpenAI 协议 + RAG |
| 原生客户端 | Windows 原生壳（`desktop/native`，Kotlin + Compose Multiplatform）· Android 原生壳（`mobile/mobile-native`，Jetpack Compose） |

---

## 快速开始（本地安装）

### 1. 准备数据库（PostgreSQL 18）

创建默认数据库与用户（连接配置见 [`backend/src/main/resources/application.yml`](backend/src/main/resources/application.yml)）：

```sql
CREATE USER kb WITH PASSWORD 'kb';
CREATE DATABASE kb OWNER kb;
```

> 本地开发默认 `ddl-auto: update`，首次启动自动建表；生产环境切换 `KB_DDL_AUTO=validate` 时的增量迁移脚本见 [生产部署与运维指南](docs/deployment.md)。

### 2. 配置初始化账号（环境变量注入，无硬编码口令）

本仓库源码**不包含任何硬编码默认密码**，首次启动请通过环境变量创建管理员账号：

- **推荐方式（生产 / 干净环境）**：关闭示例种子，成对指定首个管理员账号与密码（仅在库中尚无该账号时创建）：
  ```bash
  export KB_SEED_ENABLED=false
  export KB_ADMIN_USERNAME=admin
  export KB_ADMIN_PASSWORD='YourStrongPassword!123'
  ```
- **本地开发体验示例数据**：保持默认 `KB_SEED_ENABLED=true`，按需注入开发种子口令（仅设置了口令的对应账号才会被创建，未设置则不建号）：
  ```bash
  export KB_SEED_ADMIN_PASSWORD='YourDevAdminPassword!123'   # 创建管理员 admin
  export KB_SEED_USER_PASSWORD='YourDevUserPassword!123'     # 可选：创建普通演示用户 zhangsan / lisi
  ```

> 密码须满足 ≥8 位且包含字母、数字、符号中至少两类；自助注册接口默认关闭，需外部注册时可在管理员后台「登录页设置」中显式开启。

### 3. 启动后端（自动托管协同中继）

```bash
cd backend
mvn spring-boot:run
```

- 后端默认监听 `:8080`，并在本机已安装 Node.js 时通过 `CollabRelayLauncher` 自动拉起 `collab-relay` 协同中继（`:1234`），无需手动启动。
- **启用 AI 问答（可选）**：无需改配置文件或重启——用管理员登录后进入「内容管理 → AI 模型管理」，选择供应商并填入 API Key（AES-GCM 加密落库）即可即时生效。

### 4. 启动前端

```bash
cd frontend
npm ci
npm run dev   # 默认访问 http://localhost:5173（已代理 /api 与 /uploads 到 localhost:8080）
```

---

## 文档导航

详细说明、多端构建与版本历史已拆分整理至以下文档：

| 文档 | 内容说明 |
|---|---|
| [完整功能手册](docs/features.md) | 文档与协同、AI 问答、培训考核、学习闭环、私信/邮箱、软件库、管理后台、登录方式与目录结构 |
| [生产部署与运维指南](docs/deployment.md) | 公网单机 / 企业内网部署、`deploy/env.prod` 启动方式、PG `validate` 增量 SQL、Redis / Meilisearch 与 CI |
| [多端客户端与构建指南](docs/clients.md) | Windows 原生桌面端、Android 原生端构建方法、下载中心与归档 Electron / Capacitor 兼容说明 |
| [安全架构与鉴权说明](docs/security-architecture.md) | 密码策略、7 段令牌与登录设备、自助注册默认关闭、存储配额、演示账号隔离与富文本/表格 XSS 防护 |
| [开放 API 接入指南](API.md) | 个人 API Key（`X-API-Key`）创建、作用域/IP 白名单与完整 REST 接口文档 |
| [安全响应政策](SECURITY.md) | 安全漏洞披露流程与响应承诺 |
| [更新日志（CHANGELOG）](CHANGELOG.md) | Web、桌面端与 Android 原生端历次版本更新记录 |

---

## 开源许可与商业授权

本仓库**全部代码**基于 **GNU AGPL-3.0** 开源（完整文本见 [LICENSE](LICENSE)）：

- ✅ **个人 / 学习 / 研究使用**：自由复制、部署、修改，无需任何授权
- ✅ **纯部署不改代码**：企业内网或线上服务器直接部署官方未修改版本，无额外义务
- ⚠️ **修改后对外提供服务**（含内网 / 线上部署的修改版）：须依 AGPL-3.0 向服务使用者**开源全部修改**

### 需要商业授权的场景

若上述开源义务与你的使用计划冲突——例如将本系统整合进**不愿开源的闭源商业产品**，或部署**修改版**但不履行开源义务——可联系作者购买**商业授权**（双许可模式，同一份代码两种许可任选，功能完全一致）。

> 主推形态为 Web + Kotlin 原生客户端（Windows / Android），Electron 与 Capacitor 为归档兼容版、不再发新版。

### 联系作者

商业授权、定制开发与私有化交付请联系：

- **邮箱**：zxc1275981466 **(at)** qq.com
- **作者**：北寻·浅光
