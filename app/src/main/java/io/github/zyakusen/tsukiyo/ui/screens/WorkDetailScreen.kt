package io.github.zyakusen.tsukiyo.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavHostController
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Scale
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
import io.github.zyakusen.tsukiyo.ui.components.RatingBar
import io.github.zyakusen.tsukiyo.ui.components.TagChip
import io.github.zyakusen.tsukiyo.ui.components.WorkCard
import io.github.zyakusen.tsukiyo.ui.navigation.Routes
import io.github.zyakusen.tsukiyo.ui.navigation.navigateToSearch
import io.github.zyakusen.tsukiyo.util.FilterType
import io.github.zyakusen.tsukiyo.util.ProgressOption
import io.github.zyakusen.tsukiyo.util.SearchFilter
import io.github.zyakusen.tsukiyo.util.SearchPreset
import io.github.zyakusen.tsukiyo.util.baseName
import io.github.zyakusen.tsukiyo.util.displayPlaylistName
import io.github.zyakusen.tsukiyo.util.extension
import io.github.zyakusen.tsukiyo.util.PathKey
import io.github.zyakusen.tsukiyo.util.SeMode
import io.github.zyakusen.tsukiyo.util.SmartPathPrefs
import io.github.zyakusen.tsukiyo.util.SubtitleMatch
import io.github.zyakusen.tsukiyo.util.findSmartPath
import io.github.zyakusen.tsukiyo.util.formatDuration
import io.github.zyakusen.tsukiyo.util.formatSize
import io.github.zyakusen.tsukiyo.util.isLowVoteTag
import io.github.zyakusen.tsukiyo.util.progressOptions
import io.github.zyakusen.tsukiyo.util.saveImageToGallery
import io.github.zyakusen.tsukiyo.util.saveImageFileToGallery
import io.github.zyakusen.tsukiyo.util.tagDisplayName
import io.github.zyakusen.tsukiyo.util.toPlayable
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class FileKind { AUDIO, TEXT, IMAGE, PDF, OTHER }

private data class FilterAction(val type: FilterType, val name: String, val label: String)

