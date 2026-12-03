package io.github.zyakusen.tsukiyo.data

import io.github.zyakusen.tsukiyo.data.model.Tag
import io.github.zyakusen.tsukiyo.data.model.Work
import io.github.zyakusen.tsukiyo.util.FilterType
import io.github.zyakusen.tsukiyo.util.SearchFilter
import io.github.zyakusen.tsukiyo.util.isLowVoteTag
import io.github.zyakusen.tsukiyo.util.tagDisplayName
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 客户端本地个性化推荐与相似作品核心算法（纯 Kotlin，无 Android 依赖，便于单元测试）。
 *
 * 首页个性化推荐设计要点：
 * 1. 偏好信号来自收藏进度（重听 > 已听 > 在听 > 想听 > 搁置）、个人评分、播放列表与显式收藏的标签/声优/社团，
 *    不依赖参考价值较低的纯浏览历史；
 * 2. 引入全站标签 IDF（逆文档频率）与次线性压缩，避免泛用高频标签一家独大；
 * 3. 多兴趣簇加权抽样召回 + 全站高口碑池重排，不再死盯出现最多的单一标签；
 * 4. 贝叶斯大众质量分（评分 + 评价数 + 下载量）与归一化个人偏好分平衡融合；
 * 5. MMR 标签去冗余 + 社团/声优/主导标签三重配额，确保最终列表兼具高质量与多样性。
 */
object LocalRecommenderEngine {

    /** 单条播放列表来源与其包含的作品列表。 */
    data class PlaylistSource(
        val playlistName: String?,
        val works: List<Work>
    )

    /** 汇总后的本地用户兴趣画像（已经过 IDF 与次线性平滑）。 */
    data class UserProfile(
        val tagWeights: Map<String, Double>,
        val vaWeights: Map<String, Double>,
        val circleWeights: Map<String, Double>,
        val excludedWorkIds: Set<Long>
    ) {
        val isEmpty: Boolean
            get() = tagWeights.values.none { it > 0.0 } &&
                vaWeights.values.none { it > 0.0 } &&
                circleWeights.values.none { it > 0.0 }
    }

    /** 发往 `GET /api/search/{query}` 的召回查询。 */
    data class RecallQuery(
        val query: String,
        val order: String,
        val pageSize: Int = 20,
        val page: Int = 1
    )

    // 过于泛用的元标签：降权处理，不作为核心题材召回主锚点
    private val GENERIC_TAGS = setOf(
        "双声道立体声/人头麦", "双声道/人头麦", "人头麦", "バイノーラル", "バイノーラル/ダミヘ", "binaural",
        "音声作品", "音声", "asmr", "男性向", "女性向", "全年龄", "全年齢", "r18", "r-18",
        "中文", "日本語", "日文", "英文", "english", "中文字幕", "多语言", "特典", "立体声"
    )

    /** 收藏进度的偏好权重：重听 > 已听 > 在听 > 想听 > 搁置。 */
    fun progressWeight(progress: String?): Double = when (progress) {
        "replay" -> 5.0
        "listened" -> 3.0
        "listening" -> 2.5
        "marked" -> 1.5
        "postponed" -> -0.5
        else -> 0.0
    }

    /** 个人评分权重（1–5 星；0 或 null 视为未评分）。 */
    fun ratingWeight(rating: Double?): Double {
        val r = rating?.takeIf { it > 0.0 } ?: return 0.0
        return when {
            r >= 4.5 -> 4.0
            r >= 3.5 -> 2.0
            r >= 2.5 -> 0.5
            r >= 1.5 -> -2.5
            else -> -4.0
        }
    }

    /** 播放列表来源权重。 */
    fun playlistWeight(playlistName: String?): Double = when (playlistName) {
        "__SYS_PLAYLIST_LIKED" -> 4.0
        "__SYS_PLAYLIST_MARKED" -> 2.0
        else -> 3.0
    }

