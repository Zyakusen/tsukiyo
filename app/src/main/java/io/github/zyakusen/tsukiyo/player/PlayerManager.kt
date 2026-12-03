package io.github.zyakusen.tsukiyo.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import java.io.File
import io.github.zyakusen.tsukiyo.data.api.NetworkModule
import io.github.zyakusen.tsukiyo.ui.MainActivity
import io.github.zyakusen.tsukiyo.util.currentLrcIndex
import io.github.zyakusen.tsukiyo.util.parseSubtitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request

data class PlayerUiState(
    val currentTrack: PlayableTrack? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val currentIndex: Int = 0,
    val queueSize: Int = 0,
    val isBuffering: Boolean = false,
    val quality: String = "low",
    val subtitleLines: List<LrcLine> = emptyList(),
    val subtitleEnabled: Boolean = true,
    val currentSubtitle: String? = null,
    val volume: Float = 1f
)

/**
 * 播放器核心：单例 ExoPlayer + MediaSession，负责播放、状态流与字幕。
 */
object PlayerManager {

    @Volatile
    var player: ExoPlayer? = null
        private set

    @Volatile
    var mediaSession: MediaSession? = null
        private set

    @Volatile
    var currentQuality: String = "low"
        private set

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _sleepRemainingMs = MutableStateFlow<Long?>(null)
    val sleepRemainingMs: StateFlow<Long?> = _sleepRemainingMs.asStateFlow()

    private val _sleepFinishedPending = MutableStateFlow(false)
    val sleepFinishedPending: StateFlow<Boolean> = _sleepFinishedPending.asStateFlow()

    private var currentQueue: List<PlayableTrack> = emptyList()
    private var loadedSubtitleUrl: String? = null

    /** 用户手动指定的字幕（覆盖自动匹配结果）；换曲时清空。 */
    private var subtitleOverrideUrl: String? = null
    private var subtitleOverrideTrackId: String? = null

    /**
     * "物化"的字幕文本（已翻译好的整份内容）。
     *
     * 用途：在作品详情页把字幕翻成译文后播放，应直接用译文；而**离开详情页**后页面里的
     * 翻译状态就没了，所以把译文文本直接交给播放器，退出页面/锁屏都不受影响。
     * 只对指定时的那一首有效，换曲自动失效。
     */
    private var subtitleTextOverride: String? = null
    private var subtitleTextOverrideTrackId: String? = null
    private var appContext: Context? = null
    private var fallbackTried = false
    private var lastIndex = 0
    private var lastPositionMs = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var tickerJob: Job? = null
    private var sleepJob: Job? = null

    private const val AUDIO_CACHE_DIR = "audio_cache"
    private const val AUDIO_CACHE_MAX_BYTES = 200L * 1024 * 1024
    private const val PLAYER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val audioCacheLock = Any()

    @Volatile
    private var audioCache: SimpleCache? = null

