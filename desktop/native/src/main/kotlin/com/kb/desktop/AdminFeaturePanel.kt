package com.kb.desktop

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

    Column(Modifier.fillMaxSize()) {
        AdminHeader("功能开关", "关闭后可按「隐藏入口」或「维护中」两种方式对用户生效", onRefresh = { tick++ })
        if (note.isNotEmpty()) {
            Text(
                note,
                fontSize = 11.5.sp,
                color = if (note.startsWith("已")) KbPrimary else AdminErrRed,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
            )
        }
        when {
            loading -> Box(Modifier.fillMaxWidth()) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { tick++ })
            items.isEmpty() -> AdminHint("没有功能开关数据")
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
            ) {
                val grouped = items.groupBy { it.groupKey }
                val order = GROUP_ORDER
                (order.filter { grouped.containsKey(it) } + grouped.keys.filter { it !in order }).forEach { g ->
                    val list = grouped[g].orEmpty()
                    if (list.isEmpty()) return@forEach
                    Text(
                        GROUP_LABELS[g] ?: g,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = KbAccent,
                        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                    )
                    list.forEachIndexed { idx, f ->
                        if (idx > 0) HorizontalDivider(color = KbBorder)
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        f.label.ifBlank { f.featureKey },
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = KbTextMain,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(f.featureKey, fontSize = 9.5.sp, color = KbTextSub)
                                    if (!f.enabled && f.closeMode == "MAINTENANCE") {
                                        Spacer(Modifier.width(6.dp))
                                        KbTag("维护中", KbTone.Warning)
                                    }
                                }
                                if (f.description.isNotBlank()) {
                                    Text(f.description, fontSize = 10.5.sp, color = KbTextSub, maxLines = 2)
                                }
                            }
                            TextButton(
                                onClick = { editing = f },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) { Text("维护设置", fontSize = 11.sp) }
                            Spacer(Modifier.width(4.dp))
                            Switch(
                                checked = f.enabled,
                                enabled = busyKey != f.featureKey,
                                onCheckedChange = { quickToggle(f, it) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(20.dp))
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