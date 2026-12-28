package io.github.zyakusen.tsukiyo.ui.screens

/** 作品详情页的主界面：加载、目录导航、文件列表与操作入口。
 *  文件树见 WorkFileTree.kt，对话框见 WorkDetailDialogs.kt，纯函数见 WorkDetailHelpers.kt。 */

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.entity.DownloadItem
import io.github.zyakusen.tsukiyo.data.TranslationRepository
import io.github.zyakusen.tsukiyo.data.WorkTranslationUi
import io.github.zyakusen.tsukiyo.data.model.Playlist
import io.github.zyakusen.tsukiyo.data.model.Track
import io.github.zyakusen.tsukiyo.data.model.Work
import io.github.zyakusen.tsukiyo.player.PlayerManager
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.CoverImage
import io.github.zyakusen.tsukiyo.ui.components.FilterActionDialog
import io.github.zyakusen.tsukiyo.ui.components.HorizontalWorkRow
import io.github.zyakusen.tsukiyo.ui.components.RatingBar
import io.github.zyakusen.tsukiyo.ui.components.TagChip
import io.github.zyakusen.tsukiyo.ui.navigation.Routes
import io.github.zyakusen.tsukiyo.ui.navigation.navigateToSearch
import io.github.zyakusen.tsukiyo.util.FilterType
import io.github.zyakusen.tsukiyo.util.SearchFilter
import io.github.zyakusen.tsukiyo.util.SearchPreset
import io.github.zyakusen.tsukiyo.util.baseName
import io.github.zyakusen.tsukiyo.util.displayPlaylistName
import io.github.zyakusen.tsukiyo.util.PathKey
import io.github.zyakusen.tsukiyo.util.SeMode
import io.github.zyakusen.tsukiyo.util.SmartPathPrefs
import io.github.zyakusen.tsukiyo.util.findSmartPath
import io.github.zyakusen.tsukiyo.util.formatDuration
import io.github.zyakusen.tsukiyo.util.isLowVoteTag
import io.github.zyakusen.tsukiyo.util.tagDisplayName
import io.github.zyakusen.tsukiyo.util.toPlayable
import java.io.File
import kotlinx.coroutines.launch

private data class FilterAction(
    val type: FilterType,
    val name: String,
    val label: String,
    val initialLowVote: Boolean = false
)


