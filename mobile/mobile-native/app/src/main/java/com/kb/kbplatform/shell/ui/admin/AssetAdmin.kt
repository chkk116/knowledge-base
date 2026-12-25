package com.kb.kbplatform.shell.ui.admin

import com.kb.kbplatform.shell.str
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.KbChip
import com.kb.kbplatform.shell.ui.common.KbEmpty
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbLoading
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import com.kb.kbplatform.shell.ui.theme.KbTextDim
import com.kb.kbplatform.shell.ui.theme.KbWarn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * 管理 → 资产管理（内容与运营，2026-12-03）。
 *
 * 后端 AdminAssetController（权限 ASSET_MANAGE）：台账列表/详情、借出/归还、变更日志、分类。
 * 与桌面端 AssetManageTab 对齐核心能力；Excel 导入导出/批量打印标签需桌面或 Web 端。
 */
private data class AssetStatusMeta(val key: String, val label: String, val color: Color)

private val ASSET_STATUS = listOf(
    AssetStatusMeta("IN_USE", "在用", KbGreen),
    AssetStatusMeta("IDLE", "闲置", KbTextDim),
    AssetStatusMeta("REPAIR", "维修", KbWarn),
    AssetStatusMeta("SCRAPPED", "报废", KbRed),
)

private fun assetStatusLabel(s: String): String = ASSET_STATUS.firstOrNull { it.key == s }?.label ?: s
private fun assetStatusColor(s: String): Color = ASSET_STATUS.firstOrNull { it.key == s }?.color ?: KbTextDim
private fun money(v: Double): String = String.format(java.util.Locale.ROOT, "%,.2f", v)
private fun jdouble(o: JSONObject, key: String): Double? = if (o.isNull(key)) null else o.optDouble(key)

@Composable
fun AssetAdminScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var total by remember { mutableStateOf(0) }
    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var editSeed by remember { mutableStateOf<JSONObject?>(null) }
    var delTarget by remember { mutableStateOf<JSONObject?>(null) }
    var catOpen by remember { mutableStateOf(false) }

    LaunchedEffect(tick, statusFilter) {
        loading = true; err = ""
        try {
            val (page, st) = coroutineScope {
                val pageJob = async { KbApi.adminAssets(keyword.trim(), statusFilter, "", 0, 100) }
                val stJob = async {
                    try { KbApi.adminAssetStats() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                }
                pageJob.await() to stJob.await()
            }
            rows = page.optJSONArray("content")?.objects() ?: emptyList()
            total = page.optInt("totalElements", rows.size)
            stats = st
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            err = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "资产管理", onBack = onBack, actions = {
            Row {
                TextButton(onClick = { catOpen = true }) { Text("分类", fontSize = 13.sp) }
                TextButton(onClick = { editSeed = null; editorOpen = true }) { Text("＋新增", fontSize = 13.sp) }
            }
        })

        stats?.let { st ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatPill("总数", "${st.optInt("total", 0)}", Modifier.weight(1f))
                StatPill("借出中", "${st.optInt("borrowed", 0)}", Modifier.weight(1f))
                StatPill("逾期", "${st.optInt("overdue", 0)}", Modifier.weight(1f))
                StatPill("总值", "¥${money(st.optDouble("totalValue", 0.0))}", Modifier.weight(1.4f))
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it }, singleLine = true,
                label = { Text("搜索编号/名称/品牌/SN/责任人", fontSize = 11.sp) },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { tick++ }) { Text("查询", fontSize = 13.sp) }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KbChip("全部", selected = statusFilter == "", onClick = { statusFilter = "" })
            for (m in ASSET_STATUS) KbChip(m.label, selected = statusFilter == m.key, onClick = { statusFilter = m.key })
        }
        if (msg.isNotEmpty()) {
            Text(msg, fontSize = 11.5.sp, color = if (msgErr) KbRed else KbGreen,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        Text("共 $total 条", fontSize = 11.sp, color = KbTextDim, modifier = Modifier.padding(horizontal = 16.dp))

        when {
            loading -> KbLoading()
            err.isNotEmpty() -> KbError("资产加载失败：$err", onRetry = { tick++ })
            rows.isEmpty() -> KbEmpty("📦", "暂无资产，点右上角「＋新增」建档")
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(rows, key = { it.optLong("id", it.hashCode().toLong()) }) { a ->
                    AssetRowCard(a,
                        onOpen = { detail = a },
                        onEdit = { editSeed = a; editorOpen = true },
                        onDelete = { delTarget = a },
                    )
                }
            }
        }
    }

    if (editorOpen) {
        AssetEditorDialog(seed = editSeed, onClose = { editorOpen = false }, onSaved = {
            editorOpen = false; msg = "已保存资产"; msgErr = false; tick++
        })
    }

    detail?.let { a ->
        AssetDetailDialog(asset = a, onClose = { detail = null }, onChanged = { msg = "已更新"; msgErr = false; tick++ })
    }

    delTarget?.let { a ->
        AlertDialog(
            onDismissRequest = { delTarget = null },
            title = { Text("删除资产") },
            text = { Text("确定删除「${a.str("name")}」（${a.str("code")}）？删除会写变更日志，不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    val id = a.optLong("id", 0)
                    delTarget = null
                    scope.launch {
                        try { KbApi.adminDeleteAsset(id); msg = "已删除"; msgErr = false; tick++ }
                        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = e.message ?: "删除失败"; msgErr = true }
                    }
                }) { Text("确认删除", color = KbRed) }
            },
            dismissButton = { TextButton(onClick = { delTarget = null }) { Text("取消") } },
        )
    }

    if (catOpen) {
        AssetCategoryDialog(onClose = { catOpen = false }, onChanged = { tick++ })
    }
}

