package io.github.zyakusen.tsukiyo.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.model.Playlist
import io.github.zyakusen.tsukiyo.data.model.Work
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.CenteredLoading
import io.github.zyakusen.tsukiyo.ui.components.CoverImage
import io.github.zyakusen.tsukiyo.ui.components.EmptyState
import io.github.zyakusen.tsukiyo.ui.components.PagedGrid
import io.github.zyakusen.tsukiyo.ui.components.TopBar
import io.github.zyakusen.tsukiyo.ui.components.WorkCard
import io.github.zyakusen.tsukiyo.ui.navigation.Routes
import io.github.zyakusen.tsukiyo.util.PagingState
import io.github.zyakusen.tsukiyo.util.displayPlaylistName
import io.github.zyakusen.tsukiyo.util.isSystemPlaylist
import io.github.zyakusen.tsukiyo.util.parsePlaylistId
import io.github.zyakusen.tsukiyo.util.privacyLabel
import io.github.zyakusen.tsukiyo.util.privacyOptions
import io.github.zyakusen.tsukiyo.util.progressLabel
import io.github.zyakusen.tsukiyo.util.progressOptions
import kotlinx.coroutines.launch

private fun favoriteBadge(work: Work): String? {
    val p = work.progress?.let { progressLabel(it) }
    val r = work.userRating?.takeIf { it > 0.0 }?.let {
        if (it % 1.0 == 0.0) "★${it.toInt()}" else "★$it"
    }
    return listOfNotNull(p, r).joinToString(" · ").ifBlank { null }
}

/** 收藏页「评价」分类的哨兵值（非真实 API 过滤值，客户端按 userRating 过滤）。 */
private const val RATED_FILTER = "rated"

/**
 * 收藏页分页状态 ViewModel：归属当前导航栈条目，进作品详情再返回时保留全部已加载页，
 * 避免重建空列表导致 [PagedGrid] 卸载并回顶。
 */
private class FavoritesViewModel(private val container: io.github.zyakusen.tsukiyo.data.AppContainer) : ViewModel() {
    private var lastKey: Triple<String?, Boolean, Boolean>? = null
    var paging by mutableStateOf(PagingState<Work> { emptyList<Work>() to 0 })
        private set

    fun ensureLoaded(filter: String?, isRealUser: Boolean, subtitlesOnly: Boolean) {
        val key = Triple(filter, isRealUser, subtitlesOnly)
        if (key == lastKey) return
        lastKey = key
        val state = PagingState<Work> { page ->
            if (!isRealUser) {
                emptyList<Work>() to 0
            } else if (filter == RATED_FILTER) {
                val resp = container.repository.getReviews(
                    order = "updated_at", sort = "desc", page = page, pageSize = 50, filter = null
                )
                val works = resp.works ?: emptyList()
                works.forEach { w -> w.id?.let { id -> container.reviewStore.saveAll(id, w.userRating?.takeIf { it > 0.0 }, w.reviewText, w.progress) } }
                (works.filter { (it.userRating ?: 0.0) > 0.0 || !it.reviewText.isNullOrBlank() }) to Int.MAX_VALUE
            } else {
                val resp = container.repository.getReviews(
                    order = "updated_at", sort = "desc", page = page, pageSize = 20, filter = filter
                )
                val works = resp.works ?: emptyList()
                works.forEach { w -> w.id?.let { id -> container.reviewStore.saveAll(id, w.userRating?.takeIf { it > 0.0 }, w.reviewText, w.progress) } }
                works to (resp.pagination?.totalCount ?: Int.MAX_VALUE)
            }
        }
        paging = state
        if (isRealUser) {
            viewModelScope.launch { state.refresh() }
        }
    }
}

