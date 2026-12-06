/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.shell

import org.json.JSONObject

/**
 * Android 的 `JSONObject.optString(name)` 在值为 JSON null 时**返回字面量 "null"**
 * （Android 实现走 `JSON.toString(JSONObject.NULL)` → `"null"`，和桌面版 org.json 行为不同）。
 * 后端很多可选字段（category / tags / author / ownerName / description / summary）经常是 null，
 * 直接 optString 就会把 "null" 渲染到界面上（外部测试 N144：多处字面 null）。
 *
 * 统一用 [str] 读这类**展示用**字段：null → 空串，调用方再决定兜底文案。
 * 注意：判空/比较逻辑（status、type 这类枚举）仍用 optString，行为不受影响。
 */
fun JSONObject.str(name: String): String {
    val v = optString(name)
    return if (v == "null") "" else v
}

/** 同上，空值给兜底文案（例如「未分类」） */
fun JSONObject.strOr(name: String, fallback: String): String = str(name).ifBlank { fallback }