@Composable
private fun StatPill(label: String, value: String, modifier: Modifier = Modifier) {
    KbCard(modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, fontSize = 10.5.sp, color = KbTextDim)
            Text(value, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun AssetRowCard(a: JSONObject, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val status = a.optString("status")
    KbCard(Modifier.fillMaxWidth(), onClick = onOpen) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.str("name").ifBlank { "（未命名）" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(assetStatusLabel(status), fontSize = 12.sp, color = assetStatusColor(status), fontWeight = FontWeight.Medium)
            }
            Text(a.str("code"), fontSize = 11.5.sp, color = KbTextDim)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val cat = a.str("categoryName"); if (cat.isNotBlank()) Text(cat, fontSize = 11.5.sp, color = KbTextDim)
                val owner = a.str("ownerName"); if (owner.isNotBlank()) Text("责任人 $owner", fontSize = 11.5.sp, color = KbTextDim)
                val dept = a.str("department"); if (dept.isNotBlank()) Text(dept, fontSize = 11.5.sp, color = KbTextDim)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val price = jdouble(a, "price")
                Text(if (price != null) "¥${money(price)}" else "—", fontSize = 12.sp, color = KbTextDim, modifier = Modifier.weight(1f))
                Text(if (a.optString("borrowStatus") == "BORROWED") "借出中" else "可借", fontSize = 11.5.sp,
                    color = if (a.optString("borrowStatus") == "BORROWED") KbWarn else KbTextDim)
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("编辑", fontSize = 12.sp) }
                TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("删除", fontSize = 12.sp, color = KbRed) }
            }
        }
    }
}

