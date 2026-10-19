package io.github.zyakusen.tsukiyo.util

import android.content.Context
import android.content.res.AssetManager
import android.icu.text.Transliterator

/**
 * 简 ⇄ 繁 转换（**不调用 LLM、不消耗额度**）。
 *
 * 词典来自 **OpenCC**（Apache-2.0，`data/dictionary`），已作为 assets 内置：
 *  * `tw_phrases.txt`：大陆用词 → 台湾用词（`U盤→隨身碟`、`國中→初中` 的反向同理）
 *  * `st_phrases.txt`：简体短语 → 繁体短语（4.9 万条，修正多音字/一词多形）
 *  * `ts_phrases.txt`：繁体短语 → 简体短语
 *  * `ts_characters.txt`：繁体字 → 简体字（ICU 不可用时的兜底）
 *  * `tw_variants.txt`：台湾异体字统一（`裏/裡`）
 *
 * 字符级转换用 Android 自带的 ICU 音译器；**用词差异只能靠词典**，这也是 OpenCC 的核心价值。
 *
 * 替换采用**最长优先**（避免短词抢先匹配、把长词拆坏）。
 */
class ZhConvert(context: Context) {

    private val assets: AssetManager = context.applicationContext.assets

    private val twPhrases by lazy { PhraseTable.load(assets, "opencc/tw_phrases.txt") }
    private val twPhrasesRev by lazy { PhraseTable.load(assets, "opencc/tw_phrases_rev.txt") }
    private val stPhrases by lazy { PhraseTable.load(assets, "opencc/st_phrases.txt") }
    private val tsPhrases by lazy { PhraseTable.load(assets, "opencc/ts_phrases.txt") }
    private val tsCharacters by lazy { PhraseTable.load(assets, "opencc/ts_characters.txt") }
    private val twVariants by lazy { PhraseTable.load(assets, "opencc/tw_variants.txt") }

    private val icuToTraditional by lazy {
        runCatching { Transliterator.getInstance("Simplified-Traditional") }.getOrNull()
    }
    private val icuToSimplified by lazy {
        runCatching { Transliterator.getInstance("Traditional-Simplified") }.getOrNull()
    }

    /**
     * OpenCC 的通用词表没覆盖、但实际会遇到的台湾/大陆用词（教育、交通、生活类）。
     * 按需继续补 —— 也可以从"同一作品同时提供简繁字幕"的平行文本里挖。
     */
    private val TW_VOCAB = listOf(
        "國中" to "初中", "國小" to "小学", "國中生" to "初中生", "國小生" to "小学生",
        "捷運" to "地铁", "網咖" to "网吧", "機車" to "摩托车", "腳踏車" to "自行车",
        "便當" to "盒饭", "悠遊卡" to "交通卡", "工讀生" to "兼职生", "服務生" to "服务员",
        "影印" to "复印", "印表機" to "打印机", "郵差" to "邮递员", "耶誕" to "圣诞",
        "泡麵" to "方便面", "優格" to "酸奶", "雷射" to "激光", "吃到飽" to "自助餐",
        "洗面乳" to "洗面奶", "幼稚園" to "幼儿园", "安親班" to "托管班", "網購" to "网购",
        "計程車" to "出租车", "公車" to "公交车", "隨身碟" to "U盘", "硬碟" to "硬盘",
        "螢幕" to "屏幕", "影片" to "视频", "資訊" to "信息", "網路" to "网络"
    )

    private val twSupplement = PhraseTable(
        HashMap<String, String>().apply { TW_VOCAB.forEach { (tw, cn) -> put(tw, cn) } }
    )

    private val cnSupplement = PhraseTable(
        HashMap<String, String>().apply { TW_VOCAB.forEach { (tw, cn) -> put(cn, tw) } }
    )

    /** 至少有一边可用（ICU 或字符词典）才认为能做简繁转换。 */
    val isAvailable: Boolean
        get() = icuToTraditional != null || icuToSimplified != null || tsCharacters.size > 0

    fun toTraditional(text: String): String {
        if (text.isBlank()) return text
        // 顺序很关键（与 OpenCC 的 s2twp 一致）：
        //   ⓪ 补充词表（键为**简体**大陆用词，如 初中/地铁/U盘）—— 必须在转字形之前
        //   ① 简体短语 → 繁体（多音字/一词多形修正）
        //   ② 字符级 简体 → 繁体（ICU）
        //   ③ **此时文本已是繁体**，才能命中 TWPhrases 的键（它的键是"大陆用词的繁体写法"，
        //      例如 網絡→網路、文件→檔案、設置→設定）
        //   ④ 台湾异体字统一（裏→裡）
        var out = cnSupplement.apply(text)
        out = stPhrases.apply(out)
        out = icuToTraditional?.transliterate(out) ?: out
        out = twPhrases.apply(out)
        out = twVariants.apply(out)
        return out
    }

    fun toSimplified(text: String): String {
        if (text.isBlank()) return text
        // 顺序（与 tw2sp 一致）：② 台湾用词 → 大陆用词（值仍是繁体字）→ ③ 繁→简
        var out = twSupplement.apply(text)
        out = twPhrasesRev.apply(out)
        out = tsPhrases.apply(out)
        out = icuToSimplified?.transliterate(out) ?: tsCharacters.apply(out)
        return out
    }

    /** 「原文<TAB>译文」词表；最长优先替换。 */
    private class PhraseTable(private val map: HashMap<String, String>) {

        private val maxKeyLength: Int = map.keys.maxOfOrNull { it.length } ?: 0

        val size: Int get() = map.size

        fun apply(text: String): String {
            if (map.isEmpty() || text.isEmpty()) return text
            val sb = StringBuilder(text.length + 8)
            var i = 0
            while (i < text.length) {
                var matched = false
                val limit = minOf(maxKeyLength, text.length - i)
                for (len in limit downTo 1) {
                    val translated = map[text.substring(i, i + len)]
                    if (translated != null) {
                        sb.append(translated)
                        i += len
                        matched = true
                        break
                    }
                }
                if (!matched) {
                    sb.append(text[i])
                    i++
                }
            }
            return sb.toString()
        }

        companion object {
            fun load(assets: AssetManager, path: String): PhraseTable {
                val map = HashMap<String, String>(1024)
                runCatching {
                    assets.open(path).bufferedReader().useLines { lines ->
                        lines.forEach { raw ->
                            if (raw.isBlank() || raw.startsWith("#")) return@forEach
                            val idx = raw.indexOf('\t').takeIf { it > 0 } ?: raw.indexOf('=')
                            if (idx <= 0) return@forEach
                            val key = raw.substring(0, idx).trim()
                            val value = raw.substring(idx + 1).trim()
                            if (key.isNotEmpty() && value.isNotEmpty()) map[key] = value
                        }
                    }
                }
                return PhraseTable(map)
            }
        }
    }
}
