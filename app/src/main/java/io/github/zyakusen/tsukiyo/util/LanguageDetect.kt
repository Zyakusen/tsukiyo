package io.github.zyakusen.tsukiyo.util

/** 文本语言判断结果（只关心"需不需要翻译"和"用哪条路径"）。 */
enum class TextLang {
    /** 日文（含假名，最可靠） */
    JA,

    /** 简体中文 */
    ZH_HANS,

    /** 繁体中文 */
    ZH_HANT,

    /** 其它语言（英文、韩文…） */
    OTHER,

    /**
     * 汉字但判断不出是中文还是日文（没有假名、也没有简体/繁体特征字，例如 `特典`、`本編`）。
     * 这种情况**按需要翻译处理**：日文作品里大量这种纯汉字标题，跳过就会漏翻；
     * 如果模型返回原文不变，上层会当成"无需翻译"。
     */
    AMBIGUOUS,

    /** 空文本 */
    EMPTY
}

/**
 * 判断一段标题/文件名的语言。
 *
 * 关键点：**日文标题里大量汉字**，所以"有汉字就当中文"是错的 —— 假名才是日文的可靠信号。
 * 中文的简繁则靠"只出现在简体/繁体里的特征字"投票决定。
 */
object LanguageDetect {

    private val KANA = Regex("[\\u3040-\\u309F\\u30A0-\\u30FF\\uFF66-\\uFF9D]")
    private val HAN = Regex("[\\u4E00-\\u9FFF\\u3400-\\u4DBF]")

    /** 简体特征字（在繁体里不会这么写）。 */
    private const val SIMPLIFIED_MARKS =
        "们这说时国会为个来对开发后里还实际点种样电话听过问题应该经济认识学习爱让见书车马长门问间东动员师产业严丽举义乐习乡书买乱争于亏云亚产亩亲亿仅从仓仪们价众优会伙伟传伤伦伪体余佣侠俭债倾偿储"

    /** 繁体特征字。 */
    private const val TRADITIONAL_MARKS =
        "們這說時國會為個來對開發後裡還實際點種樣電話聽過問題應該經濟認識學習愛讓見書車馬長門問間東動員師產業嚴麗舉義樂習鄉書買亂爭於虧雲亞產畝親億僅從倉儀價眾優夥偉傳傷倫偽體餘傭俠儉債傾償儲"

    fun detect(raw: String): TextLang {
        val text = raw.trim()
        if (text.isEmpty()) return TextLang.EMPTY
        // 假名 → 日文（最可靠）
        if (KANA.containsMatchIn(text)) return TextLang.JA
        val hanCount = HAN.findAll(text).count()
        if (hanCount == 0) return TextLang.OTHER

        var simplified = 0
        var traditional = 0
        for (c in text) {
            if (SIMPLIFIED_MARKS.contains(c)) simplified++
            if (TRADITIONAL_MARKS.contains(c)) traditional++
        }
        return when {
            simplified > traditional -> TextLang.ZH_HANS
            traditional > simplified -> TextLang.ZH_HANT
            // 两种特征字都没有：可能是不带假名的日文（特典/本編），也可能是人名类中文
            else -> TextLang.AMBIGUOUS
        }
    }

    /** 目标语言（"zh-hans" / "zh-hant"）。 */
    fun needsTranslation(raw: String, target: String): Boolean {
        val lang = detect(raw)
        return when (lang) {
            TextLang.EMPTY -> false
            TextLang.ZH_HANS -> target != "zh-hans"
            TextLang.ZH_HANT -> target != "zh-hant"
            // 判不准就交给翻译（模型返回原文不变时上层视为无需翻译）
            else -> true
        }
    }
}
