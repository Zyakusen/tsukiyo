package io.github.zyakusen.tsukiyo.data

/**
 * 内置默认术语表（`原文=译文`，每行一条）。
 *
 * 用途：① 发给模型时只挑"文中出现过的"条目作为约束，省 token；
 * ② 文件名这类结构化文本可以**纯规则翻译**（不调模型）；
 * ③ 模型译错的专业词做一次后校正。
 *
 * 用户可以在设置里增删改（整份替换），也可以点「恢复默认」。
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

    /** 解析成 原文→译文 映射（忽略空行与不含 `=` 的行）。 */
    fun parse(text: String): List<Pair<String, String>> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") && it.contains('=') }
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                val from = line.substring(0, idx).trim()
                val to = line.substring(idx + 1).trim()
                if (from.isBlank() || to.isBlank()) null else from to to
            }
            .toList()
}
