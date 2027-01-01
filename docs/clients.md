# 多端客户端与构建指南

本平台主推 **Web 端 + Kotlin 原生桌面端（Windows）+ Kotlin 原生移动端（Android）**；早期 Electron 与 Capacitor 套壳已进入归档兼容模式，不再同步新功能、不再发新版。

---

## 一、Windows 原生桌面端（`desktop/native` · 主推）

基于 **Kotlin + Compose Multiplatform** 的原生桌面应用（非 WebView 套壳），交付为单个中文向导安装程序 `.exe`。

### 核心能力
- **原生主界面**：登录（自动感知服务端自助注册开关、风险滑块、域账号 LDAP、App 扫一扫免密登录与令牌重置密码）、可折叠双层侧栏、命令面板（`Ctrl+K`）、单实例锁与系统桌面通知。
- **阅读与协作**：原生文章阅读页（目录、评论含表情/链接/拍一拍/`@ 提及` 选人面板与输入 `@` 实时联想、点赞收藏、`<mark>` 高亮/`<del>` 删除线/待办清单渲染、音视频与内嵌网页播放卡（本机播放/浏览器打开）、全屏图片灯箱（滚轮/双击缩放、拖拽、F11、原图升级）、作者主页、个人回收站、网页剪藏）；首页公告可关闭并按账号记忆/一键恢复；他人主页全画布展示封面、头像、勋章墙、等级进度与文章/关注/粉丝三栏下钻，可关注/发私信/举报；「我的收藏」新增本机浏览历史页签（文章与协作文档按服务器 + 账号隔离存于本机 `~/.kb-desktop/history_<hash>.json`，最多 120 条，支持检索、跳转、单条移除与清空）；共享空间三栏协作（建空间、成员与邀请链接、凭链接加入、空间归档、模板建文档与存为模板、空间与单篇文档双层叠加的四项安全属性及 Windows 系统级防截屏 `SetWindowDisplayAffinity`、内嵌 WebView2 实时协同编辑、一键调起本机 Word / Excel / WPS 编辑并监听回传）。
- **AI、学习与沟通**：SSE 流式 AI 问答（知识库 / 通用 / 本地 Agent 8 步工具循环 / 看图问答）；课程中心、学习计划、章节笔记、结业证书、在线限时考试、模拟刷题、自建题库（单题/批量粘贴导入）与错题本；私信（头像、图片鉴权查看、引用、撤回、搜索、归档）、站内邮箱、软件库（流式下载不自动运行）、我的收藏与我的摘录。
- **账号与后台**：个人资料/头像/密码编辑（修改密码、重置密码与注销确认统一采用圆角聚焦光环输入框、显隐切换、3 段强度条、规则勾号与一致性提示，对齐 `≥8 位` 且含字母/数字/符号至少两类）、安全邮箱绑定、登录设备管理与下线、API 密钥、个人数据 JSON 导出、自助注销；更新横幅「查看更新」直达设置页版本更新详情并回填待更新信息；内置全量管理台页签；部门管理支持上级部门（防成环）与负责人搜索指派/清空，并补齐空间回收站恢复（侧栏底部独立入口）、个人 AI 模型管理及错题转复习卡闭环；调起本机 Office/WPS 改为直启 `explorer.exe`，不经 `cmd /c start` 避免标题特殊字符被解析。
- **安全与隐私**：界面不展示服务器域名，配置读取 `%APPDATA%\kb-desktop\config.json` 或 `KB_DESKTOP_SERVER`，令牌仅驻内存不落盘；统一携带 `User-Agent: KbDesktop/1.1`。

### 构建方式
> 构建目录已重定向至纯 ASCII 路径，需使用 **JDK 21**；桌面端更新通道独立（`channel=desktop`，版本号在 `AppInfo.kt`）。

```bash
# 使用工程配套 Gradle（或系统已装 Gradle 8.14+）
gradle -p desktop/native compileKotlin --no-daemon
gradle -p desktop/native createDistributable   # 开发态自包含目录
gradle -p desktop/native packageInnoSetup      # 单文件 Windows 安装包（详见 desktop/native/README.md）
```

---

## 二、Android 原生端（`mobile/mobile-native` · 主推）

独立 Gradle 工程（**Jetpack Compose** 原生页面 + 重型协同编辑器 WebView 混合承载），通过 `window.__KB_NATIVE_TOKEN` 桥接登录态。

