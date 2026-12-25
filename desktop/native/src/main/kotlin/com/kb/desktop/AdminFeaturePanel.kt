package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * 功能开关（核心维护，2026-12-02）。
 *
 * `GET /api/admin/features` → 功能清单；`PUT /api/admin/features/{key}`
 * `{enabled, closeMode(HIDDEN|MAINTENANCE), maintenanceMsg, expectedRestoreAt, adminPage}`。
 * 权限：SITE_FEATURE_MANAGE 或 CORE_MAINTAIN。
 *
 * 关闭时两种行为（与 Web 一致）：
 *  - HIDDEN：入口隐藏，直接访问跳「敬请期待」；
 *  - MAINTENANCE：保留入口，展示「维护中」+ 维护公告 + 预计恢复时间。
 */
private val GROUP_LABELS = mapOf(
    "core" to "核心功能",
    "learning" to "培训与考核",
    "collaboration" to "协作",
    "ai" to "AI 能力",
)

// 与 Web 保持一致的展示顺序（其余 groupKey 排在后面）
private val GROUP_ORDER = listOf("core", "learning", "collaboration", "ai")

@Composable
internal fun FeaturesTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var items by remember { mutableStateOf<List<ApiClient.FeatureFlagItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var busyKey by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ApiClient.FeatureFlagItem?>(null) }
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") } // all | on | off

    LaunchedEffect(session.server, session.token, tick) {
        loading = true
        err = null
        try {
            items = api.adminFeatures(session.token)
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    fun quickToggle(f: ApiClient.FeatureFlagItem, enabled: Boolean) {
        if (busyKey != null) return
        busyKey = f.featureKey
        note = ""
        scope.launch {
            try {
                api.adminUpdateFeature(
                    session.token, f.featureKey, enabled,
                    f.closeMode, f.maintenanceMsg, f.expectedRestoreAt, f.adminPage,
                )
                note = "已${if (enabled) "开启" else "关闭"}「${f.label.ifBlank { f.featureKey }}」"
                tick++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "操作失败：" + (e.message ?: "未知错误")
            } finally {
                busyKey = null
            }
        }
    }

    val enabledCount = remember(items) { items.count { it.enabled } }
    val filtered = remember(items, q, filter) {
        val kw = q.trim()
        items.filter { f ->
            val okState = when (filter) {
                "on" -> f.enabled
                "off" -> !f.enabled
                else -> true
            }
            val okKw = kw.isEmpty() ||
                f.label.contains(kw, ignoreCase = true) ||
                f.featureKey.contains(kw, ignoreCase = true) ||
                f.description.contains(kw, ignoreCase = true)
            okState && okKw
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            "功能开关",
            if (items.isEmpty()) "关闭后可按「隐藏入口」或「维护中」两种方式对用户生效"
            else "共 ${items.size} 项 · 已开启 $enabledCount 项 · 已关闭 ${items.size - enabledCount} 项",
            onRefresh = { tick++ },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchBox(q, { q = it }, Modifier.width(240.dp), "搜索功能名 / 标识")
            SortChip("全部 (${items.size})", filter == "all") { filter = "all" }
            SortChip("已开启 ($enabledCount)", filter == "on") { filter = "on" }
            SortChip("已关闭 (${items.size - enabledCount})", filter == "off") { filter = "off" }
            Spacer(Modifier.weight(1f))
            if (note.isNotEmpty()) {
                val ok = note.startsWith("已")
                AdminChip(
                    note,
                    if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2),
                    if (ok) Color(0xFF15803D) else AdminErrRed,
                )
            }
        }
        HorizontalDivider(color = KbBorder)
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { tick++ })
            items.isEmpty() -> AdminHint("没有功能开关数据")
            filtered.isEmpty() -> AdminHint("没有匹配的功能开关")
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 940.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val grouped = filtered.groupBy { it.groupKey }
                    val order = GROUP_ORDER
                    (order.filter { grouped.containsKey(it) } + grouped.keys.filter { it !in order }).forEach { g ->
                        val list = grouped[g].orEmpty()
                        if (list.isEmpty()) return@forEach
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(AdminRailBg)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    GROUP_LABELS[g] ?: g,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = KbTextMain,
                                )
                                Spacer(Modifier.width(8.dp))
                                AdminChip("${list.count { it.enabled }} / ${list.size} 已开", KbPrimary.copy(alpha = 0.09f), KbPrimary)
                            }
                            HorizontalDivider(color = KbBorder)
                            list.forEachIndexed { idx, f ->
                                if (idx > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.65f))
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                f.label.ifBlank { f.featureKey },
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (f.enabled) KbTextMain else KbTextSub,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            AdminChip(f.featureKey, Color(0xFFF1F5F9), KbTextSub)
                                            if (!f.enabled) {
                                                Spacer(Modifier.width(6.dp))
                                                if (f.closeMode == "MAINTENANCE") {
                                                    AdminChip("维护中", Color(0xFFFFFBEB), Color(0xFFB45309))
                                                } else {
                                                    AdminChip("已隐藏", Color(0xFFF3F4F6), KbTextSub)
                                                }
                                            }
                                        }
                                        if (f.description.isNotBlank()) {
                                            Spacer(Modifier.height(3.dp))
                                            Text(f.description, fontSize = 11.sp, color = KbTextSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    AdminButton("维护设置") { editing = f }
                                    Spacer(Modifier.width(10.dp))
                                    Switch(
                                        checked = f.enabled,
                                        enabled = busyKey != f.featureKey,
                                        onCheckedChange = { quickToggle(f, it) },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    val cur = editing
    if (cur != null) {
        FeatureEditDialog(
            session = session,
            api = api,
            flag = cur,
            onClose = { editing = null },
            onSaved = { editing = null; tick++ },
        )
    }
}

@Composable
private fun FeatureEditDialog(
    session: Session,
    api: ApiClient,
    flag: ApiClient.FeatureFlagItem,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var enabled by remember(flag.featureKey) { mutableStateOf(flag.enabled) }
    var closeMode by remember(flag.featureKey) { mutableStateOf(if (flag.closeMode.isBlank()) "HIDDEN" else flag.closeMode) }
    var msg by remember(flag.featureKey) { mutableStateOf(flag.maintenanceMsg) }
    // 后端返回可能带秒/毫秒；输入框只保留到分钟（与 Web 的 value-format YYYY-MM-DDTHH:mm 一致）
    var restoreAt by remember(flag.featureKey) {
        mutableStateOf(flag.expectedRestoreAt.take(16).replace(' ', 'T'))
    }
    var adminPage by remember(flag.featureKey) { mutableStateOf(flag.adminPage) }
    var saving by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    fun save() {
        if (saving) return
        saving = true
        note = ""
        scope.launch {
            try {
                api.adminUpdateFeature(session.token, flag.featureKey, enabled, closeMode, msg.trim(), restoreAt.trim(), adminPage.trim())
                onSaved()
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存失败：" + (e.message ?: "未知错误")
            } finally {
                saving = false
            }
        }
    }

    KbDialog(
        onDismissRequest = onClose,
        title = { Text("维护设置 · ${flag.label.ifBlank { flag.featureKey }}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.width(480.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("开放状态", fontSize = 12.sp, color = KbTextMain)
                    Spacer(Modifier.width(10.dp))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                    Spacer(Modifier.width(8.dp))
                    Text(if (enabled) "开启" else "关闭", fontSize = 11.sp, color = KbTextSub)
                }
                if (!enabled) {
                    Spacer(Modifier.height(10.dp))
                    Text("关闭时行为", fontSize = 11.sp, color = KbTextSub)
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SortChip("隐藏入口", closeMode == "HIDDEN") { closeMode = "HIDDEN" }
                        SortChip("维护中界面", closeMode == "MAINTENANCE") { closeMode = "MAINTENANCE" }
                    }
                    Text(
                        if (closeMode == "HIDDEN") "直接访问跳「敬请期待」。" else "保留入口，展示维护公告与预计恢复时间。",
                        fontSize = 10.5.sp, color = KbTextSub,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = msg,
                        onValueChange = { if (it.length <= 255) msg = it },
                        label = { Text("维护公告（展示给用户，≤255 字）", fontSize = 11.sp) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = restoreAt,
                        onValueChange = { restoreAt = it },
                        label = { Text("预计恢复时间", fontSize = 11.sp) },
                        placeholder = { Text("2026-12-02T18:00（留空则不展示）", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = adminPage,
                        onValueChange = { adminPage = it },
                        label = { Text("维护页跳转的后台页（可选，如 /admin/ai-models）", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (note.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(note, fontSize = 11.5.sp, color = AdminErrRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }, enabled = !saving, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(if (saving) "保存中…" else "保存", fontSize = 12.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("取消", fontSize = 12.sp)
            }
        },
    )
}