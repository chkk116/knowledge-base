/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.AppConfig
import com.kb.kbplatform.shell.BuildConfig
import com.kb.kbplatform.shell.TokenStore
import com.kb.kbplatform.shell.data.AppLock
import com.kb.kbplatform.shell.data.AppSwrCache
import com.kb.kbplatform.shell.data.AppUpdater
import com.kb.kbplatform.shell.data.BiometricUnlock
import com.kb.kbplatform.shell.data.DraftStore
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.NotifyPerm
import com.kb.kbplatform.shell.data.OfflineCache
import com.kb.kbplatform.shell.data.UpdateNotify
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbAvatarContent
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.kbPress
import com.kb.kbplatform.shell.ui.misc.AppThemeState
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbToneKind
import com.kb.kbplatform.shell.ui.theme.kbIconGradient
import com.kb.kbplatform.shell.ui.theme.kbTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 「我的」Tab（2026-12-16 格局重构）：
 * 原先 31 个功能项全部采用单列长卡片从头堆到尾，需要连滚三四屏才能找到设置或退出登录。
 * 现拆分为「高频内容九宫/四列金刚区」+「百宝箱工具四列网格」+「成长数据 2×2 双列卡」+「独立系统设置二级页」，
 * 保留全部 30+ 原生入口不丢项的同时，首屏即可纵览核心模块，设置项统一归口到右上角 ⚙️ / 底部「系统设置」。
 */
private data class ProfileStatsSnap(val docCount: Long, val spaceCount: Long)