    /**
     * 平滑 IDF（逆文档频率）因子：
     * 全站作品数越多的泛用标签权重越低，细分特色标签区分度越高。
     */
    fun tagIdf(tagName: String, globalTagCounts: Map<String, Int>): Double {
        if (isGenericTag(tagName)) return 0.20
        val count = globalTagCounts[tagName] ?: return 0.85
        if (count <= 0) return 0.85
        return (1.0 / (ln(1.0 + count.toDouble() / 80.0) + 1.0)).coerceIn(0.28, 1.0)
    }

    /** 从全站标签元数据构建 `当前语种显示名 -> 全站作品数` 映射。 */
    fun buildGlobalTagCountMap(tags: List<Tag>, tagLang: String): Map<String, Int> {
        val map = HashMap<String, Int>(tags.size * 2)
        for (tag in tags) {
            val count = tag.count ?: continue
            if (count <= 0) continue
            val display = tagDisplayName(tag, tagLang).trim()
            if (display.isNotEmpty()) map[display] = maxOf(map[display] ?: 0, count)
            val raw = tag.name?.trim().orEmpty()
            if (raw.isNotEmpty()) map[raw] = maxOf(map[raw] ?: 0, count)
        }
        return map
    }

    /**
     * 贝叶斯平滑评分（兼顾均分与评价人数，防止仅有 1–2 人打 5 星的冷门作品虚高）。
     * 先验均值 m = 4.2，先验权重 C = 15。
     */
    fun bayesianRating(work: Work): Double {
        val r = work.rateAverage2dp?.takeIf { it > 0.0 } ?: return 3.85
        val v = (work.rateCount ?: 0).coerceAtLeast(0).toDouble()
        if (v <= 0.0) return 3.85
        val m = 4.2
        val c = 15.0
        return (v * r + c * m) / (v + c)
    }

    /** 大众综合质量分（归一化到 `[0.0, 1.0]`：70% 贝叶斯评分 + 20% 下载热度 + 10% 评价基数）。 */
    fun qualityScore(work: Work): Double {
        val bayes = bayesianRating(work)
        val ratingNorm = ((bayes - 3.5) / 1.5).coerceIn(0.0, 1.0)
        val dl = (work.dlCount ?: 0).coerceAtLeast(0).toDouble()
        val dlNorm = (ln(1.0 + dl) / ln(1.0 + 10_000.0)).coerceIn(0.0, 1.0)
        val votes = (work.rateCount ?: 0).coerceAtLeast(0).toDouble()
        val voteNorm = (ln(1.0 + votes) / ln(1.0 + 300.0)).coerceIn(0.0, 1.0)
        return 0.70 * ratingNorm + 0.20 * dlNorm + 0.10 * voteNorm
    }

    /** 高口碑模式的基础门槛：淘汰明确低分或极少验证的低质作品。 */
    fun passesQualityGate(work: Work): Boolean {
        val rate = work.rateAverage2dp ?: 0.0
        val count = work.rateCount ?: 0
        val dl = work.dlCount ?: 0
        // 有足够评价但分数偏低 → 淘汰
        if (count >= 5 && rate < 4.2) return false
        // 几乎无评价且下载量极低 → 淘汰
        if (count < 3 && rate < 4.5 && dl < 80) return false
        return true
    }