private fun fileKind(title: String): FileKind {
    val t = title.lowercase()
    return when {
        t.endsWith(".lrc") || t.endsWith(".vtt") || t.endsWith(".srt") || t.endsWith(".ass") || t.endsWith(".ssa") || t.endsWith(".txt") -> FileKind.TEXT
        t.endsWith(".jpg") || t.endsWith(".jpeg") || t.endsWith(".png") || t.endsWith(".webp") || t.endsWith(".gif") || t.endsWith(".bmp") -> FileKind.IMAGE
        t.endsWith(".pdf") -> FileKind.PDF
        t.endsWith(".wav") || t.endsWith(".mp3") || t.endsWith(".m4a") || t.endsWith(".aac") || t.endsWith(".flac") || t.endsWith(".ogg") || t.endsWith(".opus") || t.endsWith(".mp4") || t.endsWith(".webm") -> FileKind.AUDIO
        else -> FileKind.OTHER
    }
}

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

    val smartPathFingerprint = "${settings.smartPathEnabled}|${settings.seMode}|${settings.audioTypeOrder.joinToString(",")}"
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
                userRating = w.userRating ?: local?.rating,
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
                            audioTypeOrder = settings.audioTypeOrder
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
        runCatching { similarWorks = container.repository.similarWorks(workId).works ?: emptyList() }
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
            Text(
                if (workUi.showTitle && workUi.title != null) workUi.title!! else (work?.title ?: "作品详情"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                // 译文用主题色，和原文一眼能区分（只改颜色，不做加粗/变色块）
                color = if (workUi.showTitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
            )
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
                            val meta = buildList {
                                w.sourceId?.let { add(it) }
                                w.release?.let { add(it) }
                                w.duration?.let { add("时长 ${formatDuration(it)}") }
                                w.ageCategoryString?.let { add(it) }
                            }
                            Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                        TagChip(
                                            text = displayName,
                                            onClick = {
                                                SearchPreset.pending = SearchPreset.Pending(SearchFilter(FilterType.TAG, displayName, displayName, false), true)
                                                navController.navigateToSearch()
                                            },
                                            onLongClick = { filterAction = FilterAction(FilterType.TAG, displayName, displayName) },
                                            dimmed = isLowVoteTag(tag)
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

                    if (similarWorks.isNotEmpty()) {
                        item {
                            Column(Modifier.padding(top = 12.dp)) {
                                Text(
                                    "相似作品",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(similarWorks, key = { it.id ?: 0L }) { sw ->
                                        Box(Modifier.width(128.dp)) {
                                            WorkCard(sw, blurNsfw = !settings.showNsfw) {
                                                sw.id?.let { navController.navigate(Routes.work(it)) }
                                            }
                                        }
                                    }
                                }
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
                            toast("评分成功")
                            showRating = false
                        }
                        .onFailure { toast("评分失败：${it.message}") }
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
            // 第三项「收藏 / 取消收藏」：把当前标签/社团/声优加入收藏（收藏页里长按不带这一项）
            isFavorite = favorites.contains(action.type, action.name),
            onToggleFavorite = {
                container.tagFavorites.toggle(action.type, action.name)
                filterAction = null
            },
            onDismiss = { filterAction = null },
            onInclude = {
                SearchPreset.pending = SearchPreset.Pending(SearchFilter(action.type, action.name, action.label, false), false)
                filterAction = null
                navController.navigateToSearch()
            },
            onExclude = {
                SearchPreset.pending = SearchPreset.Pending(SearchFilter(action.type, action.name, action.label, true), false)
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

// ---------- 文件 ----------
// 目录寻址键已迁移到 util/PathKey.kt（可校验、失败返回 null 由调用方回退）。
// 旧的 serializePath / resolvePath（只存标题、缺段静默截断）已删除。

private fun collectSubtitleMap(nodes: List<Track>): Map<String, String> {
    val map = mutableMapOf<String, String>()

    // 全局索引：字幕标题 -> 首个 URL，用于跨目录回退。
    val textByTitle = mutableMapOf<String, String>()
    fun indexTexts(list: List<Track>) {
        for (t in list) {
            if (t.type == "text" && !t.mediaStreamUrl.isNullOrBlank()) {
                val title = t.title ?: ""
                if (title.isNotBlank() && !textByTitle.containsKey(title)) textByTitle[title] = t.mediaStreamUrl!!
            }
            if (t.type == "folder") t.children?.let { indexTexts(it) }
        }
    }
    indexTexts(nodes)

    fun walk(list: List<Track>) {
        val siblingByTitle = mutableMapOf<String, String>()
        for (t in list) {
            if (t.type == "text" && !t.mediaStreamUrl.isNullOrBlank()) {
                val title = t.title ?: ""
                if (title.isNotBlank() && !siblingByTitle.containsKey(title)) siblingByTitle[title] = t.mediaStreamUrl!!
            }
        }
        val siblingTitles = siblingByTitle.keys.toList()
        val allTitles = textByTitle.keys.toList()
        for (a in list) {
            if (a.type != "audio") continue
            val hash = a.hash ?: continue
            val audioTitle = a.title ?: continue
            // 1) 同级目录（匹配规则见 util/SubtitleMatch：全名 / 基名 / 语言后缀 / 去括号归一化，扩展名 lrc>vtt>srt>ass>ssa>txt）
            val sibling = SubtitleMatch.best(audioTitle, siblingTitles)?.let { siblingByTitle[it] }
            // 2) 跨目录回退（字幕单独放在 `字幕/` 这类目录里）
            val url = sibling ?: SubtitleMatch.best(audioTitle, allTitles)?.let { textByTitle[it] }
            if (url != null) map[hash] = url
        }
        for (t in list) {
            if (t.type == "folder") t.children?.let { walk(it) }
        }
    }
    walk(nodes)
    return map
}

/** 在已下载文件中查找与音频匹配的本地字幕文件（同级目录优先，再跨目录回退）。 */
private fun localSubtitleFor(audioTitle: String, folderPath: String, downloads: List<DownloadItem>): String? {
    fun pick(sameFolderOnly: Boolean): DownloadItem? {
        val pool = downloads.filter {
            it.status == DownloadItem.STATUS_DONE && it.localPath != null &&
                SubtitleMatch.isSubtitle(it.title) &&
                (!sameFolderOnly || it.folderPath == folderPath)
        }
        val bestTitle = SubtitleMatch.best(audioTitle, pool.map { it.title }) ?: return null
        return pool.firstOrNull { it.title == bestTitle }
    }
    return (pick(true) ?: pick(false))?.localPath?.let(::File)?.takeIf { it.exists() }
        ?.let { Uri.fromFile(it).toString() }
}

private suspend fun fetchText(url: String?): String = withContext(Dispatchers.IO) {
    if (url.isNullOrBlank()) return@withContext "（无内容）"
    runCatching {
        val req = okhttp3.Request.Builder().url(url).build()
        io.github.zyakusen.tsukiyo.data.api.NetworkModule.downloadClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() ?: "（空内容）" else "（加载失败 ${resp.code}）"
        }
    }.getOrElse { "（加载失败：${it.message}）" }
}

private fun openPdf(context: android.content.Context, url: String?) {
    if (url.isNullOrBlank()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

private fun openPdfFile(context: android.content.Context, file: File) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}

/** 从文件名取扩展名（小写、不含点）；没有则返回空串。 */
private fun titleExtension(title: String): String {
    val i = title.lastIndexOf('.')
    return if (i > 0 && i < title.length - 1) title.substring(i + 1).lowercase() else ""
}

@Composable
private fun FileRow(
    track: Track,
    displayTitle: String,
    downloaded: Boolean,
    onEnterFolder: () -> Unit,
    onPlayAudio: () -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit
) {
    val isFolder = track.type == "folder"
    val kind = fileKind(track.title ?: "")
    val icon = when {
        isFolder -> Icons.Filled.Folder
        kind == FileKind.AUDIO -> Icons.Filled.PlayArrow
        kind == FileKind.TEXT -> Icons.Filled.Description
        kind == FileKind.IMAGE -> Icons.Filled.Image
        kind == FileKind.PDF -> Icons.Filled.PictureAsPdf
        else -> Icons.Filled.InsertDriveFile
    }
    val iconTint = when {
        isFolder -> MaterialTheme.colorScheme.secondary
        kind == FileKind.AUDIO -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    when {
                        isFolder -> onEnterFolder()
                        kind == FileKind.AUDIO -> onPlayAudio()
                        else -> onPreview()
                    }
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    displayTitle.ifBlank { track.title ?: "" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // 译文用主题色，和原文一眼能区分（与标题一致）
                    color = if (displayTitle.isNotBlank() && displayTitle != track.title) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                if (!isFolder) {
                    Row {
                        track.extension().takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        track.duration?.let {
                            Text(" · ${formatDuration(it.toLong())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        track.size?.let {
                            Text(" · ${formatSize(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (isFolder) {
                Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (kind == FileKind.AUDIO) {
                IconButton(onClick = onPlayAudio) { Icon(Icons.Filled.PlayArrow, "播放") }
                IconButton(onClick = onDownload) {
                    Icon(if (downloaded) Icons.Filled.DownloadDone else Icons.Filled.Download, "下载", tint = if (downloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                IconButton(onClick = onDownload) {
                    Icon(if (downloaded) Icons.Filled.DownloadDone else Icons.Filled.Download, "下载", tint = if (downloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------- 对话框 ----------

@Composable
private fun RatingDialog(current: Double?, currentText: String?, onDismiss: () -> Unit, onSubmit: (Double?, String?) -> Unit) {
    var rating by remember { mutableStateOf(current ?: 0.0) }
    var text by remember { mutableStateOf(currentText ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("评分") },
        text = {
            Column {
                Row {
                    repeat(5) { i ->
                        IconButton(onClick = { rating = (i + 1).toDouble() }) {
                            Icon(if (rating >= i + 1) Icons.Filled.Star else Icons.Filled.StarBorder, "star", tint = if (rating >= i + 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("评论（可选）") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(rating, text.ifBlank { null }) }) { Text("提交") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ProgressDialog(current: String?, onDismiss: () -> Unit, onPick: (ProgressOption) -> Unit, onUnmark: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("标记进度") },
        text = {
            Column {
                progressOptions.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = current == p.value, onClick = { onPick(p) })
                        Spacer(Modifier.width(4.dp))
                        Text(p.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onUnmark, modifier = Modifier.fillMaxWidth()) { Text("取消标记") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun AddToPlaylistDialog(playlists: List<Playlist>, onDismiss: () -> Unit, onToggle: (Playlist, Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入播放列表") },
        text = {
            if (playlists.isEmpty()) Text("暂无播放列表")
            else LazyColumn {
                playlists.forEach { pl ->
                    item {
                        val checked = pl.exist == true
                        Row(
                            Modifier.fillMaxWidth().clickable { onToggle(pl, !checked) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { onToggle(pl, it) })
                            Spacer(Modifier.width(8.dp))
                            Text(displayPlaylistName(pl.name), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}

// FilterActionDialog 已抽到 ui/components/FilterActionDialog.kt（多了「收藏 / 取消收藏」一项，
// 收藏页的长按也要用同一个弹窗，所以做成公共组件）。

@Composable
private fun TextPreviewDialog(
    content: String,
    translatedContent: String?,
    showTranslated: Boolean,
    translating: Boolean,
    onToggleTranslate: () -> Unit,
    onRetranslate: () -> Unit,
    onDismiss: () -> Unit
) {
    val shown = if (showTranslated && translatedContent != null) translatedContent else content
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("字幕 / 文本预览", modifier = Modifier.weight(1f))
                // 右上角：点一下翻译/切换原文与译文；长按 = 忽略缓存重译
                Box(
                    Modifier.size(36.dp).pointerInput(showTranslated, translating) {
                        detectTapGestures(
                            onTap = { onToggleTranslate() },
                            onLongPress = { onRetranslate() }
                        )
                    },
                    contentAlignment = Alignment.Center
                ) {
                    if (translating) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Filled.Translate,
                            contentDescription = if (showTranslated) "显示原文" else "翻译",
                            tint = if (showTranslated) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().height(400.dp)) {
                if (showTranslated) {
                    Text(
                        if (translating) "翻译中…（已先显示翻好的部分）" else "译文（长按右上角按钮可重译）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    shown,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun ImagePreviewDialog(model: Any?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askSave by remember(model) { mutableStateOf(false) }
    var saving by remember(model) { mutableStateOf(false) }
    var retryKey by remember(model) { mutableStateOf(0) }

    // 统一限制解码尺寸：竖屏手机里插图显示区域有限，按最长边 1080 解码足够清晰，
    // 又能避免几千像素的大图解码占几十 MB 内存（原图实测常有 2-3MB）。
    // retryKey 参与构造：点「重试」时换成新的请求，Coil 才会重新发起加载。
    val request = remember(model, retryKey) {
        ImageRequest.Builder(context)
            .data(model)
            .size(1080, 1080)
            .scale(Scale.FIT)
            .setParameter("retry", retryKey)
            .build()
    }
    val painter = rememberAsyncImagePainter(request)
    val state = painter.state
    val imageLoading = state is AsyncImagePainter.State.Loading
    val imageError = state is AsyncImagePainter.State.Error

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                Image(
                    painter = painter,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        // 预览区的稳定高度范围（加载中不会缩成一条细缝，也不会顶出屏幕）
                        .heightIn(min = 220.dp, max = 520.dp)
                        .pointerInput(model, saving) {
                            // 长按改为「询问是否保存」，不再长按即存；保存过程中忽略再次长按
                            detectTapGestures(onLongPress = { if (!saving) askSave = true })
                        }
                )

                if (imageError) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { retryKey++ }
                    ) {
                        Text("加载失败", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "点击重试",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // 预览加载与保存**共用同一个指示器**：两件事同时进行时也只转一个圈。
                // 用固定尺寸的 Box 包住，避免被父约束拉伸成大圈。
                if (saving || imageLoading) {
                    Box(Modifier.size(28.dp)) {
                        CircularProgressIndicator(Modifier.fillMaxSize(), strokeWidth = 3.dp)
                    }
                }

                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(Icons.Filled.Close, "关闭", tint = MaterialTheme.colorScheme.onSurface)
                }

                // 底部只留一行状态说明：保存中 > 加载中 > 空闲提示
                val label = when {
                    saving -> "正在保存…"
                    imageLoading -> "图片加载中…"
                    imageError -> null
                    else -> "长按图片可保存到相册"
                }
                if (label != null) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (saving) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(4.dp)
                    )
                }
            }
        }
    }

    if (askSave) {
        AlertDialog(
            onDismissRequest = { askSave = false },
            title = { Text("保存到相册") },
            text = { Text("要把这张图片保存到相册吗？") },
            confirmButton = {
                TextButton(onClick = {
                    askSave = false
                    if (saving) return@TextButton
                    saving = true
                    scope.launch {
                        val name = galleryImageFileName(model)
                        val ok = when (model) {
                            is File -> saveImageFileToGallery(context, model, name)
                            is String -> saveImageToGallery(context, model, name)
                            else -> false
                        }
                        saving = false
                        Toast.makeText(context, if (ok) "已保存到相册" else "保存失败", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { askSave = false }) { Text("取消") } }
        )
    }
}

/** 保存到相册的文件名：沿用原图扩展名（jpg/png/webp/gif/bmp），识别不出时回退 jpg。 */
private fun galleryImageFileName(model: Any?): String {
    val raw = when (model) {
        is File -> model.name
        is String -> model.substringBefore('?').substringAfterLast('/')
        else -> ""
    }
    val ext = raw.substringAfterLast('.', "").lowercase()
        .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp") } ?: "jpg"
    return "asmr_${System.currentTimeMillis()}.$ext"
}

/**
 * 无框文字面包屑：`根目录 › 音声 › 無SE › wav`
 *
 * 设计要点（见与用户的讨论结论）：
 *  * **不做成带外框的按钮排**：祖先级只是 `primary` 色的文字，点击只有默认的无界水波纹，无底色无边框。
 *  * 祖先级点击 = 跳到该级；**当前级点击只给反馈，不切换、不记历史**。
 *  * 允许自然换行、**不折叠、不截断** —— 实测 4277 个目录名里 96.8% 一行放得下，
 *    需要 3 行的只有 0.51%，而那些恰恰是"声优名+完整标题"这种最该看全的名字。
 *  * 分隔符 `›` 与它前面的层级放在**同一个 `Text`** 里（用 `buildAnnotatedString` 分别着色），
 *    避免换行时行尾留下一个孤零零的 `›`。
 *  * 点击跳级时**不调用任何滚动 API**：面包屑之上的内容高度不变，
 *    因此它在屏幕上的位置保持不动，不会让眼睛跟丢（唯一例外是下方列表过短导致的滚动夹回）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PathBreadcrumb(
    path: List<Track>,
    onJump: (List<Track>) -> Unit,
    displayOf: (Track) -> String = { it.title ?: "" }
) {
    // 直接构造（不 remember）：路径只有几级、每级一个 Pair，开销可忽略；
    // 若用 remember(path) 则每次重组都要对 Track 做深度相等比较，反而更贵。
    val crumbs: List<Pair<String, List<Track>>> =
        listOf<Pair<String, List<Track>>>("根目录" to emptyList()) +
            path.mapIndexed { i, t ->
                displayOf(t).ifBlank { "未命名" } to path.take(i + 1)
            }
    val sepColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        crumbs.forEachIndexed { i, (label, target) ->
            val isLast = i == crumbs.lastIndex
            if (isLast) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        // 先 clickable 再 padding：让 padding 也计入可点区域（触摸目标更大）
                        // 当前级：仅点击反馈，不切换目录、不产生历史
                        .clickable { }
                        .padding(vertical = 4.dp)
                )
            } else {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append(label) }
                        withStyle(SpanStyle(color = sepColor)) { append(" ›") }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .clickable { onJump(target) }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}
