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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.str
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 管理 → 检索测试（App，2026-12-12）。
 *
 * `GET /api/admin/search/test?q=&category=` → 引擎/耗时/总数/命中列表；
 * `POST /api/admin/search/reindex`（Meilisearch 未启用 → 400）。权限 ADMIN 或 ADMIN_VIEW。
 */
@Composable
fun SearchTestScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var searching by remember { mutableStateOf(false) }
    var reindexing by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    fun search() {
        if (q.trim().isEmpty()) { msg = "请输入检索关键词"; return }
        if (searching) return
        searching = true; err = ""; msg = ""
        scope.launch {
            try { result = KbApi.adminSearchTest(q.trim(), category.trim()) }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "检索失败" } finally { searching = false }
        }
    }
    fun reindex() {
        if (reindexing) return
        reindexing = true; msg = ""
        scope.launch {
            try {
                val r = KbApi.adminSearchReindex()
                // 后端只回 {ok, message}（异步任务），没有篇数；原来写死读 indexed 会永远显示 0 篇
                msg = r.str("message").ifBlank { "已提交重建索引任务" }
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = "重建失败：" + (e.message ?: "") } finally { reindexing = false }
        }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        TopBar(title = "检索测试", onBack = onBack) {
            // 重建索引是同步全量上传（后端 AuthFilter 只给 ADMIN 放行 POST /admin/search/reindex），
            // 对只有 ADMIN_VIEW 的账号露出按钮只会换来一个 403
            if (com.kb.kbplatform.shell.TokenStore.info.value?.optString("role") == "ADMIN") {
                TextButton(onClick = { reindex() }, enabled = !reindexing) {
                    Text(if (reindexing) "重建中…" else "重建索引", fontSize = 13.sp)
                }
            }
        }
        Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxWidth().padding(horizontal = 16.dp)) {
            OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true,
                label = { Text("检索关键词", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = category, onValueChange = { category = it }, singleLine = true,
                    label = { Text("分类（可选）", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { search() }, enabled = !searching) { Text(if (searching) "检索中…" else "检索", fontSize = 13.sp) }
            }
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp, color = if (msg.startsWith("重建失败")) KbRed else KbGreen,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        if (err.isNotEmpty()) KbError("检索失败：$err", onRetry = { search() })
        else {
            val r = result
            if (r == null) {
                KbEmpty("🔍", "输入关键词后点「检索」，可查看引擎、耗时与命中明细")
            } else {
                val engine = r.str("engine", "mysql")
                val meili = r.optBoolean("meiliEnabled", false)
                val total = r.optInt("total", 0)
                val took = r.optLong("tookMs", 0)
                Text("引擎 ${engine.uppercase()}${if (meili) "" else "（未启用 Meili）"} · 命中 $total · 耗时 ${took}ms",
                    fontSize = 11.5.sp, color = KbTextDim, modifier = Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
                val hits = r.optJSONArray("hits")
                if (hits == null || hits.length() == 0) {
                    KbEmpty("🫙", "没有命中结果")
                } else {
                    Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                        for (i in 0 until hits.length()) {
                            val h = hits.optJSONObject(i) ?: continue
                            KbCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("#${i + 1}", fontSize = 11.sp, color = KbTextDim, modifier = Modifier.width(34.dp))
                                        Text(h.str("title", "（无标题）"), fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(String.format(java.util.Locale.ROOT, "%.2f", h.optDouble("score", 0.0)), fontSize = 11.sp, color = KbTextDim)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val c = h.str("category"); if (c.isNotBlank()) Text(c, fontSize = 11.sp, color = KbGreen)
                                        val tags = h.str("tags"); if (tags.isNotBlank()) Text(tags, fontSize = 11.sp, color = KbTextDim, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val owner = h.str("ownerName"); if (owner.isNotBlank()) Text(owner, fontSize = 11.sp, color = KbTextDim)
                                        Text(formatDateTime(h.str("updatedAt")), fontSize = 11.sp, color = KbTextDim)
                                    }
                                    val sn = h.str("snippet")
                                    if (sn.isNotBlank()) Text(sn, fontSize = 11.5.sp, color = KbTextDim, modifier = Modifier.padding(top = 2.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}