    /** 根据收藏作品、播放列表与收藏标签构建用户画像（经 IDF 抑制与次线性饱和压缩）。 */
    fun buildProfile(
        reviewedWorks: List<Work>,
        playlistSources: List<PlaylistSource>,
        tagFavorites: TagFavorites,
        tagLang: String,
        globalTagCounts: Map<String, Int> = emptyMap()
    ): UserProfile {
        val rawTagScores = mutableMapOf<String, Double>()
        val rawVaScores = mutableMapOf<String, Double>()
        val rawCircleScores = mutableMapOf<String, Double>()
        val excluded = mutableSetOf<Long>()

        fun markExcluded(work: Work) {
            work.id?.let { excluded += it }
            work.otherLanguageEditionsInDb?.forEach { ed -> ed.id?.let { excluded += it } }
        }

        fun contributeWork(work: Work, weight: Double) {
            if (weight == 0.0) return
            val validTags = extractValidTags(work, tagLang)
            val tagNorm = if (validTags.isEmpty()) 1.0 else 1.0 / sqrt(validTags.size.toDouble())
            for (tag in validTags) {
                val delta = if (weight > 0) weight * tagNorm else weight * 0.45 * tagNorm
                rawTagScores[tag] = (rawTagScores[tag] ?: 0.0) + delta
            }

            val vaDelta = if (weight > 0) weight * 0.9 else weight * 0.35
            extractVas(work).forEach { va ->
                rawVaScores[va] = (rawVaScores[va] ?: 0.0) + vaDelta
            }

            extractCircle(work)?.let { circle ->
                val circleDelta = if (weight > 0) weight * 0.75 else weight * 0.3
                rawCircleScores[circle] = (rawCircleScores[circle] ?: 0.0) + circleDelta
            }
        }

        // 1) 收藏的作品（进度 + 评分）
        for (work in reviewedWorks) {
            markExcluded(work)
            val w = progressWeight(work.progress) + ratingWeight(work.userRating)
            val effectiveWeight = if (w == 0.0 && !work.reviewText.isNullOrBlank()) 1.0 else w
            contributeWork(work, effectiveWeight)
        }

        // 2) 播放列表中的作品
        for (source in playlistSources) {
            val baseWeight = playlistWeight(source.playlistName)
            for (work in source.works) {
                markExcluded(work)
                contributeWork(work, baseWeight)
            }
        }

        // 3) 显式收藏的标签 / 声优 / 社团（高置信强偏好）
        for (tag in tagFavorites.tags) {
            val t = tag.trim()
            if (t.isNotEmpty()) rawTagScores[t] = (rawTagScores[t] ?: 0.0) + 8.0
        }
        for (va in tagFavorites.vas) {
            val v = va.trim()
            if (v.isNotEmpty()) rawVaScores[v] = (rawVaScores[v] ?: 0.0) + 8.0
        }
        for (circle in tagFavorites.circles) {
            val c = circle.trim()
            if (c.isNotEmpty()) rawCircleScores[c] = (rawCircleScores[c] ?: 0.0) + 7.5
        }

        // 4) 次线性饱和压缩 + 全站 IDF 抑制（防止单一高频泛用标签碾压其他细分兴趣）
        val tagWeights = rawTagScores.mapValues { (tag, raw) ->
            val compressed = sign(raw) * ln(1.0 + abs(raw))
            val idf = tagIdf(tag, globalTagCounts)
            // 显式收藏的标签保证最低辨识度加成
            val favFloor = if (tagFavorites.tags.any { it.trim() == tag } && compressed > 0) 0.75 else idf
            compressed * maxOf(idf, favFloor)
        }
        val vaWeights = rawVaScores.mapValues { (_, raw) -> sign(raw) * ln(1.0 + abs(raw)) }
        val circleWeights = rawCircleScores.mapValues { (_, raw) -> sign(raw) * ln(1.0 + abs(raw)) }

        return UserProfile(
            tagWeights = tagWeights,
            vaWeights = vaWeights,
            circleWeights = circleWeights,
            excludedWorkIds = excluded
        )
    }