@Composable
fun FavoritesScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val auth by container.authManager.state.collectAsState()
    val settings by container.settingsStore.state.collectAsState()
    val vm: FavoritesViewModel = viewModel { FavoritesViewModel(container) }

    /**
     * 当前分类。用 [rememberSaveable] 而不是 remember 是要这个语义：
     *  * 进作品详情、再从详情里点推荐作品 / 切换语言版本（都是 **navigate 压栈**）——
     *    收藏页条目还在返回栈里，返回时分类被恢复，**连续多层跳转再一层层回来也一样保持**；
     *  * 详情页点标签跳搜索页走的是 `navigateToSearch()`（popBackStack 到搜索页），
     *    收藏页条目被**弹出**、保存的状态一并销毁，下次进来自然回到「全部」。
     * 空串表示「全部」（progressOptions 的取值里没有空串，不会撞车）。
     */
    var filterName by rememberSaveable { mutableStateOf("") }
    val filter: String? = filterName.ifBlank { null }
    val scope = rememberCoroutineScope()

    LaunchedEffect(filter, auth.isRealUser, settings.subtitlesOnly) {
        vm.ensureLoaded(filter, auth.isRealUser, settings.subtitlesOnly)
    }
    val paging = vm.paging
    val gridState = rememberSaveable(filterName, saver = LazyGridState.Saver) { LazyGridState() }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            "我的收藏",
            actions = {
                IconButton(onClick = { scope.launch { paging.refresh() } }) {
                    Icon(Icons.Filled.Refresh, "刷新")
                }
            }
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { SelectableChip("全部", filter == null) { filterName = "" } }
            item { SelectableChip("评价", filter == RATED_FILTER) { filterName = RATED_FILTER } }
            items(progressOptions) { p ->
                SelectableChip(p.label, filter == p.value) { filterName = p.value }
            }
        }

        when {
            !auth.isRealUser -> EmptyState("请先登录以查看")
            paging.items.isEmpty() && !paging.refreshing -> EmptyState("暂无收藏，去标记进度或评分吧")
            else -> PagedGrid(state = paging, gridState = gridState, key = { it.id ?: 0L }) { work ->
                // 收藏页：不显示平均评分与下载数（角标里的"进度 + 我自己的评分"保留）
                WorkCard(
                    work,
                    blurNsfw = !settings.showNsfw,
                    badge = favoriteBadge(work),
                    showRating = false,
                    showDownload = false
                ) {
                    work.id?.let { navController.navigate(Routes.work(it)) }
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val auth by container.authManager.state.collectAsState()

    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    var importing by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            runCatching { container.repository.getPlaylists(pageSize = 100).playlists ?: emptyList() }
                .onSuccess { playlists = it }
        }
    }

    fun copyLink(pl: Playlist) {
        val id = pl.id ?: return
        val url = "https://www.asmr.one/playlist?id=$id"
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("playlist", url))
        Toast.makeText(context, "已复制链接", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(auth.isRealUser) {
        if (auth.isRealUser) {
            loading = true
            runCatching { container.repository.getPlaylists(pageSize = 100).playlists ?: emptyList() }
                .onSuccess { playlists = it }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            "播放列表",
            actions = {
                IconButton(onClick = { refresh() }) {
                    Icon(Icons.Filled.Refresh, "刷新")
                }
                TextButton(onClick = {
                    if (auth.isRealUser) importing = true else Toast.makeText(context, "请登录后导入", Toast.LENGTH_SHORT).show()
                }) { Text("导入") }
                TextButton(onClick = {
                    if (auth.isRealUser) creating = true else Toast.makeText(context, "请登录后创建", Toast.LENGTH_SHORT).show()
                }) { Text("新建") }
            }
        )
        when {
            !auth.isRealUser -> EmptyState("请先登录以查看")
            // 正在加载时页面正中显示加载圈（原来是空白）
            loading -> CenteredLoading()
            playlists.isEmpty() -> EmptyState("暂无播放列表")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(playlists, key = { it.id ?: "" }) { pl ->
                    val system = isSystemPlaylist(pl.name)
                    Row(
                        Modifier.fillMaxWidth().clickable { pl.id?.let { navController.navigate(Routes.playlist(it)) } }.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverImage(pl.mainCoverUrl, Modifier.size(56.dp), blur = false)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(displayPlaylistName(pl.name), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${pl.worksCount ?: 0} 个作品 · ${privacyLabel(pl.privacy)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { editing = pl }) { Icon(Icons.Filled.Edit, "编辑") }
                        if ((pl.privacy ?: 0) != 0) {
                            IconButton(onClick = { copyLink(pl) }) { Icon(Icons.Filled.Link, "复制链接") }
                        }
                        if (!system) {
                            IconButton(onClick = { deleting = pl }) { Icon(Icons.Filled.Delete, "删除") }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        PlaylistEditDialog(
            container = container,
            context = context,
            playlistId = null,
            initialName = "",
            initialDesc = "",
            initialPrivacy = 0,
            nameLocked = false,
            onDone = { creating = false; refresh() }
        )
    }
    editing?.let { pl ->
        PlaylistEditDialog(
            container = container,
            context = context,
            playlistId = pl.id,
            initialName = pl.name ?: "",
            initialDesc = pl.description ?: "",
            initialPrivacy = pl.privacy ?: 0,
            nameLocked = isSystemPlaylist(pl.name),
            onDone = { editing = null; refresh() }
        )
    }
    deleting?.let { pl ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除播放列表") },
            text = { Text("确定要删除「${displayPlaylistName(pl.name)}」吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        runCatching { container.repository.deletePlaylist(pl.id!!) }
                            .onSuccess {
                                container.markLocalRecommendDirty()
                                Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                                refresh()
                            }
                            .onFailure { Toast.makeText(context, "删除失败：${it.message}", Toast.LENGTH_SHORT).show() }
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }
        )
    }

    if (importing) {
        ImportPlaylistDialog(
            container = container,
            context = context,
            onDismiss = { importing = false },
            onDone = { importing = false; refresh() }
        )
    }
}

@Composable
private fun ImportPlaylistDialog(
    container: io.github.zyakusen.tsukiyo.data.AppContainer,
    context: android.content.Context,
    onDismiss: () -> Unit,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入播放列表") },
        text = {
            Column {
                Text("粘贴播放列表链接（或 id）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    url, { url = it },
                    label = { Text("https://www.asmr.one/playlist?id=…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val id = parsePlaylistId(url)
                    if (id == null) {
                        Toast.makeText(context, "无法识别的链接或 id", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    scope.launch {
                        busy = true
                        runCatching { container.repository.importPlaylist(id) }
                            .onSuccess {
                                container.markLocalRecommendDirty()
                                Toast.makeText(context, "已导入", Toast.LENGTH_SHORT).show()
                                onDone()
                            }
                            .onFailure { Toast.makeText(context, "导入失败：${it.message}", Toast.LENGTH_SHORT).show() }
                        busy = false
                    }
                },
                enabled = !busy
            ) { Text(if (busy) "导入中…" else "导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun PlaylistEditDialog(
    container: io.github.zyakusen.tsukiyo.data.AppContainer,
    context: android.content.Context,
    playlistId: String?,
    initialName: String,
    initialDesc: String,
    initialPrivacy: Int,
    nameLocked: Boolean,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initialName) }
    var desc by remember { mutableStateOf(initialDesc) }
    var privacy by remember { mutableStateOf(initialPrivacy) }
    var importText by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (playlistId == null) "新建播放列表" else "编辑播放列表") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, enabled = !nameLocked, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(desc, { desc = it }, label = { Text("描述") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("可见性", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    privacyOptions.forEach { p ->
                        SelectableChip(p.label, privacy == p.value) { privacy = p.value }
                    }
                }
                if (playlistId != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("导入作品", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        importText, { importText = it },
                        label = { Text("输入包含 RJ 号的文字，如 RJ01650240") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    TextButton(
                        onClick = {
                            if (importText.isBlank()) return@TextButton
                            scope.launch {
                                importing = true
                                runCatching { container.repository.resolveWorkIdsByRjText(importText) }
                                    .onSuccess { ids ->
                                        if (ids.isEmpty()) {
                                            Toast.makeText(context, "未识别到作品", Toast.LENGTH_SHORT).show()
                                        } else {
                                            runCatching { container.repository.addWorksToPlaylist(playlistId!!, ids) }
                                                .onSuccess {
                                                    container.markLocalRecommendDirty()
                                                    Toast.makeText(context, "已导入 ${ids.size} 个作品", Toast.LENGTH_SHORT).show()
                                                }
                                                .onFailure { Toast.makeText(context, "导入失败：${it.message}", Toast.LENGTH_SHORT).show() }
                                        }
                                    }
                                importing = false
                            }
                        },
                        enabled = !importing
                    ) { Text(if (importing) "导入中…" else "导入") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isBlank() && !nameLocked) {
                        Toast.makeText(context, "请输入名称", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    scope.launch {
                        saving = true
                        val result = if (playlistId == null) {
                            runCatching { container.repository.createPlaylist(name, privacy, desc) }
                        } else {
                            runCatching { container.repository.editPlaylist(playlistId, name, privacy, desc) }
                        }
                        saving = false
                        result.onSuccess {
                            Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                            onDone()
                        }.onFailure { Toast.makeText(context, "保存失败：${it.message}", Toast.LENGTH_SHORT).show() }
                    }
                },
                enabled = !saving
            ) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("取消") } }
    )
}

@Composable
fun PlaylistWorksScreen(playlistId: String, navController: NavHostController) {
    val container = LocalContainer.current
    var name by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(playlistId) {
        runCatching { name = displayPlaylistName(container.repository.getPlaylistMetadata(playlistId).name) }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(name ?: "播放列表", onBack = { navController.popBackStack() })
        PlaylistWorksGrid(playlistId, navController)
    }
}

/** 播放列表作品页分页状态 ViewModel：进详情再返回时保留已加载页与滚动位置。 */
private class PlaylistWorksViewModel(private val container: io.github.zyakusen.tsukiyo.data.AppContainer) : ViewModel() {
    private var lastKey: Pair<String, Boolean>? = null
    var paging by mutableStateOf(PagingState<Work> { emptyList<Work>() to 0 })
        private set

    fun ensureLoaded(playlistId: String, subtitlesOnly: Boolean) {
        val key = playlistId to subtitlesOnly
        if (key == lastKey) return
        lastKey = key
        val state = PagingState<Work> { page ->
            val resp = container.repository.getPlaylistWorks(playlistId, page, 20)
            (resp.works ?: emptyList()) to (resp.pagination?.totalCount ?: Int.MAX_VALUE)
        }
        paging = state
        viewModelScope.launch { state.refresh() }
    }
}

@Composable
private fun PlaylistWorksGrid(playlistId: String, navController: NavHostController) {
    val container = LocalContainer.current
    val settings by container.settingsStore.state.collectAsState()
    val vm: PlaylistWorksViewModel = viewModel { PlaylistWorksViewModel(container) }
    LaunchedEffect(playlistId, settings.subtitlesOnly) {
        vm.ensureLoaded(playlistId, settings.subtitlesOnly)
    }
    val paging = vm.paging

    if (paging.items.isEmpty() && !paging.refreshing) {
        EmptyState("暂无内容")
    }
    PagedGrid(state = paging, key = { it.id ?: 0L }) { work ->
        WorkCard(work, blurNsfw = !settings.showNsfw) { work.id?.let { navController.navigate(Routes.work(it)) } }
    }
}
