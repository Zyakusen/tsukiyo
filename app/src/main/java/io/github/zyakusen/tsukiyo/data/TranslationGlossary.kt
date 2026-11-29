package io.github.zyakusen.tsukiyo.data

/**
 * 内置默认术语表（`原文=译文`，每行一条）。
 *
 * 用途：
 * ① 微软 Edge 模式下通过占位符保护法（[protect] / [restore]）强制按用户指定译法输出；
 * ② OpenAI 模式下挑出文中命中的条目注入提示词约束；
 * ③ 常见目录/短词直接本地替换，零延迟。
 *
 * 用户可以在设置里增删改（输入即保存），也可以点「恢复默认」。
 */
object TranslationGlossary {

    val DEFAULT: String = """
        SEあり=含效果音
        SEなし=无效果音
        SE無し=无效果音
        効果音=效果音
        本編=正篇
        本编=正篇
        本篇=正篇
        特典=特典
        おまけ=附赠
        オマケ=附赠
        フリートーク=自由谈
        あとがき=后记
        体験版=体验版
        トラック=音轨
        バイノーラル=双耳录音
        耳舐め=舔耳
        耳かき=掏耳
        囁き=耳语
        ささやき=耳语
        オホ声=娇喘
        喘ぎ声=喘息声
        添い寝=陪睡
        手コキ=手交
        フェラ=口交
        台本=台本
        イラスト=插画
        声優=声优
        社团=社团
        KU100=KU100
        ASMR=ASMR
        WAV=WAV
        MP3=MP3
        FLAC=FLAC
    """.trimIndent()

    private val PLACEHOLDER_REGEX = Regex("__G(\\d+)__", RegexOption.IGNORE_CASE)
    private val ASCII_WORD = Regex("^[A-Za-z0-9]+$")

    data class ProtectedText(
        val text: String,
        val replacements: List<String>
    ) {
        /** 去掉所有占位符后剩余的文本（用于判断是否已完全被术语表覆盖）。 */
        fun stripped(): String = PLACEHOLDER_REGEX.replace(text, "").trim()
    }

    data class ValidationResult(
        val validCount: Int,
        val invalidLineNumbers: List<Int>
    )

    private fun splitEntry(line: String): Pair<String, String>? {
        val idx = line.indexOfFirst { it == '=' || it == '＝' }
        if (idx < 0) return null
        val from = line.substring(0, idx).trim()
        val to = line.substring(idx + 1).trim()
        return if (from.isBlank() || to.isBlank()) null else from to to
    }

    /** 解析成 原文→译文 映射（支持半角 `=` 与全角 `＝`，忽略空行、注释行与无效行），按原文长度降序排列以免短词抢占长词。 */
    fun parse(text: String): List<Pair<String, String>> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { splitEntry(it) }
            .sortedByDescending { it.first.length }
            .toList()

    /** 校验术语表格式：统计有效条数，并收集格式无效的行号（1-based，忽略空行与 `#` 注释行）。 */
    fun validate(text: String): ValidationResult {
        var valid = 0
        val invalid = mutableListOf<Int>()
        text.lineSequence().forEachIndexed { idx, raw ->
            val trimmed = raw.trim()
            if (trimmed.isBlank() || trimmed.startsWith("#")) return@forEachIndexed
            if (splitEntry(trimmed) != null) valid++ else invalid += (idx + 1)
        }
        return ValidationResult(validCount = valid, invalidLineNumbers = invalid)
    }

    /**
     * 将 [text] 中命中的术语替换为 `__G0__` / `__G1__` 占位符，防止机器翻译改写或直译。
     * 纯 ASCII 术语采用词边界匹配（避免误伤英文单词子串），其余（日/中等）按字面匹配。
     */
    fun protect(text: String, entries: List<Pair<String, String>>): ProtectedText {
        if (text.isEmpty() || entries.isEmpty()) return ProtectedText(text, emptyList())
        var current = text
        val replacements = mutableListOf<String>()
        for ((from, to) in entries) {
            if (from.isEmpty()) continue
            val pattern = if (ASCII_WORD.matches(from)) {
                Regex("(?<![A-Za-z0-9])${Regex.escape(from)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
            } else {
                Regex(Regex.escape(from))
            }
            if (pattern.containsMatchIn(current)) {
                val idx = replacements.size
                replacements += to
                current = pattern.replace(current, "__G${idx}__")
            }
        }
        return ProtectedText(current, replacements)
    }

    /** 将译文中的 `__G0__` 占位符还原为对应目标译文。 */
    fun restore(translated: String, replacements: List<String>): String {
        if (replacements.isEmpty()) return translated
        return PLACEHOLDER_REGEX.replace(translated) { m ->
            val idx = m.groupValues[1].toIntOrNull()
            if (idx != null && idx in replacements.indices) replacements[idx] else m.value
        }
    }
}
