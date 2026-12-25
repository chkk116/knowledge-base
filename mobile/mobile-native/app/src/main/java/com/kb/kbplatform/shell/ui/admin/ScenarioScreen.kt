package com.kb.kbplatform.shell.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * 管理 → 场景模板（App，2026-12-12）。
 *
 * 纯 KV `settings/scenario_pack`，结构 `{key,name,terms:{功能域:叫法},quickPrompts:[…],defaultSpaceId}`。
 * App 端只提供**模板切换**（预置 4 套术语/推荐问题随模板带出）；「术语 JSON 微调 / 新人默认空间」
 * 属高级项，仍在桌面端「场景模板」或 Web 后台编辑，避免手机上编辑 JSON。
 */
private data class ScenePreset(
    val key: String,
    val name: String,
    val desc: String,
    val points: List<String>,
    val terms: Map<String, String>,
    val prompts: List<String>,
)

private val SCENE_PRESETS = listOf(
    ScenePreset(
        "general", "通用知识库",
        "默认形态：文档沉淀、AI 问答、考试练习、学习计划，适合大多数团队",
        listOf("全部默认叫法", "无行业倾向"),
        emptyMap(),
        emptyList(),
    ),
    ScenePreset(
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
    ScenePreset(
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
    ScenePreset(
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

@Composable
fun ScenarioScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var selKey by remember { mutableStateOf("general") }
    // App 不改「新人默认空间」，但要原样带回，避免手机保存把桌面端配的值清成 null
    var defaultSpaceId by remember { mutableStateOf<Long?>(null) }
    // 原样保留服务端的 terms/quickPrompts：桌面端允许微调术语，
    // 手机端只换模板时不该把这些自定义内容重置成预置值
    var origPack by remember { mutableStateOf<JSONObject?>(null) }

    LaunchedEffect(tick) {
        loading = true; err = ""
        try {
            val raw = KbApi.adminGetSetting("scenario_pack")
            if (raw.isBlank() || raw == "null") {
                selKey = "general"; defaultSpaceId = null; origPack = null
            } else {
                val obj = JSONObject(raw)
                origPack = obj
                val k = obj.optString("key", "general")
                selKey = k.takeIf { x -> SCENE_PRESETS.any { it.key == x } } ?: "general"
                defaultSpaceId = if (obj.isNull("defaultSpaceId")) null
                else obj.optLong("defaultSpaceId", 0).takeIf { it > 0 }
            }
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "加载失败" } finally { loading = false }
    }

    fun save() {
        if (saving) return
        val p = SCENE_PRESETS.firstOrNull { it.key == selKey } ?: SCENE_PRESETS.first()
        saving = true; msg = ""
        scope.launch {
            try {
                // 只在**真的换了模板**时才写入预置术语/推荐问题；
                // 同一模板下沿用服务端已有值（可能是桌面端微调过的）
                val keepExisting = origPack != null && origPack?.optString("key") == p.key
                val terms = if (keepExisting) (origPack?.optJSONObject("terms") ?: JSONObject()) else JSONObject().apply {
                    p.terms.forEach { (k, v) -> put(k, v) }
                }
                val prompts = if (keepExisting) (origPack?.optJSONArray("quickPrompts") ?: JSONArray()) else JSONArray().apply {
                    p.prompts.forEach { put(it) }
                }
                val pack = JSONObject()
                    .put("key", p.key).put("name", p.name)
                    .put("terms", terms).put("quickPrompts", prompts)
                    .put("defaultSpaceId", defaultSpaceId ?: JSONObject.NULL)
                KbApi.adminPutSetting("scenario_pack", pack.toString())
                msg = "已保存，网页与移动端立即生效"; tick++
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = "场景模板", onBack = onBack) {
            TextButton(onClick = { tick++ }) { Text("刷新", fontSize = 13.sp) }
        }
        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("场景模板加载失败：$err", onRetry = { tick++ })
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("按部署场景选择模板，侧栏菜单等高频入口的叫法随之切换（只改叫法、不动数据）。术语微调与「新人默认空间」请在桌面端或 Web 后台设置。", fontSize = 11.5.sp, color = KbTextDim)
                Spacer(Modifier.height(8.dp))
                SCENE_PRESETS.forEach { p ->
                    KbCard(Modifier.fillMaxWidth().padding(vertical = 5.dp), onClick = { selKey = p.key }) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (selKey == p.key) Text("✓ 已选", fontSize = 11.5.sp, color = KbGreen)
                            }
                            Text(p.desc, fontSize = 11.5.sp, color = KbTextDim, modifier = Modifier.padding(top = 4.dp))
                            p.points.forEach { Text("· $it", fontSize = 11.sp, color = KbTextDim) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存并生效", fontSize = 13.sp) }
                if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msg.startsWith("已")) KbGreen else KbRed)
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}