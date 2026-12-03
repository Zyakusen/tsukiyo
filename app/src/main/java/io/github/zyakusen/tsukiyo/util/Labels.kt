package io.github.zyakusen.tsukiyo.util

import io.github.zyakusen.tsukiyo.data.model.Tag

data class ProgressOption(val value: String, val label: String)

val progressOptions = listOf(
    ProgressOption("marked", "想听"),
    ProgressOption("listening", "在听"),
    ProgressOption("listened", "已听"),
    ProgressOption("replay", "重听"),
    ProgressOption("postponed", "搁置")
)

val tagLanguageOptions = listOf(
    "zh-cn" to "中文",
    "ja-jp" to "日本語",
    "en-us" to "English"
)

fun progressLabel(value: String?): String =
    progressOptions.firstOrNull { it.value == value }?.label ?: (value ?: "")

fun displayPlaylistName(name: String?): String = when (name) {
    "__SYS_PLAYLIST_MARKED" -> "我标记的"
    "__SYS_PLAYLIST_LIKED" -> "我喜欢的"
    else -> name ?: "播放列表"
}

fun isSystemPlaylist(name: String?): Boolean = name?.startsWith("__SYS_PLAYLIST_") == true

/** 从播放列表链接或纯 id 中解析出 uuid（如 https://www.asmr.one/playlist?id=xxx 或 .../playlist/xxx）。 */
fun parsePlaylistId(input: String): String? {
    val trimmed = input.trim()
    Regex("[?&]id=([0-9a-fA-F]{8}-[0-9a-fA-F-]+)").find(trimmed)?.groupValues?.get(1)?.let { return it }
    Regex("playlist/([0-9a-fA-F]{8}-[0-9a-fA-F-]+)").find(trimmed)?.groupValues?.get(1)?.let { return it }
    return Regex("^([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})$").find(trimmed)?.groupValues?.get(1)
}

data class PrivacyOption(val value: Int, val label: String)

val privacyOptions = listOf(
    PrivacyOption(0, "私享"),
    PrivacyOption(1, "不公开"),
    PrivacyOption(2, "公开")
)

fun privacyLabel(value: Int?): String = privacyOptions.firstOrNull { it.value == value }?.label ?: "私享"

private val KANA_REGEX = Regex("[\u3040-\u30FF]")

fun tagDisplayName(tag: Tag, lang: String): String {
    val localized = (tag.i18n?.get(lang)
        ?: tag.i18n?.entries?.firstOrNull { it.key.equals(lang, ignoreCase = true) }?.value)
        ?.name
        ?.takeIf { it.isNotBlank() }
    val raw = tag.name?.takeIf { it.isNotBlank() }
    // 防御上游偶发将日文误写入 zh-cn（如 2026-11-27 站点故障）：当 zh-cn 含假名而原始 name 不含假名时回退 raw
    if (lang.equals("zh-cn", ignoreCase = true) &&
        localized != null &&
        raw != null &&
        KANA_REGEX.containsMatchIn(localized) &&
        !KANA_REGEX.containsMatchIn(raw)
    ) {
        return raw
    }
    return localized ?: raw ?: ""
}

/** 通用筛选词匹配：去除首尾空格、忽略大小写，并兼容去空格匹配（如 `honeynoir` 匹配 `HONEY NOIR`）。 */
fun filterTextMatches(candidate: String?, query: String, extraQueries: List<String> = emptyList()): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    val text = candidate?.takeIf { it.isNotBlank() } ?: return false
    val queries = buildList(1 + extraQueries.size) {
        add(q)
        extraQueries.forEach { eq ->
            val trimmed = eq.trim()
            if (trimmed.isNotEmpty() && !trimmed.equals(q, ignoreCase = true)) add(trimmed)
        }
    }
    val compactText by lazy { text.filterNot { it.isWhitespace() } }
    return queries.any { term ->
        if (text.contains(term, ignoreCase = true)) return@any true
        val compactTerm = term.filterNot { it.isWhitespace() }
        compactTerm.isNotEmpty() && compactText.contains(compactTerm, ignoreCase = true)
    }
}

/**
 * 标签筛选匹配：除当前显示名外，同时匹配原始名、全部多语种译名与历史曾用名
 * （例如搜「环绕音」可命中「双声道立体声/人头麦」，搜中文/日文/英文均可定位）。
 */
fun tagMatchesQuery(
    tag: Tag,
    query: String,
    lang: String,
    extraQueries: List<String> = emptyList()
): Boolean {
    if (query.isBlank()) return true
    if (filterTextMatches(tagDisplayName(tag, lang), query, extraQueries)) return true
    if (filterTextMatches(tag.name, query, extraQueries)) return true
    tag.i18n?.values?.forEach { entry ->
        if (filterTextMatches(entry.name, query, extraQueries)) return true
        entry.history?.forEach { hist ->
            if (filterTextMatches(hist.name, query, extraQueries)) return true
        }
    }
    return false
}

/** 低愿力标签：网站已做分类，voteStatus==0 即低愿力（筛选不采纳、网页上显示为灰色）。 */
fun isLowVoteTag(tag: Tag): Boolean = tag.voteStatus == 0
