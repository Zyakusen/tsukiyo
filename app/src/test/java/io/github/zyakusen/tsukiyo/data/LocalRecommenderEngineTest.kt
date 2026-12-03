package io.github.zyakusen.tsukiyo.data

import io.github.zyakusen.tsukiyo.data.model.LanguageEditionInDb
import io.github.zyakusen.tsukiyo.data.model.Tag
import io.github.zyakusen.tsukiyo.data.model.Va
import io.github.zyakusen.tsukiyo.data.model.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRecommenderEngineTest {

    private fun tag(name: String, voteStatus: Int = 1, count: Int = 100) = Tag(
        id = name.hashCode().toLong(),
        name = name,
        i18n = null,
        upvote = 10,
        downvote = 0,
        voteRank = 10,
        voteStatus = voteStatus,
        count = count
    )

    private fun work(
        id: Long,
        circle: String = "CircleA",
        vas: List<String> = listOf("VA1"),
        tags: List<Tag> = listOf(tag("掏耳")),
        progress: String? = null,
        userRating: Double? = null,
        rateAverage: Double? = 4.7,
        rateCount: Int? = 80,
        dlCount: Int? = 1500,
        nsfw: Boolean = false,
        otherEditions: List<Long> = emptyList()
    ) = Work(
        id = id,
        title = "Work $id",
        circleId = circle.hashCode().toLong(),
        circleName = circle,
        nsfw = nsfw,
        release = "2026-09-01",
        dlCount = dlCount,
        price = 1100,
        reviewCount = 10,
        rateCount = rateCount,
        rateAverage2dp = rateAverage,
        rateCountDetail = null,
        rank = null,
        hasSubtitle = true,
        createDate = "2026-10-01",
        vas = vas.map { Va(it, it, 10) },
        tags = tags,
        languageEditions = null,
        otherLanguageEditionsInDb = otherEditions.map {
            LanguageEditionInDb(it, "JPN", "Edition $it", "RJ$it", false, "DLSITE")
        },
        workAttributes = null,
        ageCategoryString = null,
        duration = 3600,
        sourceType = "DLSITE",
        sourceId = "RJ$id",
        sourceUrl = null,
        userRating = userRating,
        reviewText = null,
        progress = progress,
        updatedAt = null,
        reviewUserName = null,
        circle = null,
        samCoverUrl = null,
        thumbnailCoverUrl = null,
        mainCoverUrl = null
    )

    @Test
    fun progressWeights_distinguishReplayListenedListeningMarkedPostponed() {
        assertTrue(LocalRecommenderEngine.progressWeight("replay") > LocalRecommenderEngine.progressWeight("listened"))
        assertTrue(LocalRecommenderEngine.progressWeight("listened") > LocalRecommenderEngine.progressWeight("listening"))
        assertTrue(LocalRecommenderEngine.progressWeight("listening") > LocalRecommenderEngine.progressWeight("marked"))
        assertTrue(LocalRecommenderEngine.progressWeight("marked") > LocalRecommenderEngine.progressWeight("postponed"))
        assertTrue(LocalRecommenderEngine.progressWeight("postponed") < 0.0)
    }

    @Test
    fun buildProfile_idfSuppressesUbiquitousTagsRelativeToNicheTags() {
        // 泛用高频标签出现 5 次（全站 40000 部），细分标签出现 3 次（全站 150 部）
        val reviewed = (1L..5L).map { idx ->
            val tags = if (idx <= 3L) listOf(tag("常见治愈"), tag("细分古风")) else listOf(tag("常见治愈"))
            work(idx, tags = tags, progress = "listened", userRating = 4.0)
        }
        val globalCounts = mapOf("常见治愈" to 40_000, "细分古风" to 150)

        val profile = LocalRecommenderEngine.buildProfile(
            reviewedWorks = reviewed,
            playlistSources = emptyList(),
            tagFavorites = TagFavorites(),
            tagLang = "zh-cn",
            globalTagCounts = globalCounts
        )

        assertTrue((profile.tagWeights["细分古风"] ?: 0.0) > (profile.tagWeights["常见治愈"] ?: 0.0))
    }

    @Test
    fun qualityGateAndBayesianRating_filterLowRatedAndPreferProvenQuality() {
        val provenHigh = work(1L, rateAverage = 4.8, rateCount = 200, dlCount = 5000)
        val singleVoteFive = work(2L, rateAverage = 5.0, rateCount = 1, dlCount = 30)
        val lowRated = work(3L, rateAverage = 3.5, rateCount = 25, dlCount = 800)

        assertTrue(LocalRecommenderEngine.passesQualityGate(provenHigh))
        assertFalse(LocalRecommenderEngine.passesQualityGate(lowRated))
        assertTrue(LocalRecommenderEngine.bayesianRating(provenHigh) > LocalRecommenderEngine.bayesianRating(singleVoteFive))
        assertTrue(LocalRecommenderEngine.qualityScore(provenHigh) > LocalRecommenderEngine.qualityScore(singleVoteFive))
    }

    @Test
    fun buildRecallQueries_coversDistinctInterestClustersAndHighQualityOrders() {
        val profile = LocalRecommenderEngine.UserProfile(
            tagWeights = mapOf(
                "舔耳" to 2.4,
                "催眠" to 2.1,
                "掏耳" to 1.9,
                "古风" to 1.7,
                "双声道立体声/人头麦" to 3.0
            ),
            vaWeights = mapOf("花泽" to 2.2),
            circleWeights = mapOf("某社团" to 2.0),
            excludedWorkIds = emptySet()
        )
        val queries = LocalRecommenderEngine.buildRecallQueries(profile, seed = 42L)
        assertTrue(queries.size >= 5)
        // 不会用泛用元标签作为查询锚点
        assertTrue(queries.none { it.query.contains("双声道立体声/人头麦") })
        // 单标签查询覆盖多个不同标签，而不是重复只查一个
        val singleTagQueries = queries.filter { it.query.startsWith("\$tag:") && !it.query.contains(" ") }
        assertTrue(singleTagQueries.map { it.query }.distinct().size >= 2)
        // 全部使用大众质量/热度排序，避免无评分低质新作灌水
        assertTrue(queries.all { it.order in setOf("dl_count", "rate_average_2dp", "review_count") })
    }

    @Test
    fun rankCandidates_enforcesQualityGateDominantTagQuotaAndExcludesSeen() {
        val profile = LocalRecommenderEngine.UserProfile(
            tagWeights = mapOf("标签A" to 3.0, "标签B" to 2.2, "标签C" to 2.0),
            vaWeights = emptyMap(),
            circleWeights = emptyMap(),
            excludedWorkIds = setOf(100L)
        )

        val candidates = listOf(
            work(100L, circle = "C0", vas = listOf("V0"), tags = listOf(tag("标签A"))), // 已看，应排除
            work(101L, circle = "C1", vas = listOf("V1"), tags = listOf(tag("标签A")), otherEditions = listOf(100L)), // 他语版，应排除
            work(102L, circle = "C2", vas = listOf("V2"), tags = listOf(tag("标签A")), rateAverage = 3.2, rateCount = 30), // 低分，应过滤
            work(201L, circle = "C3", vas = listOf("V3"), tags = listOf(tag("标签A")), rateAverage = 4.9, rateCount = 200, dlCount = 6000),
            work(202L, circle = "C4", vas = listOf("V4"), tags = listOf(tag("标签A")), rateAverage = 4.85, rateCount = 180, dlCount = 5000),
            work(203L, circle = "C5", vas = listOf("V5"), tags = listOf(tag("标签A")), rateAverage = 4.8, rateCount = 160, dlCount = 4000),
            work(204L, circle = "C6", vas = listOf("V6"), tags = listOf(tag("标签A")), rateAverage = 4.75, rateCount = 140, dlCount = 3500),
            work(301L, circle = "C7", vas = listOf("V7"), tags = listOf(tag("标签B")), rateAverage = 4.8, rateCount = 150, dlCount = 4200),
            work(302L, circle = "C8", vas = listOf("V8"), tags = listOf(tag("标签C")), rateAverage = 4.78, rateCount = 120, dlCount = 3800)
        )

        val ranked = LocalRecommenderEngine.rankCandidates(
            candidates = candidates,
            profile = profile,
            tagLang = "zh-cn",
            limit = 4,
            highQualityOnly = true,
            maxPerDominantTag = 2
        )

        val ids = ranked.mapNotNull { it.id }
        assertEquals(4, ids.size)
        assertFalse(100L in ids)
        assertFalse(101L in ids)
        assertFalse(102L in ids)
        // 主导标签 A 上限为 2，B 和 C 必须出现在前 4 结果中
        assertTrue(301L in ids)
        assertTrue(302L in ids)
    }

    @Test
    fun similarWorks_picksDistinctiveTagsAndRanksBestMatchesFirst() {
        val globalCounts = mapOf("双声道立体声/人头麦" to 50_000, "常见标签" to 20_000, "古风" to 300, "病娇" to 400)
        val target = work(
            id = 500L,
            circle = "TargetCircle",
            vas = listOf("TargetVA"),
            tags = listOf(tag("双声道立体声/人头麦"), tag("常见标签"), tag("古风"), tag("病娇")),
            nsfw = true
        )

        val queries = LocalRecommenderEngine.buildSimilarRecallQueries(target, "zh-cn", globalCounts)
        assertTrue(queries.any { it.query == "\$tag:古风\$ \$tag:病娇\$" })
        assertTrue(queries.any { it.query == "\$va:TargetVA\$" })
        assertTrue(queries.any { it.query == "\$circle:TargetCircle\$" })

        val candidates = listOf(
            target, // 自身，应排除
            work(501L, otherEditions = listOf(500L), tags = listOf(tag("古风"), tag("病娇"))), // 他语版，应排除
            work(601L, circle = "OtherCircle", vas = listOf("TargetVA"), tags = listOf(tag("古风"), tag("病娇")), rateAverage = 4.85, rateCount = 120, dlCount = 4000, nsfw = true),
            work(602L, circle = "OtherCircle2", vas = listOf("OtherVA"), tags = listOf(tag("常见标签")), rateAverage = 4.6, rateCount = 50, dlCount = 1000, nsfw = false)
        )

        val ranked = LocalRecommenderEngine.rankSimilarCandidates(
            target = target,
            candidates = candidates,
            tagLang = "zh-cn",
            globalTagCounts = globalCounts,
            highQualityOnly = true,
            limit = 10
        )

        val ids = ranked.mapNotNull { it.id }
        assertEquals(listOf(601L, 602L), ids)
    }

    @Test
    fun rankCandidates_deprioritizeIdsRotatesFreshWorksToFrontOnRefresh() {
        val profile = LocalRecommenderEngine.UserProfile(
            tagWeights = mapOf("标签A" to 2.5, "标签B" to 2.4),
            vaWeights = emptyMap(),
            circleWeights = emptyMap(),
            excludedWorkIds = emptySet()
        )
        val candidates = listOf(
            work(1L, circle = "C1", vas = listOf("V1"), tags = listOf(tag("标签A")), rateAverage = 4.9, rateCount = 200, dlCount = 5000),
            work(2L, circle = "C2", vas = listOf("V2"), tags = listOf(tag("标签B")), rateAverage = 4.88, rateCount = 190, dlCount = 4800),
            work(3L, circle = "C3", vas = listOf("V3"), tags = listOf(tag("标签A")), rateAverage = 4.82, rateCount = 160, dlCount = 4200),
            work(4L, circle = "C4", vas = listOf("V4"), tags = listOf(tag("标签B")), rateAverage = 4.80, rateCount = 150, dlCount = 4000)
        )

        val firstPass = LocalRecommenderEngine.rankCandidates(
            candidates = candidates,
            profile = profile,
            tagLang = "zh-cn",
            limit = 2,
            highQualityOnly = true
        ).mapNotNull { it.id }
        assertEquals(listOf(1L, 2L), firstPass)

        // 手动刷新时将上一批已展示的 [1L, 2L] 降权，应换出 [3L, 4L]
        val refreshed = LocalRecommenderEngine.rankCandidates(
            candidates = candidates,
            profile = profile,
            tagLang = "zh-cn",
            limit = 2,
            highQualityOnly = true,
            deprioritizeIds = firstPass.toSet()
        ).mapNotNull { it.id }
        assertEquals(listOf(3L, 4L), refreshed)
    }
}
