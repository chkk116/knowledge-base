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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * 场景模板（系统设置 → 场景模板，2026-12-02）。
 *
 * 纯 KV：`GET/PUT /api/admin/settings/scenario_pack`，value 是内层 JSON 字符串，
 * 结构 `{key, name, terms:{功能域:叫法}, quickPrompts:[...], defaultSpaceId:int|null}`。
 * 写权限 CORE_MAINTAIN。与 Web `store/scenario.js` + `utils/scenarioPacks.js` 同口径：
 * 只改「叫法」，不动数据结构；未配置 / 选通用 → 全部回落默认文案。
 */
private const val SCENE_MAX_PROMPTS = 6
private const val SCENE_MAX_TERM_LEN = 20

private data class SceneDef(
    val key: String,
    val name: String,
    val desc: String,
    val points: List<String>,
    val terms: Map<String, String>,
    val prompts: List<String>,
)

private val SCENE_DEFS = listOf(
    SceneDef(
        "general", "通用知识库",
        "默认形态：文档沉淀、AI 问答、考试练习、学习计划，适合大多数团队",
        listOf("全部默认叫法", "无行业倾向"), emptyMap(), emptyList(),
    ),
    SceneDef(
        "hospital", "医院科室制度学习",
        "制度文件沉淀 + 制度问答 + 日常练习 + 定期考核，贴合科室学习闭环",
        listOf("菜单改为「制度/考核」叫法", "AI 助手按制度口径回答"),
        mapOf(
            "write" to "撰写制度", "myPosts" to "我的制度", "recycle" to "制度回收站",
            "subscriptions" to "制度订阅", "favorites" to "常用制度", "history" to "查阅记录",
            "badges" to "学习勋章", "files" to "附件资料", "ranking" to "学习排行",
            "aiChat" to "制度助手", "courses" to "科室培训", "exams" to "制度考核",
            "practice" to "日常练习", "docShares" to "科室制度库", "allDocs" to "全部制度",
        ),
        listOf("「三查七对」的具体要求是什么？", "汇总本月新修订制度的要点", "根据最新制度出 5 道考核题"),
    ),
    SceneDef(
        "school", "学校教研组",
        "教案与教研资料共享、课后练习、单元测验，服务教研组协作",
        listOf("菜单改为「教案/测验」叫法", "适合教研组协作场景"),
        mapOf(
            "write" to "撰写教案", "myPosts" to "我的教案", "favorites" to "常用资源",
            "history" to "查阅记录", "aiChat" to "教研助手", "courses" to "教研活动",
            "exams" to "在线测验", "practice" to "课后练习", "docShares" to "教研资源库",
            "allDocs" to "全部资源",
        ),
        listOf("按新课标帮我出一份单元测验", "这学期教研活动的重点有哪些？", "帮我整理一份听课评课要点"),
    ),
    SceneDef(
        "enterprise", "企业合规培训",
        "合规制度库 + 新员工学习路径 + 合规考试，服务内控与审计要求",
        listOf("菜单改为「合规/考试」叫法", "培训记录可留档"),
        mapOf(
            "write" to "撰写合规文件", "myPosts" to "我的文件", "favorites" to "常用制度",
            "history" to "查阅记录", "aiChat" to "合规助手", "courses" to "合规培训",
            "exams" to "合规考试", "practice" to "日常练习", "docShares" to "合规制度库",
            "allDocs" to "全部制度",
        ),
        listOf("新员工入职需要学习哪些合规制度？", "数据安全相关的红线条款有哪些？", "根据合规手册出 10 道考试题"),
    ),
)

private val scenePrettyJson = Json { prettyPrint = true; encodeDefaults = true }

private fun sceneDefOf(key: String?): SceneDef = SCENE_DEFS.firstOrNull { it.key == key } ?: SCENE_DEFS.first()

