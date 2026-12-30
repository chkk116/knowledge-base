package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

/**
 * 站点设置（原生，2026-11-29）
 *
 * 背景：桌面管理台原先 15 个页签全是「日常运维轻操作」，重配置（外观/水印/登录二维码…）
 * 一律让用户回 Web 后台。App 端早就用「动态表单」把这类页面原生化（`SiteSettingsScreen`），
 * 这里沿用同一套设计，两端与网页端读写**同一份 KV 数据**，不会出现一边改了另一边看不到。
 *
 * 为什么能动态渲染：这些配置在后端是一段**扁平 JSON**，`GET/PUT /api/admin/settings/{key}`
 * 只在外面包一层 `{value:"<json>"}`。字段类型决定控件：
 * - 布尔 → 开关；数字 → 数字输入框；字符串 → 单行/多行文本；
 * - 数组/对象 → 只读展示（页脚 items 这类嵌套结构用通用表单改必坏，保存时原样带回）。
 */
private data class SettingEntry(val key: String, val title: String, val desc: String)

private val SETTING_ENTRIES = listOf(
    SettingEntry("site_info", "站点信息", "备案号 / 页脚 / 自定义链接"),
    SettingEntry("watermark", "屏幕水印", "全局水印文字（内部资料提示）"),
    SettingEntry("appearance", "站点外观", "主色 / 主题等站点级外观"),
    SettingEntry("login_qrcodes", "登录页二维码", "登录页左下角二维码区（items 列表在网页端编辑）"),
    SettingEntry("auth_policy", "注册策略", "是否允许登录页自助注册（默认关闭）"),
    SettingEntry("ai_cost_guard", "AI 费用守护", "图片 / 文本阈值，超限走本地"),
)

/** 名字像长文本的字段一律给多行框（与 App 端判定一致，避免长文案挤在单行里看不见） */
private val LONG_TEXT_KEYS = setOf("text", "content", "copyright", "desc", "notice")

private enum class FieldKind { Bool, Number, Text, LongText, Readonly }

private class SettingField(val name: String, val kind: FieldKind, initial: String) {
    var value by mutableStateOf(initial)
}

@Composable
internal fun SiteSettingsTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    var pickedKey by remember { mutableStateOf(SETTING_ENTRIES.first().key) }
    val entry = SETTING_ENTRIES.firstOrNull { it.key == pickedKey } ?: SETTING_ENTRIES.first()

    Row(Modifier.fillMaxSize().background(KbBg)) {
        Column(Modifier.width(204.dp).fillMaxHeight().background(AdminRailBg)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    "站点设置",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KbTextMain,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "与网页端后台共用同一份配置",
                    fontSize = 10.5.sp,
                    color = KbTextSub,
                )
            }
            HorizontalDivider(color = KbBorder)
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                SETTING_ENTRIES.forEach { e ->
                    val sel = e.key == pickedKey
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    val rowBg = when {
                        sel -> KbPrimary.copy(alpha = 0.09f)
                        hovered -> Color(0xFFF1F5F9)
                        else -> Color.Transparent
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(rowBg)
                            .hoverable(interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { pickedKey = e.key }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(2.5.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (sel) KbPrimary else Color.Transparent)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                e.title,
                                fontSize = 12.5.sp,
                                color = if (sel) KbPrimary else KbTextMain,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                e.desc,
                                fontSize = 10.5.sp,
                                color = KbTextSub,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(KbBorder))
        Box(Modifier.weight(1f).fillMaxHeight().background(KbBg)) {
            SettingForm(session, api, entry)
        }
    }
}