@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkDetailScreen(workId: Long, navController: NavHostController) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth by container.authManager.state.collectAsState()
    val settings by container.settingsStore.state.collectAsState()

    var work by remember { mutableStateOf<Work?>(null) }
    var rawTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var subtitleMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var currentPath by remember { mutableStateOf<List<Track>>(emptyList()) }

    val preferTraditional = container.settingsStore.translateTarget == "zh-hant"
    val smartPathFingerprint = "${settings.smartPathEnabled}|${settings.seMode}|${settings.audioTypeOrder.joinToString(",")}|$preferTraditional"
    var savedPathKey by rememberSaveable(smartPathFingerprint) { mutableStateOf<String?>(null) }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    // ---------------------------------------------------------------- 标题翻译
    // 显示状态（原文/译文）由 container.translationUi 统一管理：
    // 停留本页期间保持；离开本页后**只要还在播放本作品的音频**也保持；否则恢复原文（缓存保留）。
    val translationUiState by container.translationUi.state.collectAsState()
    val workUi = if (translationUiState.workId == workId) translationUiState.ui else WorkTranslationUi()
    var translatingTitle by remember { mutableStateOf(false) }

    // 长按"重新翻译"：先震动一下，再弹确认框（与"长按保存图片"一致）
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var retranslateConfirm by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(workId) { container.translationUi.enterWork(workId) }
    DisposableEffect(workId) {
        onDispose {
            container.translationUi.leaveWork(workId, PlayerManager.uiState.value.currentTrack?.workId)
        }
    }

    fun translateTitle(force: Boolean) {
        val src = work?.title?.takeIf { it.isNotBlank() } ?: return
        val repo = container.translation
        if (!repo.needsTranslation(src)) {
            Toast.makeText(context, "已是${repo.targetLabel()}，无需翻译", Toast.LENGTH_SHORT).show()
            return
        }
        if (translatingTitle) return
        scope.launch {
            translatingTitle = true
            when (val r = repo.translate(src, kind = "title", force = force)) {
                is TranslationRepository.Outcome.Done -> container.translationUi.update(workId) {
                    it.copy(title = r.text, showTitle = true)
                }
                is TranslationRepository.Outcome.Skipped -> Toast.makeText(context, "已是${repo.targetLabel()}，无需翻译", Toast.LENGTH_SHORT).show()
                is TranslationRepository.Outcome.Failed -> Toast.makeText(context, "翻译失败：${repo.describe(r.reason)}", Toast.LENGTH_SHORT).show()
            }
            translatingTitle = false
        }
    }

    fun onTitleTranslateTap() {
        when {
            workUi.showTitle -> container.translationUi.update(workId) { it.copy(showTitle = false) }
            workUi.title != null -> container.translationUi.update(workId) { it.copy(showTitle = true) }
            else -> translateTitle(force = false)
        }
    }

    val audioTracks = remember(rawTracks) {
        container.repository.flattenAudioTracks(rawTracks)
    }

    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var similarWorks by remember { mutableStateOf<List<Work>>(emptyList()) }
    var similarLoading by remember { mutableStateOf(true) }
    var similarError by remember { mutableStateOf<String?>(null) }
    var similarReloadKey by remember { mutableStateOf(0) }

    var showRating by remember { mutableStateOf(false) }
    var showProgress by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf<String?>(null) }
    // 预览的翻译状态（生命周期同标题：只活在本详情页）
    var previewExt by remember { mutableStateOf("txt") }
    var previewSubtitleUrl by remember { mutableStateOf<String?>(null) }
    var previewTranslating by remember { mutableStateOf(false) }
    var previewImage by remember { mutableStateOf<Any?>(null) }
    var filterAction by remember { mutableStateOf<FilterAction?>(null) }
    // 收藏状态（长按标签的弹窗里显示"收藏/取消收藏"）
    val favorites by container.tagFavorites.state.collectAsState()

    val downloads by container.downloadManager.observeByWork(workId).collectAsState(initial = emptyList())

    LaunchedEffect(workId, smartPathFingerprint, reloadKey) {
        loading = true
        error = null
        try {
            val (w, raw) = container.repository.getWorkWithTracks(workId, force = reloadKey > 0)
            val local = container.reviewStore.get(workId)
            work = w.copy(
                userRating = (w.userRating?.takeIf { it > 0.0 }) ?: local?.rating?.takeIf { it > 0.0 },
                reviewText = w.reviewText ?: local?.reviewText,
                progress = w.progress ?: local?.progress
            )
            container.historyStore.record(w)
            rawTracks = raw
            subtitleMap = collectSubtitleMap(raw)

            // 寻址：优先恢复上一次的目录（可校验键），解析失败则重新计算智能路径
            val stored = savedPathKey
            val applied = if (stored == null) null else PathKey.decode(raw, stored)
            if (applied != null) {
                currentPath = applied
            } else {
                currentPath = if (settings.smartPathEnabled) {
                    findSmartPath(
                        raw,
                        SmartPathPrefs(
                            seMode = SeMode.fromKey(settings.seMode),
                            audioTypeOrder = settings.audioTypeOrder,
                            preferTraditional = preferTraditional
                        )
                    ).path
                } else {
                    emptyList()
                }
                savedPathKey = PathKey.encode(raw, currentPath)
            }
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(workId) {
        if (auth.isRealUser) {
            runCatching {
                val exist = container.repository.getWorkExistStatus(workId)
                playlists = exist.playlists ?: emptyList()
            }
        }
    }

    LaunchedEffect(
        workId,
        work?.id,
        settings.localSimilarMode,
        settings.localRecommendHighQuality,
        similarReloadKey
    ) {
        val mode = settings.localSimilarMode
        val currentWork = work
        similarLoading = true
        similarError = null

        when (mode) {
            io.github.zyakusen.tsukiyo.data.SettingsStore.SIMILAR_MODE_OFF -> {
                runCatching { container.repository.similarWorks(workId).works ?: emptyList() }
                    .onSuccess { similarWorks = it }
                    .onFailure { e -> similarError = e.message ?: "加载失败" }
                similarLoading = false
            }

            io.github.zyakusen.tsukiyo.data.SettingsStore.SIMILAR_MODE_ALWAYS -> {
                if (currentWork == null) return@LaunchedEffect
                runCatching {
                    container.localRecommender.similarWorks(
                        target = currentWork,
                        limit = 15,
                        highQualityOnly = settings.localRecommendHighQuality
                    )
                }
                    .onSuccess { similarWorks = it }
                    .onFailure { e -> similarError = e.message ?: "加载失败" }
                similarLoading = false
            }

            else -> {
                // 默认：优先官方接口；当官方返回为空（如 2025 年下半年后的新作）或失败时，本地自动补全
                if (currentWork == null) return@LaunchedEffect
                val officialResult = runCatching { container.repository.similarWorks(workId).works ?: emptyList() }
                val officialList = officialResult.getOrNull().orEmpty()
                if (officialList.isNotEmpty()) {
                    similarWorks = officialList
                    similarLoading = false
                    return@LaunchedEffect
                }
                val localResult = runCatching {
                    container.localRecommender.similarWorks(
                        target = currentWork,
                        limit = 15,
                        highQualityOnly = settings.localRecommendHighQuality
                    )
                }
                localResult
                    .onSuccess { similarWorks = it }
                    .onFailure { e ->
                        similarError = officialResult.exceptionOrNull()?.message ?: e.message ?: "加载失败"
                    }
                similarLoading = false
            }
        }
    }

    /**
     * 目录跳转历史（只存在本次页面生命周期内，离开作品详情页即随 composition 销毁）。
     * 存的是"跳转之前所在的位置"，供「↶ 回到上次位置」使用，上限 20 条。
     */
    var pathHistory by remember { mutableStateOf<List<List<Track>>>(emptyList()) }

    /**
     * 切换当前目录。
     *
     * @param record 是否把"跳转前的位置"记入历史。点文件行进入子目录、点面包屑跳级都记；
     *               「↶」回退本身不记，否则会来回弹。
     *               目标与当前相同则直接忽略（不跳转、不入历史）。
     */
    fun updatePath(newPath: List<Track>, record: Boolean = true) {
        if (newPath == currentPath) return
        if (record) pathHistory = (pathHistory + listOf(currentPath)).takeLast(20)
        currentPath = newPath
        savedPathKey = PathKey.encode(rawTracks, newPath)
    }

    /**
     * 「↶」：回到上次位置。
     *
     * 必须**先出栈**再跳转：否则栈顶那条记录会一直留着，
     * 第二次点击时"目标 == 当前"被同路径守卫拦掉（表现为只能点一次），
     * 且 `pathHistory` 永不为空（按钮一直不置灰）。
     */
    fun backToPreviousPath() {
        val prev = pathHistory.lastOrNull() ?: return
        pathHistory = pathHistory.dropLast(1)
        updatePath(prev, record = false)
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun localFileFor(track: Track): File? {
        val hash = track.hash ?: return null
        return downloads.firstOrNull { it.id == hash && it.status == DownloadItem.STATUS_DONE && it.localPath != null }
            ?.localPath?.let { File(it) }?.takeIf { it.exists() }
    }

    fun buildQueue(): List<io.github.zyakusen.tsukiyo.player.PlayableTrack> {
        val w = work ?: return emptyList()
        return audioTracks.map { track ->
            val onlineSubtitle = subtitleMap[track.hash]
            val hash = track.hash
            val dl = hash?.let { h ->
                downloads.firstOrNull { it.id == h && it.status == DownloadItem.STATUS_DONE && it.localPath != null }
            }
            if (dl != null && File(dl.localPath!!).exists()) {
                val localSub = localSubtitleFor(track.title ?: "", dl.folderPath, downloads)
                track.toPlayable(w, localSub ?: onlineSubtitle).copy(
                    highUrl = Uri.fromFile(File(dl.localPath!!)).toString(),
                    lowUrl = null
                )
            } else {
                track.toPlayable(w, onlineSubtitle)
            }
        }
    }

    fun playFromIndex(index: Int) {
        val list = buildQueue()
        if (list.isEmpty()) return
        // 没有正在播放的内容（或处于暂停）时，底部没有迷你播放条，点了播放就直接打开播放详情页；
        // 正在播放时只切歌、不打断当前页面。
        val idle = PlayerManager.uiState.value.let { it.currentTrack == null || !it.isPlaying }
        PlayerManager.playQueue(context, list, index.coerceIn(0, list.lastIndex), settings.audioQuality)
        if (idle) navController.navigate(Routes.PLAYER)
    }

    val currentChildren: List<Track> = if (currentPath.isEmpty()) rawTracks else (currentPath.last().children ?: emptyList())

    // ---------------------------------------------------------------- 文件名翻译
    // 译文存在 workUi.names（原始文件名 → 译文，不含扩展名）；显示开关同样交给 translationUi 管理
    var translatingNames by remember { mutableStateOf(false) }

    fun displayTitleOf(track: Track): String {
        val raw = track.title ?: return ""
        if (!workUi.showNames) return raw
        val translated = workUi.names[raw] ?: return raw
        // 后缀统一由这里拼，避免"baseName 没剥图片后缀 → .jpg.jpg"这种双重后缀
        val ext = titleExtension(raw)
        val cleaned = if (ext.isNotEmpty() && translated.lowercase().endsWith(".$ext")) {
            translated.dropLast(ext.length + 1)
        } else {
            translated
        }
        return if (ext.isBlank()) cleaned else "$cleaned.$ext"
    }

    /** 文件名翻译用的"基名"：只去掉最后一个点之后的后缀（对图片/音频/字幕/文本一视同仁）。 */
    fun baseNameForTranslate(raw: String): String {
        val ext = titleExtension(raw)
        return if (ext.isEmpty()) raw else raw.dropLast(ext.length + 1).ifBlank { raw }
    }

    fun translateFileNames(force: Boolean) {
        if (translatingNames) return
        // 文件夹名也翻（之前漏了）
        val targets = currentChildren.filter { !it.title.isNullOrBlank() }
        if (targets.isEmpty()) return
        val repo = container.translation
        translatingNames = true
        scope.launch {
            val bases = targets.map { if (it.type == "folder") it.title!! else baseNameForTranslate(it.title!!) }
            // 页面退出时协程会被取消：不要把取消当成"翻译失败/无需翻译"去弹提示
            val result = try {
                repo.translateMany(bases, kind = "filename", force = force)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyMap()
            }
            // 全部命中缓存 / 都是同语言时结果为空 —— 保持原文即可，不弹任何提示
            if (result.isNotEmpty()) {
                val added = targets.mapIndexedNotNull { i, t ->
                    val tr = result[i] ?: return@mapIndexedNotNull null
                    t.title!! to tr
                }.toMap()
                container.translationUi.update(workId) { ui ->
                    ui.copy(names = ui.names + added, showNames = true)
                }
            }
            translatingNames = false
        }
    }

    fun onNamesTranslateTap() {
        when {
            workUi.showNames -> container.translationUi.update(workId) { it.copy(showNames = false) }
            workUi.names.isNotEmpty() -> container.translationUi.update(workId) { it.copy(showNames = true) }
            else -> translateFileNames(force = false)
        }
    }

    // 切进子目录时，如果当前处于"显示译文"状态，自动补翻这一层（只翻一次；文件夹名也算）
    LaunchedEffect(currentPath.size, workUi.showNames) {
        if (!workUi.showNames) return@LaunchedEffect
        val untranslated = currentChildren.any { t ->
            !t.title.isNullOrBlank() && workUi.names[t.title!!] == null
        }
        if (untranslated) translateFileNames(force = false)
    }

    // ---------------------------------------------------------------- 预览翻译
    fun translatePreview(force: Boolean) {
        val content = previewText?.takeIf { it.isNotBlank() } ?: return
        if (previewTranslating) return
        val repo = container.translation
        previewTranslating = true
        scope.launch {
            val result = runCatching {
                repo.translateSubtitle(previewExt, content, force) { partial ->
                    // 边翻边显示：每完成一段就更新预览（未翻到的部分还是原文）
                    container.translationUi.putPreviewTranslation(workId, previewSubtitleUrl, partial)
                }
            }
                .onFailure {
                    io.github.zyakusen.tsukiyo.data.TranslationLog.log(
                        "preview exception: ${it.javaClass.simpleName}: ${it.message}"
                    )
                }
                .getOrNull()
            when (result) {
                is TranslationRepository.Outcome.Done -> {
                    val url = previewSubtitleUrl
                    container.translationUi.putPreviewTranslation(workId, url, result.text)
                    // 记住"这份字幕的译文"，供播放页手动挑同一份字幕时直接使用
                    url?.let { container.subtitleTranslations[it] = result.text }
                    // 「物化」：播放器**当前正在用**的正是这份字幕时（自动匹配或手动指定都算），
                    // 直接把译文交给它 —— 退出详情页、锁屏继续播都还是译文。
                    val playing = PlayerManager.uiState.value.currentTrack
                    if (playing != null && PlayerManager.isUsingSubtitle(url)) {
                        PlayerManager.setSubtitleTextOverride(result.text, playing.id)
                    }
                }
                is TranslationRepository.Outcome.Skipped ->
                    Toast.makeText(context, "已是${repo.targetLabel()}，无需翻译", Toast.LENGTH_SHORT).show()
                is TranslationRepository.Outcome.Failed ->
                    Toast.makeText(context, "翻译失败：${repo.describe(result.reason)}", Toast.LENGTH_SHORT).show()
                null -> Toast.makeText(context, "翻译失败", Toast.LENGTH_SHORT).show()
            }
            previewTranslating = false
        }
    }

    fun onPreviewTranslateTap() {
        val url = previewSubtitleUrl
        when {
            workUi.isPreviewShowing(url) ->
                container.translationUi.setPreviewShowing(workId, url, false)
            workUi.previewTranslation(url) != null ->
                container.translationUi.setPreviewShowing(workId, url, true)
            else -> translatePreview(force = false)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            val displayTitle = if (workUi.showTitle && workUi.title != null) workUi.title!! else (work?.title ?: "作品详情")
            Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                androidx.compose.runtime.key(displayTitle) {
                    Text(
                        displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        // 译文用主题色，和原文一眼能区分（只改颜色，不做加粗/变色块）
                        color = if (workUi.showTitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE)
                    )
                }
            }
            // 翻译：点一下翻译/切换原文与译文；**长按 = 震动 + 确认后重新翻译**
            // 用 rememberUpdatedState 包一层：pointerInput 的 lambda 只在 key 变化时重建，
            // 直接捕获 onTitleTranslateTap 会读到"第一次组合时"的 workUi（表现为"再点不恢复原名"）。
            val titleTapHandler = androidx.compose.runtime.rememberUpdatedState { onTitleTranslateTap() }
            val titleLongHandler = androidx.compose.runtime.rememberUpdatedState {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                retranslateConfirm = "title"
            }
            Box(
                Modifier
                    .size(44.dp)
                    .pointerInput(workId) {
                        detectTapGestures(
                            onTap = { titleTapHandler.value() },
                            onLongPress = { titleLongHandler.value() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (translatingTitle) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        Icons.Filled.Translate,
                        contentDescription = if (workUi.showTitle) "显示原文" else "翻译标题",
                        tint = if (workUi.showTitle) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(error ?: "", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { reloadKey++ }) { Text("重试") }
            }
            work != null -> {
                val w = work!!
                LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            CoverImage(w.coverUrl, Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentScale = ContentScale.Fit)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                // 与顶栏保持一致：翻译状态是"整页"的，封面下的标题也要跟着切
                                if (workUi.showTitle && workUi.title != null) workUi.title!! else (w.title ?: ""),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (workUi.showTitle) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (w.circleName != null) {
                                    TagChip(
                                        text = "社团：${w.circleName}",
                                        onClick = {
                                            SearchPreset.pending = SearchPreset.Pending(SearchFilter(FilterType.CIRCLE, w.circleName, w.circleName, false), true)
                                            navController.navigateToSearch()
                                        },
                                        onLongClick = { filterAction = FilterAction(FilterType.CIRCLE, w.circleName, w.circleName) }
                                    )
                                }
                                w.vas?.forEach { va ->
                                    val name = va.name ?: return@forEach
                                    TagChip(
                                        text = name,
                                        onClick = {
                                            SearchPreset.pending = SearchPreset.Pending(SearchFilter(FilterType.VA, name, name, false), true)
                                            navController.navigateToSearch()
                                        },
                                        onLongClick = { filterAction = FilterAction(FilterType.VA, name, name) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RatingBar(w.rateAverage2dp ?: 0.0)
                                Text(" ${w.rateAverage2dp ?: "-"} (${w.rateCount ?: 0})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(8.dp))
                            val rjCode = w.sourceId?.takeIf { it.isNotBlank() }
                            val otherMeta = buildList {
                                w.release?.let { add(it) }
                                w.duration?.let { add("时长 ${formatDuration(it)}") }
                                w.ageCategoryString?.let { add(it) }
                            }
                            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(0.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (rjCode != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.clickable {
                                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(rjCode))
                                            toast("已复制 $rjCode")
                                        }
                                    ) {
                                        Text(
                                            rjCode,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Icon(
                                            Icons.Filled.ContentCopy,
                                            contentDescription = "复制 RJ 号",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                if (otherMeta.isNotEmpty()) {
                                    Text(
                                        (if (rjCode != null) " · " else "") + otherMeta.joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            val priceInfo = buildAnnotatedString {
                                withStyle(SpanStyle(color = Color(0xFFE53935), fontWeight = FontWeight.Bold, fontSize = 16.sp)) {
                                    append("${w.price ?: 0}JPY")
                                }
                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                    append(" · DL ${w.dlCount ?: 0}")
                                    append(" · ${if (w.hasSubtitle == true) "有字幕" else "无字幕"}")
                                }
                            }
                            Text(priceInfo, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                            if (w.tags?.isNotEmpty() == true) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    w.tags!!.forEach { tag ->
                                        val displayName = tagDisplayName(tag, settings.tagLanguage)
                                        val lowVote = isLowVoteTag(tag)
                                        TagChip(
                                            text = displayName,
                                            onClick = {
                                                // 点击灰色低愿力标签直接搜索时自动包含低愿力，避免搜不到当前作品
                                                SearchPreset.pending = SearchPreset.Pending(
                                                    SearchFilter(FilterType.TAG, displayName, displayName, isExclude = false, includeLowVote = lowVote),
                                                    clearExisting = true
                                                )
                                                navController.navigateToSearch()
                                            },
                                            onLongClick = { filterAction = FilterAction(FilterType.TAG, displayName, displayName, initialLowVote = lowVote) },
                                            dimmed = lowVote
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { if (auth.isRealUser) showAddToPlaylist = true else toast("请先登录") }) {
                                    Icon(Icons.Filled.PlaylistAdd, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("加入播放列表")
                                }
                                OutlinedButton(onClick = { if (auth.isRealUser) showProgress = true else toast("请先登录") }) {
                                    Icon(Icons.Filled.TaskAlt, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("标记进度")
                                }
                                OutlinedButton(onClick = { if (auth.isRealUser) showRating = true else toast("请登录后评分") }) {
                                    Icon(Icons.Filled.Star, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("评分")
                                }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        val count = container.downloadManager.enqueueWork(w, rawTracks)
                                        toast("已加入下载队列（$count 个文件）")
                                    }
                                }) {
                                    Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("下载")
                                }
                            }
                            val editions = w.otherLanguageEditionsInDb.orEmpty()
                                .filter { it.id != null }
                                .mapNotNull { e -> e.id?.let { id -> (e.lang ?: e.sourceId ?: "") to id } }
                            if (editions.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("语言版本：", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    editions.forEach { (label, targetId) ->
                                        TagChip(
                                            text = label,
                                            onClick = { navController.navigate(Routes.work(targetId)) }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("文件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(2.dp))
                                IconButton(
                                    onClick = { backToPreviousPath() },
                                    enabled = pathHistory.isNotEmpty(),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Undo,
                                        contentDescription = "回到上次位置",
                                        modifier = Modifier.size(20.dp),
                                        tint = if (pathHistory.isNotEmpty()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        }
                                    )
                                }
                                // 文件名翻译：点一下翻译/切换原文与译文；长按 = 震动 + 确认后重译本目录
                                Spacer(Modifier.weight(1f))
                                val namesTapHandler = androidx.compose.runtime.rememberUpdatedState { onNamesTranslateTap() }
                                val namesLongHandler = androidx.compose.runtime.rememberUpdatedState {
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    retranslateConfirm = "names"
                                }
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .pointerInput(currentPath.size) {
                                            detectTapGestures(
                                                onTap = { namesTapHandler.value() },
                                                onLongPress = { namesLongHandler.value() }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (translatingNames) {
                                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(
                                            Icons.Filled.Translate,
                                            contentDescription = if (workUi.showNames) "显示原文文件名" else "翻译文件名",
                                            tint = if (workUi.showNames) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            // 「文件」与路径之间留出间距（40dp 的图标行本身已有约 10dp 视觉间隔）
                            Spacer(Modifier.height(6.dp))
                            // 无框文字面包屑：祖先级可点、当前级只给点击反馈不跳转。
                            // 允许自然换行、不折叠、不截断（实测 96.8% 的目录名一行放得下）。
                            PathBreadcrumb(
                                path = currentPath,
                                onJump = { target -> updatePath(target) },
                                displayOf = { displayTitleOf(it) }
                            )
                            Spacer(Modifier.height(14.dp))
                        }
                    }

                    items(currentChildren, key = { it.hash ?: it.title ?: "" }) { track ->
                        FileRow(
                            track = track,
                            displayTitle = displayTitleOf(track),
                            downloaded = downloads.any { it.id == (track.hash ?: "") && it.status == io.github.zyakusen.tsukiyo.data.entity.DownloadItem.STATUS_DONE },
                            onEnterFolder = { updatePath(currentPath + track) },
                            onPlayAudio = {
                                val globalIndex = audioTracks.indexOf(track)
                                playFromIndex(if (globalIndex >= 0) globalIndex else 0)
                            },
                            onPreview = {
                                val local = localFileFor(track)
                                // 预览的"原文/译文"状态由 translationUi 管理：
                                // 换文件才重置（同一个文件重新打开仍保持上次的显示状态）
                                previewTranslating = false
                                previewExt = titleExtension(track.title ?: "").ifBlank { "txt" }
                                previewSubtitleUrl = track.mediaStreamUrl
                                when (fileKind(track.title ?: "")) {
                                    FileKind.IMAGE -> previewImage = local ?: track.mediaStreamUrl
                                    FileKind.TEXT -> scope.launch {
                                        previewText = local?.let { runCatching { it.readText() }.getOrElse { "（读取失败）" } }
                                            ?: fetchText(track.mediaStreamUrl)
                                    }
                                    FileKind.PDF -> {
                                        if (local != null) openPdfFile(context, local)
                                        else openPdf(context, track.mediaDownloadUrl ?: track.mediaStreamUrl)
                                    }
                                    else -> toast("该类型暂不支持预览")
                                }
                            },
                            onDownload = {
                                scope.launch {
                                    container.downloadManager.enqueue(track, w, currentPath.joinToString("/") { it.title ?: "" })
                                    toast("已加入下载队列")
                                }
                            }
                        )
                    }

                    if (similarLoading || similarWorks.isNotEmpty() || similarError != null) {
                        item(key = "work-similar") {
                            Box(Modifier.padding(top = 12.dp)) {
                                HorizontalWorkRow(
                                    title = "相似作品",
                                    works = similarWorks,
                                    blurNsfw = !settings.showNsfw,
                                    loading = similarLoading,
                                    error = similarError,
                                    horizontalPadding = 16.dp,
                                    titleStyle = MaterialTheme.typography.titleSmall,
                                    onRetry = { similarReloadKey++ },
                                    onClick = { sw -> sw.id?.let { navController.navigate(Routes.work(it)) } }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRating && work != null) {
        RatingDialog(
            current = work!!.userRating,
            currentText = work!!.reviewText,
            onDismiss = { showRating = false },
            onSubmit = { rating, text ->
                scope.launch {
                    runCatching {
                        container.repository.rateWork(workId, rating, text)
                        container.reviewStore.saveRating(workId, rating, text)
                    }
                        .onSuccess {
                            work = work?.copy(userRating = rating, reviewText = text)
                            container.markLocalRecommendDirty()
                            toast(if (rating != null) "评分成功" else "评论已保存")
                            showRating = false
                        }
                        .onFailure { toast("提交失败：${it.message}") }
                }
            }
        )
    }

    if (showProgress) {
        ProgressDialog(
            current = work?.progress,
            onDismiss = { showProgress = false },
            onPick = { p ->
                scope.launch {
                    runCatching {
                        container.repository.markProgress(workId, p.value)
                        container.reviewStore.saveProgress(workId, p.value)
                    }
                        .onSuccess {
                            work = work?.copy(progress = p.value)
                            container.markLocalRecommendDirty()
                            toast("已标记：${p.label}")
                            showProgress = false
                        }
                        .onFailure { toast("操作失败：${it.message}") }
                }
            },
            onUnmark = {
                scope.launch {
                    runCatching {
                        container.repository.unmark(workId)
                        container.reviewStore.saveProgress(workId, null)
                    }
                        .onSuccess {
                            work = work?.copy(progress = null)
                            container.markLocalRecommendDirty()
                            toast("已取消标记")
                            showProgress = false
                        }
                        .onFailure { toast("操作失败：${it.message}") }
                }
            }
        )
    }

    if (showAddToPlaylist) {
        AddToPlaylistDialog(
            playlists = playlists,
            onDismiss = { showAddToPlaylist = false },
            onToggle = { pl, shouldAdd ->
                scope.launch {
                    runCatching {
                        if (shouldAdd) container.repository.addWorksToPlaylist(pl.id!!, listOf(workId))
                        else container.repository.removeWorksFromPlaylist(pl.id!!, listOf(workId))
                    }.onSuccess {
                        playlists = playlists.map { if (it.id == pl.id) it.copy(exist = shouldAdd) else it }
                        container.markLocalRecommendDirty()
                        toast(if (shouldAdd) "已添加到 ${displayPlaylistName(pl.name)}" else "已从 ${displayPlaylistName(pl.name)} 移除")
                    }.onFailure { toast("操作失败：${it.message}") }
                }
            }
        )
    }

    previewText?.let { text ->
        TextPreviewDialog(
            content = text,
            translatedContent = workUi.previewTranslation(previewSubtitleUrl),
            showTranslated = workUi.isPreviewShowing(previewSubtitleUrl),
            translating = previewTranslating,
            onToggleTranslate = { onPreviewTranslateTap() },
            onRetranslate = {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                retranslateConfirm = "preview"
            },
            onDismiss = { previewText = null }
        )
    }
    previewImage?.let { ImagePreviewDialog(model = it, onDismiss = { previewImage = null }) }

    filterAction?.let { action ->
        FilterActionDialog(
            title = action.label,
            // 第三项「收藏 / 取消收藏」：把当前标签/社团/声优加入收藏
            isFavorite = favorites.contains(action.type, action.name),
            onToggleFavorite = {
                container.tagFavorites.toggle(action.type, action.name)
                filterAction = null
            },
            showLowVoteOption = action.type == FilterType.TAG,
            initialIncludeLowVote = action.initialLowVote,
            onDismiss = { filterAction = null },
            onInclude = { includeLowVote ->
                SearchPreset.pending = SearchPreset.Pending(
                    SearchFilter(action.type, action.name, action.label, isExclude = false, includeLowVote = includeLowVote),
                    clearExisting = false
                )
                filterAction = null
                navController.navigateToSearch()
            },
            onExclude = { includeLowVote ->
                SearchPreset.pending = SearchPreset.Pending(
                    SearchFilter(action.type, action.name, action.label, isExclude = true, includeLowVote = includeLowVote),
                    clearExisting = false
                )
                filterAction = null
                navController.navigateToSearch()
            }
        )
    }

    // 长按"翻译"后的确认框（与"长按保存图片"的交互保持一致）
    retranslateConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { retranslateConfirm = null },
            title = { Text("重新翻译？") },
            text = {
                Text(
                    when (target) {
                        "names" -> "将忽略当前目录已有的译文，重新请求翻译（会消耗翻译额度）。"
                        "preview" -> "将忽略这份文件的已有译文，重新请求翻译（会消耗翻译额度）。"
                        else -> "将忽略已有译文，重新翻译作品标题（会消耗翻译额度）。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    retranslateConfirm = null
                    when (target) {
                        "names" -> translateFileNames(force = true)
                        "preview" -> translatePreview(force = true)
                        else -> translateTitle(force = true)
                    }
                }) { Text("重新翻译") }
            },
            dismissButton = { TextButton(onClick = { retranslateConfirm = null }) { Text("取消") } }
        )
    }
}
