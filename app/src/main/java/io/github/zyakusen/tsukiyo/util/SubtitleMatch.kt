package io.github.zyakusen.tsukiyo.util

import java.text.Normalizer

/**
 * 音频 ↔ 字幕的匹配规则（**播放、导出、手动指定字幕共用这一份**）。
 *
 * 为什么单独抽出来：之前播放侧与导出侧各自维护一份"候选文件名"，还漏了最常见的一种
 * （`基名.vtt`），于是出现了"字幕就在同一个作品里、甚至在同一个目录里，却既不显示也导不出"的问题
 * （典型：RJ01711287，字幕放在 `字幕（机翻）/01_xxx.vtt`）。
 *
 * 匹配分档（数字越小越优先），同档内再按扩展名与语言排序：
 *  1. 「音频全名 + 字幕扩展名」：`01 xxx.mp3.lrc` —— 服务器最常见的"字幕紧跟在音频名后"；
 *  2. 「基名 + 字幕扩展名」：`01 xxx.lrc` / `01 xxx.vtt` —— 社团自压字幕；
 *  3. 上面两种带语言标记：`01 xxx.ja.lrc` / `01 xxx.mp3.zh-Hans.vtt`；
 *  4. 归一化后相等：忽略 `（SE無し）`「【特典】」这类括号注释与空格、大小写。
 *
 * 扩展名优先顺序：**lrc → vtt → srt → ass/ssa → txt**
 * （lrc 是原生解析、导出也写 lrc；vtt/srt 需要转换，但都支持）。
 * 语言优先顺序：**简体中文 → 繁体中文 → 中文 → 日语 → 英语 → 韩语 → 其它**。
 */
object SubtitleMatch {

    /** 参与匹配的字幕扩展名（小写）。 */
    val SUBTITLE_EXTS = setOf("lrc", "vtt", "srt", "ass", "ssa", "txt")

    /** 扩展名优先级。 */
    private fun extRank(ext: String): Int = when (ext) {
        "lrc" -> 0
        "vtt" -> 1
        "srt" -> 2
        "ass" -> 3
        "ssa" -> 4
        else -> 5
    }

    /** 语言标记优先级（识别不到就当作"无语言标记"，排序时放在无标记之后）。 */
    private val LANG_RANK = mapOf(
        "zh-hans" to 0, "zh-cn" to 0, "zh_cn" to 0, "chs" to 0, "sc" to 0, "简体" to 0, "简中" to 0,
        "zh-hant" to 1, "zh-tw" to 1, "zh_tw" to 1, "cht" to 1, "tc" to 1, "繁体" to 1, "繁中" to 1,
        "zh" to 2, "中文" to 2, "cn" to 2,
        "ja" to 3, "jp" to 3, "jpn" to 3, "日本語" to 3, "日语" to 3,
        "en" to 4, "eng" to 4, "英语" to 4, "英文" to 4,
        "ko" to 5, "kor" to 5, "韩语" to 5, "韓国" to 5
    )

    private val LANG_RANK_NONE = 10

    /** 按长度从长到短匹配，保证 `zh-Hans` 先于 `zh` 命中。 */
    private val LANG_KEYS = LANG_RANK.entries.sortedByDescending { it.key.length }

    /** 括号注释：`（SE無し）`、`(ルームver)`、`【特典】`、`[_…]`、`���…】` 等。 */
    private val ANNOTATION = Regex("[（(\\[【｛{][^）)\\]】｝}]*[）)\\]】｝}]")

    /** 去掉扩展名（只去一层，`.mp3.vtt` 会先被调用方处理成全名匹配）。 */
    fun stem(title: String): String {
        val t = title.trim()
        val dot = t.lastIndexOf('.')
        return if (dot > 0 && t.substring(dot + 1).lowercase() in SUBTITLE_EXTS) t.substring(0, dot) else t
    }

    fun extOf(title: String): String {
        val t = title.trim()
        val dot = t.lastIndexOf('.')
        return if (dot > 0) t.substring(dot + 1).lowercase() else ""
    }

