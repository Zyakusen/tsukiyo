package io.github.zyakusen.tsukiyo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音频 ↔ 字幕匹配的排序规则（播放 / 导出 / 手动指定共用同一份）。
 *
 * 这组测试盯的是「档位顺序」：档位错了不会崩，只会出现「字幕明明在同目录里却不显示/导不出」。
 */
class SubtitleMatchTest {

    /** ①「音频全名 + 字幕扩展名」优先于 ②「基名 + 字幕扩展名」。 */
    @Test
    fun `full audio name beats base name`() {
        val audio = "01_foo.mp3"
        assertEquals(
            "01_foo.mp3.lrc",
            SubtitleMatch.best(audio, listOf("01_foo.lrc", "01_foo.mp3.lrc"))
        )
    }

    /** 括号注释（【通常版】等）在归一化阶段被丢弃，不应阻止匹配。 */
    @Test
    fun `bracket annotations do not prevent a match`() {
        val audio = "01_SEなし【通常版】.wav"
        assertEquals("01_SEなし.lrc", SubtitleMatch.best(audio, listOf("01_SEなし.lrc")))
    }

    /**
     * 边界文档化：SE 标记属于文件名本身（不是括号注释），
     * 所以 `SEあり` 字幕不会错配给 `SEなし` 音频。
     */
    @Test
    fun `SE versions are different names and must not cross-match`() {
        assertNull(SubtitleMatch.rankOf("01_SEあり.lrc", "01_SEなし.wav"))
    }

    /** 同档位内简体中文优先于繁体中文。 */
    @Test
    fun `simplified Chinese beats traditional at the same tier`() {
        assertEquals(
            "01_foo.chs.lrc",
            SubtitleMatch.best("01_foo.mp3", listOf("01_foo.cht.lrc", "01_foo.chs.lrc"))
        )
    }

    /** 扩展名优先顺序 lrc → vtt → srt。 */
    @Test
    fun `lrc outranks srt`() {
        assertEquals(
            "01_foo.lrc",
            SubtitleMatch.best("01_foo.mp3", listOf("01_foo.srt", "01_foo.lrc"))
        )
    }

    /** `zh-Hans` 必须比裸 `zh` 先被识别（语言键按长度降序匹配）。 */
    @Test
    fun `zh-Hans is recognised before bare zh`() {
        val hans = SubtitleMatch.rankOf("01_foo.zh-Hans.lrc", "01_foo.mp3")!!
        val zh = SubtitleMatch.rankOf("01_foo.zh.lrc", "01_foo.mp3")!!
        assertTrue(hans < zh)
    }

    @Test
    fun `unrelated subtitle returns null`() {
        assertNull(SubtitleMatch.rankOf("02_bar.lrc", "01_foo.mp3"))
    }

    @Test
    fun `isSubtitle accepts subtitle extensions case insensitively`() {
        assertTrue(SubtitleMatch.isSubtitle("a.lrc"))
        assertTrue(SubtitleMatch.isSubtitle("a.VTT"))
        assertTrue(!SubtitleMatch.isSubtitle("a.mp3"))
    }
}