### 核心能力
- **原生全流程体验**：首页极简编辑风排版与全部工具抽屉、统一全局搜索、原生写文章/编辑、文章/文档大图灯箱与长按选词、正文音视频与内嵌附件点击直调系统播放器或应用打开；他人主页新增真实头像、靛蓝封面、等级进度卡、勋章条与文章/关注/粉丝三栏下钻；CameraX + ML Kit 实时扫码（登录授权与资产扫码）、系统级「随手问」（`ACTION_PROCESS_TEXT` 任意 App 选词直问知识库）。
- **离线扫描、OCR 与 PDF 工具箱（纯系统 API，零新增重依赖）**：支持拍照、相册与 **导入已有 PDF**（`PdfRenderer` 逐页白底去透明、`RGB_565` 降内存，单次导入上限 30 页 / 总上限 40 页，识别加密/损坏/OOM 并中文提示）混排；提供四边形透视拉直、旋转、4 档滤镜（原图 / 灰度 / 增强 / **分块光照归一化去阴影**）、**批注 / 涂白 / 不可逆黑框脱敏 / 荧光高亮 / 三色签名笔 / 文字覆写**、缩略图页码角标与前移/后移调序；支持导出普通 PDF 或**零依赖双层可搜索 PDF**（叠加 `3 Tr` 不可见文字层，脱敏黑框先烧录像素再识字防泄漏）、可选斜纹水印、底部页码、自定义文件名、系统打印（黑白省墨 / 彩色打印切换保留红章）与 `FileProvider` 分享，页面或选项改动后打印/分享自动重合成。内置 ML Kit 中文打包离线识别模型（无需 Play 服务），新增 64 行条带化低内存去阴影预处理与基于行坐标的 **「识表」模式**（重建对齐 Markdown 表格，支持复制或直存为个人文档）。支持 **批注 / 脱敏 / 签名**：涂白遮盖、不可逆黑框脱敏（永久烧录像素）、荧光高亮、三色手写签名与文字标注（可选白底覆写、三档字号，可撤回/清空）；导出时可勾选 **可搜索双层 PDF**（零第三方依赖纯 Kotlin 写 PDF 1.4：JPEG 视觉层 + `3 Tr` 不可见文字层，ASCII 用 Helvetica、中文用预定义 STSong-Light/UniGB-UTF16-H；脱敏黑框先烧录再 OCR，杜绝隐藏文字层泄漏）。
- **共享文档三引擎编辑**：纯文本默认原生速编（零 WebView 秒开）、富图文默认移动轻编、导图/流程图/表格默认实时协同，顶栏可互切；支持空间成员管理、邀请链接生成/撤销与凭链接加入、Office/WPS 导入导出，以及系统级 `FLAG_SECURE` 防截屏与个人斜纹水印。Web 入口内置同源 Iterator helpers 兼容垫片，兼容 Android 12 等系统 WebView < 122 的旧机型打开协同/轻编页；垫片随离线预缓存一并下发。
- **AI、学习与个人自助**：SSE 流式 AI（折叠深度思考、看图问答、原生 12 工具 Agent 工作台）；课程中心、学习计划、章节笔记、结业证书、在线考试、自建题库与个人刷题、错题本、SM-2 复习卡；私信、站内邮箱、软件库下载安装、应用锁（PIN + 生物识别）、离线文档缓存管理、个人资料/安全邮箱/登录设备/个人 AI 模型/API 密钥/个人数据导出与自助注销；登录注册与改密/重置弹窗统一 `≥8 位` + 两类字符校验、显隐切换、强度条与一致性提示，忘记密码弹窗引导已验证邮箱至网页端自助找回；管理端首页采用胶囊搜索、待办条与分组卡片并折叠低频配置，个人页采用统一单色发丝描边风格；站点设置接入自助注册开关，空间设置支持归档/恢复与回收站一键恢复，错题一键转复习卡并跳转关联文档；内嵌 WebView 仅对严格站内相对路径与同源页面注入登录态，防止令牌泄露。

### 构建方式
```bash
cd mobile/mobile-native

# Debug 包（默认连接模拟器宿主机 http://10.0.2.2:8080）
./gradlew :app:assembleDebug --no-daemon

# Release 包（必须注入真实后端地址）
./gradlew :app:assembleRelease -PKB_BASE_URL=https://your-domain.example --no-daemon
```

- **中文路径说明**：`gradle.properties` 已配置 `android.overridePathCheck=true`。
- **签名配置**：Release 签名通过环境变量或用户级 `~/.gradle/gradle.properties` 传入 `KB_KS_PATH` / `KB_KS_PASS`，仓库不留口令。
- **版本规则**：Android 原生壳版本号形如 `1.3.x-native`，其 `versionCode` 必须严格大于归档 Capacitor 版（`10310`），更新通道固定为 `app_version_native`（前端构建脚本 `frontend/build-inject-sw.cjs` 会自动校验一致性）。

---

## 三、客户端下载中心

站内 `/download`（移动端 `/m/download`）集中展示 Web / 桌面 / Android 客户端入口；管理员可在后台 `/admin/download` 维护各平台开关与下载说明。

---

## 四、归档兼容客户端（不再发新版）

> 以下两个旧套壳工程仅供维护已装老用户过渡，不再同步新 UI 或新特性。

### 1. Electron 桌面壳（`desktop/`）
```bash
cd desktop
npm install
npm run pack   # 产物在 desktop/dist-electron/；后端地址可用 KB_BACKEND_URL / KB_BACKEND_WS 覆盖
```

### 2. Capacitor Android 壳（`mobile/android/`）
```bash
cd frontend && VITE_NATIVE_ORIGIN=https://your-domain.example npm run build
cd ../desktop && node build-web.js
cd ../mobile && npm install && node sync-web.js && npx cap sync android
cd android && ./gradlew assembleDebug
```
- 历史热更包采用 RS256 元数据签名（`frontend/src/utils/bundleSignature.js` 内置公钥 fail-closed 验签）；原生壳不走热更包，升级采用 APK SHA-256 校验。