    /**
     * 基于用户画像构造多兴趣簇、高质量排序的召回查询：
     * 从多个偏好标签簇、声优与社团中分散抽取，不再死盯出现最多的单一标签。
     */
    fun buildRecallQueries(
        profile: UserProfile,
        seed: Long = 0L,
        rotatePages: Boolean = false
    ): List<RecallQuery> {
        val queries = mutableListOf<RecallQuery>()
        val rng = Random(seed)
        fun pickPage(): Int = if (rotatePages && rng.nextBoolean()) 2 else 1

        val rankedTags = profile.tagWeights.entries
            .filter { it.value > 0.0 && !isGenericTag(it.key) }
            .sortedByDescending { it.value }
            .take(10)
            .ifEmpty {
                profile.tagWeights.entries
                    .filter { it.value > 0.0 }
                    .sortedByDescending { it.value }
                    .take(6)
            }

        val rankedVas = profile.vaWeights.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(4)

        val rankedCircles = profile.circleWeights.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(4)

        fun raw(type: FilterType, name: String): String = SearchFilter(type, name, name).raw

        // 从前 10 个兴趣标签中按权重无放回抽取最多 4 个不同标签，覆盖多维兴趣
        val sampledTags = weightedSampleWithoutReplacement(rankedTags, count = 4, rng = rng)

        // 路 1：跨兴趣双标签组合（按销量/下载排序，保证质量与匹配度）
        if (sampledTags.size >= 2) {
            queries += RecallQuery(
                "${raw(FilterType.TAG, sampledTags[0])} ${raw(FilterType.TAG, sampledTags[1])}",
                order = "dl_count",
                pageSize = 20
            )
        }
        // 路 2：兴趣簇 A 高评分召回
        sampledTags.getOrNull(0)?.let { t ->
            queries += RecallQuery(raw(FilterType.TAG, t), order = "rate_average_2dp", pageSize = 20, page = pickPage())
        }
        // 路 3：兴趣簇 B / C 热门高分召回（明确与路 2 不同标签）
        (sampledTags.getOrNull(2) ?: sampledTags.getOrNull(1))?.let { t ->
            queries += RecallQuery(raw(FilterType.TAG, t), order = "dl_count", pageSize = 20, page = pickPage())
        }
        // 路 4：兴趣簇 D 评价数排序探索（若存在第 4 个兴趣标签）
        sampledTags.getOrNull(3)?.let { t ->
            queries += RecallQuery(raw(FilterType.TAG, t), order = "review_count", pageSize = 15, page = pickPage())
        }
        // 路 5：偏好声优高评分召回
        weightedSampleWithoutReplacement(rankedVas, count = 1, rng = rng).firstOrNull()?.let { va ->
            queries += RecallQuery(raw(FilterType.VA, va), order = "rate_average_2dp", pageSize = 15)
        }
        // 路 6：偏好社团高热度召回
        weightedSampleWithoutReplacement(rankedCircles, count = 1, rng = rng).firstOrNull()?.let { circle ->
            queries += RecallQuery(raw(FilterType.CIRCLE, circle), order = "dl_count", pageSize = 15)
        }

        return queries.distinctBy { it.query to it.order }
    }

