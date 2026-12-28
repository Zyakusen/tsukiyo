package io.github.zyakusen.tsukiyo.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FilterTest {

    @Test
    fun tagFilter_defaultExcludesLowVote() {
        val inc = SearchFilter(FilterType.TAG, "纯爱/甜蜜", "纯爱/甜蜜")
        assertEquals("\$tag:纯爱/甜蜜\$", inc.raw)
        assertEquals("纯爱/甜蜜", inc.display)

        val exc = inc.toggleExclude()
        assertEquals("\$-tag:纯爱/甜蜜\$", exc.raw)
        assertEquals("排除 纯爱/甜蜜", exc.display)
    }

    @Test
    fun tagFilter_lowVoteUsesTagwNamespaceForBothIncludeAndExclude() {
        val inc = SearchFilter(FilterType.TAG, "纯爱/甜蜜", "纯爱/甜蜜", includeLowVote = true)
        assertEquals("\$tagw:纯爱/甜蜜\$", inc.raw)
        assertEquals("纯爱/甜蜜·含低愿力", inc.display)

        val exc = inc.toggleExclude()
        assertEquals("\$-tagw:纯爱/甜蜜\$", exc.raw)
        assertEquals("排除 纯爱/甜蜜·含低愿力", exc.display)

        val backToRegular = exc.toggleLowVote()
        assertEquals("\$-tag:纯爱/甜蜜\$", backToRegular.raw)
        assertEquals("排除 纯爱/甜蜜", backToRegular.display)
    }

    @Test
    fun nonTagFilter_ignoresLowVoteFlag() {
        val circle = SearchFilter(FilterType.CIRCLE, "DLsite", "DLsite", includeLowVote = true)
        assertEquals("\$circle:DLsite\$", circle.raw)
        assertEquals("DLsite", circle.display)
        assertEquals(circle, circle.toggleLowVote())
    }
}
