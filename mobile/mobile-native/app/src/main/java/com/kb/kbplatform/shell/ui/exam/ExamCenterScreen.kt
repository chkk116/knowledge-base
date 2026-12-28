/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */
package com.kb.kbplatform.shell.ui.exam

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kb.kbplatform.shell.data.AppSwrCache
import com.kb.kbplatform.shell.data.KbApi
import com.kb.kbplatform.shell.data.objects
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.kb.kbplatform.shell.ui.common.KbCard
import com.kb.kbplatform.shell.ui.common.CenterHint
import com.kb.kbplatform.shell.ui.common.KbError
import com.kb.kbplatform.shell.ui.common.KbSkeletonPage
import com.kb.kbplatform.shell.ui.common.TopBar
import com.kb.kbplatform.shell.ui.common.formatDateTime
import com.kb.kbplatform.shell.ui.theme.KbGreen
import com.kb.kbplatform.shell.ui.theme.KbRed
import org.json.JSONObject

/**
 * 考试中心（原生）：已发布试卷列表 + 我的考试成绩。
 * 点试卷进入原生作答页（倒计时/交卷/成绩）。
 */
private data class ExamCenterSnap(val papers: List<JSONObject>, val records: List<JSONObject>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamCenterScreen(openExam: (Long, String) -> Unit, openWeb: (String, String) -> Unit, openRoute: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val cached = remember { AppSwrCache.get<ExamCenterSnap>("exam-center") }
    var papers by remember { mutableStateOf(cached?.papers ?: emptyList()) }
    var records by remember { mutableStateOf(cached?.records ?: emptyList()) }
    var loading by remember { mutableStateOf(cached == null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    suspend fun load(userRefresh: Boolean) {
        if (userRefresh) refreshing = true
        else loading = papers.isEmpty() && records.isEmpty()
        error = ""
        try {
            // 试卷列表与我的成绩互不依赖：并发发请求，少等 1 个 RTT
            coroutineScope {
                val pJob = async { KbApi.exams().objects() }
                val rJob = async { runCatching { KbApi.myExams().objects() }.getOrDefault(emptyList()) }
                papers = pJob.await()
                records = rJob.await()
                AppSwrCache.put("exam-center", ExamCenterSnap(papers, records))
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (papers.isEmpty() && records.isEmpty()) error = e.message ?: "加载失败"
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { load(userRefresh = false) }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "考试中心")
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.OutlinedButton(
                onClick = { openRoute("wrong-book") },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("错题本", fontSize = 12.5.sp, maxLines = 1)
            }
            androidx.compose.material3.OutlinedButton(
                onClick = { openRoute("my-quiz") },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("自建题库", fontSize = 12.5.sp, maxLines = 1)
            }
            androidx.compose.material3.OutlinedButton(
                onClick = { openRoute("exam-mine") },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("我的考试", fontSize = 12.5.sp, maxLines = 1)
            }
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { load(userRefresh = true) } },
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        if (loading) {
            Column(Modifier.fillMaxSize()) { KbSkeletonPage(count = 6) }
        } else if (error.isNotEmpty()) {
            KbError("考试加载失败：$error", onRetry = { scope.launch { load(userRefresh = false) } })
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (papers.isEmpty() && records.isEmpty()) {
                    item { CenterHint("暂无考试") }
                }
                if (papers.isNotEmpty()) {
                    item {
                        Text("可用试卷", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 4.dp))
                    }
                    items(papers, key = { "p" + it.optLong("id", 0) }) { p ->
                        KbCard(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openExam(p.optLong("id", 0), p.optString("title")) }
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(p.optString("title").ifBlank { "未命名试卷" },
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    listOf(
                                        "${p.optInt("questionCount", 0)} 题",
                                        "总分 ${p.optInt("totalScore", 100)}",
                                        "及格 ${p.optInt("passScore", 60)}",
                                        if (p.optInt("durationMin", 0) > 0) "限时 ${p.optInt("durationMin")} 分钟" else "不限时"
                                    ).joinToString(" · "),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (records.isNotEmpty()) {
                    item {
                        Text("我的成绩", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 4.dp))
                    }
                    items(records, key = { "r" + it.optLong("id", 0) }) { r ->
                        val passed = r.optBoolean("passed", false)
                        KbCard(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.optString("paperTitle").ifBlank { "考试" },
                                        fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        formatDateTime(r.optString("submittedAt").ifBlank { r.optString("startedAt") }),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val badgeColor = if (passed) KbGreen else KbRed
                                Text(
                                    "${r.optInt("score", 0)} 分",
                                    fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                )
                                Spacer(Modifier.padding(start = 6.dp))
                                Text(
                                    if (passed) "通过" else "未过",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = badgeColor,
                                    modifier = Modifier
                                        .background(badgeColor.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
