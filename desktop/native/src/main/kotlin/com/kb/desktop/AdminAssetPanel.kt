package com.kb.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 资产管理（内容与运营 5/5，2026-12-03）。
 *
 * 固定资产生命周期：台账 CRUD + 借出/归还 + 分类 + 变更日志 + Excel 导入导出。
 * 后端 AdminAssetController（权限 ASSET_MANAGE），列表是 Spring Page（服务端分页/多条件筛选）。
 * 与 Web `AssetManage.vue` 对齐核心能力；「批量打印标签」需浏览器打印样式，桌面端不内置，保留回 Web。
 */
private val ASSET_STATUS_META = linkedMapOf(
    "IN_USE" to ("在用" to Color(0xFF059669)),
    "IDLE" to ("闲置" to Color(0xFF64748B)),
    "REPAIR" to ("维修" to Color(0xFFD97706)),
    "SCRAPPED" to ("报废" to Color(0xFFDC2626)),
)

private fun assetStatusLabel(s: String): String = ASSET_STATUS_META[s]?.first ?: s
private fun assetStatusColor(s: String): Color = ASSET_STATUS_META[s]?.second ?: KbTextSub
private fun fmtAssetMoney(v: Double): String = String.format(java.util.Locale.ROOT, "%,.2f", v)

