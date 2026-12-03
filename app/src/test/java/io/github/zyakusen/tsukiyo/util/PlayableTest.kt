package io.github.zyakusen.tsukiyo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字幕解析与文件名工具：纯字符串处理，最容易在边界上「看着能跑、实际错位」。
 */
class PlayableTest {

    @Test
    fun `parses mm ss centisecond timestamps`() {
        val lines = parseLrc("[00:01.50]hello\n[00:02.00]world")
        assertEquals(2, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals("hello", lines[0].text)
        assertEquals("world", lines[1].text)
    }

    @Test
    fun `parses hh mm ss timestamps`() {
        val lines = parseLrc("[01:02:03.25]x")
        assertEquals(3_723_250L, lines[0].timeMs)
    }

    /** VTT 的毫秒是点号、SRT 是逗号，两者都要吃下。 */
    @Test
    fun `vtt parser accepts srt comma milliseconds`() {
        val lines = parseVtt("1\n00:00:01,000 --> 00:00:02,000\nhi\n")
        assertEquals(1, lines.size)
        assertEquals(1000L, lines[0].timeMs)
        assertEquals("hi", lines[0].text)
    }

    @Test
    fun `vtt to lrc writes mm ss centiseconds`() {
        assertEquals(
            "[00:01.50]hello",
            vttToLrc("WEBVTT\n\n00:00:01.500 --> 00:00:02.000\nhello\n")
        )
    }

    /** 多重扩展名要全部剥掉：`a.b.flac` → `a.b`（不能只去一层就停）。 */
    @Test
    fun `baseName strips multiple extensions`() {
        assertEquals("a.b", baseName("a.b.flac"))
        assertEquals("01", baseName("01.mp3"))
        assertEquals("01", baseName("01.mp3.vtt"))
    }

    @Test
    fun `isAudioFile accepts mp4 webm and is case insensitive`() {
        assertTrue(isAudioFile("A.MP4"))
        assertTrue(isAudioFile("b.WebM"))
        assertTrue(!isAudioFile("c.png"))
    }

    /** 没有 WEBVTT 头但含 `-->` 的内容也按 VTT 解析（SRT 就长这样）。 */
    @Test
    fun `parseSubtitle auto detects vtt by arrow`() {
        val lines = parseSubtitle("NOTE x\n00:00:05.000 --> 00:00:06.000\nyo")
        assertEquals(5000L, lines[0].timeMs)
        assertEquals("yo", lines[0].text)
    }

    @Test
    fun `currentLrcIndex returns the last line at or before the position`() {
        val lines = parseLrc("[00:00.00]a\n[00:01.00]b\n[00:02.00]c")
        assertEquals(-1, currentLrcIndex(lines, -1))
        assertEquals(0, currentLrcIndex(lines, 500))
        assertEquals(1, currentLrcIndex(lines, 1500))
        assertEquals(2, currentLrcIndex(lines, 9999))
        assertEquals(-1, currentLrcIndex(emptyList(), 1000))
    }

    @Test
    fun `parseVtt preserves all lines within a multiline cue`() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:04.500
            第一行台词
            第二行台词
            第三行台词

            00:05.250 --> 00:08.000
            短时间戳第一行
            短时间戳第二行
        """.trimIndent()
        val lines = parseVtt(vtt)
        assertEquals(2, lines.size)
        assertEquals(1000L, lines[0].timeMs)
        assertEquals("第一行台词\n第二行台词\n第三行台词", lines[0].text)
        assertEquals(5250L, lines[1].timeMs)
        assertEquals("短时间戳第一行\n短时间戳第二行", lines[1].text)
    }

    @Test
    fun `parseVtt handles multiline srt even without blank separator lines`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,000
            台词A1
            台词A2
            2
            00:00:04,000 --> 00:00:06,000
            台词B1
            台词B2
        """.trimIndent()
        val lines = parseVtt(srt)
        assertEquals(2, lines.size)
        assertEquals("台词A1\n台词A2", lines[0].text)
        assertEquals("台词B1\n台词B2", lines[1].text)
    }

    @Test
    fun `parseLrc preserves continuation lines and merges duplicate timestamps`() {
        val lrc = """
            [ti:Sample]
            [00:01.00]第一行
            续行内容
            [00:05.00]日本語セリフ
            [00:05.00]中文翻译
            [00:09.00]
        """.trimIndent()
        val lines = parseLrc(lrc)
        assertEquals(3, lines.size)
        assertEquals(1000L, lines[0].timeMs)
        assertEquals("第一行\n续行内容", lines[0].text)
        assertEquals(5000L, lines[1].timeMs)
        assertEquals("日本語セリフ\n中文翻译", lines[1].text)
        assertEquals(9000L, lines[2].timeMs)
        assertEquals("", lines[2].text)
    }

    @Test
    fun `SubtitleTranslate extracts and rebuilds lrc continuation lines`() {
        val lrc = "[00:01.00]おはよう\n今日もよろしく\n[00:05.00]おやすみ"
        val extracted = SubtitleTranslate.extract("lrc", lrc)
        assertEquals(listOf("おはよう", "今日もよろしく", "おやすみ"), extracted)
        val rebuilt = SubtitleTranslate.rebuild("lrc", lrc, listOf("早上好", "今天也请多关照", "晚安"))
        assertEquals("[00:01.00]早上好\n今天也请多关照\n[00:05.00]晚安", rebuilt)
    }
}