@Composable
private fun SettingForm(session: Session, api: ApiClient, entry: SettingEntry) {
    val scope = rememberCoroutineScope()
    var loading by remember(entry.key) { mutableStateOf(true) }
    var err by remember(entry.key) { mutableStateOf<String?>(null) }
    var tick by remember(entry.key) { mutableStateOf(0) }
    var saving by remember(entry.key) { mutableStateOf(false) }
    var note by remember(entry.key) { mutableStateOf("") }
    val fields = remember(entry.key) { mutableStateListOf<SettingField>() }
    // 数组/对象原值：保存时原样带回，否则「读出来能看、一保存就被抹平」
    val readonly = remember(entry.key) { mutableMapOf<String, JsonElement>() }

    LaunchedEffect(session.server, session.token, entry.key, tick) {
        loading = true
        err = null
        note = ""
        try {
            val raw = api.adminSettingRaw(session.token, entry.key)
            val seededRaw = if (raw.isBlank() && entry.key == "auth_policy") """{"allowRegister":false}""" else raw
            val obj = if (seededRaw.isBlank()) JsonObject(emptyMap())
            else runCatching { Json.parseToJsonElement(seededRaw).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
            fields.clear()
            readonly.clear()
            obj.forEach { (name, v) ->
                val p = v as? JsonPrimitive
                when {
                    // JsonNull 也是 JsonPrimitive（content="null"）：当成普通文本会把 null 写成字符串 "null"，
                    // 字段类型就变了；一律按只读原样带回。
                    v is kotlinx.serialization.json.JsonNull || p == null -> {
                        readonly[name] = v
                        fields.add(SettingField(name, FieldKind.Readonly, v.toString()))
                    }
                    p.isString -> {
                        val s = p.content
                        val long = s.length > 40 || name in LONG_TEXT_KEYS
                        fields.add(SettingField(name, if (long) FieldKind.LongText else FieldKind.Text, s))
                    }
                    p.booleanOrNull != null ->
                        fields.add(SettingField(name, FieldKind.Bool, if (p.booleanOrNull == true) "1" else "0"))
                    p.doubleOrNull != null -> fields.add(SettingField(name, FieldKind.Number, p.content))
                    else -> fields.add(SettingField(name, FieldKind.Text, p.content))
                }
            }
            if (fields.isEmpty()) err = "这个配置还没有内容，先在网页端后台初始化一次"
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce   // 快速刷新会取消上一次读取，那不是「读取失败」
        } catch (e: Exception) {
            err = e.message ?: "读取失败"
        } finally {
            loading = false
        }
    }

    fun save() {
        if (saving) return
        if (fields.isEmpty()) { note = "没有可保存的内容"; return }
        // 数字框被清空或写成 1,5 这类，原来是直接当 0 存下去（不报错还会显示「已保存」）：
        // 费用阈值被悄悄改成 0 比报错危险得多，这里先校验、不合法就不提交。
        val badNumber = fields.firstOrNull {
            it.kind == FieldKind.Number && it.value.trim().toDoubleOrNull() == null
        }
        if (badNumber != null) { note = "「${badNumber.name}」不是有效数字，未保存"; return }
        // payload 在主线程同步生成：保存期间点刷新会 clear fields，
        // 协程恢复后再按活集合序列化就只剩 {}，等于把整份配置清空。
        val payload = buildString {
            append('{')
            fields.forEachIndexed { i, f ->
                if (i > 0) append(',')
                append(JsonPrimitive(f.name).toString()).append(':')
                when (f.kind) {
                    FieldKind.Bool -> append(if (f.value == "1") "true" else "false")
                    FieldKind.Number -> {
                        val d = f.value.trim().toDouble()
                        // 整数别写成 1.0：后端部分字段是 Integer，1.0 反序列化会失败
                        append(if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString())
                    }
                    FieldKind.Readonly -> append(readonly[f.name]?.toString() ?: "null")
                    else -> append(JsonPrimitive(f.value).toString())
                }
            }
            append('}')
        }
        saving = true
        note = ""
        scope.launch {
            try {
                api.adminSaveSetting(session.token, entry.key, payload)
                note = "已保存，全站生效"
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce   // 切页/刷新导致的取消不能报成「保存失败」
            } catch (e: Exception) {
                note = "保存失败：" + (e.message ?: "未知错误")
            } finally {
                saving = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(entry.title, entry.desc, onRefresh = { tick++ })
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 6) }
            err != null -> AdminError(err ?: "", { tick++ })
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 860.dp),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        fields.forEachIndexed { i, f ->
                            if (i > 0) HorizontalDivider(color = KbBorder.copy(alpha = 0.7f))
                            FieldRow(f)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (note.isNotEmpty()) {
                        val ok = note.startsWith("已保存")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                                .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                note,
                                fontSize = 12.sp,
                                color = if (ok) Color(0xFF15803D) else AdminErrRed,
                            )
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AdminButton(if (saving) "保存中…" else "保存配置", primary = true, enabled = !saving) { save() }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "字段名由后端配置决定；数组 / 对象结构请在网页端后台编辑。",
                            fontSize = 11.sp,
                            color = KbTextSub,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun FieldRow(f: SettingField) {
    when (f.kind) {
        FieldKind.Bool -> Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(f.name, fontSize = 12.5.sp, color = KbTextMain, modifier = Modifier.weight(1f))
            Switch(checked = f.value == "1", onCheckedChange = { f.value = if (it) "1" else "0" })
        }
        FieldKind.Readonly -> Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                Spacer(Modifier.width(8.dp))
                AdminChip("只读结构 · 请在网页端编辑", Color(0xFFF1F5F9), KbTextSub)
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(AdminRailBg)
                    .border(1.dp, KbBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(f.value, fontSize = 11.sp, color = KbTextSub, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        else -> OutlinedTextField(
            value = f.value,
            onValueChange = { f.value = it },
            label = { Text(f.name, fontSize = 11.5.sp) },
            singleLine = f.kind != FieldKind.LongText,
            minLines = if (f.kind == FieldKind.LongText) 3 else 1,
            shape = RoundedCornerShape(10.dp),
            textStyle = TextStyle(fontSize = 12.5.sp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
    }
}