@Composable
internal fun AssetManageTab(session: Session) {
    val api = remember(session) { ApiClient(session.server) }
    val scope = rememberCoroutineScope()

    // 筛选
    var keyword by remember { mutableStateOf("") }
    var fStatus by remember { mutableStateOf("") }
    var fBorrow by remember { mutableStateOf("") }
    var fOwner by remember { mutableStateOf("") }
    var fDept by remember { mutableStateOf("") }
    var fCat by remember { mutableStateOf<Long?>(null) }
    var page by remember { mutableStateOf(0) }
    var size by remember { mutableStateOf(15) }
    var listVer by remember { mutableStateOf(0) }

    var pb by remember { mutableStateOf<PageBox<ApiClient.AdminAssetItem>?>(null) }
    var stats by remember { mutableStateOf<ApiClient.AssetStats?>(null) }
    var cats by remember { mutableStateOf<List<ApiClient.AssetCategoryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }

    // 新增/编辑
    var aOpen by remember { mutableStateOf(false) }
    var aEditId by remember { mutableStateOf<Long?>(null) }
    var aCode by remember { mutableStateOf("") }
    var aName by remember { mutableStateOf("") }
    var aCatId by remember { mutableStateOf<Long?>(null) }
    var aStatus by remember { mutableStateOf("IN_USE") }
    var aBrand by remember { mutableStateOf("") }
    var aModel by remember { mutableStateOf("") }
    var aSn by remember { mutableStateOf("") }
    var aOwner by remember { mutableStateOf("") }
    var aDept by remember { mutableStateOf("") }
    var aLocation by remember { mutableStateOf("") }
    var aPurchase by remember { mutableStateOf("") }
    var aPrice by remember { mutableStateOf("") }
    var aWarranty by remember { mutableStateOf("") }
    var aSupplier by remember { mutableStateOf("") }
    var aRemark by remember { mutableStateOf("") }
    var aImage by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    // 详情（含借还记录 / 变更日志）
    var dAsset by remember { mutableStateOf<ApiClient.AdminAssetItem?>(null) }
    var dBorrows by remember { mutableStateOf<List<ApiClient.AssetBorrowItem>>(emptyList()) }
    var dLogs by remember { mutableStateOf<List<ApiClient.AssetLogItem>>(emptyList()) }

    // 借出
    var bOpen by remember { mutableStateOf(false) }
    var bBorrower by remember { mutableStateOf("") }
    var bReason by remember { mutableStateOf("") }
    var bExpected by remember { mutableStateOf("") }

    // 归还
    var rOpen by remember { mutableStateOf(false) }
    var rBorrowId by remember { mutableStateOf<Long?>(null) }
    var rRemark by remember { mutableStateOf("") }

    // 分类管理
    var cOpen by remember { mutableStateOf(false) }
    var cEditId by remember { mutableStateOf<Long?>(null) }
    var cName by remember { mutableStateOf("") }
    var cSort by remember { mutableStateOf("0") }

    // 删除确认
    var delText by remember { mutableStateOf<String?>(null) }
    var delAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(session.server, session.token, reload) {
        coroutineScope {
            val stDef = async { runCatching { api.adminAssetStats(session.token) }.getOrNull() }
            val catDef = async { runCatching { api.adminAssetCategories(session.token) }.getOrNull() }
            stDef.await()?.let { stats = it }
            catDef.await()?.let { cats = it }
        }
    }
    LaunchedEffect(session.server, session.token, listVer, page, size) {
        loading = true; err = null
        try {
            val r = api.adminAssetsPage(session.token, keyword.trim(), fCat, fStatus, fBorrow,
                fOwner.trim(), fDept.trim(), page, size)
            // 删空当页后自动退回最后一页，避免停在空白页
            if (r.items.isEmpty() && r.total > 0 && page > 0) {
                page = (((r.total - 1) / size).toInt()); return@LaunchedEffect
            }
            pb = r
        } catch (e: Exception) {
            e.rethrowCancel()
            err = e.message ?: "加载失败"
        } finally { loading = false }
    }

    fun searchNow() { page = 0; listVer++ }

    fun openNew() {
        aEditId = null; aCode = ""; aName = ""; aCatId = null; aStatus = "IN_USE"
        aBrand = ""; aModel = ""; aSn = ""; aOwner = ""; aDept = ""; aLocation = ""
        aPurchase = ""; aPrice = ""; aWarranty = ""; aSupplier = ""; aRemark = ""; aImage = ""
        aOpen = true
    }
    fun openEdit(a: ApiClient.AdminAssetItem) {
        aEditId = a.id; aCode = a.code; aName = a.name; aCatId = a.categoryId; aStatus = a.status
        aBrand = a.brand; aModel = a.model; aSn = a.sn; aOwner = a.ownerName; aDept = a.department
        aLocation = a.location; aPurchase = a.purchaseDate; aPrice = a.price?.let { fmtAssetMoney(it).replace(",", "") } ?: ""
        aWarranty = a.warrantyExpire; aSupplier = a.supplier; aRemark = a.remark; aImage = a.imageUrl
        aOpen = true
    }
    fun saveAsset() {
        if (aName.trim().isEmpty()) { note = "请填写资产名称"; return }
        // 后端 parseDate 解析失败会静默存 null（编辑时等于把原值清空），价格非法则整单失败，先在这里拦
        val dateRe = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        val dates = listOf("购置日期" to aPurchase.trim(), "保修到期" to aWarranty.trim())
        for ((label, v) in dates) {
            if (v.isNotEmpty() && !dateRe.matches(v)) { note = "${label}要写成 2026-12-03 这种格式"; return }
        }
        val priceText = aPrice.trim().replace(",", "")
        if (priceText.isNotEmpty() && priceText.toDoubleOrNull() == null) { note = "价格只能是数字（可带两位小数）"; return }
        if (saving) return
        saving = true; note = ""
        scope.launch {
            try {
                api.adminSaveAsset(session.token, aEditId, aCode.trim(), aName.trim(), aCatId, aStatus,
                    aBrand.trim(), aModel.trim(), aSn.trim(), aOwner.trim(), aDept.trim(), aLocation.trim(),
                    aPurchase.trim(), aPrice.trim(), aWarranty.trim(), aSupplier.trim(), aRemark, aImage.trim())
                note = "已保存资产"; aOpen = false; reload++; listVer++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存失败：" + (e.message ?: "") } finally { saving = false }
        }
    }
    fun openDetail(a: ApiClient.AdminAssetItem) {
        dAsset = a; dBorrows = emptyList(); dLogs = emptyList()
        scope.launch {
            coroutineScope {
                val bDef = async { runCatching { api.adminAssetBorrows(session.token, a.id) }.getOrNull() }
                val lDef = async { runCatching { api.adminAssetLogs(session.token, a.id) }.getOrNull() }
                bDef.await()?.let { dBorrows = it }
                lDef.await()?.let { dLogs = it }
            }
        }
    }
    fun refreshDetail() {
        val a = dAsset ?: return
        scope.launch {
            coroutineScope {
                val aDef = async { runCatching { api.adminAsset(session.token, a.id) }.getOrNull() }
                val bDef = async { runCatching { api.adminAssetBorrows(session.token, a.id) }.getOrNull() }
                val lDef = async { runCatching { api.adminAssetLogs(session.token, a.id) }.getOrNull() }
                aDef.await()?.let { dAsset = it }
                bDef.await()?.let { dBorrows = it }
                lDef.await()?.let { dLogs = it }
            }
        }
    }
    fun deleteAsset(a: ApiClient.AdminAssetItem) {
        scope.launch {
            try { api.adminDeleteAsset(session.token, a.id); note = "已删除资产"; reload++; listVer++ }
            catch (e: Exception) { e.rethrowCancel(); note = "删除失败：" + (e.message ?: "") }
        }
    }
    fun batchDelete() {
        if (selected.isEmpty()) return
        scope.launch {
            try {
                val res = api.adminBatchDeleteAssets(session.token, selected.toList())
                val del = res["deleted"]?.toString() ?: "?"
                val skip = res["skipped"]?.toString() ?: "0"
                note = "批量删除：成功 $del 条，跳过 $skip 条"
                selected = emptySet(); reload++; listVer++
            } catch (e: Exception) { e.rethrowCancel(); note = "批量删除失败：" + (e.message ?: "") }
        }
    }
    fun doBorrow() {
        val a = dAsset ?: return
        if (bBorrower.trim().isEmpty()) { note = "请填写借用人"; return }
        scope.launch {
            try {
                api.adminBorrowAsset(session.token, a.id, bBorrower.trim(), bReason.trim(), bExpected.trim())
                note = "已借出"; bOpen = false; reload++; listVer++; refreshDetail()
            } catch (e: Exception) { e.rethrowCancel(); note = "借出失败：" + (e.message ?: "") }
        }
    }
    fun doReturn() {
        val a = dAsset ?: return
        val bid = rBorrowId ?: return
        scope.launch {
            try {
                api.adminReturnAsset(session.token, a.id, bid, rRemark.trim())
                note = "已归还"; rOpen = false; rBorrowId = null; rRemark = ""; reload++; listVer++; refreshDetail()
            } catch (e: Exception) { e.rethrowCancel(); note = "归还失败：" + (e.message ?: "") }
        }
    }
    fun saveCategory() {
        if (cName.trim().isEmpty()) { note = "请填写分类名称"; return }
        scope.launch {
            try {
                api.adminSaveAssetCategory(session.token, cEditId, cName.trim(), null, cSort.trim().toIntOrNull() ?: 0)
                note = "已保存分类"; cEditId = null; cName = ""; cSort = "0"; reload++
            } catch (e: Exception) { e.rethrowCancel(); note = "保存分类失败：" + (e.message ?: "") }
        }
    }
    fun deleteCategory(id: Long) {
        scope.launch {
            try { api.adminDeleteAssetCategory(session.token, id); note = "已删除分类"; reload++ }
            catch (e: Exception) { e.rethrowCancel(); note = "删除分类失败：" + (e.message ?: "") }
        }
    }
    fun askDeleteCategory(id: Long, name: String) {
        delText = "确定删除分类「$name」？其下子分类会一并删除，属于该分类的资产会被置为「未分类」，不可撤销"
        delAction = { deleteCategory(id) }
    }

    fun downloadsDir(): java.nio.file.Path {
        val p = java.nio.file.Paths.get(System.getProperty("user.home") ?: ".", "Downloads")
        runCatching { java.nio.file.Files.createDirectories(p) }
        return p
    }
    fun exportExcel() {
        scope.launch {
            try {
                val dest = downloadsDir().resolve("assets-${System.currentTimeMillis()}.xlsx")
                api.adminExportAssets(session.token, dest, keyword.trim(), fCat, fStatus, fBorrow, fOwner.trim(), fDept.trim())
                note = "已导出到 ${dest}"
            } catch (e: Exception) { e.rethrowCancel(); note = "导出失败：" + (e.message ?: "") }
        }
    }
    fun downloadTemplate() {
        scope.launch {
            try {
                val dest = downloadsDir().resolve("asset-template.xlsx")
                api.adminAssetTemplate(session.token, dest)
                note = "模板已保存到 ${dest}"
            } catch (e: Exception) { e.rethrowCancel(); note = "下载模板失败：" + (e.message ?: "") }
        }
    }
    fun importExcel() {
        val dlg = java.awt.FileDialog(null as java.awt.Frame?, "选择资产 Excel", java.awt.FileDialog.LOAD)
        dlg.setFilenameFilter { _, name -> name.lowercase().endsWith(".xlsx") }
        dlg.isVisible = true
        val dir = dlg.directory ?: return
        val fn = dlg.file ?: return
        val f = java.io.File(dir, fn)
        scope.launch {
            try {
                val res = api.adminImportAssets(session.token, f)
                val su = res["success"]?.toString() ?: "?"
                val fa = res["failedCount"]?.toString() ?: "0"
                note = "导入完成：成功 $su 条，失败 $fa 条"; reload++; listVer++
            } catch (e: Exception) { e.rethrowCancel(); note = "导入失败：" + (e.message ?: "") }
        }
    }

    val hasFilters = keyword.isNotBlank() || fStatus.isNotEmpty() || fBorrow.isNotEmpty() ||
        fOwner.isNotBlank() || fDept.isNotBlank() || fCat != null

    Column(Modifier.fillMaxSize().background(KbBg)) {
        AdminHeader(
            title = "资产管理",
            subtitle = "固定资产台账 · 借还 · 分类 · Excel 导入导出",
            onRefresh = { reload++; listVer++ },
            actions = {
                AdminButton("分类管理") { cOpen = true }
                AdminButton("+ 新增资产", primary = true) { openNew() }
            },
        )

        // 统计卡
        stats?.let { st ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AssetStatCard("资产总数", "${st.total}", "件", KbPrimary, "台账累计", Modifier.weight(1f))
                AssetStatCard(
                    "在用资产", "${st.byStatus["IN_USE"] ?: 0}", "件", Color(0xFF059669),
                    "闲置 ${st.byStatus["IDLE"] ?: 0} · 维修 ${st.byStatus["REPAIR"] ?: 0} · 报废 ${st.byStatus["SCRAPPED"] ?: 0}",
                    Modifier.weight(1f),
                )
                AssetStatCard("借出中", "${st.borrowed}", "件", Color(0xFFD97706), "当前未归还", Modifier.weight(1f))
                AssetStatCard("资产总值", "¥${fmtAssetMoney(st.totalValue)}", "", Color(0xFF7C3AED), "购置金额合计", Modifier.weight(1f))
                AssetStatCard("逾期未还", "${st.overdue}", "件", AdminErrRed, "超过应还日期", Modifier.weight(1f))
            }
        }

        // 筛选工具卡
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, KbBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchBox(keyword, { keyword = it }, Modifier.weight(1.6f), "搜索编号 / 名称 / 品牌 / 型号 / SN")
                SearchBox(fOwner, { fOwner = it }, Modifier.width(136.dp), "责任人")
                SearchBox(fDept, { fDept = it }, Modifier.width(136.dp), "部门")
                AssetCatCompactPicker(cats, fCat) { fCat = it; searchNow() }
                AdminButton("查询", primary = true) { searchNow() }
                if (hasFilters) {
                    AdminButton("重置") {
                        keyword = ""; fStatus = ""; fBorrow = ""; fOwner = ""; fDept = ""; fCat = null
                        searchNow()
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("状态", fontSize = 11.sp, color = KbTextSub)
                SortChip("全部", fStatus == "") { fStatus = ""; searchNow() }
                for ((k, v) in ASSET_STATUS_META) SortChip(v.first, fStatus == k) { fStatus = k; searchNow() }
                Spacer(Modifier.width(10.dp))
                Text("借还", fontSize = 11.sp, color = KbTextSub)
                SortChip("全部", fBorrow == "") { fBorrow = ""; searchNow() }
                SortChip("可借", fBorrow == "AVAILABLE") { fBorrow = "AVAILABLE"; searchNow() }
                SortChip("借出中", fBorrow == "BORROWED") { fBorrow = "BORROWED"; searchNow() }
                Spacer(Modifier.weight(1f))
                AdminButton("批量导入") { importExcel() }
                AdminButton("导出 Excel") { exportExcel() }
                AdminButton("下载模板") { downloadTemplate() }
            }
        }

        if (selected.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KbPrimary.copy(alpha = 0.08f))
                    .border(1.dp, KbPrimary.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("已勾选 ${selected.size} 项资产", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = KbPrimary)
                Spacer(Modifier.weight(1f))
                AdminButton("取消勾选") { selected = emptySet() }
                AdminButton("批量删除", danger = true) {
                    delText = "确定删除选中的 ${selected.size} 项资产？存在未归还借用记录的将被跳过，删除不可撤销"
                    delAction = { batchDelete() }
                }
            }
        }

        if (note.isNotEmpty()) {
            val ok = !note.contains("失败") && !note.contains("请填写") && !note.contains("格式") && !note.contains("只能是")
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (ok) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                    .border(1.dp, if (ok) Color(0xFFBBF7D0) else Color(0xFFFECACA), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(note, fontSize = 11.5.sp, color = if (ok) Color(0xFF15803D) else AdminErrRed)
            }
        }

        when {
            loading && pb == null -> Box(Modifier.fillMaxWidth().padding(18.dp)) { KbSkeletonList(rows = 8) }
            err != null -> AdminError(err ?: "", { reload++; listVer++ })
            else -> {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .border(1.dp, KbBorder, RoundedCornerShape(12.dp)),
                ) {
                    val rows = pb?.items ?: emptyList()
                    if (rows.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            AdminHint(if (hasFilters) "没有符合筛选条件的资产" else "暂无资产，点右上角「+ 新增资产」开始建账")
                        }
                    } else {
                        KbTableHead(listOf(
                            "" to 0.35f, "编号" to 0.95f, "名称" to 1.65f, "分类" to 0.8f, "状态" to 0.7f,
                            "责任人" to 0.75f, "部门" to 0.75f, "位置" to 0.85f, "价格" to 0.8f, "借还" to 0.7f, "操作" to 1.55f,
                        ))
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            rows.forEach { a ->
                                KbTableRow(vertical = 7) {
                                    Box(Modifier.weight(0.35f)) {
                                        Checkbox(checked = a.id in selected, onCheckedChange = { ck ->
                                            selected = if (ck) selected + a.id else selected - a.id
                                        })
                                    }
                                    CellText(a.code, 0.95f)
                                    CellText(a.name, 1.65f, bold = true)
                                    CellText(a.categoryName.ifBlank { "—" }, 0.8f)
                                    Box(Modifier.weight(0.7f)) {
                                        val fg = assetStatusColor(a.status)
                                        AdminChip(assetStatusLabel(a.status), fg.copy(alpha = 0.11f), fg)
                                    }
                                    CellText(a.ownerName.ifBlank { "—" }, 0.75f)
                                    CellText(a.department.ifBlank { "—" }, 0.75f)
                                    CellText(a.location.ifBlank { "—" }, 0.85f)
                                    CellText(a.price?.let { "¥${fmtAssetMoney(it)}" } ?: "—", 0.8f)
                                    Box(Modifier.weight(0.7f)) {
                                        val borrowed = a.borrowStatus == "BORROWED"
                                        AdminChip(
                                            if (borrowed) "借出中" else "可借",
                                            if (borrowed) Color(0xFFFFFBEB) else Color(0xFFF1F5F9),
                                            if (borrowed) Color(0xFFB45309) else KbTextSub,
                                        )
                                    }
                                    Row(Modifier.weight(1.55f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        AdminButton("详情") { openDetail(a) }
                                        AdminButton("编辑") { openEdit(a) }
                                        AdminButton("删除", danger = true) {
                                            delText = "确定删除资产「${a.name}」（${a.code}）？该操作会写变更日志，不可撤销"
                                            delAction = { deleteAsset(a) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = KbBorder)
                    KbPager(
                        total = pb?.total ?: 0L, page = page, size = size,
                        onPage = { page = it },
                        onSize = { size = it; page = 0 },
                        sizeOptions = listOf(15, 30, 50, 100),
                    )
                }
            }
        }
    }

    // ---------------- 新增 / 编辑 ----------------
    if (aOpen) {
        KbDialog(
            onDismissRequest = { aOpen = false },
            title = { Text(if (aEditId == null) "新增资产" else "编辑资产", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(760.dp).height(520.dp).verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (aEditId == null) {
                            EditField(aCode, "资产编号（留空自动生成）", Modifier.weight(1f)) { aCode = it }
                        } else {
                            // 编号创建后不可改：后端更新时只认业务字段，改了也会被静默丢弃，
                            // 与其「保存成功但没变」，不如直接置灰并说明
                            OutlinedTextField(
                                value = aCode, onValueChange = {}, readOnly = true, singleLine = true,
                                label = { Text("资产编号（创建后不可修改）", fontSize = 10.5.sp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        EditField(aName, "名称 *", Modifier.weight(1f)) { aName = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssetCatPicker(cats, aCatId) { aCatId = it }
                        Text("状态", fontSize = 11.sp, color = KbTextSub)
                        for ((k, v) in ASSET_STATUS_META) SortChip(v.first, aStatus == k) { aStatus = k }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditField(aBrand, "品牌", Modifier.weight(1f)) { aBrand = it }
                        EditField(aModel, "型号", Modifier.weight(1f)) { aModel = it }
                        EditField(aSn, "序列号 SN", Modifier.weight(1f)) { aSn = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditField(aOwner, "责任人", Modifier.weight(1f)) { aOwner = it }
                        EditField(aDept, "部门", Modifier.weight(1f)) { aDept = it }
                        EditField(aLocation, "存放位置", Modifier.weight(1f)) { aLocation = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditField(aPurchase, "购置日期 yyyy-MM-dd", Modifier.weight(1f)) { aPurchase = it }
                        EditField(aPrice, "价格（元）", Modifier.weight(1f)) { aPrice = it.filter { c -> c.isDigit() || c == '.' } }
                        EditField(aWarranty, "保修到期 yyyy-MM-dd", Modifier.weight(1f)) { aWarranty = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    EditField(aSupplier, "供应商", Modifier.fillMaxWidth()) { aSupplier = it }
                    Spacer(Modifier.height(8.dp))
                    EditField(aImage, "主图地址（URL）", Modifier.fillMaxWidth()) { aImage = it }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = aRemark, onValueChange = { aRemark = it }, minLines = 2,
                        label = { Text("备注", fontSize = 10.5.sp) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { saveAsset() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { aOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---------------- 详情（借还记录 / 变更日志） ----------------
    dAsset?.let { a ->
        KbDialog(
            onDismissRequest = { dAsset = null },
            title = { Text("${a.name}  ·  ${a.code}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(760.dp).height(540.dp).verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            DetailLine("分类", a.categoryName)
                            DetailLine("状态", assetStatusLabel(a.status))
                            DetailLine("品牌", a.brand)
                            DetailLine("型号", a.model)
                            DetailLine("序列号", a.sn)
                            DetailLine("责任人", a.ownerName)
                            DetailLine("部门", a.department)
                            DetailLine("位置", a.location)
                        }
                        Column(Modifier.weight(1f)) {
                            DetailLine("购置日期", a.purchaseDate)
                            DetailLine("价格", a.price?.let { "¥${fmtAssetMoney(it)}" } ?: "")
                            DetailLine("保修到期", a.warrantyExpire)
                            DetailLine("供应商", a.supplier)
                            DetailLine("借出状态", if (a.borrowStatus == "BORROWED") "借出中" else "可借")
                            DetailLine("创建时间", fmtAdminTime(a.createdAt))
                        }
                    }
                    if (a.remark.isNotBlank()) { Spacer(Modifier.height(6.dp)); DetailLine("备注", a.remark) }
                    Spacer(Modifier.height(10.dp)); HorizontalDivider(color = KbBorder); Spacer(Modifier.height(6.dp))
                    Text("借还记录", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    if (dBorrows.isEmpty()) Text("暂无借还记录", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 4.dp))
                    dBorrows.forEach { b ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(b.borrower, fontSize = 11.5.sp, color = KbTextMain, modifier = Modifier.width(90.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (b.status == "BORROWED") "借出中" else "已归还", fontSize = 10.5.sp,
                                color = if (b.status == "BORROWED") Color(0xFFD97706) else KbTextSub, modifier = Modifier.width(64.dp),
                            )
                            Text("借于 ${fmtAdminTime(b.borrowAt)}", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.weight(1f))
                            if (b.expectedReturnAt.isNotBlank()) Text("应还 ${fmtAdminTime(b.expectedReturnAt)}", fontSize = 10.5.sp, color = KbTextSub)
                            if (b.status == "BORROWED") TextButton(onClick = { rBorrowId = b.id; rRemark = ""; rOpen = true }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("归还", fontSize = 10.5.sp) }
                        }
                    }
                    Spacer(Modifier.height(10.dp)); HorizontalDivider(color = KbBorder); Spacer(Modifier.height(6.dp))
                    Text("变更日志", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = KbTextMain)
                    if (dLogs.isEmpty()) Text("暂无变更日志", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 4.dp))
                    dLogs.forEach { l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtAdminTime(l.createdAt), fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.width(120.dp))
                            Text(l.operatorName, fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.width(90.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(l.detail, fontSize = 11.sp, color = KbTextMain, modifier = Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (a.borrowStatus != "BORROWED" && a.status != "REPAIR" && a.status != "SCRAPPED") {
                        TextButton(onClick = { bBorrower = ""; bReason = ""; bExpected = ""; bOpen = true }) { Text("借出", fontSize = 12.sp) }
                    }
                    TextButton(onClick = { dAsset = null }) { Text("关闭", fontSize = 12.sp) }
                }
            },
            dismissButton = {},
        )
    }

    // ---------------- 借出 ----------------
    if (bOpen) {
        KbDialog(
            onDismissRequest = { bOpen = false },
            title = { Text("借出资产", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(420.dp)) {
                    EditField(bBorrower, "借用人 *", Modifier.fillMaxWidth()) { bBorrower = it }
                    Spacer(Modifier.height(8.dp))
                    EditField(bReason, "借用事由", Modifier.fillMaxWidth()) { bReason = it }
                    Spacer(Modifier.height(8.dp))
                    EditField(bExpected, "预计归还 yyyy-MM-dd（可选）", Modifier.fillMaxWidth()) { bExpected = it }
                }
            },
            confirmButton = { TextButton(onClick = { doBorrow() }) { Text("确认借出", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { bOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---------------- 归还 ----------------
    if (rOpen) {
        KbDialog(
            onDismissRequest = { rOpen = false },
            title = { Text("归还资产", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(420.dp)) {
                    EditField(rRemark, "归还备注（可选）", Modifier.fillMaxWidth()) { rRemark = it }
                }
            },
            confirmButton = { TextButton(onClick = { doReturn() }) { Text("确认归还", fontSize = 12.sp) } },
            dismissButton = { TextButton(onClick = { rOpen = false }) { Text("取消", fontSize = 12.sp) } },
        )
    }

    // ---------------- 分类管理 ----------------
    if (cOpen) {
        KbDialog(
            onDismissRequest = { cOpen = false },
            title = { Text("分类管理", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.width(520.dp).height(460.dp).verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditField(cName, "分类名称", Modifier.weight(1f)) { cName = it }
                        EditField(cSort, "排序", Modifier.width(90.dp)) { cSort = it.filter { c -> c.isDigit() } }
                        AdminButton(if (cEditId == null) "新增" else "保存") { saveCategory() }
                        if (cEditId != null) AdminButton("取消") { cEditId = null; cName = ""; cSort = "0" }
                    }
                    Spacer(Modifier.height(8.dp)); HorizontalDivider(color = KbBorder)
                    if (cats.isEmpty()) Text("暂无分类", fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(vertical = 6.dp))
                    cats.forEach { c ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, fontSize = 12.sp, color = KbTextMain, modifier = Modifier.weight(1f))
                            Text("排序 ${c.sort}", fontSize = 10.5.sp, color = KbTextSub, modifier = Modifier.width(70.dp))
                            TextButton(onClick = { cEditId = c.id; cName = c.name; cSort = c.sort.toString() }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("编辑", fontSize = 10.5.sp) }
                            TextButton(onClick = { askDeleteCategory(c.id, c.name) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("删除", fontSize = 10.5.sp, color = AdminErrRed) }
                        }
                        HorizontalDivider(color = KbBorder)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { cOpen = false }) { Text("完成", fontSize = 12.sp) } },
            dismissButton = {},
        )
    }

    // ---------------- 删除确认 ----------------
    delText?.let { dt ->
        KbDialog(
            onDismissRequest = { delText = null; delAction = null },
            title = { Text("确认删除", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text(dt, fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val act = delAction
                    delText = null; delAction = null
                    act?.invoke()
                }) { Text("确认删除", fontSize = 12.sp, color = AdminErrRed) }
            },
            dismissButton = { TextButton(onClick = { delText = null; delAction = null }) { Text("取消", fontSize = 12.sp) } },
        )
    }
}

// ======================= 小件 =======================

@Composable
private fun AssetStatCard(label: String, value: String, unit: String, accent: Color, sub: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape).background(Color.White).border(1.dp, KbBorder, shape).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(7.dp).height(7.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 11.sp, color = KbTextSub)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = KbTextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(3.dp))
                Text(unit, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(sub, fontSize = 10.sp, color = KbTextSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AssetCatCompactPicker(cats: List<ApiClient.AssetCategoryItem>, selected: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = cats.firstOrNull { it.id == selected }?.name ?: "全部分类"
    Box {
        SortChip("分类：$name ▾", selected != null) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("全部分类", fontSize = 12.sp) }, onClick = { onPick(null); open = false })
            cats.forEach { c ->
                DropdownMenuItem(text = { Text(c.name, fontSize = 12.sp) }, onClick = { onPick(c.id); open = false })
            }
        }
    }
}

@Composable
private fun AssetCatPicker(cats: List<ApiClient.AssetCategoryItem>, selected: Long?, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = cats.firstOrNull { it.id == selected }?.name ?: "全部分类"
    Box(Modifier.width(150.dp)) {
        OutlinedTextField(
            value = name, onValueChange = {}, readOnly = true,
            label = { Text("分类", fontSize = 10.5.sp) },
            trailingIcon = { KbDropdownArrow(open) { open = true } },
            modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("全部分类", fontSize = 12.sp) }, onClick = { onPick(null); open = false })
            cats.forEach { c -> DropdownMenuItem(text = { Text(c.name, fontSize = 12.sp) }, onClick = { onPick(c.id); open = false }) }
        }
    }
}

@Composable
private fun RowScope.CellText(text: String, weight: Float, bold: Boolean = false) {
    Box(Modifier.weight(weight).padding(end = 6.dp)) {
        Text(
            text, fontSize = 11.5.sp, color = KbTextMain,
            fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, fontSize = 11.sp, color = KbTextSub, modifier = Modifier.width(84.dp))
        Text(value.ifBlank { "—" }, fontSize = 11.5.sp, color = KbTextMain)
    }
}

@Composable
private fun EditField(value: String, label: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label, fontSize = 10.5.sp) }, modifier = modifier,
    )
}
