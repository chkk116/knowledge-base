/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.profile

import android.graphics.Bitmap
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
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
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.kb.kbplatform.shell.data.ImageDecode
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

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
    // 直接订阅 TokenStore.info：编辑个人资料保存返回后，昵称、头像、待审角标立刻同步刷新
    val me by TokenStore.info.collectAsState()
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
            // 三个请求各自独立回填：任何一个慢/超时都不能阻塞另外两个的赋值。
            // 12-27 复现：mine/myShares 已 200 返回，但 me() 挂到 15s 读超时，顺序 await 把计数堵在「—」。
            launch { fetchRetry { KbApi.me() }?.let { m -> TokenStore.setInfo(m) } }
            launch { fetchRetry { KbApi.myDocs().objects().size.toLong() }?.let { if (it >= 0) docCount = it } }
            launch { fetchRetry { KbApi.myShares().objects().size.toLong() }?.let { if (it >= 0) spaceCount = it } }
        }
        if (docCount >= 0 && spaceCount >= 0) {
            AppSwrCache.put("tab-profile-stats", ProfileStatsSnap(docCount, spaceCount))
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
    var moreToolsExpanded by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hairline = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.72f))

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
    ) {
        // ── 极简编辑风个人名片（与首页风格统一，去掉厚重纯色块） ──
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val avatarUrl = me?.str("avatar").orEmpty()
            val avatarPending = me?.str("avatarPending").orEmpty()
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .kbPress(scaleDown = 0.99f) { openRoute("edit-profile") }
                    .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(60.dp)) {
                    Box(
                        Modifier
                            .size(58.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                            .border(hairline, CircleShape)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        KbAvatarContent(
                            url = avatarUrl,
                            fallbackText = name,
                            fontSize = 22.sp,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(hairline, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "编辑资料",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
                Spacer(Modifier.size(13.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (roleText.isNotEmpty()) {
                            Spacer(Modifier.width(7.dp))
                            Text(
                                roleText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.2f else 0.1f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    val metaLine = buildList {
                        if (username.isNotEmpty()) add("@$username")
                        val deptName = me?.str("departmentName").orEmpty()
                        if (deptName.isNotBlank()) add(deptName)
                        val position = me?.str("position").orEmpty()
                        if (position.isNotBlank()) add(position)
                        if (me?.optBoolean("deptLeader", false) == true) add("部门负责人")
                    }.joinToString(" · ")
                    if (metaLine.isNotEmpty()) {
                        Text(
                            metaLine,
                            fontSize = 12.sp,
                            color = KbTextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (avatarPending.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        val warnTone = kbTone(KbToneKind.Orange)
                        Text(
                            "新头像审核中",
                            fontSize = 10.5.sp,
                            color = warnTone.fg,
                            modifier = Modifier
                                .background(warnTone.bg, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            HeaderActionBubble(
                icon = Icons.Filled.QrCode2,
                contentDesc = "扫码登录网页或桌面端",
                hairline = hairline,
                onClick = { openRoute("qr-login") }
            )
            Spacer(Modifier.width(8.dp))
            HeaderActionBubble(
                icon = Icons.Filled.Settings,
                contentDesc = "系统设置",
                hairline = hairline,
                showDot = hasUpdate,
                onClick = { openRoute("settings") }
            )
        }

        // ── 极简三栏核心指标条 ──
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = hairline,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatCell(me?.optLong("points", 0) ?: 0, "积分", Modifier.weight(1f)) { openRoute("points") }
                StatDivider()
                StatCell(docCount, "文档", Modifier.weight(1f)) { openRoute("my-posts") }
                StatDivider()
                StatCell(spaceCount, "空间", Modifier.weight(1f)) { openRoute("all-docs") }
            }
        }

        // ── 1. 常用快捷入口（4 个低噪单色图标，一行直达最高频内容）──
        Spacer(Modifier.height(10.dp))
        val quickRow = listOf(
            GridEntry(Icons.AutoMirrored.Filled.List, "我的帖子", KbToneKind.Gray) { openRoute("my-posts") },
            GridEntry(Icons.Filled.Star, "我的收藏", KbToneKind.Gray) { openRoute("favorites") },
            GridEntry(
                Icons.Filled.Download, "离线文档", KbToneKind.Gray,
                badge = if (offlineCount > 0) "$offlineCount" else ""
            ) { openRoute("offline-docs") },
            GridEntry(
                Icons.Filled.Edit, "草稿箱", KbToneKind.Gray,
                badge = if (draftCount > 0) "$draftCount" else ""
            ) { openRoute("drafts") },
        )
        GridSectionCard(quickRow, hairline = hairline)

        // ── 2. 阅读与学习 ──
        SectionTitle("阅读与学习")
        RichMenuCard(
            listOf(
                RichMenuRowSpec(Icons.Filled.History, KbToneKind.Gray, "浏览历史", "", onClick = { openRoute("history") }),
                RichMenuRowSpec(Icons.Filled.Edit, KbToneKind.Gray, "我的摘录", "", onClick = { openRoute("notes") }),
                RichMenuRowSpec(Icons.Filled.Notifications, KbToneKind.Gray, "我的订阅", "", onClick = { openRoute("subscriptions") }),
                RichMenuRowSpec(Icons.Filled.FolderOpen, KbToneKind.Gray, "我的文件", "", onClick = { openRoute("files") }),
                RichMenuRowSpec(Icons.Filled.PlayArrow, KbToneKind.Primary, "刷题练习", "", onClick = { openRoute("practice") }),
            )
        )

        // ── 3. 成长与记录（统一列表卡，消除原先 2×2+1 孤立空缺）──
        SectionTitle("成长与记录")
        RichMenuCard(
            listOf(
                RichMenuRowSpec(Icons.Filled.Insights, KbToneKind.Gray, "我的数据", "阅读与创作统计", onClick = { openRoute("stats") }),
                RichMenuRowSpec(Icons.Filled.WorkspacePremium, KbToneKind.Gray, "徽章成就", "", onClick = { openRoute("badges") }),
                RichMenuRowSpec(Icons.Filled.WorkspacePremium, KbToneKind.Gray, "结业证书", "", onClick = { openRoute("certificates") }),
                RichMenuRowSpec(Icons.Filled.Star, KbToneKind.Gray, "积分明细", "", onClick = { openRoute("points") }),
                RichMenuRowSpec(Icons.AutoMirrored.Filled.List, KbToneKind.Gray, "排行榜", "", onClick = { openRoute("ranking") }),
            )
        )

        // ── 4. 更多工具（默认收起，保持主视图干净清爽，不丢任何入口）──
        Spacer(Modifier.height(12.dp))
        val moreToolRows = listOf(
            RichMenuRowSpec(Icons.Filled.Email, KbToneKind.Gray, "邮箱", "外部邮箱收发", onClick = { openRoute("mail") }),
            RichMenuRowSpec(Icons.Filled.Widgets, KbToneKind.Gray, "软件库", "内部工具下载", onClick = { openRoute("software") }),
            RichMenuRowSpec(Icons.Filled.Add, KbToneKind.Gray, "网页剪藏", "保存外部文章", onClick = { openRoute("clip") }),
            RichMenuRowSpec(Icons.Filled.Search, KbToneKind.Gray, "资产扫码", "扫码查台账", onClick = { openRoute("asset-scan") }),
            RichMenuRowSpec(Icons.Filled.Description, KbToneKind.Gray, "全部文档", "跨空间检索", onClick = { openRoute("all-docs") }),
            RichMenuRowSpec(Icons.Filled.Explore, KbToneKind.Gray, "发现文章", "浏览推荐内容", onClick = { openRoute("discover") }),
            RichMenuRowSpec(Icons.Filled.Delete, KbToneKind.Gray, "回收站", "恢复已删文章", onClick = { openRoute("recycle") }),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = hairline,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clickable { moreToolsExpanded = !moreToolsExpanded }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.72f else 0.7f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Widgets, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("更多工具", fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "邮箱、软件库、剪藏、扫码与回收站（${moreToolRows.size} 项）",
                            fontSize = 11.5.sp, color = KbTextDim,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        if (moreToolsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (moreToolsExpanded) "收起" else "展开",
                        tint = KbTextDim,
                        modifier = Modifier.size(20.dp)
                    )
                }
                AnimatedVisibility(visible = moreToolsExpanded) {
                    Column {
                        moreToolRows.forEach { row ->
                            Box(
                                Modifier.fillMaxWidth().padding(start = 58.dp).height(0.55.dp)
                                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                            )
                            RichMenuRow(row)
                        }
                    }
                }
            }
        }

        // ── 5. 管理与系统设置 ──
        val sysRows = buildList {
            if (showAdmin) {
                add(
                    RichMenuRowSpec(
                        icon = Icons.Filled.AdminPanelSettings,
                        tone = KbToneKind.Primary,
                        title = "后台管理",
                        subtitle = "审核 · 成员 · AI · 配置",
                        onClick = { openRoute("admin") }
                    )
                )
            }
            if (TokenStore.hasPerm("CORE_MAINTAIN")) {
                add(
                    RichMenuRowSpec(
                        icon = Icons.Filled.Tune,
                        tone = KbToneKind.Gray,
                        title = "站点设置",
                        subtitle = "站点信息 · 水印 · 外观",
                        onClick = { openRoute("site-settings") }
                    )
                )
            }
            add(
                RichMenuRowSpec(
                    icon = Icons.Filled.Settings,
                    tone = KbToneKind.Gray,
                    title = "系统设置",
                    subtitle = "",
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
                    subtitle = "",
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
                .padding(top = 18.dp, bottom = 24.dp),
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
    var showPasswordDialog by remember { mutableStateOf(false) }
    // 登录设备（N181）/ API 密钥 / 我的 AI 模型 / 注销账号（N180）/ 个人数据导出
    var showDevicesDialog by remember { mutableStateOf(false) }
    var showApiKeysDialog by remember { mutableStateOf(false) }
    var showMyAiModelsDialog by remember { mutableStateOf(false) }
    var showDeleteAccount by remember { mutableStateOf(false) }
    var exportingPersonalData by remember { mutableStateOf(false) }
    var lockEnabled by remember { mutableStateOf(AppLock.enabled()) }
    val offlineCount = remember { OfflineCache.listDocContents(ctx).size }
    val hasPendingAvatar = info?.str("avatarPending").orEmpty().isNotBlank()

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
            icon = Icons.Filled.Person,
            tone = KbToneKind.Primary,
            title = "个人资料与头像",
            subtitle = "修改昵称、头像、个人简介与性别",
            trailingTag = if (hasPendingAvatar) "头像审核中" else "编辑",
            onClick = { openRoute("edit-profile") }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Lock,
            tone = KbToneKind.Orange,
            title = "修改登录密码",
            subtitle = "验证当前密码后更新账号密码",
            onClick = { showPasswordDialog = true }
        ),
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
        RichMenuRowSpec(
            icon = Icons.Filled.Devices,
            tone = KbToneKind.Cyan,
            title = "登录设备",
            subtitle = "查看当前账号在哪些设备登录，可下线其他设备",
            onClick = { showDevicesDialog = true }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.VpnKey,
            tone = KbToneKind.Purple,
            title = "API 密钥",
            subtitle = "给脚本或外部系统调用；密钥只显示一次",
            onClick = { showApiKeysDialog = true }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.AutoAwesome,
            tone = KbToneKind.Cyan,
            title = "我的 AI 模型",
            subtitle = "配置个人 OpenAI / DeepSeek / 百炼 / 智谱密钥，在 AI 问答中直接选用",
            onClick = { showMyAiModelsDialog = true }
        ),
        RichMenuRowSpec(
            icon = Icons.Filled.Download,
            tone = KbToneKind.Blue,
            title = "导出个人数据",
            subtitle = "打包下载我的资料、文章、收藏与批注备份（JSON）",
            trailingTag = if (exportingPersonalData) "导出中…" else "JSON",
            onClick = {
                if (exportingPersonalData) return@RichMenuRowSpec
                exportingPersonalData = true
                scope.launch {
                    try {
                        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                        val outDir = java.io.File(ctx.cacheDir, "exports").apply { mkdirs() }
                        val outFile = java.io.File(outDir, "kb-export-$today.json")
                        com.kb.kbplatform.shell.ui.study.StudySelfApi.exportPersonalData(outFile)
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            ctx,
                            "${ctx.packageName}.fileprovider",
                            outFile,
                        )
                        val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            putExtra(android.content.Intent.EXTRA_SUBJECT, outFile.name)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        ctx.startActivity(android.content.Intent.createChooser(share, "保存或分享个人数据备份"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.widget.Toast.makeText(ctx, e.message ?: "导出失败", android.widget.Toast.LENGTH_SHORT).show()
                    } finally {
                        exportingPersonalData = false
                    }
                }
            }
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

                // 当前登录账号与服务器信息卡（点击直达原生编辑资料页）
                if (q.isEmpty()) {
                    KbCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .kbPress(scaleDown = 0.99f) { openRoute("edit-profile") }
                                .padding(14.dp),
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
                            Text("编辑", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = KbTextDim,
                                modifier = Modifier.size(18.dp)
                            )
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
                val deleteMatches = q.isEmpty() || "注销账号".contains(q, ignoreCase = true)
                if (secFiltered.isEmpty() && prefFiltered.isEmpty() && aboutFiltered.isEmpty() && !logoutMatches && !deleteMatches) {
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

                // ── 注销账号（N180）：Google Play 应用内账户删除要求，密码二次确认后永久删除 ──
                if (deleteMatches) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .kbPress(scaleDown = 0.99f) { showDeleteAccount = true }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.DeleteForever, null,
                                tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                "注销账号", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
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

    if (showPasswordDialog) {
        ChangePasswordDialog(onDismiss = { showPasswordDialog = false })
    }

    if (showDevicesDialog) {
        LoginDevicesDialog(onDismiss = { showDevicesDialog = false })
    }

    if (showApiKeysDialog) {
        ApiKeysDialog(onDismiss = { showApiKeysDialog = false })
    }

    if (showMyAiModelsDialog) {
        MyAiModelsDialog(onDismiss = { showMyAiModelsDialog = false })
    }

    if (showDeleteAccount) {
        DeleteAccountDialog(onDismiss = { showDeleteAccount = false })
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
    hairline: BorderStroke,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(hairline, CircleShape)
            .kbPress(scaleDown = 0.92f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDesc, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        if (showDot) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-3).dp, y = 3.dp)
                    .size(7.dp)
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
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = KbTextDim,
        letterSpacing = 0.2.sp,
        modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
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
private fun GridSectionCard(entries: List<GridEntry>, hairline: BorderStroke) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = hairline,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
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
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.72f else 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
            if (item.badge.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-3).dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(horizontal = 5.dp, vertical = 0.5.dp)
                ) {
                    Text(item.badge, fontSize = 9.5.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.label,
            fontSize = 11.5.sp,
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
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hairline = BorderStroke(0.65.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (isDark) 0.55f else 0.72f))
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = hairline,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    ) {
        Column {
            rows.forEachIndexed { idx, row ->
                if (idx > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 58.dp)
                            .height(0.55.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    )
                }
                RichMenuRow(row)
            }
        }
    }
}

@Composable
private fun RichMenuRow(row: RichMenuRowSpec) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = row.tone == KbToneKind.Primary
    val iconBg = if (accent) {
        MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.22f else 0.1f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.72f else 0.7f)
    }
    val iconFg = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .kbPress(scaleDown = 0.99f, onClick = row.onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(row.icon, contentDescription = null, tint = iconFg, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            if (row.subtitle.isNotEmpty()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    row.subtitle,
                    fontSize = 11.5.sp,
                    color = KbTextDim,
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
            tint = KbTextDim.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

// ============================================================================
// 原生「编辑个人资料」二级页（route = "edit-profile"）
// 支持修改头像（相册选图 / 拍照 / 恢复默认 + 审核状态持久提醒）、昵称、简介、性别与密码
// ============================================================================

@Composable
fun EditProfileScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val storeInfo by TokenStore.info.collectAsState()

    var displayName by remember { mutableStateOf(storeInfo?.str("displayName").orEmpty().ifBlank { storeInfo?.str("username").orEmpty() }) }
    var bio by remember { mutableStateOf(storeInfo?.str("bio").orEmpty()) }
    var gender by remember { mutableStateOf(storeInfo?.str("gender").orEmpty()) }
    var avatarAtLoad by remember { mutableStateOf(storeInfo?.str("avatar").orEmpty()) }
    var avatarDraft by remember { mutableStateOf(storeInfo?.str("avatar").orEmpty()) }
    var avatarPending by remember { mutableStateOf(storeInfo?.str("avatarPending").orEmpty()) }
    var localPreviewBmp by remember { mutableStateOf<Bitmap?>(null) }

    var loading by remember { mutableStateOf(false) }
    var uploadingAvatar by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var tipText by remember { mutableStateOf("") }
    var tipIsError by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }

    // 进页拉一次最新 /api/auth/me，保证拿到最新的 avatarPending / bio / gender
    LaunchedEffect(Unit) {
        loading = true
        try {
            val fresh = KbApi.me()
            TokenStore.setInfo(fresh)
            displayName = fresh.str("displayName").ifBlank { fresh.str("username") }
            bio = fresh.str("bio")
            gender = fresh.str("gender")
            avatarAtLoad = fresh.str("avatar")
            avatarDraft = avatarAtLoad
            avatarPending = fresh.str("avatarPending")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 弱网回退使用本地 TokenStore 缓存
        } finally {
            loading = false
        }
    }

    fun uploadAvatarUri(uri: android.net.Uri?, sourceFile: File? = null) {
        if (uri == null || uploadingAvatar || saving) return
        uploadingAvatar = true
        tipText = "正在上传头像…"
        tipIsError = false
        scope.launch {
            var tmp: File? = null
            try {
                val (fileToUpload, previewBmp) = withContext(Dispatchers.IO) {
                    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                        ImageDecode.decodeScaled(it, ctx.cacheDir, 1024)
                    } ?: throw IllegalStateException("图片读取失败，请换一张图片")
                    val f = File(ctx.cacheDir, "avatar_up_${System.currentTimeMillis()}.jpg")
                    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                    f to bmp
                }
                tmp = fileToUpload
                localPreviewBmp = previewBmp
                val up = KbApi.uploadFile(fileToUpload, "image/jpeg")
                val url = up.optJSONObject("data")?.optString("url").orEmpty()
                    .ifBlank { up.optString("url").orEmpty() }
                if (url.isBlank()) throw IllegalStateException("上传未返回头像地址")
                avatarDraft = url
                tipText = "新头像已上传，点击下方「保存修改」提交审核"
                tipIsError = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                localPreviewBmp = null
                tipText = "头像上传失败：${e.message ?: "请重试"}"
                tipIsError = true
            } finally {
                tmp?.let { runCatching { it.delete() } }
                sourceFile?.let { runCatching { it.delete() } }
                uploadingAvatar = false
            }
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uploadAvatarUri(uri)
    }

    var pendingCamUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingCamFile by remember { mutableStateOf<File?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pendingCamUri
        val f = pendingCamFile
        pendingCamUri = null
        pendingCamFile = null
        if (ok) uploadAvatarUri(u, f) else f?.let { runCatching { it.delete() } }
    }

    fun launchCamera() {
        runCatching {
            val dir = File(ctx.cacheDir, "web_capture").apply { mkdirs() }
            val f = File(dir, "avatar_cam_${System.currentTimeMillis()}.jpg")
            pendingCamFile = f
            val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            pendingCamUri = u
            takePhoto.launch(u)
        }.onFailure {
            tipText = "无法打开相机：${it.message ?: ""}"
            tipIsError = true
        }
    }

    val askCamPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else {
            tipText = "未授予相机权限，可改用相册选图"
            tipIsError = true
        }
    }

    fun startCamera() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            ctx, android.Manifest.permission.CAMERA,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera() else askCamPerm.launch(android.Manifest.permission.CAMERA)
    }

    fun save() {
        val dn = displayName.trim()
        if (dn.isEmpty()) {
            tipText = "昵称不能为空"
            tipIsError = true
            return
        }
        if (saving || uploadingAvatar) return
        saving = true
        tipText = ""
        val avatarToSend: String? = if (avatarDraft != avatarAtLoad) avatarDraft else null
        scope.launch {
            try {
                val updated = KbApi.updateProfile(
                    displayName = dn,
                    bio = bio.trim().take(200),
                    gender = gender,
                    avatar = avatarToSend,
                )
                TokenStore.setInfo(updated)
                displayName = updated.str("displayName").ifBlank { updated.str("username") }
                bio = updated.str("bio")
                gender = updated.str("gender")
                avatarAtLoad = updated.str("avatar")
                avatarDraft = avatarAtLoad
                avatarPending = updated.str("avatarPending")
                if (avatarPending.isBlank()) localPreviewBmp = null
                tipIsError = false
                tipText = if (avatarPending.isNotBlank()) {
                    "资料已保存；新头像已提交审核，通过前对外仍展示原头像，请勿重复提交"
                } else {
                    "个人资料已更新并同步"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tipText = "保存失败：${e.message ?: "请稍后重试"}"
                tipIsError = true
            } finally {
                saving = false
            }
        }
    }

    val username = storeInfo?.str("username").orEmpty()

    Column(Modifier.fillMaxSize().background(cs.background)) {
        TopBar(title = "个人资料", onBack = onBack)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ── 头像卡片 ──
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surface,
                    border = BorderStroke(0.8.dp, cs.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(86.dp)) {
                            Box(
                                Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(cs.primary.copy(alpha = 0.12f))
                                    .border(1.dp, cs.outline, CircleShape)
                                    .clickable(enabled = !uploadingAvatar && !saving) {
                                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                val local = localPreviewBmp
                                if (local != null) {
                                    Image(
                                        bitmap = local.asImageBitmap(),
                                        contentDescription = "新头像预览",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    KbAvatarContent(
                                        url = avatarDraft,
                                        fallbackText = displayName.ifBlank { username.ifBlank { "?" } },
                                        fontSize = 30.sp,
                                        tint = cs.primary,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (uploadingAvatar) {
                                    Box(
                                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.4.dp,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                }
                            }
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(cs.primary)
                                    .border(2.dp, cs.surface, CircleShape)
                                    .clickable(enabled = !uploadingAvatar && !saving) {
                                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = "换头像", tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !uploadingAvatar && !saving,
                                shape = RoundedCornerShape(10.dp),
                                onClick = {
                                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("相册选图", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                enabled = !uploadingAvatar && !saving,
                                shape = RoundedCornerShape(10.dp),
                                onClick = { startCamera() },
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("拍照", fontSize = 13.sp)
                            }
                            if (avatarDraft.isNotBlank() || localPreviewBmp != null) {
                                TextButton(
                                    enabled = !uploadingAvatar && !saving,
                                    onClick = {
                                        avatarDraft = ""
                                        localPreviewBmp = null
                                        tipText = "已恢复默认首字头像，点击「保存修改」立即生效"
                                        tipIsError = false
                                    },
                                ) { Text("重置", fontSize = 13.sp, color = cs.onSurfaceVariant) }
                            }
                        }

                        if (avatarPending.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFFFFBEB),
                                border = BorderStroke(0.8.dp, Color(0xFFFDE68A)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "新头像正在审核中，通过前对外仍展示当前头像，审核结果会通过站内通知告知您，无需重复上传。",
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = Color(0xFFB45309),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }

                // ── 基本信息表单卡 ──
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surface,
                    border = BorderStroke(0.8.dp, cs.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (username.isNotBlank()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("登录账号", fontSize = 13.sp, color = cs.onSurfaceVariant)
                                Text("@$username", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = cs.outline)
                        }

                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { if (it.length <= 32) displayName = it },
                            label = { Text("显示昵称") },
                            placeholder = { Text("输入希望展示的名称") },
                            singleLine = true,
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = bio,
                            onValueChange = { if (it.length <= 200) bio = it },
                            label = { Text("个人简介（${bio.length}/200）") },
                            placeholder = { Text("一句话介绍自己…") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("性别", fontSize = 13.sp, color = cs.onSurfaceVariant)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("" to "不填", "男" to "男", "女" to "女", "保密" to "保密").forEach { (v, label) ->
                                    val selected = gender == v
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (selected) cs.primary.copy(alpha = 0.12f) else cs.surfaceVariant,
                                        border = BorderStroke(
                                            0.8.dp,
                                            if (selected) cs.primary.copy(alpha = 0.4f) else cs.outline,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { gender = v },
                                    ) {
                                        Text(
                                            label,
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) cs.primary else cs.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (tipText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (tipIsError) cs.error.copy(alpha = 0.10f) else Color(0xFFECFDF5),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            tipText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = if (tipIsError) cs.error else Color(0xFF047857),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                Button(
                    onClick = { save() },
                    enabled = !saving && !uploadingAvatar && !loading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                ) {
                    Text(if (saving) "保存中…" else "保存修改", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }

                // ── 安全邮箱绑定与邮件通知卡 ──
                EmailBindSectionCard(
                    onUpdated = { msg, isErr ->
                        tipText = msg
                        tipIsError = isErr
                    }
                )

                // ── 修改登录密码入口 ──
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surface,
                    border = BorderStroke(0.8.dp, cs.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showPasswordDialog = true },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("修改登录密码", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = KbTextDim, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showPasswordDialog) {
        ChangePasswordDialog(
            onDismiss = { showPasswordDialog = false },
            onSuccess = {
                showPasswordDialog = false
                // 改密后当前令牌已失效（tokenVersion 递增）：立即清令牌回登录页，不等下一次 401
                TokenStore.set(null)
            },
        )
    }
}

@Composable
private fun EmailBindSectionCard(onUpdated: (String, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var email by remember { mutableStateOf("") }
    var verified by remember { mutableStateOf(false) }
    var notifyEnabled by remember { mutableStateOf(false) }
    var mailConfigured by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var cooldown by remember { mutableStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var unbinding by remember { mutableStateOf(false) }
    var togglingNotify by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val st = KbApi.emailStatus()
            email = st.str("email")
            verified = st.optBoolean("verified", false)
            notifyEnabled = st.optBoolean("notifyEnabled", false)
            mailConfigured = st.optBoolean("mailConfigured", true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
    }

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surface,
        border = BorderStroke(0.8.dp, cs.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Email, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("安全邮箱与邮件通知", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, modifier = Modifier.weight(1f))
                Text(
                    if (verified) "已绑定" else "未绑定",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (verified) Color(0xFF059669) else KbTextDim,
                    modifier = Modifier
                        .background(if (verified) Color(0xFFECFDF5) else cs.surfaceVariant, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }

            if (verified) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(email, fontSize = 13.5.sp, color = cs.onSurface, modifier = Modifier.weight(1f))
                    TextButton(
                        enabled = !unbinding,
                        onClick = {
                            unbinding = true
                            scope.launch {
                                try {
                                    KbApi.unbindEmail()
                                    runCatching { TokenStore.setInfo(KbApi.me()) }
                                    verified = false
                                    notifyEnabled = false
                                    email = ""
                                    code = ""
                                    codeSent = false
                                    onUpdated("已解绑安全邮箱", false)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    onUpdated(e.message ?: "解绑失败", true)
                                } finally {
                                    unbinding = false
                                }
                            }
                        },
                    ) { Text(if (unbinding) "解绑中…" else "解绑", fontSize = 12.5.sp, color = KbRed) }
                }
                HorizontalDivider(thickness = 0.5.dp, color = cs.outline)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("站内通知同步发邮件", fontSize = 13.5.sp, color = cs.onSurface)
                        Text("评论、@提及与审核动态同步发送至绑定邮箱", fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                    }
                    Switch(
                        checked = notifyEnabled,
                        enabled = !togglingNotify,
                        onCheckedChange = { target ->
                            val prev = notifyEnabled
                            notifyEnabled = target
                            togglingNotify = true
                            scope.launch {
                                try {
                                    val updated = KbApi.setEmailNotify(target)
                                    TokenStore.setInfo(updated)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    notifyEnabled = prev
                                    onUpdated(e.message ?: "通知开关保存失败", true)
                                } finally {
                                    togglingNotify = false
                                }
                            }
                        },
                    )
                }
            } else {
                if (!mailConfigured) {
                    Text(
                        "管理员尚未配置邮件服务，暂时无法发送绑定验证码。",
                        fontSize = 12.sp,
                        color = Color(0xFFB45309),
                    )
                } else {
                    val trimmedEmail = email.trim()
                    val emailValid = remember(trimmedEmail) {
                        val at = trimmedEmail.indexOf('@')
                        trimmedEmail.length <= 254 && at in 1..64 &&
                            Regex("^[A-Za-z0-9_%+-]+(?:\\.[A-Za-z0-9_%+-]+)*@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+(?:[A-Za-z]{2,63}|[Xx][Nn]--[A-Za-z0-9-]{2,59})$")
                                .matches(trimmedEmail)
                    }
                    val showEmailErr = trimmedEmail.isNotEmpty() && !emailValid
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { next ->
                                email = next
                                if (codeSent) {
                                    codeSent = false
                                    code = ""
                                }
                            },
                            label = { Text("邮箱地址") },
                            placeholder = { Text("name@example.com") },
                            isError = showEmailErr,
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            enabled = emailValid && !sending && cooldown <= 0,
                            shape = RoundedCornerShape(10.dp),
                            onClick = {
                                if (!emailValid) {
                                    onUpdated("请输入有效的邮箱地址（如 name@example.com）", true)
                                    return@OutlinedButton
                                }
                                sending = true
                                scope.launch {
                                    try {
                                        KbApi.sendEmailCode(trimmedEmail)
                                        codeSent = true
                                        cooldown = 60
                                        onUpdated("验证码已发送至邮箱（10 分钟内有效）", false)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        onUpdated(e.message ?: "发送验证码失败", true)
                                    } finally {
                                        sending = false
                                    }
                                }
                            },
                        ) {
                            Text(
                                when {
                                    sending -> "发送中"
                                    cooldown > 0 -> "${cooldown}s"
                                    codeSent -> "重发"
                                    else -> "发验证码"
                                },
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                    if (showEmailErr) {
                        Text(
                            "请输入有效的邮箱地址（如 name@example.com）",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (codeSent) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = code,
                                onValueChange = { next -> code = next.filter(Char::isDigit).take(6) },
                                label = { Text("6 位数字验证码") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                enabled = emailValid && code.length == 6 && !verifying,
                                shape = RoundedCornerShape(10.dp),
                                onClick = {
                                    if (!emailValid || code.length != 6) {
                                        onUpdated("请输入有效邮箱与 6 位数字验证码", true)
                                        return@Button
                                    }
                                    verifying = true
                                    scope.launch {
                                        try {
                                            KbApi.verifyEmailCode(trimmedEmail, code)
                                            runCatching { TokenStore.setInfo(KbApi.me()) }
                                            verified = true
                                            codeSent = false
                                            code = ""
                                            onUpdated("安全邮箱绑定成功", false)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            onUpdated(e.message ?: "验证码校验失败", true)
                                        } finally {
                                            verifying = false
                                        }
                                    }
                                },
                            ) { Text(if (verifying) "验证中…" else "绑定", fontSize = 13.sp) }
                        }
                    }
                    Text("绑定后可用于找回密码与接收站内通知邮件", fontSize = 11.5.sp, color = KbTextDim)
                }
            }
        }
    }
}

@Composable
private fun ChangePasswordDialog(
    onDismiss: () -> Unit,
    onSuccess: () -> Unit = onDismiss,
) {
    val scope = rememberCoroutineScope()
    var oldPwd by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var confirmPwd by remember { mutableStateOf("") }
    var showOld by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    val hasLen = newPwd.length >= 8
    val kinds = listOf(
        newPwd.any { it.isLetter() },
        newPwd.any { it.isDigit() },
        newPwd.any { !it.isLetterOrDigit() },
    ).count { it }
    val hasKinds = kinds >= 2
    val strength = when {
        newPwd.isEmpty() -> 0
        newPwd.length >= 10 && kinds >= 3 -> 3
        hasLen && hasKinds -> 2
        else -> 1
    }
    val strengthColor = when (strength) {
        3 -> Color(0xFF059669)
        2 -> MaterialTheme.colorScheme.primary
        1 -> Color(0xFFD97706)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    }
    val mismatch = confirmPwd.isNotEmpty() && confirmPwd != newPwd
    val fieldShape = RoundedCornerShape(12.dp)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("修改登录密码", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("改密后全部设备需重新登录", fontSize = 12.sp, color = KbTextDim, fontWeight = FontWeight.Normal)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = oldPwd,
                    onValueChange = { oldPwd = it; if (err.isNotBlank()) err = "" },
                    label = { Text("当前密码", fontSize = 12.5.sp) },
                    singleLine = true,
                    shape = fieldShape,
                    visualTransformation = if (showOld) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showOld = !showOld }) {
                            Text(if (showOld) "隐藏" else "显示", fontSize = 11.5.sp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    OutlinedTextField(
                        value = newPwd,
                        onValueChange = { newPwd = it; if (err.isNotBlank()) err = "" },
                        label = { Text("新密码", fontSize = 12.5.sp) },
                        placeholder = { Text("至少 8 位，含两类字符", fontSize = 12.sp) },
                        singleLine = true,
                        shape = fieldShape,
                        visualTransformation = if (showNew) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showNew = !showNew }) {
                                Text(if (showNew) "隐藏" else "显示", fontSize = 11.5.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (newPwd.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (i in 1..3) {
                                Box(
                                    Modifier.weight(1f).height(3.5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (i <= strength) strengthColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                )
                            }
                            Text(
                                when (strength) { 3 -> "强"; 2 -> "中"; else -> "偏弱" },
                                fontSize = 10.5.sp, color = strengthColor, fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Text(
                        (if (hasLen) "✓ " else "· ") + "至少 8 位   " + (if (hasKinds) "✓ " else "· ") + "字母/数字/符号至少两类",
                        fontSize = 11.sp,
                        color = if (hasLen && hasKinds) Color(0xFF059669) else KbTextDim,
                    )
                }
                OutlinedTextField(
                    value = confirmPwd,
                    onValueChange = { confirmPwd = it; if (err.isNotBlank()) err = "" },
                    label = { Text("确认新密码", fontSize = 12.5.sp) },
                    singleLine = true,
                    shape = fieldShape,
                    isError = mismatch,
                    supportingText = if (mismatch) {
                        { Text("两次输入的新密码不一致", fontSize = 11.sp) }
                    } else if (confirmPwd.isNotEmpty() && confirmPwd == newPwd) {
                        { Text("✓ 两次输入一致", fontSize = 11.sp, color = Color(0xFF059669)) }
                    } else null,
                    visualTransformation = if (showConfirm) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showConfirm = !showConfirm }) {
                            Text(if (showConfirm) "隐藏" else "显示", fontSize = 11.5.sp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (err.isNotBlank()) {
                    Text(err, fontSize = 12.sp, color = KbRed)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    when {
                        oldPwd.isBlank() -> { err = "请输入当前密码"; return@TextButton }
                        newPwd.length < 8 -> { err = "新密码长度至少 8 位"; return@TextButton }
                        kinds < 2 -> { err = "新密码需包含字母、数字、符号中的至少两类"; return@TextButton }
                        newPwd != confirmPwd -> { err = "两次输入的新密码不一致"; return@TextButton }
                    }
                    busy = true
                    err = ""
                    scope.launch {
                        try {
                            KbApi.changePassword(oldPwd, newPwd)
                            onSuccess()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            err = e.message ?: "修改密码失败"
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (busy) "提交中…" else "确认修改", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 把后端时间串（2026-12-28T11:05:12.123）截成「12-28 11:05」 */
private fun shortTime(t: String): String {
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})""").find(t) ?: return t.take(16)
    return "${m.groupValues[2]}-${m.groupValues[3]} ${m.groupValues[4]}:${m.groupValues[5]}"
}

/** 登录设备管理（N181）：查看当前账号在哪些设备登录，可下线单台设备或下线其他设备 */
@Composable
private fun LoginDevicesDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            loading = true
            err = ""
            try {
                rows = KbApi.loginSessions().objects()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { load() }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("登录设备") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("下线后该设备需重新登录；改密码会让全部设备重新登录。", fontSize = 12.sp, color = KbTextDim)
                if (loading && rows.isEmpty()) Text("正在加载…", fontSize = 13.sp, color = KbTextDim)
                if (err.isNotBlank()) Text(err, fontSize = 12.sp, color = KbRed)
                if (!loading && rows.isEmpty() && err.isBlank()) {
                    Text("暂无登录设备记录（旧版本登录的会话在下次登录后才会出现在这里）。", fontSize = 12.5.sp, color = KbTextDim)
                }
                rows.forEach { o ->
                    val id = o.optLong("id")
                    val device = o.str("device").ifBlank { "未知设备" }
                    val ip = o.str("ip")
                    val current = o.optBoolean("current", false)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    device, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                if (current) {
                                    Spacer(Modifier.width(6.dp))
                                    val tone = kbTone(KbToneKind.Green)
                                    Text(
                                        "当前设备", fontSize = 10.sp, color = tone.fg,
                                        modifier = Modifier
                                            .background(tone.bg, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            val meta = listOfNotNull(
                                ip.takeIf { it.isNotBlank() }?.let { "IP $it" },
                                o.str("createdAt").takeIf { it.isNotBlank() }?.let { "登录 ${shortTime(it)}" },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) Text(meta, fontSize = 11.sp, color = KbTextDim)
                        }
                        if (!current) {
                            TextButton(enabled = !busy, onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        KbApi.revokeLoginSession(id)
                                        load()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        err = e.message ?: "下线失败"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }) { Text("下线", color = KbRed, fontSize = 12.5.sp) }
                        }
                    }
                }
                if (rows.any { !it.optBoolean("current", false) }) {
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                KbApi.revokeOtherSessions()
                                load()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                err = e.message ?: "下线失败"
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("下线其他设备", color = KbRed, fontSize = 12.5.sp) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 个人 API 密钥管理（N180）：列表 / 新建（明文只显示一次）/ 吊销 */
@Composable
private fun ApiKeysDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("90") }
    var scopes by remember { mutableStateOf("") }
    var ips by remember { mutableStateOf("") }
    var newKey by remember { mutableStateOf("") }

    fun load() {
        scope.launch {
            loading = true
            err = ""
            try {
                rows = KbApi.myApiKeys().objects()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                err = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { load() }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (creating) "新建 API 密钥" else "API 密钥") },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (creating) {
                    if (newKey.isBlank()) {
                        Text("调用时带请求头 X-API-Key: <密钥>；密钥只显示一次，丢了只能重建。", fontSize = 12.sp, color = KbTextDim)
                        OutlinedTextField(
                            value = name, onValueChange = { name = it }, singleLine = true,
                            label = { Text("名称（用于区分用途）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = days, onValueChange = { days = it.filter { ch -> ch.isDigit() }.take(4) }, singleLine = true,
                            label = { Text("有效期（天，留空 = 永久）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = scopes, onValueChange = { scopes = it }, singleLine = true,
                            label = { Text("作用域（权限码逗号分隔，留空 = 与账号同权）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = ips, onValueChange = { ips = it }, singleLine = true,
                            label = { Text("来源 IP 白名单（逗号分隔，留空 = 不限）", fontSize = 12.sp) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("这串密钥只显示这一次，关掉就找不回来了：", fontSize = 12.sp, color = KbRed)
                        Text(newKey, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        TextButton(onClick = {
                            runCatching {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("api-key", newKey))
                            }
                        }) { Text("复制密钥", fontSize = 12.5.sp) }
                    }
                    if (err.isNotBlank()) Text(err, fontSize = 12.sp, color = KbRed)
                } else {
                    if (loading && rows.isEmpty()) Text("正在加载…", fontSize = 13.sp, color = KbTextDim)
                    if (err.isNotBlank()) Text(err, fontSize = 12.sp, color = KbRed)
                    if (!loading && rows.isEmpty() && err.isBlank()) {
                        Text("还没有密钥。需要脚本定时拉数据时再建，平时不用开。", fontSize = 12.5.sp, color = KbTextDim)
                    }
                    rows.forEach { o ->
                        val id = o.optLong("id")
                        val nm = o.str("name").ifBlank { "未命名密钥" }
                        val revoked = o.optBoolean("revoked", false)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    nm + if (revoked) "（已吊销）" else "",
                                    fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${o.str("prefix")}… · " +
                                        (if (o.str("scopes").isBlank()) "与账号同权" else o.str("scopes")) +
                                        (if (o.str("expiresAt").isNotBlank()) " · 到期 ${shortTime(o.str("expiresAt"))}" else " · 永久有效"),
                                    fontSize = 11.sp, color = KbTextDim,
                                )
                            }
                            if (!revoked) {
                                TextButton(enabled = !busy, onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            KbApi.revokeMyApiKey(id)
                                            load()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            err = e.message ?: "吊销失败"
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }) { Text("吊销", color = KbRed, fontSize = 12.5.sp) }
                            }
                        }
                    }
                    TextButton(onClick = {
                        creating = true; name = ""; days = "90"; scopes = ""; ips = ""; err = ""; newKey = ""
                    }) { Text("新建密钥", fontSize = 13.sp) }
                }
            }
        },
        confirmButton = {
            if (creating) {
                if (newKey.isBlank()) {
                    TextButton(enabled = !busy, onClick = {
                        val nm = name.trim()
                        if (nm.isEmpty()) { err = "给密钥起个名字，方便日后分辨用途"; return@TextButton }
                        busy = true
                        err = ""
                        scope.launch {
                            try {
                                val sc = scopes.split(',', '，', ' ', ';').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                                val ip = ips.split(',', '，', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }
                                newKey = KbApi.createMyApiKey(nm, sc, ip, days.trim().toIntOrNull())
                                rows = KbApi.myApiKeys().objects()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                err = e.message ?: "创建失败"
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("创建", fontWeight = FontWeight.SemiBold) }
                } else {
                    TextButton(onClick = { creating = false; newKey = "" }) { Text("完成") }
                }
            } else {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (creating && newKey.isBlank()) {
                TextButton(enabled = !busy, onClick = { creating = false }) { Text("返回") }
            }
        },
    )
}

/** 注销账号（N180）：密码二次确认 → DELETE /api/auth/me → 清离线缓存并退出到登录页 */
@Composable
private fun DeleteAccountDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pwd by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("注销账号", color = KbRed) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "注销后你的账号与关联的个人数据将被永久删除，且无法恢复。请输入登录密码确认。\n企业组织架构成员、部门负责人或团队空间所有者不能自助注销，请联系管理员处理。",
                    fontSize = 13.sp, color = KbTextDim, lineHeight = 20.sp,
                )
                OutlinedTextField(
                    value = pwd, onValueChange = { pwd = it }, singleLine = true,
                    label = { Text("登录密码", fontSize = 12.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (err.isNotBlank()) Text(err, fontSize = 12.sp, color = KbRed)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                if (pwd.isBlank()) { err = "请输入登录密码"; return@TextButton }
                busy = true
                err = ""
                scope.launch {
                    try {
                        KbApi.deleteAccount(pwd)
                        runCatching { OfflineCache.clearDocContents(ctx) }
                        TokenStore.set(null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        err = e.message ?: "注销失败"
                    } finally {
                        busy = false
                    }
                }
            }) { Text(if (busy) "注销中…" else "确认注销", color = KbRed, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
        },
    )
}