    /** 归一化：全角转半角、小写、去括号注释、去空白与常见分隔符。 */
    fun normalize(raw: String): String {
        val nfkc = runCatching { Normalizer.normalize(raw, Normalizer.Form.NFKC) }.getOrDefault(raw)
        return nfkc.lowercase()
            .replace(ANNOTATION, "")
            .filterNot { it.isWhitespace() || it == '_' || it == '-' || it == '·' || it == '　' }
    }

    /**
     * 拆出尾部的语言标记（如 `xxx.ja` / `xxx_zh-Hans` / `xxx 简体` / `xxx.mp3.cht`）。
     * 用"后缀 + 分隔符边界"匹配，这样 `zh-Hans` 这种自带连字符的标记也能识别。
     * @return Pair(去掉语言标记后的名字, 语言优先级)；没有语言标记时返回 (原名, LANG_RANK_NONE)
     */
    private fun splitLanguage(name: String): Pair<String, Int> {
        val trimmed = name.trim()
        val lower = trimmed.lowercase()
        for ((key, rank) in LANG_KEYS) {
            if (!lower.endsWith(key)) continue
            val cut = trimmed.length - key.length
            if (cut == 0) return "" to rank
            val sep = trimmed[cut - 1]
            if (sep == '.' || sep == '_' || sep == '-' || sep.isWhitespace()) {
                return trimmed.substring(0, cut - 1) to rank
            }
        }
        return trimmed to LANG_RANK_NONE
    }

    /**
     * 字幕 [subtitleTitle] 与音频 [audioTitle] 的匹配档位；不匹配返回 null。
     * 档位只用于排序，越小越优先。
     */
    fun rankOf(subtitleTitle: String, audioTitle: String): Int? {
        val ext = extOf(subtitleTitle)
        if (ext !in SUBTITLE_EXTS) return null
        val sStem = stem(subtitleTitle)
        if (sStem.isBlank()) return null
        val audioFull = audioTitle.trim()
        val audioBase = baseName(audioFull)
        val audioExt = extOf(audioFull)

        val extP = extRank(ext)
        val (sStemNoLang, langRank) = splitLanguage(sStem)
        val (sNorm, _) = splitLanguage(normalize(sStem))

        // 1) 全名 + 扩展名（含带语言标记的变体）
        if (sStem.equals(audioFull, ignoreCase = true)) return 0 * 100 + langRank * 4 + extP
        if (sStemNoLang.equals(audioFull, ignoreCase = true)) return 1 * 100 + langRank * 4 + extP

        // 2) 基名 + 扩展名（含带语言标记的变体）
        if (sStem.equals(audioBase, ignoreCase = true)) return 2 * 100 + langRank * 4 + extP
        if (sStemNoLang.equals(audioBase, ignoreCase = true)) return 3 * 100 + langRank * 4 + extP

        // 3) 归一化后相等（忽略括号注释 / 空格 / 大小写），带语言标记的稍后
        val baseNorm = normalize(audioBase)
        val fullNorm = if (audioExt.isNotEmpty()) normalize(audioFull) else baseNorm
        if (langRank == LANG_RANK_NONE) {
            if (sNorm == baseNorm) return 4 * 100 + extP
            if (sNorm == fullNorm) return 5 * 100 + extP
        } else {
            if (sNorm == baseNorm) return 6 * 100 + langRank * 4 + extP
            if (sNorm == fullNorm) return 7 * 100 + langRank * 4 + extP
        }
        return null
    }

    /** 从候选字幕标题里挑最匹配 [audioTitle] 的那个；没有匹配返回 null。 */
    fun best(audioTitle: String, candidates: List<String>): String? =
        candidates.asSequence()
            .mapNotNull { t -> rankOf(t, audioTitle)?.let { t to it } }
            .minByOrNull { it.second }
            ?.first

    /** 这个文件算不算字幕（用于"只让字幕可点"的手动选择界面）。 */
    fun isSubtitle(title: String): Boolean = extOf(title) in SUBTITLE_EXTS
}
