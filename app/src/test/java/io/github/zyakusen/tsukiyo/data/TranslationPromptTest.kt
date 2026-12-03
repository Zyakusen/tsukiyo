package io.github.zyakusen.tsukiyo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationPromptTest {

    @Test
    fun resolve_replacesTargetPlaceholderForSimplifiedAndTraditional() {
        val hans = TranslationPrompt.resolve(TranslationPrompt.DEFAULT, "简体中文")
        val hant = TranslationPrompt.resolve(TranslationPrompt.DEFAULT, "繁體中文（台灣用語）")

        assertTrue(hans.contains("日文→简体中文"))
        assertTrue(!hans.contains(TranslationPrompt.TARGET_PLACEHOLDER))
        assertTrue(hant.contains("日文→繁體中文（台灣用語）"))
        assertTrue(!hant.contains(TranslationPrompt.TARGET_PLACEHOLDER))
    }

    @Test
    fun resolve_fallsBackToDefaultWhenTemplateBlank() {
        val resolved = TranslationPrompt.resolve("   \n\t  ", "简体中文")
        assertEquals(TranslationPrompt.resolve(TranslationPrompt.DEFAULT, "简体中文"), resolved)
    }

    @Test
    fun buildPrompts_preservesUserTemplateAndAppendsProtocolAndGlossary() {
        val custom = "请用温柔口语翻译为{{target}}。"
        val glossary = "\n术语必须严格按给定译法（优先于其它规则）：耳舐め→舔耳"

        val single = TranslationPrompt.buildSingleSystemPrompt(custom, "简体中文", "作品标题", glossary)
        assertTrue(single.startsWith("请用温柔口语翻译为简体中文。"))
        assertTrue(single.contains("当前待译内容类型：作品标题"))
        assertTrue(single.endsWith(glossary))

        val plain = TranslationPrompt.buildPlainSystemPrompt(custom, "繁體中文（台灣用語）", glossary)
        assertTrue(plain.startsWith("请用温柔口语翻译为繁體中文（台灣用語）。"))
        assertTrue(plain.contains("保留原有的换行与空行结构"))
        assertTrue(plain.endsWith(glossary))

        val batch = TranslationPrompt.buildBatchSystemPrompt(custom, "简体中文", glossary, strictJson = true)
        assertTrue(batch.startsWith("请用温柔口语翻译为简体中文。"))
        assertTrue(batch.contains("只输出一个 JSON 对象"))
        assertTrue(batch.contains("占位符 {{0}}"))
        assertTrue(batch.contains(glossary))
        assertTrue(batch.contains("纯 JSON"))
    }

    @Test
    fun translationStoreKey_changesWhenPromptChanges() {
        val k1 = TranslationStore.key("title", "zh-hans", "openai", "g", "src", "prompt A")
        val k2 = TranslationStore.key("title", "zh-hans", "openai", "g", "src", "prompt B")
        val kEdge = TranslationStore.key("title", "zh-hans", "edge", "g", "src", "")

        assertNotEquals(k1, k2)
        assertNotEquals(k1, kEdge)
        assertEquals("title|zh-hans|edge|${"g".hashCode()}|src", kEdge)
    }
}
