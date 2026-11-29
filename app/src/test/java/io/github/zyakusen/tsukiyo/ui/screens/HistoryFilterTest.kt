package io.github.zyakusen.tsukiyo.ui.screens

import io.github.zyakusen.tsukiyo.data.entity.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFilterTest {

    private val sample = listOf(
        HistoryItem(
            workId = 1409639L,
            title = "坏心眼双子没完没了的OVERKILL射精忍耐地狱",
            circleName = "双子社",
            coverUrl = null,
            nsfw = true,
            viewedAt = 3000L,
            vas = "兎月りりむ / 陽向葵ゅか"
        ),
        HistoryItem(
            workId = 432880L,
            title = "耳かき癒し空間",
            circleName = "Moonlight",
            coverUrl = null,
            nsfw = false,
            viewedAt = 2000L,
            vas = "野上菜月"
        )
    )

    @Test
    fun `blank query returns all items`() {
        assertEquals(sample, filterHistory(sample, ""))
        assertEquals(sample, filterHistory(sample, "   "))
    }

    @Test
    fun `matches title, circle, and VAs case-insensitively`() {
        assertEquals(listOf(sample[0]), filterHistory(sample, "overkill"))
        assertEquals(listOf(sample[1]), filterHistory(sample, "moonlight"))
        assertEquals(listOf(sample[0]), filterHistory(sample, "兎月りりむ"))
    }

    @Test
    fun `matches 8-digit padded RJ code, 6-digit RJ code, and raw digits`() {
        assertEquals(listOf(sample[0]), filterHistory(sample, "RJ01409639"))
        assertEquals(listOf(sample[0]), filterHistory(sample, "rj1409639"))
        assertEquals(listOf(sample[0]), filterHistory(sample, "01409639"))
        assertEquals(listOf(sample[1]), filterHistory(sample, "RJ432880"))
    }

    @Test
    fun `multiple space-separated keywords use AND logic`() {
        assertEquals(listOf(sample[0]), filterHistory(sample, "双子 陽向葵"))
        assertTrue(filterHistory(sample, "双子 野上菜月").isEmpty())
    }
}
