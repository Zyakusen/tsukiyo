package io.github.zyakusen.tsukiyo.util

import io.github.zyakusen.tsukiyo.data.model.Tag
import io.github.zyakusen.tsukiyo.data.model.TagHistory
import io.github.zyakusen.tsukiyo.data.model.TagI18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelsTest {

    private fun sampleTag(
        name: String?,
        zh: String? = null,
        ja: String? = null,
        en: String? = null,
        zhHistory: List<String> = emptyList()
    ): Tag = Tag(
        id = 1L,
        name = name,
        i18n = buildMap {
            if (zh != null || zhHistory.isNotEmpty()) {
                put("zh-cn", TagI18n(zh, null, zhHistory.map { TagHistory(it, null) }))
            }
            if (ja != null) put("ja-jp", TagI18n(ja, null, null))
            if (en != null) put("en-us", TagI18n(en, null, null))
        },
        upvote = null,
        downvote = null,
        voteRank = null,
        voteStatus = null,
        count = 10
    )

    @Test
    fun tagDisplayName_returnsLocalizedNameNormally() {
        val tag = sampleTag(name = "环绕音", zh = "双声道立体声/人头麦", ja = "バイノーラル/ダミヘ", en = "Binaural")
        assertEquals("双声道立体声/人头麦", tagDisplayName(tag, "zh-cn"))
        assertEquals("バイノーラル/ダミヘ", tagDisplayName(tag, "ja-jp"))
        assertEquals("Binaural", tagDisplayName(tag, "en-us"))
    }

    @Test
    fun tagDisplayName_fallsBackToChineseRawWhenZhPollutedWithKana() {
        // 模拟 2026-11-27 上游将日文误写入 zh-cn 的异常数据
        val polluted = sampleTag(name = "舔耳", zh = "耳舐め", ja = "耳舐め", en = "Ear Licking")
        assertEquals("舔耳", tagDisplayName(polluted, "zh-cn"))
        // 日语模式下仍正常显示日文
        assertEquals("耳舐め", tagDisplayName(polluted, "ja-jp"))

        // 原始名本身就是含假名（如 TRPGシナリオ）时保持原样
        val legitimate = sampleTag(name = "TRPGシナリオ", zh = "TRPGシナリオ", ja = "TRPGシナリオ")
        assertEquals("TRPGシナリオ", tagDisplayName(legitimate, "zh-cn"))
    }

    @Test
    fun tagMatchesQuery_matchesDisplayRawHistoryAllLocalesAndExtraQueries() {
        val tag = sampleTag(
            name = "环绕音",
            zh = "双声道立体声/人头麦",
            ja = "バイノーラル/ダミヘ",
            en = "Binaural",
            zhHistory = listOf("环绕音", "人头麦旧称")
        )
        assertTrue(tagMatchesQuery(tag, "双声道", "zh-cn"))
        assertTrue(tagMatchesQuery(tag, "环绕音", "zh-cn"))
        assertTrue(tagMatchesQuery(tag, "人头麦旧称", "zh-cn"))
        assertTrue(tagMatchesQuery(tag, "binaural ", "zh-cn"))
        assertTrue(tagMatchesQuery(tag, "バイノーラル", "zh-cn"))
        assertTrue(tagMatchesQuery(tag, "雙聲道", "zh-cn", extraQueries = listOf("双声道")))
        assertFalse(tagMatchesQuery(tag, "助眠", "zh-cn"))
    }

    @Test
    fun filterTextMatches_handlesTrimCaseAndSpaces() {
        assertTrue(filterTextMatches("HONEY NOIR", ""))
        assertTrue(filterTextMatches("HONEY NOIR", "honey noir"))
        assertTrue(filterTextMatches("HONEY NOIR", "  HONEY NOIR  "))
        assertTrue(filterTextMatches("HONEY NOIR", "honeynoir"))
        assertFalse(filterTextMatches("HONEY NOIR", "HONEY BEE"))
        assertFalse(filterTextMatches(null, "HONEY"))
    }
}