    /**
     * 对候选作品执行：去重 + 排除已看/多语言版本 + 高口碑筛选 + 个人偏好与质量融合 + MMR 多样性重排。
     */
    fun rankCandidates(
        candidates: List<Work>,
        profile: UserProfile,
        tagLang: String,
        limit: Int = 20,
        highQualityOnly: Boolean = true,
        deprioritizeIds: Set<Long> = emptySet(),
        maxPerCircle: Int = 2,
        maxPerVa: Int = 3,
        maxPerDominantTag: Int = 4
    ): List<Work> {
        val unique = LinkedHashMap<Long, Work>()
        for (work in candidates) {
            val id = work.id ?: continue
            if (id in profile.excludedWorkIds) continue
            val editionExcluded = work.otherLanguageEditionsInDb?.any { it.id != null && it.id in profile.excludedWorkIds } == true
            if (editionExcluded) continue
            unique.putIfAbsent(id, work)
        }
        if (unique.isEmpty()) return emptyList()

        val allPool = unique.values.toList()
        val gatedPool = if (highQualityOnly) {
            val passed = allPool.filter { passesQualityGate(it) }
            if (passed.size >= (limit / 2).coerceAtLeast(1)) passed else allPool
        } else {
            allPool
        }

        data class ScoredCandidate(
            val work: Work,
            val tags: Set<String>,
            val dominantTag: String?,
            val circle: String?,
            val vas: List<String>,
            val baseScore: Double
        )

        val prefParts = gatedPool.map { work ->
            val tags = extractValidTags(work, tagLang)
            val nonGenericTags = tags.filterNot { isGenericTag(it) }.toSet()
            var posTag = 0.0
            var negPenalty = 0.0
            var domTag: String? = null
            var domWeight = Double.NEGATIVE_INFINITY

            for (t in tags) {
                val w = profile.tagWeights[t] ?: continue
                if (w > 0) {
                    posTag += w
                    if (!isGenericTag(t) && w > domWeight) {
                        domWeight = w
                        domTag = t
                    }
                } else {
                    negPenalty += abs(w)
                }
            }
            if (tags.size > 4) posTag /= sqrt(tags.size / 4.0)

            val vas = extractVas(work)
            val vaScore = vas.mapNotNull { profile.vaWeights[it] }.maxOrNull() ?: 0.0
            val circle = extractCircle(work)
            val circleScore = circle?.let { profile.circleWeights[it] } ?: 0.0

            val rawPos = posTag + vaScore.coerceAtLeast(0.0) * 1.1 + circleScore.coerceAtLeast(0.0) * 0.85
            val totalNeg = negPenalty + (-vaScore).coerceAtLeast(0.0) * 0.8 + (-circleScore).coerceAtLeast(0.0) * 0.6
            Triple(work, rawPos to totalNeg, Triple(nonGenericTags, domTag, vas to circle))
        }

        val maxRawPos = prefParts.maxOfOrNull { it.second.first }?.takeIf { it > 0.0 } ?: 1.0
        val prefWeight = if (highQualityOnly) 0.58 else 0.72
        val qualWeight = 1.0 - prefWeight

        val remaining = prefParts.map { (work, scores, meta) ->
            val prefNorm = (scores.first / maxRawPos).coerceIn(0.0, 1.0)
            val qualNorm = qualityScore(work)
            val negPenalty = (scores.second / (maxRawPos + 1.0)).coerceIn(0.0, 0.5)
            // 手动刷新时对上一批已展示过的作品施加轮换降权，换出新鲜高分候选（候选不足时仍可兜底补齐）
            val rotatePenalty = if (work.id != null && work.id in deprioritizeIds) 0.24 else 0.0
            ScoredCandidate(
                work = work,
                tags = meta.first,
                dominantTag = meta.second,
                circle = meta.third.second,
                vas = meta.third.first,
                baseScore = prefWeight * prefNorm + qualWeight * qualNorm - negPenalty - rotatePenalty
            )
        }.sortedByDescending { it.baseScore }.toMutableList()

        // MMR 贪心多样性重排 + 社团 / 声优 / 主导标签配额
        val selected = mutableListOf<ScoredCandidate>()
        val overflow = mutableListOf<ScoredCandidate>()
        val circleCounts = mutableMapOf<String, Int>()
        val vaCounts = mutableMapOf<String, Int>()
        val domTagCounts = mutableMapOf<String, Int>()

        while (selected.size < limit && remaining.isNotEmpty()) {
            var bestIdx = -1
            var bestMmr = Double.NEGATIVE_INFINITY

            for (i in remaining.indices) {
                val cand = remaining[i]
                val circleFull = cand.circle != null && (circleCounts[cand.circle] ?: 0) >= maxPerCircle
                val vaFull = cand.vas.isNotEmpty() && cand.vas.all { (vaCounts[it] ?: 0) >= maxPerVa }
                val domFull = cand.dominantTag != null && (domTagCounts[cand.dominantTag] ?: 0) >= maxPerDominantTag
                if (circleFull || vaFull || domFull) continue

                val maxSim = selected.maxOfOrNull { tagJaccard(cand.tags, it.tags) } ?: 0.0
                val domOverlapPenalty = cand.dominantTag?.let { (domTagCounts[it] ?: 0) * 0.06 } ?: 0.0
                val mmr = cand.baseScore - 0.28 * maxSim - domOverlapPenalty
                if (mmr > bestMmr) {
                    bestMmr = mmr
                    bestIdx = i
                }
            }

            if (bestIdx < 0) {
                // 剩余候选均触发软上限，移入 overflow 待补齐
                overflow += remaining
                remaining.clear()
                break
            }

            val picked = remaining.removeAt(bestIdx)
            selected += picked
            picked.circle?.let { circleCounts[it] = (circleCounts[it] ?: 0) + 1 }
            picked.vas.forEach { vaCounts[it] = (vaCounts[it] ?: 0) + 1 }
            picked.dominantTag?.let { domTagCounts[it] = (domTagCounts[it] ?: 0) + 1 }
        }

        val result = selected.map { it.work }.toMutableList()
        if (result.size < limit && overflow.isNotEmpty()) {
            for (cand in overflow.sortedByDescending { it.baseScore }) {
                if (result.size >= limit) break
                result += cand.work
            }
        }
        return result
    }

