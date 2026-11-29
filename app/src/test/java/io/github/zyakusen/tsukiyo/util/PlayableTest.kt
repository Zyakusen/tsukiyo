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
}