/** 把任意 JsonObject 收敛成合法 terms：只保留非空字符串值，超长截断（对齐 Web normalizePack）。 */
private fun cleanTerms(obj: JsonObject?): JsonObject {
    if (obj == null) return buildJsonObject { }
    return buildJsonObject {
        for ((k, v) in obj) {
            val raw = when (v) {
                is JsonPrimitive -> v.content
                else -> continue
            }.trim()
            if (raw.isNotEmpty()) put(k, JsonPrimitive(raw.take(SCENE_MAX_TERM_LEN)))
        }
    }
}

@Composable
internal fun ScenePackTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var selKey by remember { mutableStateOf("general") }
    var termsText by remember { mutableStateOf("{}") }
    var promptsText by remember { mutableStateOf("") }
    var spaceId by remember { mutableStateOf<Long?>(null) }
    var spaceOptions by remember { mutableStateOf<List<ApiClient.TeamSpaceOption>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }

    val termsValid = remember(termsText) {
        runCatching { Json.parseToJsonElement(termsText) is JsonObject }.getOrDefault(false)
    }

    suspend fun doLoad(a: ApiClient) {
        loading = true
        err = null
        try {
            val (raw, spaces) = coroutineScope {
                val rawDef = async { a.adminSettingRaw(session.token, "scenario_pack") }
                val spDef = async { a.adminTeamSpaces(session.token) }
                rawDef.await() to spDef.await()
            }
            if (raw.isBlank()) {
                selKey = "general"; termsText = "{}"; promptsText = ""; spaceId = null
            } else {
                val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                if (obj == null) {
                    // 原文解析不出来就别拿默认值顶上：管理员随手一保存，坏掉但有内容的配置就被
                    // 「general + {}」覆盖了。明确报错，让他先去修原文
                    err = "场景包配置不是合法 JSON，本次未加载（保存会覆盖原文，请先修正）"
                    return
                }
                selKey = sceneDefOf(obj["key"]?.let { (it as? JsonPrimitive)?.content }).key
                termsText = scenePrettyJson.encodeToString(
                    JsonElement.serializer(),
                    cleanTerms(obj["terms"] as? JsonObject),
                )
                val arr = obj["quickPrompts"] as? JsonArray
                promptsText = arr.orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
                    .filter { it.isNotBlank() }.take(SCENE_MAX_PROMPTS).joinToString("\n")
                spaceId = (obj["defaultSpaceId"] as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it > 0 }
            }
            spaceOptions = spaces
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(session.server, session.token, reload) { doLoad(api) }

    fun choose(key: String) {
        if (key == selKey) return
        selKey = key
        val def = sceneDefOf(key)
        termsText = if (def.terms.isEmpty()) "{}"
        else scenePrettyJson.encodeToString(JsonElement.serializer(), cleanTerms(buildJsonObject {
            def.terms.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
        }))
        promptsText = def.prompts.joinToString("\n")
    }

    fun save() {
        if (!termsValid) { note = "术语 JSON 格式不合法，请修正后再保存"; return }
        if (saving) return
        saving = true
        note = ""
        scope.launch {
            try {
                val termsObj = Json.parseToJsonElement(termsText) as JsonObject
                val clean = cleanTerms(termsObj)
                val prompts = promptsText.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(SCENE_MAX_PROMPTS)
                val pack = buildJsonObject {
                    put("key", JsonPrimitive(selKey))
                    put("name", JsonPrimitive(sceneDefOf(selKey).name))
                    put("terms", clean)
                    put("quickPrompts", buildJsonArray { prompts.forEach { add(JsonPrimitive(it)) } })
                    if (spaceId != null) put("defaultSpaceId", JsonPrimitive(spaceId!!)) else put("defaultSpaceId", JsonNull)
                }
                api.adminSaveSetting(session.token, "scenario_pack", pack.toString())
                note = "已保存，全站术语即刻生效"
                reload++
            } catch (e: Exception) {
                e.rethrowCancel()
                note = "保存失败：" + (e.message ?: "请检查网络")
            } finally {
                saving = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader("场景模板", "按部署场景选择模板，侧栏菜单等高频入口的叫法随之切换（只改叫法、不动数据）", onRefresh = { reload++ })
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { reload++ })
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(Modifier.fillMaxWidth().widthIn(max = 920.dp)) {
                    if (note.isNotEmpty()) {
                        val ok = note.startsWith("已")
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                                .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(note, fontSize = 12.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
                        }
                    }

                    SceneSection("选择模板") {
                        val rows = SCENE_DEFS.chunked(2)
                        rows.forEach { pair ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { def ->
                                    SceneCard(def, selKey == def.key, Modifier.weight(1f)) { choose(def.key) }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    SceneSection("术语微调（高级）", "JSON 对象，键为功能域、值为展示叫法；留空表示用默认叫法") {
                        OutlinedTextField(
                            value = termsText,
                            onValueChange = { termsText = it },
                            minLines = 8,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                            isError = !termsValid,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            if (termsValid) "JSON 合法 ✓ · 可用键：home / write / myPosts / recycle / subscriptions / favorites / history / badges / files / ranking / aiChat / messages / courses / exams / practice / docShares / allDocs"
                            else "JSON 格式不合法，保存前请修正",
                            fontSize = 10.5.sp,
                            color = if (termsValid) KbTextSub else AdminErrRed,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    SceneSection("AI 推荐问题（每行一条，最多 $SCENE_MAX_PROMPTS 条）", "展示在 AI 问答空状态，作为该场景的高频提问") {
                        OutlinedTextField(
                            value = promptsText,
                            onValueChange = { promptsText = it },
                            minLines = 4,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    SceneSection("新人默认空间", "新账号一建好就自动以「只读」成员身份加入；已有账号不受影响") {
                        SpacePicker(spaceOptions, spaceId) { spaceId = it }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .border(1.dp, KbBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AdminButton(if (saving) "保存中…" else "保存并生效", primary = true, enabled = !saving) { save() }
                        TextButton(onClick = { reload++ }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("放弃修改", fontSize = 12.sp)
                        }
                        // 桌面端目前**没有**消费场景词包（MainScreen 里没有任何 scenario 引用），
                        // 文案别再写「桌面立即生效」——那是做不到的承诺（N124）。
                        Text("保存后网页与移动端立即生效，无需重启（桌面端暂未接入场景词包）", fontSize = 10.5.sp, color = KbTextSub)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SceneSection(title: String, hint: String? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .clip(shape).background(Color.White).border(1.dp, KbBorder, shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
            if (hint != null) {
                Spacer(Modifier.width(8.dp))
                Text(hint, fontSize = 10.5.sp, color = KbTextSub)
            }
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun SceneCard(def: SceneDef, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        selected -> KbPrimary.copy(alpha = 0.06f)
        hovered -> Color(0xFFF8FAFC)
        else -> Color.White
    }
    Column(
        modifier
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) KbPrimary else KbBorder, shape)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(def.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (selected) KbPrimary else KbTextMain, modifier = Modifier.weight(1f))
            if (selected) AdminChip("当前模板", KbPrimary.copy(alpha = 0.12f), KbPrimary)
        }
        Text(def.desc, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(top = 6.dp))
        def.points.forEach { pt ->
            Text("· $pt", fontSize = 11.sp, color = KbTextMain, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun SpacePicker(options: List<ApiClient.TeamSpaceOption>, selectedId: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selectedName = options.firstOrNull { it.id == selectedId }?.name ?: "不启用"
    Box(Modifier.width(320.dp)) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text("新人默认空间", fontSize = 11.sp) },
            trailingIcon = { KbDropdownArrow(open, fontSize = 12.sp) { open = true } },
            modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("不启用", fontSize = 12.sp) },
                onClick = { onPick(null); open = false },
            )
            options.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.name, fontSize = 12.sp) },
                    onClick = { onPick(s.id); open = false },
                )
            }
        }
    }
}