    /** 获取或创建进程内唯一的音频磁盘流式缓存（200 MB LRU）。 */
    @OptIn(UnstableApi::class)
    private fun getOrCreateAudioCache(context: Context): SimpleCache? = synchronized(audioCacheLock) {
        audioCache?.let { return it }
        runCatching {
            val appCtx = context.applicationContext
            val dir = File(appCtx.cacheDir, AUDIO_CACHE_DIR).apply { mkdirs() }
            SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(AUDIO_CACHE_MAX_BYTES),
                StandaloneDatabaseProvider(appCtx)
            ).also { audioCache = it }
        }.getOrNull()
    }

    /** 安全清理音频磁盘缓存（正在播放时也能安全调用），返回估算释放字节数。 */
    @OptIn(UnstableApi::class)
    fun clearAudioCache(context: Context): Long = synchronized(audioCacheLock) {
        val dir = File(context.applicationContext.cacheDir, AUDIO_CACHE_DIR)
        val before = runCatching {
            dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
        val existing = audioCache
        if (existing != null) {
            runCatching {
                existing.keys.toList().forEach { key -> existing.removeResource(key) }
            }
        } else {
            runCatching { dir.deleteRecursively() }
        }
        val after = runCatching {
            dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
        (before - after).coerceAtLeast(0L)
    }

    /** 设置定时停止（分钟）。 */
    fun setSleepTimer(context: Context, minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _sleepRemainingMs.value = null
            return
        }
        val totalMs = minutes * 60_000L
        var remaining = totalMs
        _sleepRemainingMs.value = remaining
        sleepJob = scope.launch {
            while (remaining > 0) {
                delay(1000)
                remaining -= 1000
                _sleepRemainingMs.value = remaining
            }
            _sleepRemainingMs.value = null
            player?.pause()
            _sleepFinishedPending.value = true
        }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        _sleepRemainingMs.value = null
    }

    fun acknowledgeSleepFinished() {
        _sleepFinishedPending.value = false
    }

    fun sleepRemainingMinutes(): Int? =
        _sleepRemainingMs.value?.let { ((it + 59_999) / 60_000).toInt() }

    @OptIn(UnstableApi::class)
    fun ensurePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        val appCtx = context.applicationContext
        appContext = appCtx

        // 1) 后向保留 3 分钟内存缓冲（默认是 0，导致快退 5s 就要重新向 CDN 发 Range 请求卡顿）；
        //    前向缓冲 60–120 秒，并降低重缓冲起播门槛到 1.5s，大幅改善快进/快退体验。
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 60_000,
                /* maxBufferMs = */ 120_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500
            )
            .setBackBuffer(
                /* backBufferDurationMs = */ 180_000,
                /* retainBackBufferFromKeyframe = */ true
            )
            .build()

        // 2) HTTP 上游附加浏览器头 + 跨协议重定向，套上 200 MB SimpleCache 磁盘流式缓存：
        //    已播过的音频分段落盘，超出 3 分钟后向内存缓冲的长距离回拖也能从本机磁盘秒读。
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(PLAYER_USER_AGENT)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.asmr.one/",
                    "Origin" to "https://www.asmr.one"
                )
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val upstreamFactory = DefaultDataSource.Factory(appCtx, httpFactory)
        val cache = getOrCreateAudioCache(appCtx)
        val dataSourceFactory = if (cache != null) {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            upstreamFactory
        }

        val p = ExoPlayer.Builder(appCtx)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    publish()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    publish()
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    fallbackTried = false
                    publish()
                    handleTrackChange()
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    handlePlaybackError()
                }
            })
        }
        player = p
        // 若播放器曾被释放而队列仍在（如后台暂停后服务被回收），自动恢复队列与进度
        if (currentQueue.isNotEmpty()) {
            val idx = lastIndex.coerceIn(0, currentQueue.lastIndex)
            val pos = lastPositionMs.coerceAtLeast(0L)
            p.setMediaItems(currentQueue.map { buildMediaItem(it) }, idx, pos)
            p.prepare()
            ensureSession(context)
            startForegroundService(context)
            startTicker()
            publish()
        }
        return p
    }

    fun ensureSession(context: Context): MediaSession {
        mediaSession?.let { return it }
        val p = ensurePlayer(context)
        val activityIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val session = MediaSession.Builder(context, p)
            .setSessionActivity(pendingIntent)
            .build()
        mediaSession = session
        return session
    }

    fun playQueue(context: Context, queue: List<PlayableTrack>, startIndex: Int = 0, quality: String = "low") {
        currentQueue = queue
        currentQuality = quality
        loadedSubtitleUrl = null
        fallbackTried = false
        lastIndex = 0
        lastPositionMs = 0L
        val p = ensurePlayer(context)
        ensureSession(context)
        startForegroundService(context)
        val items = queue.map { buildMediaItem(it) }
        p.setMediaItems(items, startIndex, 0L)
        p.prepare()
        p.play()
        startTicker()
        handleTrackChange()
        publish()
    }

    fun setQuality(context: Context, quality: String) {
        if (quality == currentQuality || currentQueue.isEmpty()) return
        val p = ensurePlayer(context)
        val position = p.currentPosition
        val index = p.currentMediaItemIndex.coerceIn(0, currentQueue.lastIndex)
        val wasPlaying = p.isPlaying
        currentQuality = quality
        val items = currentQueue.map { buildMediaItem(it) }
        p.setMediaItems(items, index, position)
        p.prepare()
        if (wasPlaying) p.play()
        publish()
    }

    /** 播放失败时切换到另一码率（如低码率 CDN 不可达则回退原始文件）。 */
    private fun handlePlaybackError() {
        if (fallbackTried || currentQueue.isEmpty()) {
            publish()
            return
        }
        val track = currentTrack() ?: run { publish(); return }
        val alternate = if (currentQuality == "low") "high" else "low"
        if (track.urlFor(alternate) == track.urlFor(currentQuality)) {
            publish()
            return
        }
        fallbackTried = true
        val ctx = appContext ?: run { publish(); return }
        val p = player ?: run { publish(); return }
        val position = p.currentPosition
        val index = p.currentMediaItemIndex.coerceIn(0, currentQueue.lastIndex)
        val wasPlaying = p.isPlaying
        currentQuality = alternate
        val items = currentQueue.map { buildMediaItem(it) }
        p.setMediaItems(items, index, position)
        p.prepare()
        if (wasPlaying) p.play()
        publish()
    }

    fun togglePlay(context: Context) {
        val p = ensurePlayer(context)
        if (p.isPlaying) p.pause() else p.play()
    }

    fun seekTo(context: Context, positionMs: Long) {
        val p = ensurePlayer(context)
        if (p.duration <= 0) return
        p.seekTo(positionMs)
        publish()
    }

    fun seekBy(context: Context, deltaMs: Long) {
        val p = ensurePlayer(context)
        if (p.duration <= 0) return
        p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, p.duration))
        publish()
    }

    fun setVolume(volume: Float) {
        player?.volume = volume.coerceIn(0f, 1f)
        publish()
    }

    fun toggleSubtitle() {
        _uiState.value = _uiState.value.copy(subtitleEnabled = !_uiState.value.subtitleEnabled)
    }

    fun next(context: Context) {
        val p = ensurePlayer(context)
        if (p.hasNextMediaItem()) p.seekToNextMediaItem() else p.seekTo(0)
    }

    fun previous(context: Context) {
        val p = ensurePlayer(context)
        if (p.currentPosition > 5000) p.seekTo(0) else if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem()
    }

    fun stop(context: Context) {
        cancelSleepTimer()
        player?.stop()
        player?.clearMediaItems()
        currentQueue = emptyList()
        lastIndex = 0
        lastPositionMs = 0L
        _uiState.value = PlayerUiState(volume = _uiState.value.volume)
        stopTicker()
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
    }

    fun release(context: Context) {
        cancelSleepTimer()
        stopTicker()
        player?.let {
            lastIndex = it.currentMediaItemIndex
            lastPositionMs = it.currentPosition
        }
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
    }

    private fun startForegroundService(context: Context) {
        runCatching {
            val intent = Intent(context, PlaybackService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private fun buildMediaItem(track: PlayableTrack): MediaItem {
        val rawUri = track.urlFor(currentQuality)
        val safeUri = if (rawUri.startsWith("http://", ignoreCase = true)) {
            android.util.Log.w("PlayerManager", "Blocked cleartext playback URL for track ${track.id}")
            ""
        } else {
            rawUri
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.workTitle)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(safeUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun handleTrackChange() {
        val track = currentTrack()

        // 0) 已物化的字幕文本（例如在详情页翻译好的译文）优先，且只对这一首有效
        val textOverride = subtitleTextOverride.takeIf {
            subtitleTextOverrideTrackId == track?.id && !it.isNullOrBlank()
        }
        if (textOverride != null) {
            val lines = parseSubtitle(textOverride)
            loadedSubtitleUrl = null
            _uiState.value = _uiState.value.copy(subtitleLines = lines)
            return
        }

        // 手动指定的字幕优先（只对指定时那一首生效，换曲自动失效）
        val override = subtitleOverrideUrl.takeIf { subtitleOverrideTrackId == track?.id }
        val url = override ?: track?.subtitleUrl
        if (url.isNullOrBlank()) {
            loadedSubtitleUrl = null
            _uiState.value = _uiState.value.copy(subtitleLines = emptyList(), currentSubtitle = null)
            return
        }
        if (url == loadedSubtitleUrl) return
        loadedSubtitleUrl = url
        val subtitleSource = url
        scope.launch(Dispatchers.IO) {
            val content = runCatching {
                if (subtitleSource.startsWith("file://")) {
                    val f = java.io.File(android.net.Uri.parse(subtitleSource).path ?: "")
                    if (f.exists()) f.readText() else null
                } else {
                    val req = Request.Builder().url(subtitleSource).build()
                    NetworkModule.authenticatedClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) resp.body?.string() else null
                    }
                }
            }.getOrNull()
            val lines = if (content.isNullOrBlank()) emptyList() else parseSubtitle(content)
            _uiState.value = _uiState.value.copy(subtitleLines = lines)
        }
    }

    /**
     * 把**整份译文**交给播放器（"物化"）。
     *
     * 之后即使离开作品详情页、页面状态被销毁，播放中的字幕仍是译文；
     * 换到别的曲目时自动失效（[trackId] 不匹配）。
     */
    fun setSubtitleTextOverride(text: String?, trackId: String?) {
        subtitleTextOverride = text
        subtitleTextOverrideTrackId = if (text.isNullOrBlank()) null else trackId
        loadedSubtitleUrl = null
        handleTrackChange()
    }

    /**
     * 手动为**当前这首**指定字幕（null = 恢复自动匹配）。
     *
     * @param translatedText 这份字幕的**译文**（如果之前翻译过）。
     *        传入后播放器直接用译文、不去读原文件 —— 这样"手动挑一份日文字幕"也能出中文。
     *
     * 换曲后自动失效，不会把上一首的字幕带到下一首。
     */
    fun setSubtitleOverride(url: String?, translatedText: String? = null) {
        val track = currentTrack()
        subtitleOverrideUrl = url
        subtitleOverrideTrackId = if (url == null) null else track?.id
        subtitleTextOverride = translatedText?.takeIf { it.isNotBlank() }
        subtitleTextOverrideTrackId = if (subtitleTextOverride == null) null else track?.id
        loadedSubtitleUrl = null
        // 只重载字幕；不再顺手 publish()（避免与 ticker 抢写 state 造成"暂无播放内容"的瞬间）
        handleTrackChange()
    }

    /** 当前播放器**正在使用**的字幕来源是不是这一份（自动匹配或手动指定都算）。 */
    fun isUsingSubtitle(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val track = currentTrack() ?: return false
        val effective = subtitleOverrideUrl.takeIf { subtitleOverrideTrackId == track.id } ?: track.subtitleUrl
        return effective == url
    }

    private fun currentTrack(): PlayableTrack? {
        val p = player ?: return null
        val idx = p.currentMediaItemIndex
        return if (idx in currentQueue.indices) currentQueue[idx] else null
    }

    private fun publish() {
        val p = player
        // 播放器短暂为空（或 mediaItemIndex 处于 INDEX_UNSET 的瞬间）时 currentTrack() 会是 null，
        // 直接写进 state 会让界面闪一下"暂无播放内容"。队列还在就沿用上一次的曲目。
        val current = currentTrack()
            ?: _uiState.value.currentTrack?.takeIf { last -> currentQueue.any { it.id == last.id } }
        val positionMs = p?.currentPosition ?: 0L
        val currentSubtitle = if (_uiState.value.subtitleEnabled) {
            val lines = _uiState.value.subtitleLines
            val idx = currentLrcIndex(lines, positionMs)
            if (idx >= 0) lines[idx].text else null
        } else null

        _uiState.value = _uiState.value.copy(
            currentTrack = current,
            isPlaying = p?.isPlaying == true,
            positionMs = positionMs,
            durationMs = p?.duration?.takeIf { it > 0 } ?: current?.durationMs ?: 0L,
            bufferedMs = p?.bufferedPosition ?: 0L,
            currentIndex = p?.currentMediaItemIndex ?: 0,
            queueSize = currentQueue.size,
            isBuffering = p?.playbackState == Player.STATE_BUFFERING,
            quality = currentQuality,
            currentSubtitle = currentSubtitle,
            volume = p?.volume ?: _uiState.value.volume
        )
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                publish()
                delay(500)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }
}