    // ---------------------------------------------------------------- 作品详情页：本地相似作品

    /**
     * 为指定作品构造 3–4 路本地相似作品召回查询（按全站 IDF 挑选最具辨识度的核心标签 + 声优 + 社团）。
     */
    fun buildSimilarRecallQueries(
        target: Work,
        tagLang: String,
        globalTagCounts: Map<String, Int> = emptyMap()
    ): List<RecallQuery> {
        val queries = mutableListOf<RecallQuery>()
        fun raw(type: FilterType, name: String): String = SearchFilter(type, name, name).raw

        val distinctiveTags = extractValidTags(target, tagLang)
            .filterNot { isGenericTag(it) }
            .sortedByDescending { tagIdf(it, globalTagCounts) }

        val vas = extractVas(target)
        val circle = extractCircle(target)

        // 路 1：最有辨识度的双标签组合
        if (distinctiveTags.size >= 2) {
            queries += RecallQuery(
                "${raw(FilterType.TAG, distinctiveTags[0])} ${raw(FilterType.TAG, distinctiveTags[1])}",
                order = "dl_count",
                pageSize = 20
            )
        }
        // 路 2：同声优高口碑作品
        vas.firstOrNull()?.let { va ->
            queries += RecallQuery(raw(FilterType.VA, va), order = "rate_average_2dp", pageSize = 15)
        }
        // 路 3：同社团高热度作品
        circle?.let { c ->
            queries += RecallQuery(raw(FilterType.CIRCLE, c), order = "dl_count", pageSize = 15)
        }
        // 路 4：核心单标签高评分作品（兜底双标签交集过少的情况）
        distinctiveTags.firstOrNull()?.let { t ->
            queries += RecallQuery(raw(FilterType.TAG, t), order = "rate_average_2dp", pageSize = 20)
        }
        // 若缺少声优/社团信息但有第 2 个特色标签，补充一路高分召回
        if (queries.size < 3 && distinctiveTags.size >= 2) {
            queries += RecallQuery(raw(FilterType.TAG, distinctiveTags[1]), order = "rate_average_2dp", pageSize = 20)
        }

        return queries.distinctBy { it.query to it.order }
    }

