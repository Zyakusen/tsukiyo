package io.github.zyakusen.tsukiyo.data

import io.github.zyakusen.tsukiyo.data.model.Work
import io.github.zyakusen.tsukiyo.data.repository.AsmrRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * 客户端本地个性化推荐与相似作品编排器：
 * - 首页推荐：结合全站标签 IDF、用户收藏进度/评分、播放列表与收藏标签/声优/社团，
 *   多兴趣簇并行召回 + 全站高口碑池重排；
 * - 相似作品：结合全站标签 IDF、目标作品核心标签/声优/社团并行召回并本地重排。
 */
class LocalRecommender(
    private val repository: AsmrRepository,
    private val tagFavoritesStore: TagFavoritesStore,
    private val settingsStore: SettingsStore
) {

    /**
     * 生成最多 [limit] 部首页本地个性化推荐作品。
     * 若用户尚无任何收藏/播放列表/收藏标签（画像为空），返回空列表由调用方决定兜底策略。
     */
    suspend fun recommend(
        limit: Int = 20,
        highQualityOnly: Boolean = settingsStore.localRecommendHighQuality,
        seed: Long = System.currentTimeMillis(),
        deprioritizeIds: Set<Long> = emptySet(),
        rotatePages: Boolean = false
    ): List<Work> = withContext(Dispatchers.IO) {
        val tagLang = settingsStore.tagLanguage

        // 1) 并行拉取用户收藏、播放列表与全站标签计数表（走 MetadataCache，基本零开销）
        val (reviewedWorks, playlistSources, globalTagCounts) = coroutineScope {
            val reviewsDeferred = async { fetchReviewedWorks() }
            val playlistsDeferred = async { fetchPlaylistSources() }
            val tagsDeferred = async { fetchGlobalTagCounts(tagLang) }
            Triple(reviewsDeferred.await(), playlistsDeferred.await(), tagsDeferred.await())
        }

        // 2) 构建经 IDF 与次线性平滑的本地兴趣画像
        val profile = LocalRecommenderEngine.buildProfile(
            reviewedWorks = reviewedWorks,
            playlistSources = playlistSources,
            tagFavorites = tagFavoritesStore.state.value,
            tagLang = tagLang,
            globalTagCounts = globalTagCounts
        )
        if (profile.isEmpty) return@withContext emptyList()

        // 3) 多兴趣簇并行召回 + 全站高口碑/热门精品池发现
        val queries = LocalRecommenderEngine.buildRecallQueries(profile, seed = seed, rotatePages = rotatePages)
        val poolPage = if (rotatePages) ((seed.toInt().and(1)) + 1) else 1
        val candidates = coroutineScope {
            val searchDeferreds = queries.map { q ->
                async {
                    runCatching {
                        repository.search(
                            query = q.query,
                            order = q.order,
                            sort = "desc",
                            page = q.page,
                            pageSize = q.pageSize
                        ).works.orEmpty()
                    }.getOrDefault(emptyList())
                }
            }
            val popularPoolDeferred = async {
                runCatching { repository.popularWorks(page = poolPage, pageSize = 20).works.orEmpty() }
                    .getOrDefault(emptyList())
            }
            val topRatedPoolDeferred = async {
                runCatching {
                    repository.getWorks(order = "rate_average_2dp", sort = "desc", page = poolPage, pageSize = 20)
                        .works.orEmpty()
                }.getOrDefault(emptyList())
            }
            searchDeferreds.awaitAll().flatten() + popularPoolDeferred.await() + topRatedPoolDeferred.await()
        }

        if (candidates.isEmpty()) return@withContext emptyList()

        // 4) 本地去重、高口碑筛选、偏好×质量融合与 MMR 多样性重排
        LocalRecommenderEngine.rankCandidates(
            candidates = candidates,
            profile = profile,
            tagLang = tagLang,
            limit = limit,
            highQualityOnly = highQualityOnly,
            deprioritizeIds = deprioritizeIds
        )
    }

    /**
     * 为指定作品在本地生成最多 [limit] 部相似作品（无需登录，基于目标作品元数据与全站标签 IDF）。
     */
    suspend fun similarWorks(
        target: Work,
        limit: Int = 15,
        highQualityOnly: Boolean = settingsStore.localRecommendHighQuality
    ): List<Work> = withContext(Dispatchers.IO) {
        val tagLang = settingsStore.tagLanguage
        val globalTagCounts = fetchGlobalTagCounts(tagLang)
        val queries = LocalRecommenderEngine.buildSimilarRecallQueries(target, tagLang, globalTagCounts)
        if (queries.isEmpty()) return@withContext emptyList()

        val candidates = coroutineScope {
            queries.map { q ->
                async {
                    runCatching {
                        repository.search(
                            query = q.query,
                            order = q.order,
                            sort = "desc",
                            page = 1,
                            pageSize = q.pageSize
                        ).works.orEmpty()
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }
        if (candidates.isEmpty()) return@withContext emptyList()

        LocalRecommenderEngine.rankSimilarCandidates(
            target = target,
            candidates = candidates,
            tagLang = tagLang,
            globalTagCounts = globalTagCounts,
            highQualityOnly = highQualityOnly,
            limit = limit
        )
    }

    private suspend fun fetchGlobalTagCounts(tagLang: String): Map<String, Int> {
        val tags = runCatching { repository.getTags() }.getOrDefault(emptyList())
        return LocalRecommenderEngine.buildGlobalTagCountMap(tags, tagLang)
    }

    private suspend fun fetchReviewedWorks(): List<Work> {
        val all = mutableListOf<Work>()
        for (page in 1..2) {
            val works = runCatching {
                repository.getReviews(order = "updated_at", sort = "desc", page = page, pageSize = 50)
                    .works.orEmpty()
            }.getOrDefault(emptyList())
            all += works
            if (works.size < 50) break
        }
        return all
    }

    private suspend fun fetchPlaylistSources(): List<LocalRecommenderEngine.PlaylistSource> {
        val playlists = runCatching {
            repository.getPlaylists(page = 1, pageSize = 10, filterBy = "all").playlists.orEmpty()
        }.getOrDefault(emptyList())
            .filter { !it.id.isNullOrBlank() && (it.worksCount ?: 1) > 0 }
            .take(5)

        if (playlists.isEmpty()) return emptyList()

        return coroutineScope {
            playlists.map { pl ->
                async {
                    val works = runCatching {
                        repository.getPlaylistWorks(pl.id!!, page = 1, pageSize = 20).works.orEmpty()
                    }.getOrDefault(emptyList())
                    LocalRecommenderEngine.PlaylistSource(pl.name, works)
                }
            }.awaitAll().filter { it.works.isNotEmpty() }
        }
    }
}
