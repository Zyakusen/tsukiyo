package io.github.zyakusen.tsukiyo.data

import android.content.Context
import io.github.zyakusen.tsukiyo.data.api.AsmrApi
import io.github.zyakusen.tsukiyo.data.api.MirrorFailoverInterceptor
import io.github.zyakusen.tsukiyo.data.api.NetworkModule
import io.github.zyakusen.tsukiyo.data.repository.AsmrRepository
import io.github.zyakusen.tsukiyo.download.DownloadManager
import io.github.zyakusen.tsukiyo.player.PlayerManager
import io.github.zyakusen.tsukiyo.util.ImageRefresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 应用级依赖容器。
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val settingsStore = SettingsStore(context)
    val authManager = AuthManager(context)
    val database = AppDatabase.getInstance(context)

    /** 收藏的标签 / 社团 / 声优（变更时自动通知本地个性化推荐重新计算）。 */
    val tagFavorites = TagFavoritesStore(context) { markLocalRecommendDirty() }

    /** 首页「热门 / 推荐」两行的本地缓存（首帧先占位，请求回来再替换）。 */
    val homeFeedCache = HomeFeedCache(context)

    /** 译文缓存 + 翻译入口（标题 / 文件名 / 字幕 / 文本预览共用）。 */
    val translationStore = TranslationStore(context)
    val zhConvert = io.github.zyakusen.tsukiyo.util.ZhConvert(context)
    val translation: TranslationRepository by lazy { TranslationRepository(settingsStore, translationStore, zhConvert) }

    /**
     * 字幕文件的译文缓存（key = 字幕 URL）。
     *
     * 在预览里翻译过的字幕，之后在播放页长按字幕按钮**手动挑同一份**时，
     * 播放器会用这份译文（否则它只会去读原始日文文件）。
     */
    val subtitleTranslations = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 翻译显示状态（原文/译文）的生命周期管理。 */
    val translationUi = TranslationUiStore()

    val metadataCache = MetadataCache(context)

    @Volatile
    lateinit var api: AsmrApi

    val repository: AsmrRepository
    val localRecommender: LocalRecommender
    val downloadManager: DownloadManager
    val reviewStore: ReviewStore
    val historyStore: HistoryStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cacheDir: File = File(appContext.cacheDir, "http_cache")

    @Volatile
    private var lastBackgroundAt: Long = 0L

    /** 退入后台或锁屏时记录时间。 */
    fun onAppBackgrounded() {
        lastBackgroundAt = System.currentTimeMillis()
    }

    /**
     * 亮屏/回到前台时清理休眠期间被系统省电或代理隧道切断的半开死连接。
     * 离开超过 10 秒即驱逐空闲连接池；超过 60 秒同时刷新可能加载失败的封面。
     */
    fun onAppForegrounded() {
        val bgAt = lastBackgroundAt
        if (bgAt == 0L) return
        val idleMs = System.currentTimeMillis() - bgAt
        lastBackgroundAt = 0L
        if (idleMs >= 10_000L) {
            scope.launch {
                NetworkModule.evictIdleConnections()
                if (idleMs >= 60_000L) {
                    ImageRefresh.bump()
                }
            }
        }
    }

    /** 首页「回到顶部」信号。 */
    val homeScrollToTopSignal = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun scrollHomeToTop() {
        homeScrollToTopSignal.value++
    }

    /**
     * 本地个性化推荐失效版本号：
     * 当用户发生评分、标记/取消进度、增删播放列表、收藏/取消收藏标签或手动清空推荐缓存时递增，
     * 返回首页后自动触发后台静默重算替换，无需手动删缓存。
     */
    val localRecommendDirtyVersion = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun markLocalRecommendDirty() {
        localRecommendDirtyVersion.value++
    }

    /** 在后台 IO 作用域执行挂起任务（供广播接收器等非 UI 入口使用）。 */
    fun launchIO(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    init {
        TranslationLog.init(context)
        NetworkModule.translationHttpAllowed = { settingsStore.allowHttpTranslation }
        applyNetworkConfig()
        repository = AsmrRepository({ api }, authManager, settingsStore, metadataCache, WorkCache(context))
        localRecommender = LocalRecommender(repository, tagFavorites, settingsStore)
        downloadManager = DownloadManager(context, database.downloadDao())
        reviewStore = ReviewStore(database.reviewDao())
        historyStore = HistoryStore(database.historyDao())
        registerNetworkWatcher()
    }

    /**
     * 监听网络变化：恢复/切换网络后**重建网络栈**（新的连接池与分发器，顺手重新解析 DNS），
     * 并让封面重新发请求。
     *
     * 背景：闲置一段时间（或从 Wi‑Fi 切到移动网络）后，OkHttp 的连接池里可能全是死连接，
     * 加上 DNS 卡住时请求会**无限挂起**、占满分发器槽位，于是表现成
     * "封面一直是灰的、点刷新没反应、进详情页无限加载，只有重启应用才好"。
     */
    private fun registerNetworkWatcher() {
        runCatching {
            val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    // 回调在系统线程上，切到 IO 作用域再做重建
                    scope.launch {
                        runCatching {
                            applyNetworkConfig()
                            ImageRefresh.bump()
                        }
                    }
                }
            })
        }
    }

    private fun applyNetworkConfig() {
        val settings = settingsStore.state.value
        api = NetworkModule.build(
            settingsStore.baseUrl, authManager, cacheDir = cacheDir,
            extraInterceptors = listOf(
                MirrorFailoverInterceptor(
                    mirrors = { SettingsStore.MIRRORS },
                    currentBase = { settingsStore.baseUrl },
                    onSwitched = { url ->
                        // 换到能用的镜像后：记下来 + 后台重建网络层（下次请求直接走新镜像，不再先超时一次），
                        // 顺便让封面重新请求（失败过的封面不会自己重试）
                        if (settingsStore.baseUrl != url) {
                            settingsStore.baseUrl = url
                            scope.launch {
                                runCatching {
                                    applyNetworkConfig()
                                    ImageRefresh.bump()
                                }
                            }
                        }
                    }
                )
            )
        )
        NetworkModule.rebuildDownloadClient()
        // Coil 的 okHttpClient { } 内部是 lazy 只取一次，重建 mediaClient 后需同步重新安装
        installImageLoader()
    }

    /** 切换 API 镜像并重建网络层。 */
    fun switchBaseUrl(url: String) {
        settingsStore.baseUrl = url
        applyNetworkConfig()
    }

    /**
     * 给 Coil 装上走应用网络配置的 ImageLoader（浏览器请求头）。
     *
     * `okHttpClient { }` 是**惰性**取值，每次请求都读当前的 [NetworkModule.mediaClient]，
     * 而换镜像会走 applyNetworkConfig → rebuildDownloadClient 重建它，
     * 所以这里装一次就够，之后换镜像无需重新安装。
     */
    fun installImageLoader() {
        runCatching {
            coil.Coil.setImageLoader(
                coil.ImageLoader.Builder(appContext)
                    .okHttpClient { NetworkModule.mediaClient }
                    .build()
            )
        }
    }

    /** 清理缓存（HTTP 缓存 + 图片缓存），返回释放的字节数。 */
    fun clearCache(context: Context): Long {
        var freed = runCatching {
            cacheDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
        NetworkModule.resetSharedCache()
        runCatching { cacheDir.deleteRecursively() }
        freed += PlayerManager.clearAudioCache(context)
        metadataCache.clear()
        runCatching {
            val loader = coil.Coil.imageLoader(context.applicationContext)
            loader.diskCache?.clear()
            loader.memoryCache?.clear()
        }
        applyNetworkConfig()
        return freed
    }

    /** 启动时根据测速选择延迟最低的可用镜像（并行探测，7 天内不重复）。 */
    fun selectBestMirror() {
        val now = System.currentTimeMillis()
        if (now - settingsStore.lastMirrorCheckAt < 7L * 24 * 3600 * 1000) return
        settingsStore.lastMirrorCheckAt = now
        scope.launch {
            val results = SettingsStore.MIRRORS.map { mirror ->
                async {
                    val latency = withContext(Dispatchers.IO) {
                        runCatching {
                            val start = System.currentTimeMillis()
                            // 探测用短超时：镜像不可达时不要占着探测槽位等 30~120 秒
                            val probeClient = NetworkModule.downloadClient.newBuilder()
                                .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                                .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                                .build()
                            val req = okhttp3.Request.Builder().url("${mirror}/api/health").build()
                            probeClient.newCall(req).execute().use {
                                if (it.isSuccessful) System.currentTimeMillis() - start else Long.MAX_VALUE
                            }
                        }.getOrDefault(Long.MAX_VALUE)
                    }
                    mirror to latency
                }
            }.awaitAll()
            val best = results.filter { it.second < Long.MAX_VALUE }.minByOrNull { it.second }
            if (best != null) {
                switchBaseUrl(best.first)
            }
        }
    }

    /** 确保已登录（游客自动登录）。 */
    suspend fun ensureGuestLogin(): Boolean {
        if (authManager.token != null) return true
        return repository.guestLogin()
    }

    /** 启动时后台同步收藏页数据（评分/评论/进度）到本地缓存，最多拉取最近几页。 */
    fun syncReviewsInBackground() {
        if (!authManager.isRealUser) return
        scope.launch {
            runCatching {
                var page = 1
                val pageSize = 50
                while (page <= 5) {
                    val resp = repository.getReviews(order = "updated_at", sort = "desc", page = page, pageSize = pageSize)
                    val works = resp.works ?: emptyList()
                    works.forEach { w -> w.id?.let { id -> reviewStore.saveAll(id, w.userRating?.takeIf { it > 0.0 }, w.reviewText, w.progress) } }
                    if (works.size < pageSize) break
                    page++
                }
            }
        }
    }
}
