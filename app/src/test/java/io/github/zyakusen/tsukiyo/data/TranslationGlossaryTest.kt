package io.github.zyakusen.tsukiyo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationGlossaryTest {

    @Test
    fun `parse sorts longer source terms first`() {
        val entries = TranslationGlossary.parse("SE=音效\nSEあり=含效果音\n# 注释行\n无效行")
        assertEquals(listOf("SEあり" to "含效果音", "SE" to "音效"), entries)
    }

    @Test
    fun `protect and restore apply custom glossary terms inside long sentences`() {
        val entries = TranslationGlossary.parse("耳舐め=舔耳\nお姉ちゃん=大姐姐\n特典=特典")
        val p = TranslationGlossary.protect("お姉ちゃんの耳舐め特典", entries)
        assertEquals("__G0__の__G1____G2__", p.text)
        assertEquals(listOf("大姐姐", "舔耳", "特典"), p.replacements)

        // 模拟 Edge 翻译返回（保留占位符，甚至忽略大小写）
        val restored = TranslationGlossary.restore("__g0__的__G1____G2__", p.replacements)
        assertEquals("大姐姐的舔耳特典", restored)
    }

    @Test
    fun `ascii terms respect word boundaries`() {
        val entries = TranslationGlossary.parse("WAV=无损WAV")
        val p1 = TranslationGlossary.protect("wave sound WAV", entries)
        assertEquals("wave sound __G0__", p1.text)
        assertEquals("wave sound 无损WAV", TranslationGlossary.restore(p1.text, p1.replacements))
    }

    @Test
    fun `stripped is empty when whole text is covered by glossary`() {
        val entries = TranslationGlossary.parse("SEあり=含效果音\n本編=正篇")
        val p = TranslationGlossary.protect("SEあり 本編", entries)
        assertTrue(p.stripped().isEmpty())
        assertEquals("含效果音 正篇", TranslationGlossary.restore(p.text, p.replacements))
    }

    @Test
    fun `supports full-width equals and reports invalid line numbers`() {
        val text = "耳舐め＝舔耳\n\n# 注释\n没有等号的行\n右边为空=\n=左边为空\n本編=正篇"
        val entries = TranslationGlossary.parse(text)
        assertEquals(listOf("耳舐め" to "舔耳", "本編" to "正篇"), entries)

        val validation = TranslationGlossary.validate(text)
        assertEquals(2, validation.validCount)
        assertEquals(listOf(4, 5, 6), validation.invalidLineNumbers)
    }
}
