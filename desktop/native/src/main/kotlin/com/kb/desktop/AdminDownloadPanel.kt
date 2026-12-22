package com.kb.desktop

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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 客户端下载中心（系统设置 → 客户端下载，2026-12-02）。
 *
 * 控制网站页脚「客户端下载」入口与 `/download` 下载页：
 *   - 总开关 enabled：关掉后页脚入口与下载页一起隐藏；
 *   - 分平台 app / desktop：单独隐藏 Android / Windows 卡片；
 *   - title / desc：下载页顶部文案。
 * 读：`GET /api/public/download-config`（免登录，未配置默认全开启）；写：`PUT /api/admin/settings/download_center`。
 *
 * **版本信息不在这里填**：由各版本通道 `app_version_desktop` / `app_version_native` 决定，
 * 本页只读展示（`GET /api/public/app-version?channel=desktop|native`）。安装包由发版流程上传到服务器，
 * 后台无上传接口（与 Web 后台一致）。
 */
@Composable
internal fun DownloadTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(true) }
    var showApp by remember { mutableStateOf(true) }
    var showDesktop by remember { mutableStateOf(true) }
    var title by remember { mutableStateOf("客户端下载") }
    var desc by remember { mutableStateOf("下载知识库客户端，随时随地使用") }
    var desktopVer by remember { mutableStateOf<AppVersionInfo?>(null) }
    var androidVer by remember { mutableStateOf<AppVersionInfo?>(null) }
    var saving by remember { mutableStateOf(false) }
    var toggling by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    // 上一次落库的文案（title to desc）：用来判断「改了没」以及防抖保存时不重复提交
    var baseline by remember { mutableStateOf("" to "") }

    LaunchedEffect(session.server, session.token, reload) {
        loading = true
        err = null
        try {
            val (c, dVer, aVer) = coroutineScope {
                val cfgDef = async { api.downloadCenterConfig() }
                val deskDef = async { runCatching { api.appVersion("desktop") }.getOrNull() }
                val andDef = async { runCatching { api.appVersion("native") }.getOrNull() }
                Triple(cfgDef.await(), deskDef.await(), andDef.await())
            }
            enabled = c.enabled; showApp = c.app; showDesktop = c.desktop
            title = c.title; desc = c.desc; loaded = true
            baseline = c.title.trim() to c.desc.trim()
            desktopVer = dVer
            androidVer = aVer
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载下载配置失败"
        } finally {
            loading = false
        }
    }

    // 文案防抖自动保存（1.2s）：面板切走后就没有「保存」按钮可点了，之前改完直接离开会静默丢失。
    // 这里和开关「拨动即存」统一成同一个模型，用户不用再记「哪些字段要按保存」。
    LaunchedEffect(title, desc, loaded) {
        if (!loaded) return@LaunchedEffect
        val cur = title.trim() to desc.trim()
        if (cur == baseline) return@LaunchedEffect
        kotlinx.coroutines.delay(1200)
        // 这 1.2s 里可能已经点过「保存配置」或拨过开关（它们成功后会把 baseline 更新成同一份内容）：
        // 内容一致就不必再 PUT 一次，也免得把「已保存，全站生效」的提示改成「已自动保存」
        val latest = title.trim() to desc.trim()
        if (latest == baseline) return@LaunchedEffect
        // 保存/拨开关进行中要等它结束，不能直接放弃：放弃了没有别的东西会再触发，改动就静默滞留了
        while (saving || toggling) kotlinx.coroutines.delay(120)
        saving = true
        try {
            // 这里不能用 snapshot()：它是本 composable 后面才声明的局部函数，前面引用不到
            api.adminSaveDownloadCenter(
                session.token,
                ApiClient.DownloadCenterConfig(enabled, showApp, showDesktop, title.trim(), desc.trim())
            )
            baseline = latest
            note = "已自动保存"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e   // 结构化并发：取消不是失败，别写成「自动保存失败」
        } catch (e: Exception) {
            note = "自动保存失败：" + (e.message ?: "请检查网络")
        } finally {
            saving = false
        }
    }

    fun snapshot() = ApiClient.DownloadCenterConfig(enabled, showApp, showDesktop, title.trim(), desc.trim())

    fun saveAll() {
        if (!loaded) { note = "配置还在加载，请稍后再保存"; return }
        if (saving || toggling) return
        saving = true
        note = ""
        scope.launch {
            try {
                api.adminSaveDownloadCenter(session.token, snapshot())
                baseline = title.trim() to desc.trim()
                note = "已保存，全站生效"
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存失败：" + (e.message ?: "请检查网络")
            } finally {
                saving = false
            }
        }
    }

    fun toggleEnabled(v: Boolean) {
        enabled = v
        if (!loaded) {
            enabled = !v
            note = "配置还在加载，请稍后再切换"
            return
        }
        if (saving || toggling) { enabled = !v; return }
        toggling = true
        note = ""
        scope.launch {
            try {
                api.adminSaveDownloadCenter(session.token, snapshot())
                note = if (v) "已开启下载中心，全站生效" else "已关闭下载中心，页脚入口与下载页已隐藏"
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                enabled = !v
                note = "保存失败：" + (e.message ?: "请检查网络")
            } finally {
                toggling = false
            }
        }
    }

    fun openDownloadPage() {
        val url = session.server.trimEnd('/') + "/download"
        val ok = runCatching {
            java.awt.Desktop.getDesktop().browse(java.net.URI(url))
            true
        }.getOrDefault(false)
        note = if (ok) "已在浏览器打开 $url" else "无法自动打开浏览器，请手动访问 $url"
    }

    fun verText(v: AppVersionInfo?): String {
        if (v == null || v.versionCode == 0) return "未发布"
        val base = "v${v.versionName}（Build ${v.versionCode}）"
        return if (v.url.isBlank()) "$base · 无安装包地址" else base
    }

    val cardShape = RoundedCornerShape(12.dp)

    Column(Modifier.fillMaxSize().background(KbBg)) {
        // 滚动位置必须挂在这里，不能放进 else 分支：每次保存/刷新都会 loading=true 让内容离开组合，
        // 状态一销毁，数据回来就跳回页面顶部
        val scroll = rememberScrollState()
        AdminHeader(
            title = "客户端下载",
            subtitle = "控制页脚入口与 /download 下载页；版本与安装包由各版本通道决定，本页只读展示",
            onRefresh = { reload++ },
            actions = {
                AdminButton("打开下载页") { openDownloadPage() }
            },
        )
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { reload++ })
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 880.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (note.isNotEmpty()) {
                        val ok = note.startsWith("已")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                                .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(note, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
                        }
                    }

                    // 总开关
                    DlCard("总开关", cardShape) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启用下载中心", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = KbTextMain, modifier = Modifier.width(110.dp))
                            Switch(checked = enabled, enabled = loaded && !saving && !toggling, onCheckedChange = { toggleEnabled(it) })
                            Spacer(Modifier.width(10.dp))
                            AdminChip(
                                if (enabled) "全站开放" else "已隐藏",
                                if (enabled) Color(0xFFF0FDF4) else Color(0xFFF1F5F9),
                                if (enabled) Color(0xFF15803D) else KbTextSub,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("开关拨动即保存，关闭后隐藏页脚入口与 /download", fontSize = 11.sp, color = KbTextSub)
                        }
                    }

                    // 展示平台与文案
                    DlCard("展示平台与文案", cardShape) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Android App", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(110.dp))
                            Switch(checked = showApp, onCheckedChange = { showApp = it })
                            Spacer(Modifier.width(10.dp))
                            Text("关闭后下载页不显示 Android 卡片（不影响已安装用户）", fontSize = 11.sp, color = KbTextSub)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Windows 桌面端", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(110.dp))
                            Switch(checked = showDesktop, onCheckedChange = { showDesktop = it })
                            Spacer(Modifier.width(10.dp))
                            Text("关闭后下载页不显示桌面端卡片", fontSize = 11.sp, color = KbTextSub)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("下载页标题", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(110.dp))
                            OutlinedTextField(
                                value = title,
                                onValueChange = { if (it.length <= 30) title = it },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                supportingText = { Text("${title.length}/30", fontSize = 10.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Text("下载页说明", fontSize = 12.sp, color = KbTextMain, modifier = Modifier.width(110.dp).padding(top = 14.dp))
                            OutlinedTextField(
                                value = desc,
                                onValueChange = { if (it.length <= 120) desc = it },
                                minLines = 2,
                                shape = RoundedCornerShape(10.dp),
                                supportingText = { Text("${desc.length}/120", fontSize = 10.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AdminButton(if (saving) "保存中…" else "保存配置", primary = true, enabled = !saving && !toggling) { saveAll() }
                            TextButton(
                                onClick = { reload++ },
                                // 保存/拨开关进行中不能重读：会和请求交错，回来的是改之前的状态
                                enabled = !saving && !toggling,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                            ) {
                                Text("重新读取", fontSize = 12.sp)
                            }
                        }
                    }

                    // 当前版本（只读）
                    DlCard("当前版本（只读）", cardShape) {
                        VersionRow("Windows 桌面端", verText(desktopVer), desktopVer?.url?.isNotBlank() == true)
                        HorizontalDivider(color = KbBorder.copy(alpha = 0.65f), modifier = Modifier.padding(vertical = 8.dp))
                        VersionRow("Android App", verText(androidVer), androidVer?.url?.isNotBlank() == true)
                        Spacer(Modifier.height(10.dp))
                        Text("发新版请在对应版本通道（app_version_desktop / app_version_native）更新 versionCode / url / checksum，本页刷新即可看到。", fontSize = 11.sp, color = KbTextSub)
                    }

                    // 预览
                    DlCard("在线预览", cardShape) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AdminButton("在浏览器打开下载页", enabled = true) { openDownloadPage() }
                            Text(session.server.trimEnd('/') + "/download", fontSize = 11.5.sp, color = KbTextSub)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun DlCard(title: String, shape: androidx.compose.ui.graphics.Shape, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color.White).border(1.dp, KbBorder, shape).padding(16.dp),
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun VersionRow(label: String, value: String, hasUrl: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = KbTextSub, modifier = Modifier.width(120.dp))
        Text(value, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = if (hasUrl) KbTextMain else KbTextSub, modifier = Modifier.weight(1f))
        AdminChip(
            if (hasUrl) "已就绪" else "未发布",
            if (hasUrl) Color(0xFFF0FDF4) else Color(0xFFF1F5F9),
            if (hasUrl) Color(0xFF15803D) else KbTextSub,
        )
    }
}