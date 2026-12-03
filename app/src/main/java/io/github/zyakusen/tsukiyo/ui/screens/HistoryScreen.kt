package io.github.zyakusen.tsukiyo.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.entity.HistoryItem
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.CoverImage
import io.github.zyakusen.tsukiyo.ui.components.EmptyState
import io.github.zyakusen.tsukiyo.ui.components.TopBar
import io.github.zyakusen.tsukiyo.ui.navigation.Routes
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 过滤浏览历史：支持空格分隔多关键词同时匹配（大小写不敏感），
 * 匹配范围涵盖标题、社团、声优以及 RJ 号（含标准补零格式如 RJ01409639 与纯数字 ID）。
 */
internal fun filterHistory(items: List<HistoryItem>, query: String): List<HistoryItem> {
    val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return items
    return items.filter { item ->
        val paddedRj = if (item.workId >= 1_000_000L) {
            String.format(Locale.ROOT, "RJ%08d", item.workId)
        } else {
            String.format(Locale.ROOT, "RJ%06d", item.workId)
        }
        val plainRj = "RJ${item.workId}"
        tokens.all { token ->
            item.title.contains(token, ignoreCase = true) ||
                item.circleName.contains(token, ignoreCase = true) ||
                item.vas.contains(token, ignoreCase = true) ||
                paddedRj.contains(token, ignoreCase = true) ||
                plainRj.contains(token, ignoreCase = true)
        }
    }
}

/** 跨详情页跳转保留历史流最新快照，避免返回首帧闪烁空列表导致网格卸载回顶。 */
private class HistoryViewModel(container: io.github.zyakusen.tsukiyo.data.AppContainer) : ViewModel() {
    val history: StateFlow<List<HistoryItem>> = container.historyStore.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun HistoryScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val settings by container.settingsStore.state.collectAsState()
    val vm: HistoryViewModel = viewModel { HistoryViewModel(container) }
    val history by vm.history.collectAsState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }
    // 长按某条历史 → 询问是否只删除这一条
    var deleteTarget by remember { mutableStateOf<HistoryItem?>(null) }

    val filtered = remember(history, searchQuery) {
        filterHistory(history, searchQuery)
    }
    val gridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            "历史",
            onBack = { navController.popBackStack() },
            actions = {
                if (history.isNotEmpty()) {
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Filled.Delete, "清空")
                    }
                }
            }
        )
        if (history.isEmpty()) {
            EmptyState("暂无浏览记录")
        } else {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                placeholder = { Text("搜索历史记录…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "清除")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                singleLine = true,
                shape = MaterialTheme.shapes.large
            )

            if (filtered.isEmpty()) {
                EmptyState("没有找到匹配的历史记录")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = gridState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(filtered, key = { it.workId }) { item ->
                        HistoryCard(
                            item = item,
                            blurNsfw = !settings.showNsfw,
                            onClick = { navController.navigate(Routes.work(item.workId)) },
                            onLongClick = { deleteTarget = item }
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空历史") },
            text = { Text("确定要清空全部历史记录吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    scope.launch { container.historyStore.clear() }
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text("取消") } }
        )
    }

    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这条历史") },
            text = { Text("要把「${item.title}」从浏览历史里删除吗？") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { container.historyStore.delete(item.workId) }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun HistoryCard(
    item: HistoryItem,
    blurNsfw: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            // 用 pointerInput 同时接点击与长按（与 TagChip 同一套写法，避免 combinedClickable 的实验 API）
            .pointerInput(item.workId, onClick, onLongClick) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongClick() }
                )
            }
    ) {
        CoverImage(
            url = item.coverUrl,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            contentDescription = item.title,
            blur = blurNsfw && item.nsfw
        )
        Spacer(Modifier.height(6.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            minLines = 2
        )
        // 与收藏页一致：社团一行、声优一行（历史页不显示评分与下载数）
        if (item.circleName.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                item.circleName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        // 老记录 vas 为空，重新访问该作品后才会补上
        if (item.vas.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                item.vas,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