@Composable
fun ProfileScreen(
    openWeb: (path: String, title: String) -> Unit,
    openRoute: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    // 先用 TokenStore 内存里的身份首帧直出昵称/头像/积分，消除切到「我的」时昵称闪一下「…」
    var me by remember { mutableStateOf(TokenStore.info.value) }
    val updateState by AppUpdater.state.collectAsState()
    val cachedStats = remember { AppSwrCache.get<ProfileStatsSnap>("tab-profile-stats") }
    var docCount by remember { mutableStateOf(cachedStats?.docCount ?: -1L) }
    var spaceCount by remember { mutableStateOf(cachedStats?.spaceCount ?: -1L) }

    LaunchedEffect(Unit) {
        // 身份、我的文档数、空间数互不依赖并发拉取：
        // 1) 不用 runCatching（会把协程取消 CancellationException 吞掉导致切 Tab 后卡住不加载），取消一律向上抛；
        // 2) 网络偶发失败 1s 后重试一次，避免一直停在「—」；
        // 3) 「文档」口径与点进去的「我的帖子」一致（myDocs），不再显示全站 totalDocs（154）。
        suspend fun <T> fetchRetry(block: suspend () -> T): T? {
            repeat(2) { attempt ->
                try {
                    return block()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (attempt == 0) delay(1000)
                }
            }
            return null
        }
        coroutineScope {
            val meJob = async { fetchRetry { KbApi.me() } }
            val docJob = async { fetchRetry { KbApi.myDocs().objects().size.toLong() } }
            val spJob = async { fetchRetry { KbApi.myShares().objects().size.toLong() } }
            meJob.await()?.let { m ->
                me = m
                TokenStore.setInfo(m)
            }
            docJob.await()?.let { if (it >= 0) docCount = it }
            spJob.await()?.let { if (it >= 0) spaceCount = it }
            if (docCount >= 0 && spaceCount >= 0) {
                AppSwrCache.put("tab-profile-stats", ProfileStatsSnap(docCount, spaceCount))
            }
        }
        AppUpdater.check(ctx)
    }

    val showAdmin = (me?.optBoolean("deptLeader", false) == true) || listOf(
        "USER_MANAGE", "AI_MANAGE", "DOC_REVIEW", "ANNOUNCEMENT_MANAGE",
        "POST_MANAGE", "STATS_VIEW", "BANNED_WORDS_MANAGE", "TAXONOMY_MANAGE",
        "AUDIT_VIEW", "LOGIN_LOG_VIEW", "EXAM_MANAGE", "CORE_MAINTAIN",
        "SOFTWARE_MANAGE", "AVATAR_REVIEW", "ASSET_MANAGE", "COURSE_MANAGE",
        "SHARE_VIEW", "SITE_FEATURE_MANAGE", "SITE_SETTINGS_MANAGE", "SSO_MANAGE",
        "SYSTEM_STATUS_VIEW", "DOC_EXPORT", "BLACKLIST_MANAGE", "ADMIN_VIEW",
    ).any { TokenStore.hasPerm(it) }

    val hasUpdate = updateState is AppUpdater.State.Available || updateState is AppUpdater.State.Ready

    val name = me?.str("displayName").orEmpty().ifBlank {
        me?.str("username").orEmpty().ifBlank { "…" }
    }
    val username = me?.str("username").orEmpty()
    val roleText = roleLabel(me?.str("role"))
    val draftCount = remember { DraftStore.list(ctx).size }
    val offlineCount = remember { OfflineCache.listDocContents(ctx).size }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(MaterialTheme.colorScheme.background)
    ) {
        // ── 顶部个人名片 + 右上角「扫码登录 / 系统设置」快捷圆钮 ──
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.primary,
                    RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                )
                .statusBarsPadding()
                .padding(start = 18.dp, end = 16.dp, top = 18.dp, bottom = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val avatarUrl = me?.str("avatar").orEmpty()
            Box(
                Modifier
                    .size(56.dp)
                    .background(Color.White.copy(alpha = 0.22f), CircleShape)
                    .border(2.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                KbAvatarContent(
                    url = avatarUrl,
                    fallbackText = name,
                    fontSize = 22.sp,
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.size(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name, color = Color.White, fontSize = 19.5.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (roleText.isNotEmpty()) {
                        Text(
                            roleText, fontSize = 11.sp, color = Color.White,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(7.dp))
                                .padding(horizontal = 8.dp, vertical = 2.5.dp)
                        )
                        Spacer(Modifier.size(7.dp))
                    }
                    if (username.isNotEmpty()) {
                        Text(
                            "@$username", fontSize = 12.5.sp,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                // 组织信息（后端 /auth/me 已返回）：职位 · 工号 · 部门负责人
                val position = me?.str("position").orEmpty()
                val employeeNo = me?.str("employeeNo").orEmpty()
                val isDeptLeader = me?.optBoolean("deptLeader", false) == true
                val orgLine = buildList {
                    val deptName = me?.str("departmentName").orEmpty()
                    if (deptName.isNotBlank()) add(deptName)
                    if (position.isNotBlank()) add(position)
                    if (employeeNo.isNotBlank()) add("工号 $employeeNo")
                    if (isDeptLeader) add("部门负责人")
                }.joinToString(" · ")
                if (orgLine.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        orgLine, fontSize = 11.sp, color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            HeaderActionBubble(
                icon = Icons.Filled.QrCode2,
                contentDesc = "扫码登录网页或桌面端",
                onClick = { openRoute("qr-login") }
            )
            Spacer(Modifier.width(8.dp))
            HeaderActionBubble(
                icon = Icons.Filled.Settings,
                contentDesc = "系统设置",
                showDot = hasUpdate,
                onClick = { openRoute("settings") }
            )
        }

        // ── 可点击三栏核心指标条 ──
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatCell(me?.optLong("points", 0) ?: 0, "积分", Modifier.weight(1f)) { openRoute("points") }
            StatDivider()
            StatCell(docCount, "文档", Modifier.weight(1f)) { openRoute("my-posts") }
            StatDivider()
            StatCell(spaceCount, "空间", Modifier.weight(1f)) { openRoute("all-docs") }
        }

        // ── 1. 我的内容（2×4 彩色金刚区，一卡容纳 8 个高频内容入口）──
        val contentGrid = listOf(
            GridEntry(Icons.AutoMirrored.Filled.List, "我的帖子", KbToneKind.Blue) { openRoute("my-posts") },
            GridEntry(Icons.Filled.Star, "我的收藏", KbToneKind.Orange) { openRoute("favorites") },
            GridEntry(Icons.Filled.History, "浏览历史", KbToneKind.Cyan) { openRoute("history") },
            GridEntry(
                Icons.Filled.Edit, "草稿箱", KbToneKind.Purple,
                badge = if (draftCount > 0) "$draftCount" else ""
            ) { openRoute("drafts") },
            GridEntry(
                Icons.Filled.Download, "离线文档", KbToneKind.Green,
                badge = if (offlineCount > 0) "$offlineCount" else ""
            ) { openRoute("offline-docs") },
            GridEntry(Icons.Filled.FolderOpen, "我的文件", KbToneKind.Primary) { openRoute("files") },
            GridEntry(Icons.Filled.Edit, "我的摘录", KbToneKind.Orange) { openRoute("notes") },
            GridEntry(Icons.Filled.Notifications, "我的订阅", KbToneKind.Purple) { openRoute("subscriptions") },
        )
        SectionTitle("我的内容")
        GridSectionCard(contentGrid)

        // ── 2. 实用工具与学习（2×4 百宝箱网格）──
        val toolGrid = listOf(
            GridEntry(Icons.Filled.Email, "邮箱", KbToneKind.Blue) { openRoute("mail") },
            GridEntry(Icons.Filled.Widgets, "软件库", KbToneKind.Cyan) { openRoute("software") },
            GridEntry(Icons.Filled.PlayArrow, "刷题练习", KbToneKind.Green) { openRoute("practice") },
            GridEntry(Icons.Filled.Add, "网页剪藏", KbToneKind.Purple) { openRoute("clip") },
            GridEntry(Icons.Filled.Search, "资产扫码", KbToneKind.Orange) { openRoute("asset-scan") },
            GridEntry(Icons.Filled.Description, "全部文档", KbToneKind.Primary) { openRoute("all-docs") },
            GridEntry(Icons.Filled.Explore, "发现文章", KbToneKind.Green) { openRoute("discover") },
            GridEntry(Icons.Filled.Delete, "回收站", KbToneKind.Gray) { openRoute("recycle") },
        )
        SectionTitle("实用工具")
        GridSectionCard(toolGrid)

        // ── 3. 成长与数据（2×2 双列紧凑信息卡）──
        val growthBento = listOf(
            BentoEntry(Icons.Filled.Insights, "我的数据", "阅读与创作统计", KbToneKind.Blue) { openRoute("stats") },
            BentoEntry(Icons.Filled.WorkspacePremium, "徽章成就", "个人成长记录", KbToneKind.Orange) { openRoute("badges") },
            BentoEntry(Icons.Filled.Star, "积分明细", "获得与消耗记录", KbToneKind.Purple) { openRoute("points") },
            BentoEntry(Icons.AutoMirrored.Filled.List, "排行榜", "站内积分前 20", KbToneKind.Green) { openRoute("ranking") },
        )
        SectionTitle("成长与数据")
        BentoSectionGrid(growthBento)

        // ── 4. 管理与系统设置（统一收口，告别底部堆叠）──
        val sysRows = buildList {
            if (showAdmin) {
                add(
                    RichMenuRowSpec(
                        icon = Icons.Filled.AdminPanelSettings,
                        tone = KbToneKind.Purple,
                        title = "后台管理",
                        subtitle = "看板 · 审核 · 用户 · AI · 运维",
                        onClick = { openRoute("admin") }
                    )
                )
            }
            if (TokenStore.hasPerm("CORE_MAINTAIN")) {
                add(
                    RichMenuRowSpec(
                        icon = Icons.Filled.Tune,
                        tone = KbToneKind.Cyan,
                        title = "站点设置",
                        subtitle = "站点信息 · 水印 · 外观 · 费用守护",
                        onClick = { openRoute("site-settings") }
                    )
                )
            }
            add(
                RichMenuRowSpec(
                    icon = Icons.Filled.Settings,
                    tone = KbToneKind.Blue,
                    title = "系统设置",
                    subtitle = "外观 · 应用锁 · 通知 · 更新与账号",
                    trailingTag = if (hasUpdate) "有新版本" else "",
                    trailingDanger = hasUpdate,
                    onClick = { openRoute("settings") }
                )
            )
            add(
                RichMenuRowSpec(
                    icon = Icons.Filled.Public,
                    tone = KbToneKind.Gray,
                    title = "网页版全部功能",
                    subtitle = "在内置浏览器打开完整移动端网页",
                    onClick = { openWeb("/m/", "网页版") }
                )
            )
        }
        SectionTitle(if (showAdmin) "管理与设置" else "系统与偏好")
        RichMenuCard(sysRows)

        Text(
            "知识库 v${BuildConfig.VERSION_NAME}",
            fontSize = 11.5.sp, color = KbTextDim,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 22.dp),
            textAlign = TextAlign.Center
        )
    }
}

// ============================================================================
// 独立二级页：系统设置（route = "settings"）
// 顶部带即时筛选框，按「账号与安全 / 偏好与存储 / 关于与支持」清晰分卡，每个条目带状态回显徽章
// ============================================================================

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    openWeb: (path: String, title: String) -> Unit,
    openRoute: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info by TokenStore.info.collectAsState()
    val updateState by AppUpdater.state.collectAsState()
    val themeMode by AppThemeState.mode.collectAsState()

    var query by remember { mutableStateOf("") }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showLockDialog by remember { mutableStateOf(false) }
    var showNotifyDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var lockEnabled by remember { mutableStateOf(AppLock.enabled()) }
    val offlineCount = remember { OfflineCache.listDocContents(ctx).size }

    val themeLabel = when (themeMode) {
        "light" -> "浅色模式"
        "dark" -> "深色模式"
        else -> "跟随系统"
    }
    val lockStatusTag = if (lockEnabled) {
        if (BiometricUnlock.hasHardware(ctx) && AppLock.biometricEnabled()) "PIN + 生物识别" else "已开启 PIN"
    } else "未开启"

    val notifyGranted = NotifyPerm.granted(ctx)
    val updateTag = when (val s = updateState) {
        is AppUpdater.State.Available -> "新版本 v${s.versionName}"
        is AppUpdater.State.Downloading -> "下载中 ${s.progress}%"
        is AppUpdater.State.Ready -> "点击安装"
        is AppUpdater.State.Error -> "下载异常"
        else -> "已是最新"
    }
    val hasUpdate = updateState is AppUpdater.State.Available || updateState is AppUpdater.State.Ready

    val securityItems = listOf(
        RichMenuRowSpec(
            icon = Icons.Filled.Security,
            tone = KbToneKind.Green,
            title = "应用锁",
            subtitle = "启动与切回前台时验证 PIN 或指纹/面容",
            trailingTag = lockStatusTag,
            onClick = { showLockDialog = true }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.QrCode2,
            tone = KbToneKind.Blue,
            title = "扫一扫登录网页 / 桌面端",
            subtitle = "扫描电脑端登录页二维码快速授权登录",
            onClick = { openRoute("qr-login") }
        ),
    )

    val prefItems = listOf(
        RichMenuRowSpec(
            icon = Icons.Filled.Palette,
            tone = KbToneKind.Purple,
            title = "外观与深色模式",
            subtitle = "主题模式与文章列表封面图显示",
            trailingTag = themeLabel,
            onClick = { openRoute("appearance") }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Notifications,
            tone = KbToneKind.Orange,
            title = "通知提醒",
            subtitle = "站内私信、系统消息与更新下载进度通知",
            trailingTag = if (notifyGranted) "已开启" else "去开启",
            trailingDanger = !notifyGranted,
            onClick = { showNotifyDialog = true }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Download,
            tone = KbToneKind.Cyan,
            title = "离线文档与缓存管理",
            subtitle = "查看已缓存文档占用空间或一键清理",
            trailingTag = "$offlineCount 篇",
            onClick = { openRoute("offline-docs") }
        ),
    )

    val aboutItems = listOf(
        RichMenuRowSpec(
            icon = Icons.Filled.SystemUpdate,
            tone = KbToneKind.Primary,
            title = "检查更新",
            subtitle = "检测并后台下载最新 Android 客户端",
            trailingTag = updateTag,
            trailingDanger = hasUpdate,
            onClick = {
                showUpdateDialog = true
                if (updateState is AppUpdater.State.Idle) scope.launch { AppUpdater.check(ctx) }
            }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Info,
            tone = KbToneKind.Blue,
            title = "关于知识库",
            subtitle = "版本信息、更新日志与 AGPL-3.0 开源协议",
            trailingTag = "v${BuildConfig.VERSION_NAME}",
            onClick = { openRoute("about") }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Policy,
            tone = KbToneKind.Gray,
            title = "隐私政策",
            subtitle = "了解账号数据与本地权限使用规范",
            onClick = { openRoute("privacy") }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Gavel,
            tone = KbToneKind.Gray,
            title = "免责声明",
            subtitle = "服务条款与内容合规说明",
            onClick = { openRoute("disclaimer") }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Public,
            tone = KbToneKind.Cyan,
            title = "网页版全部功能",
            subtitle = "通过内置浏览器访问完整 Web 移动端",
            onClick = { openWeb("/m/", "网页版") }
        ),
    )

    val q = query.trim()
    fun filterRows(list: List<RichMenuRowSpec>) =
        if (q.isEmpty()) list else list.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.subtitle.contains(q, ignoreCase = true) ||
                it.trailingTag.contains(q, ignoreCase = true)
        }

    val secFiltered = filterRows(securityItems)
    val prefFiltered = filterRows(prefItems)
    val aboutFiltered = filterRows(aboutItems)

    val dispName = info?.str("displayName").orEmpty().ifBlank { info?.str("username").orEmpty().ifBlank { "当前用户" } }
    val uname = info?.str("username").orEmpty()
    val role = roleLabel(info?.str("role"))

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBar(title = "系统设置", onBack = onBack)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                // 搜索过滤栏
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索设置项（如：应用锁、外观、缓存、更新）", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = if (query.isNotEmpty()) {
                        { TextButton(onClick = { query = "" }) { Text("清空", fontSize = 12.sp) } }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                // 当前登录账号与服务器信息卡（无搜索词时展示）
                if (q.isEmpty()) {
                    KbCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                KbAvatarContent(
                                    url = info?.str("avatar").orEmpty(),
                                    fallbackText = dispName,
                                    fontSize = 18.sp,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(dispName, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (role.isNotEmpty()) {
                                        Spacer(Modifier.width(7.dp))
                                        val tone = kbTone(KbToneKind.Blue)
                                        Text(
                                            role, fontSize = 10.5.sp, color = tone.fg, fontWeight = FontWeight.Medium,
                                            modifier = Modifier
                                                .background(tone.bg, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    buildString {
                                        if (uname.isNotEmpty()) append("@$uname · ")
                                        append(AppConfig.effectiveBaseUrl)
                                    },
                                    fontSize = 11.5.sp,
                                    color = KbTextDim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (secFiltered.isNotEmpty()) {
                    SectionTitle("账号与安全")
                    RichMenuCard(secFiltered)
                }
                if (prefFiltered.isNotEmpty()) {
                    SectionTitle("通用偏好与存储")
                    RichMenuCard(prefFiltered)
                }
                if (aboutFiltered.isNotEmpty()) {
                    SectionTitle("关于与支持")
                    RichMenuCard(aboutFiltered)
                }

                val logoutMatches = q.isEmpty() || "退出登录".contains(q, ignoreCase = true)
                if (secFiltered.isEmpty() && prefFiltered.isEmpty() && aboutFiltered.isEmpty() && !logoutMatches) {
                    Text(
                        "没有找到与「$q」匹配的设置项",
                        fontSize = 13.sp, color = KbTextDim,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                        textAlign = TextAlign.Center
                    )
                }

                // ── 退出登录（独立卡片 + 二次确认，防止误触直接清空登录态）──
                if (logoutMatches) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 22.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .kbPress(scaleDown = 0.99f) { showLogoutConfirm = true }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout, null,
                                tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                "退出当前账号", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Text(
                    "知识库 Android 原生端 · v${BuildConfig.VERSION_NAME}",
                    fontSize = 11.5.sp, color = KbTextDim,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 28.dp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("退出登录") },
            text = { Text("确定退出当前账号吗？本地离线草稿仍会保留。", fontSize = 13.5.sp) },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirm = false
                    TokenStore.set(null)
                }) { Text("退出", color = KbRed, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showNotifyDialog) {
        val granted = NotifyPerm.granted(ctx)
        AlertDialog(
            onDismissRequest = { showNotifyDialog = false },
            title = { Text("通知提醒") },
            text = {
                Text(
                    if (granted) "通知已开启：更新下载进度、站内消息会显示在通知栏。可在系统设置里调整。"
                    else "通知未开启：更新下载进度和站内消息都不会提醒。\n点「去系统设置」后允许「知识库」发送通知即可。",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(onClick = {
                    showNotifyDialog = false
                    NotifyPerm.openSettings(ctx)
                }) { Text("去系统设置") }
            },
            dismissButton = {
                TextButton(onClick = { showNotifyDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text("应用更新") },
            text = {
                Column {
                    when (val s = updateState) {
                        is AppUpdater.State.Available -> {
                            Text("发现新版本 v${s.versionName}", fontWeight = FontWeight.SemiBold)
                            if (s.notes.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(s.notes, fontSize = 13.sp)
                            }
                        }
                        is AppUpdater.State.Downloading -> {
                            Text("下载中… ${s.progress}%")
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { s.progress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        is AppUpdater.State.Ready -> Text("更新包已就绪，点击「安装」拉起系统安装器")
                        is AppUpdater.State.Error -> Text("下载失败：${s.message}", color = MaterialTheme.colorScheme.error)
                        else -> Text("当前已是最新版本")
                    }
                }
            },
            confirmButton = {
                when (val s = updateState) {
                    is AppUpdater.State.Available -> Button(onClick = {
                        UpdateNotify.ensurePermission(ctx)
                        scope.launch { AppUpdater.download(ctx) }
                    }) { Text("后台下载") }
                    is AppUpdater.State.Ready -> Button(onClick = { AppUpdater.install(ctx) }) { Text("安装") }
                    is AppUpdater.State.Error -> Button(onClick = {
                        UpdateNotify.ensurePermission(ctx)
                        scope.launch { AppUpdater.download(ctx) }
                    }) { Text("重试") }
                    else -> TextButton(onClick = { showUpdateDialog = false }) { Text("知道了") }
                }
            },
            dismissButton = {
                val s = updateState
                if (s !is AppUpdater.State.Downloading &&
                    (s is AppUpdater.State.Available && !s.force || s is AppUpdater.State.Ready)
                ) {
                    TextButton(onClick = { showUpdateDialog = false }) { Text("稍后") }
                }
            }
        )
    }

    if (showLockDialog) {
        var pin by remember { mutableStateOf("") }
        var pin2 by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        val appLock = AppLock
        val bioHardware = remember { BiometricUnlock.hasHardware(ctx) }
        var bioOn by remember { mutableStateOf(appLock.biometricEnabled()) }
        AlertDialog(
            onDismissRequest = { showLockDialog = false },
            title = { Text(if (lockEnabled) "关闭应用锁" else "开启应用锁") },
            text = {
                Column {
                    if (!lockEnabled) {
                        Text(
                            "设置 4-6 位数字 PIN，打开 App 与回切前台时需要解锁",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it.filter { c -> c.isDigit() }.take(6) },
                            label = { Text("输入 PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pin2,
                            onValueChange = { pin2 = it.filter { c -> c.isDigit() }.take(6) },
                            label = { Text("再输入一次") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            "输入当前 PIN 关闭应用锁",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it.filter { c -> c.isDigit() }.take(6) },
                            label = { Text("当前 PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (lockEnabled) {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("指纹 / 面容解锁", fontSize = 13.sp)
                                Text(
                                    if (bioHardware) "开启后锁屏优先用系统生物识别，失败可回退 PIN"
                                    else "当前设备不支持生物识别（或无可用硬件）",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = bioOn && bioHardware,
                                enabled = bioHardware,
                                // 这个开关只在「关闭应用锁」弹窗里出现；若等确认才生效，单独开启指纹就
                                // 必须真的关掉应用锁，等于不可用。改为即时生效并明确提示
                                onCheckedChange = {
                                    bioOn = it
                                    appLock.setBiometricEnabled(it)
                                    msg = if (it) "已开启指纹 / 面容解锁" else "已关闭指纹 / 面容解锁"
                                }
                            )
                        }
                    } else {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "开启后可在「应用锁」中启用指纹 / 面容解锁",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (msg.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (lockEnabled) {
                        val coolingBefore = appLock.cooldownRemainingMs()
                        if (coolingBefore > 0) {
                            msg = "错误次数过多，请 ${(coolingBefore + 999) / 1000} 秒后再试"
                        } else if (appLock.disable(pin)) {
                            // 关闭应用锁：disable 会保留原指纹偏好，这里再写回用户在弹窗里的选择
                            appLock.setBiometricEnabled(bioOn)
                            lockEnabled = false
                            showLockDialog = false
                        } else {
                            val left = appLock.cooldownRemainingMs()
                            msg = if (left > 0) "错误次数过多，请 ${(left + 999) / 1000} 秒后再试"
                            else "PIN 不正确（连续第 ${appLock.failures()} 次）"
                        }
                    } else if (!appLock.validPin(pin)) {
                        msg = "PIN 需为 4-6 位数字"
                    } else if (pin != pin2) {
                        msg = "两次输入不一致"
                    } else {
                        appLock.setup(pin)
                        appLock.setBiometricEnabled(bioOn)
                        lockEnabled = true
                        showLockDialog = false
                    }
                }) { Text(if (lockEnabled) "关闭" else "开启") }
            },
            dismissButton = {
                TextButton(onClick = { showLockDialog = false }) { Text("取消") }
            }
        )
    }
}

// ============================================================================
// 局部 UI 组件：顶栏玻璃按钮 / 金刚区四列网格 / 2×2 双列卡片 / 渐变图标设置行
// ============================================================================

private fun roleLabel(role: String?): String = when (role) {
    "ADMIN" -> "管理员"
    "USER" -> "用户"
    null, "" -> ""
    else -> role
}

@Composable
private fun HeaderActionBubble(
    icon: ImageVector,
    contentDesc: String,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
            .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
            .kbPress(scaleDown = 0.92f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDesc, tint = Color.White, modifier = Modifier.size(18.dp))
        if (showDot) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-3).dp, y = 3.dp)
                    .size(8.dp)
                    .background(Color(0xFFFF4D4F), CircleShape)
            )
        }
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(24.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    )
}

@Composable
private fun StatCell(num: Long, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.kbPress(scaleDown = 0.96f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (num >= 0) num.toString() else "—",
            fontSize = 17.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = KbTextDim)
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = KbTextDim,
        letterSpacing = 0.3.sp,
        modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 7.dp)
    )
}

private class GridEntry(
    val icon: ImageVector,
    val label: String,
    val tone: KbToneKind,
    val badge: String = "",
    val onClick: () -> Unit
)

@Composable
private fun GridSectionCard(entries: List<GridEntry>) {
    KbCard(Modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            entries.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    for (i in 0 until 4) {
                        val item = row.getOrNull(i)
                        if (item != null) {
                            GridCell(item, Modifier.weight(1f))
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GridCell(item: GridEntry, modifier: Modifier = Modifier) {
    val palette = kbTone(item.tone)
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .kbPress(scaleDown = 0.94f, onClick = item.onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.bg),
                contentAlignment = Alignment.Center
            ) {
                Icon(item.icon, contentDescription = null, tint = palette.fg, modifier = Modifier.size(21.dp))
            }
            if (item.badge.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-3).dp)
                        .background(KbRed, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 0.5.dp)
                ) {
                    Text(item.badge, fontSize = 9.5.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private class BentoEntry(
    val icon: ImageVector,
    val title: String,
    val sub: String,
    val tone: KbToneKind,
    val onClick: () -> Unit
)

@Composable
private fun BentoSectionGrid(entries: List<BentoEntry>) {
    Column(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { e ->
                    val palette = kbTone(e.tone)
                    KbCard(
                        Modifier
                            .weight(1f)
                            .kbPress(scaleDown = 0.97f, onClick = e.onClick)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.bg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(e.icon, null, tint = palette.fg, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(e.sub, fontSize = 11.sp, color = KbTextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private class RichMenuRowSpec(
    val icon: ImageVector,
    val tone: KbToneKind,
    val title: String,
    val subtitle: String,
    val trailingTag: String = "",
    val trailingDanger: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun RichMenuCard(rows: List<RichMenuRowSpec>) {
    KbCard(Modifier.padding(horizontal = 16.dp)) {
        Column {
            rows.forEachIndexed { idx, row ->
                if (idx > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 60.dp)
                            .height(0.5.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                    )
                }
                RichMenuRow(row)
            }
        }
    }
}

@Composable
private fun RichMenuRow(row: RichMenuRowSpec) {
    Row(
        Modifier
            .fillMaxWidth()
            .kbPress(scaleDown = 1f, onClick = row.onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.linearGradient(kbIconGradient(row.tone))),
            contentAlignment = Alignment.Center
        ) {
            Icon(row.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            if (row.subtitle.isNotEmpty()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    row.subtitle,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (row.trailingTag.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            val tagTone = kbTone(if (row.trailingDanger) KbToneKind.Red else KbToneKind.Gray)
            Text(
                row.trailingTag,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = tagTone.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(tagTone.bg, RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = KbTextDim,
            modifier = Modifier.size(18.dp)
        )
    }
}