    /**
     * 对相似作品候选集去重、排除自身与同作品多语言版本，按 IDF 标签相似度 + 声优/社团 + 大众质量分重排。
     */
    fun rankSimilarCandidates(
        target: Work,
        candidates: List<Work>,
        tagLang: String,
        globalTagCounts: Map<String, Int> = emptyMap(),
        highQualityOnly: Boolean = true,
        limit: Int = 15,
        maxPerCircle: Int = 4
    ): List<Work> {
        val excluded = buildSet {
            target.id?.let { add(it) }
            target.otherLanguageEditionsInDb?.forEach { ed -> ed.id?.let { add(it) } }
        }

        val unique = LinkedHashMap<Long, Work>()
        for (work in candidates) {
            val id = work.id ?: continue
            if (id in excluded) continue
            val isSameEdition = work.otherLanguageEditionsInDb?.any { it.id != null && it.id in excluded } == true
            if (isSameEdition) continue
            unique.putIfAbsent(id, work)
        }
        if (unique.isEmpty()) return emptyList()

        val allPool = unique.values.toList()
        val pool = if (highQualityOnly) {
            val passed = allPool.filter { passesQualityGate(it) }
            if (passed.size >= (limit / 2).coerceAtLeast(1)) passed else allPool
        } else {
            allPool
        }

        val targetTags = extractValidTags(target, tagLang).filterNot { isGenericTag(it) }.toSet()
        val targetTagWeights = targetTags.associateWith { tagIdf(it, globalTagCounts) }
        val targetTagSum = targetTagWeights.values.sum().coerceAtLeast(1e-6)
        val targetVas = extractVas(target).toSet()
        val targetCircle = extractCircle(target)

        val simWeight = if (highQualityOnly) 0.72 else 0.85
        val qualWeight = 1.0 - simWeight

        val scored = pool.map { cand ->
            val candTags = extractValidTags(cand, tagLang).filterNot { isGenericTag(it) }.toSet()
            val overlapWeight = candTags.sumOf { targetTagWeights[it] ?: 0.0 }
            val unionWeight = targetTagSum + candTags.filter { it !in targetTagWeights }.sumOf { tagIdf(it, globalTagCounts) }
            val tagSim = if (targetTags.isEmpty() || candTags.isEmpty()) 0.0 else (overlapWeight / unionWeight.coerceAtLeast(1e-6))

            val candVas = extractVas(cand)
            val vaBonus = if (targetVas.isNotEmpty() && candVas.any { it in targetVas }) 0.30 else 0.0
            val candCircle = extractCircle(cand)
            val circleBonus = if (targetCircle != null && candCircle == targetCircle) 0.22 else 0.0
            val nsfwBonus = if (target.nsfw != null && cand.nsfw == target.nsfw) 0.06 else 0.0

            val simNorm = (tagSim + vaBonus + circleBonus + nsfwBonus).coerceIn(0.0, 1.2) / 1.2
            val totalScore = simWeight * simNorm + qualWeight * qualityScore(cand)
            Triple(cand, candCircle, totalScore)
        }.sortedByDescending { it.third }

        val selected = mutableListOf<Work>()
        val overflow = mutableListOf<Work>()
        val circleCounts = mutableMapOf<String, Int>()

        for ((work, circle, _) in scored) {
            if (selected.size >= limit) break
            if (circle != null && (circleCounts[circle] ?: 0) >= maxPerCircle) {
                overflow += work
                continue
            }
            selected += work
            if (circle != null) circleCounts[circle] = (circleCounts[circle] ?: 0) + 1
        }
        if (selected.size < limit) {
            for (work in overflow) {
                if (selected.size >= limit) break
                selected += work
            }
        }
        return selected
    }

    // ---------------------------------------------------------------- 工具函数

    private fun extractValidTags(work: Work, tagLang: String): List<String> =
        work.tags.orEmpty()
            .filterNot { isLowVoteTag(it) }
            .map { tagDisplayName(it, tagLang).trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun extractVas(work: Work): List<String> =
        work.vas.orEmpty()
            .mapNotNull { it.name?.trim()?.takeIf { n -> n.isNotEmpty() } }
            .distinct()

    private fun extractCircle(work: Work): String? =
        work.circleName?.trim()?.takeIf { it.isNotEmpty() }
            ?: work.circle?.name?.trim()?.takeIf { it.isNotEmpty() }

    private fun tagJaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.count { it in b }
        if (inter == 0) return 0.0
        val union = a.size + b.size - inter
        return inter.toDouble() / union.toDouble()
    }

    private fun weightedSampleWithoutReplacement(
        entries: List<Map.Entry<String, Double>>,
        count: Int,
        rng: Random
    ): List<String> {
        if (entries.isEmpty() || count <= 0) return emptyList()
        val pool = entries.toMutableList()
        val out = mutableListOf<String>()
        while (out.size < count && pool.isNotEmpty()) {
            val total = pool.sumOf { it.value.coerceAtLeast(0.05) }
            var r = rng.nextDouble() * total
            var pickedIndex = pool.lastIndex
            for (i in pool.indices) {
                r -= pool[i].value.coerceAtLeast(0.05)
                if (r <= 0.0) {
                    pickedIndex = i
                    break
                }
            }
            out += pool.removeAt(pickedIndex).key
        }
        return out
    }

    private fun isGenericTag(tag: String): Boolean =
        tag.trim().lowercase() in GENERIC_TAGS
}
