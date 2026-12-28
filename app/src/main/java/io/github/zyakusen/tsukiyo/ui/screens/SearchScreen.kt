package io.github.zyakusen.tsukiyo.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.SearchViewModel
import io.github.zyakusen.tsukiyo.ui.components.CenteredLoading
import io.github.zyakusen.tsukiyo.ui.components.EmptyState
import io.github.zyakusen.tsukiyo.ui.components.ErrorState
import io.github.zyakusen.tsukiyo.ui.components.FilterPickerDialog
import io.github.zyakusen.tsukiyo.ui.components.PageJumpDialog
import io.github.zyakusen.tsukiyo.ui.components.PaginationBar
import io.github.zyakusen.tsukiyo.ui.components.TopBar
import io.github.zyakusen.tsukiyo.ui.components.WorkCard
import io.github.zyakusen.tsukiyo.ui.navigation.Routes
import io.github.zyakusen.tsukiyo.util.FilterType
import io.github.zyakusen.tsukiyo.util.ImageRefresh
import io.github.zyakusen.tsukiyo.util.SearchFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val settings by container.settingsStore.state.collectAsState()
    val activity = LocalContext.current as? ComponentActivity
    val vm: SearchViewModel = if (activity != null) {
        viewModel(viewModelStoreOwner = activity) { SearchViewModel(container) }
    } else {
        viewModel { SearchViewModel(container) }
    }

    var showPicker by remember { mutableStateOf<FilterType?>(null) }
    var showPageDialog by remember { mutableStateOf(false) }
    // 筛选区收起状态（rememberSaveable：进出详情页后保持）
    var filtersCollapsed by rememberSaveable { mutableStateOf(false) }
    // 长按筛选 chip → 询问是否收藏（只对标签/社团/声优有效）
    var favoriteTarget by remember { mutableStateOf<SearchFilter?>(null) }
    val favorites by container.tagFavorites.state.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        vm.applyPendingPreset()
    }

    LaunchedEffect(settings.subtitlesOnly) {
        if (vm.appliedSubtitlesOnly != settings.subtitlesOnly) {
            val shouldReload = vm.appliedSubtitlesOnly != null && vm.query.isNotBlank()
            vm.appliedSubtitlesOnly = settings.subtitlesOnly
            if (shouldReload) vm.refresh()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            title = "搜索",
            actions = {
                IconButton(onClick = {
                    vm.refreshCurrentPage()
                    ImageRefresh.bump()
                }) {
                    Icon(Icons.Filled.Refresh, "刷新")
                }
                // 标签收藏入口（放在刷新按钮右边）
                IconButton(onClick = { navController.navigate(Routes.TAG_FAVORITES) }) {
                    Icon(Icons.Filled.Star, "标签收藏")
                }
            }
        )

        // 收起/展开上方的搜索与筛选区（收起后只留排序栏，方便滑动浏览结果）
        if (!filtersCollapsed) {
            OutlinedTextField(
                value = vm.keyword,
                onValueChange = { vm.updateKeyword(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                placeholder = { Text("搜索作品、标签、社团、声优…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (vm.keyword.isNotEmpty()) {
                        IconButton(onClick = { vm.clearSearch() }) { Icon(Icons.Filled.Close, "清除") }
                    }
                },
                // 回车即搜索：键盘右下角变成「搜索」键，按下就提交并收起键盘
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    vm.commitSearch()
                    keyboard?.hide()
                }),
                singleLine = true,
                shape = MaterialTheme.shapes.large
            )

            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    vm.commitSearch()
                    keyboard?.hide()
                }) { Text("搜索") }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    item { FilterAddChip("标签") { showPicker = FilterType.TAG } }
                    item { FilterAddChip("社团") { showPicker = FilterType.CIRCLE } }
                    item { FilterAddChip("声优") { showPicker = FilterType.VA } }
                    item { FilterAddChip("时长") { showPicker = FilterType.DURATION } }
                    item { FilterAddChip("评分") { showPicker = FilterType.RATE } }
                    item { FilterAddChip("价格") { showPicker = FilterType.PRICE } }
                    item { FilterAddChip("销量") { showPicker = FilterType.SELL } }
                    item { FilterAddChip("年龄") { showPicker = FilterType.AGE } }
                    item { FilterAddChip("语言") { showPicker = FilterType.LANG } }
                    item {
                        SelectableChip(
                            label = "仅带字幕",
                            selected = settings.subtitlesOnly,
                            onClick = { container.settingsStore.subtitlesOnly = !settings.subtitlesOnly }
                        )
                    }
                }
            }

            if (vm.filters.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(vm.filters.toList(), key = { it.raw }) { f ->
                        FilterChip(
                            filter = f,
                            onToggle = { vm.toggleFilter(f) },
                            onRemove = { vm.removeFilter(f) },
                            onLongClick = if (container.tagFavorites.canFavorite(f.type)) {
                                { favoriteTarget = f }
                            } else null
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 0.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(sortOptions) { option ->
                    SelectableChip(
                        label = option.label,
                        selected = vm.sortKey == option.key && option.key != "betterRandom",
                        onClick = { vm.setSort(option.key) }
                    )
                }
            }
            IconButton(onClick = { vm.toggleSortAsc() }) {
                Icon(
                    Icons.Filled.SwapVert, "排序方向",
                    tint = if (vm.sortAsc) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 收起 / 展开：收起搜索框、筛选按钮与已选筛选，只留这一栏
            IconButton(onClick = { filtersCollapsed = !filtersCollapsed }) {
                Icon(
                    if (filtersCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                    if (filtersCollapsed) "展开筛选" else "收起筛选"
                )
            }
        }

        // 从作品详情页返回时保留列表滚动位置；仅在翻页或重新搜索时滚回顶部
        val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
        var lastScrollVersion by rememberSaveable { mutableIntStateOf(vm.scrollResetVersion) }
        LaunchedEffect(vm.scrollResetVersion) {
            if (vm.scrollResetVersion != lastScrollVersion) {
                lastScrollVersion = vm.scrollResetVersion
                gridState.scrollToItem(0)
            }
        }

        when {
            vm.query.isBlank() -> {
                EmptyState("输入关键词或添加筛选条件开始搜索")
            }

            vm.loading && vm.items.isEmpty() -> {
                CenteredLoading(Modifier.weight(1f))
            }

            !vm.loading && vm.error == null && vm.items.isEmpty() -> {
                if (settings.subtitlesOnly) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("没有找到匹配的作品", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "当前已开启「仅显示带字幕作品」，部分社团或作品可能因暂无字幕被过滤",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { container.settingsStore.subtitlesOnly = false }) {
                            Text("包含无字幕作品")
                        }
                    }
                } else {
                    EmptyState("没有找到匹配的作品")
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = gridState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    itemsIndexed(vm.items, key = { _, w -> w.id ?: 0L }) { _, work ->
                        WorkCard(work, blurNsfw = !settings.showNsfw) {
                            work.id?.let { navController.navigate(Routes.work(it)) }
                        }
                    }

                    vm.error?.let { err ->
                        item(key = "search-error", span = { GridItemSpan(2) }) {
                            ErrorState("第 ${vm.failedPage ?: vm.currentPage} 页加载失败：$err") { vm.retry() }
                        }
                    }

                    if (vm.items.isNotEmpty() && vm.totalPages > 1) {
                        item(key = "search-pager", span = { GridItemSpan(2) }) {
                            PaginationBar(
                                currentPage = vm.currentPage,
                                totalPages = vm.totalPages,
                                loading = vm.loading,
                                onPrev = { vm.prevPage() },
                                onNext = { vm.nextPage() },
                                onSelectPage = { showPageDialog = true }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPageDialog) {
        PageJumpDialog(
            current = vm.currentPage,
            total = vm.totalPages,
            onDismiss = { showPageDialog = false },
            onJump = { page ->
                showPageDialog = false
                vm.goToPage(page)
            }
        )
    }

    showPicker?.let { type ->
        FilterPickerDialog(
            type = type,
            onDismiss = { showPicker = null },
            onPick = { filter ->
                vm.addFilter(filter)
                showPicker = null
            },
            container = container
        )
    }

    favoriteTarget?.let { f ->
        val isFav = favorites.contains(f.type, f.name)
        val isTag = f.type == FilterType.TAG
        AlertDialog(
            onDismissRequest = { favoriteTarget = null },
            title = { Text("筛选：${f.label}") },
            text = {
                if (isTag) {
                    Text(
                        if (f.effectiveLowVote) "当前已包含低愿力标签（${f.raw}）"
                        else "当前仅匹配常规标签（${f.raw}）"
                    )
                } else {
                    Text("${if (isFav) "要把" else "把"}「${f.label}」${if (isFav) "移出收藏" else "加入收藏"}吗？")
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { favoriteTarget = null }) { Text("取消") }
                    if (isTag) {
                        TextButton(onClick = {
                            vm.toggleLowVote(f)
                            favoriteTarget = null
                        }) { Text(if (f.effectiveLowVote) "仅常规标签" else "含低愿力") }
                    }
                    TextButton(onClick = {
                        container.tagFavorites.toggle(f.type, f.name)
                        favoriteTarget = null
                    }) { Text(if (isFav) "取消收藏" else "收藏") }
                }
            }
        )
    }
}

@Composable
private fun FilterAddChip(label: String, onClick: () -> Unit) {
    SelectableChip(label = label, selected = false, onClick = onClick)
}

@Composable
private fun FilterChip(
    filter: SearchFilter,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (filter.isExclude) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                filter.display,
                style = MaterialTheme.typography.labelMedium,
                color = if (filter.isExclude) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .pointerInput(onToggle, onLongClick) {
                        detectTapGestures(
                            onTap = { onToggle() },
                            onLongPress = { onLongClick?.invoke() }
                        )
                    }
                    .padding(start = 12.dp, top = 3.dp, bottom = 3.dp)
            )
            Icon(
                Icons.Filled.Close,
                "移除",
                tint = if (filter.isExclude) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .clickable(onClick = onRemove)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .size(14.dp)
            )
        }
    }
}

// FilterPickerDialog / FilterOptionRow 已移到 ui/components/FilterPickerDialog.kt
// （收藏页的「＋」也要用它，且新增了"收藏编辑"模式，所以做成公共组件避免两份实现）。