@Composable
private fun AssetDetailDialog(asset: JSONObject, onClose: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    val id = asset.optLong("id", 0)
    var borrows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var logs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var borrowForm by remember { mutableStateOf(false) }
    var pendingReturn by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(id, tick) {
        coroutineScope {
            val bJob = async {
                try { KbApi.adminAssetBorrows(id).objects() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            }
            val lJob = async {
                try { KbApi.adminAssetLogs(id).objects() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            }
            bJob.await()?.let { borrows = it }
            lJob.await()?.let { logs = it }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${asset.str("name")} · ${asset.str("code")}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                DLine("分类", asset.str("categoryName"))
                DLine("状态", assetStatusLabel(asset.str("status")))
                DLine("品牌", asset.str("brand"))
                DLine("型号", asset.str("model"))
                DLine("序列号", asset.str("sn"))
                DLine("责任人", asset.str("ownerName"))
                DLine("部门", asset.str("department"))
                DLine("位置", asset.str("location"))
                DLine("价格", jdouble(asset, "price")?.let { "¥${money(it)}" } ?: "")
                DLine("借出状态", if (asset.optString("borrowStatus") == "BORROWED") "借出中" else "可借")
                val remark = asset.str("remark"); if (remark.isNotBlank()) DLine("备注", remark)
                if (msg.isNotEmpty()) Text(msg, fontSize = 11.5.sp, color = if (msgErr) KbRed else KbGreen)
                Spacer(Modifier.height(8.dp))
                Text("借还记录", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (borrows.isEmpty()) Text("暂无借还记录", fontSize = 11.5.sp, color = KbTextDim)
                borrows.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(b.str("borrower"), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(if (b.optString("status") == "BORROWED") "借出中" else "已归还", fontSize = 11.sp,
                            color = if (b.optString("status") == "BORROWED") KbWarn else KbTextDim)
                        if (b.optString("status") == "BORROWED") {
                            TextButton(onClick = { pendingReturn = b.optLong("id", 0) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("归还", fontSize = 11.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("变更日志", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (logs.isEmpty()) Text("暂无变更日志", fontSize = 11.5.sp, color = KbTextDim)
                logs.take(30).forEach { l ->
                    Text("${formatDateTime(l.str("createdAt"))}  ${l.str("detail")}", fontSize = 11.sp, color = KbTextDim)
                }
            }
        },
        confirmButton = {
            Row {
                if (asset.optString("borrowStatus") != "BORROWED" &&
                    asset.optString("status") != "REPAIR" && asset.optString("status") != "SCRAPPED") {
                    TextButton(onClick = { borrowForm = true }) { Text("借出") }
                }
                TextButton(onClick = onClose) { Text("关闭") }
            }
        },
        dismissButton = {},
    )

    if (borrowForm) {
        var borrower by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        var expected by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { borrowForm = false },
            title = { Text("借出资产") },
            text = {
                Column {
                    OutlinedTextField(value = borrower, onValueChange = { borrower = it }, singleLine = true, label = { Text("借用人 *", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, singleLine = true, label = { Text("借用事由", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = expected, onValueChange = { expected = it }, singleLine = true, label = { Text("预计归还 yyyy-MM-dd", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = borrower.isNotBlank(), onClick = {
                    // 后端解析失败会静默存 null，日期写错就等于没填，先拦一下
                    if (expected.isNotBlank() && !Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(expected.trim())) {
                        msg = "预计归还日期要写成 2026-12-03 这种格式"; msgErr = true
                        return@TextButton
                    }
                    val body = JSONObject().put("borrower", borrower.trim()).put("borrowReason", reason.trim())
                        .put("expectedReturnAt", if (expected.isBlank()) JSONObject.NULL else expected.trim())
                    borrowForm = false
                    scope.launch {
                        try { KbApi.adminBorrowAsset(id, body); msg = "已借出"; msgErr = false; tick++; onChanged() }
                        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = e.message ?: "借出失败"; msgErr = true }
                    }
                }) { Text("确认借出") }
            },
            dismissButton = { TextButton(onClick = { borrowForm = false }) { Text("取消") } },
        )
    }

    pendingReturn?.let { bid ->
        AlertDialog(
            onDismissRequest = { pendingReturn = null },
            title = { Text("归还资产") },
            text = { Text("确认该借用记录已归还？归还后资产恢复可借。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingReturn = null
                    scope.launch {
                        try { KbApi.adminReturnAsset(id, bid, JSONObject().put("returnRemark", JSONObject.NULL)); msg = "已归还"; msgErr = false; tick++; onChanged() }
                        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; msg = e.message ?: "归还失败"; msgErr = true }
                    }
                }) { Text("确认归还") }
            },
            dismissButton = { TextButton(onClick = { pendingReturn = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun AssetEditorDialog(seed: JSONObject?, onClose: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    val editing = seed != null
    var name by remember { mutableStateOf(seed?.str("name").orEmpty()) }
    var code by remember { mutableStateOf(seed?.str("code").orEmpty()) }
    var brand by remember { mutableStateOf(seed?.str("brand").orEmpty()) }
    var model by remember { mutableStateOf(seed?.str("model").orEmpty()) }
    var sn by remember { mutableStateOf(seed?.str("sn").orEmpty()) }
    var owner by remember { mutableStateOf(seed?.str("ownerName").orEmpty()) }
    var dept by remember { mutableStateOf(seed?.str("department").orEmpty()) }
    var location by remember { mutableStateOf(seed?.str("location").orEmpty()) }
    var price by remember { mutableStateOf(seed?.let { jdouble(it, "price")?.toString() }.orEmpty()) }
    var remark by remember { mutableStateOf(seed?.str("remark").orEmpty()) }
    var status by remember { mutableStateOf(seed?.str("status")?.ifBlank { "IN_USE" } ?: "IN_USE") }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (editing) "编辑资产" else "新增资产") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                if (err.isNotEmpty()) Text(err, fontSize = 11.5.sp, color = KbRed)
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("名称 *", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = code, onValueChange = { code = it }, singleLine = true, label = { Text("资产编号（留空自动生成）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("状态", fontSize = 12.sp, color = KbTextDim)
                    for (m in ASSET_STATUS) KbChip(m.label, selected = status == m.key, onClick = { status = m.key })
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = brand, onValueChange = { brand = it }, singleLine = true, label = { Text("品牌", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = model, onValueChange = { model = it }, singleLine = true, label = { Text("型号", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = sn, onValueChange = { sn = it }, singleLine = true, label = { Text("序列号 SN", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = owner, onValueChange = { owner = it }, singleLine = true, label = { Text("责任人", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dept, onValueChange = { dept = it }, singleLine = true, label = { Text("部门", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = location, onValueChange = { location = it }, singleLine = true, label = { Text("位置", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = price, onValueChange = { price = it.filter { c -> c.isDigit() || c == '.' } }, singleLine = true, label = { Text("价格(元)", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = remark, onValueChange = { remark = it }, minLines = 2, label = { Text("备注", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                if (name.isBlank()) { err = "请填写资产名称"; return@TextButton }
                // 输入框允许 "1.2.3" 这种，直接 toDouble 会在点击回调里抛异常把 App 打崩
                val priceVal = if (price.isBlank()) null else price.toDoubleOrNull()
                if (price.isNotBlank() && priceVal == null) { err = "价格只能是数字"; return@TextButton }
                saving = true; err = ""
                val body = JSONObject()
                    .put("code", code.trim()).put("name", name.trim()).put("status", status)
                    .put("brand", brand.trim()).put("model", model.trim()).put("sn", sn.trim())
                    .put("ownerName", owner.trim()).put("department", dept.trim()).put("location", location.trim())
                    .put("price", priceVal ?: JSONObject.NULL)
                    .put("remark", remark)
                scope.launch {
                    // 新建必须传 null：传 0 会被当成「更新 0 号资产」直接 404
                    val sid = seed?.optLong("id", 0)?.takeIf { it > 0 }
                    try { KbApi.adminSaveAsset(body, sid); onSaved() }
                    catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = e.message ?: "保存失败" } finally { saving = false }
                }
            }) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
private fun AssetCategoryDialog(onClose: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var cats by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("0") }
    var editId by remember { mutableStateOf<Long?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    // 分类删除会级联：子分类一起删、该分类下的资产被置为未分类，点一下就没了太危险
    var delId by remember { mutableStateOf<Long?>(null) }
    var err2 by remember { mutableStateOf("") }

    LaunchedEffect(tick) { runCatching { cats = KbApi.adminAssetCategories().objects() } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("分类管理") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("分类名称", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sort, onValueChange = { sort = it.filter { c -> c.isDigit() } }, singleLine = true, label = { Text("排序", fontSize = 11.sp) }, modifier = Modifier.width(70.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        val id = editId
                        scope.launch {
                            try {
                                KbApi.adminSaveAssetCategory(id, name.trim(), sort.toIntOrNull() ?: 0)
                                name = ""; sort = "0"; editId = null; tick++; onChanged()
                            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err2 = e.message ?: "保存失败" }
                        }
                    }) { Text(if (editId == null) "新增" else "保存") }
                    if (editId != null) TextButton(onClick = { editId = null; name = ""; sort = "0" }) { Text("取消") }
                }
                if (err2.isNotEmpty()) Text(err2, fontSize = 11.5.sp, color = KbRed)
                if (cats.isEmpty()) Text("暂无分类", fontSize = 12.sp, color = KbTextDim)
                cats.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.optString("name"), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { editId = c.optLong("id", 0); name = c.optString("name"); sort = c.optInt("sort", 0).toString() }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("编辑", fontSize = 11.sp) }
                        val cid = c.optLong("id", 0)
                        if (delId == cid) {
                            TextButton(onClick = {
                                delId = null
                                scope.launch {
                                    try { KbApi.adminDeleteAssetCategory(cid); tick++; onChanged() }
                                    catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err2 = e.message ?: "删除失败" }
                                }
                            }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("确认删除", fontSize = 11.sp, color = KbRed) }
                            TextButton(onClick = { delId = null }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("取消", fontSize = 11.sp) }
                        } else {
                            TextButton(onClick = { delId = cid }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("删除", fontSize = 11.sp, color = KbRed) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("完成") } },
        dismissButton = {},
    )
}

@Composable
private fun DLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(label, fontSize = 11.5.sp, color = KbTextDim, modifier = Modifier.width(76.dp))
        Text(value.ifBlank { "—" }, fontSize = 12.sp)
    }
}
