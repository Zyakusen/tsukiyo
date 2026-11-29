package io.github.zyakusen.tsukiyo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语言判断（只服务「要不要翻译、走哪条路径」）。
 *
 * 关键前提：日文标题里大量汉字，所以「有汉字就是中文」是错的 —— 假名才是可靠信号。
 */
class LanguageDetectTest {

    @Test
    fun `kana means Japanese`() {
        assertEquals(TextLang.JA, LanguageDetect.detect("こんにちは"))
        assertEquals(TextLang.JA, LanguageDetect.detect("カタカナ"))
    }

    @Test
    fun `simplified markers mean simplified Chinese`() {
        assertEquals(TextLang.ZH_HANS, LanguageDetect.detect("这个问题很好"))
    }

    @Test
    fun `traditional markers mean traditional Chinese`() {
        assertEquals(TextLang.ZH_HANT, LanguageDetect.detect("這個問題很好"))
    }

    /** 纯汉字、且没有简繁特征字（如「特典」）→ 判不准，交给翻译路径。 */
    @Test
    fun `pure han without markers is ambiguous`() {
        assertEquals(TextLang.AMBIGUOUS, LanguageDetect.detect("特典"))
        assertEquals(TextLang.AMBIGUOUS, LanguageDetect.detect("本編"))
    }

    @Test
    fun `empty and latin text`() {
        assertEquals(TextLang.EMPTY, LanguageDetect.detect("   "))
        assertEquals(TextLang.OTHER, LanguageDetect.detect("hello world"))
        assertEquals(TextLang.OTHER, LanguageDetect.detect("안녕하세요"))
    }

    @Test
    fun `needsTranslation follows the target script`() {
        assertTrue(LanguageDetect.needsTranslation("特典", "zh-hans"))
        assertTrue(LanguageDetect.needsTranslation("こんにちは", "zh-hans"))
        assertFalse(LanguageDetect.needsTranslation("这个问题很好", "zh-hans"))
        assertTrue(LanguageDetect.needsTranslation("这个问题很好", "zh-hant"))
        assertFalse(LanguageDetect.needsTranslation("這個問題很好", "zh-hant"))
        assertFalse(LanguageDetect.needsTranslation("  ", "zh-hans"))
    }
}
