package io.github.zyakusen.tsukiyo.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.model.Track
import io.github.zyakusen.tsukiyo.player.PlayerManager
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.SubtitlePickerDialog
import io.github.zyakusen.tsukiyo.util.SubtitleMatch
import kotlinx.coroutines.launch
import io.github.zyakusen.tsukiyo.ui.components.CoverImage
import io.github.zyakusen.tsukiyo.ui.navigation.Routes
import io.github.zyakusen.tsukiyo.util.formatMs
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(navController: NavHostController) {
    val context = LocalContext.current
    val container = LocalContainer.current
    val settings by container.settingsStore.state.collectAsState()
    val state by PlayerManager.uiState.collectAsState()
    val track = state.currentTrack

    var dragPosition by remember { mutableStateOf<Float?>(null) }
    var showSleepDialog by remember { mutableStateOf(false) }
    val sleepRemainingMs by PlayerManager.sleepRemainingMs.collectAsState()
    val scope = rememberCoroutineScope()

    // 手动指定字幕：长按字幕按钮 → 拉取作品音轨树 → 弹窗里挑（默认停在音频同级目录）
    var pickerNodes by remember { mutableStateOf<List<Track>?>(null) }

    if (track == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无播放内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Text(
                track.workTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE)
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { navController.navigate(Routes.work(track.workId)) }) {
                Icon(Icons.AutoMirrored.Filled.LibraryBooks, "打开作品详情")
            }
            IconButton(onClick = { showSleepDialog = true }) {
                Icon(
                    Icons.Filled.Bedtime,
                    if (sleepRemainingMs != null) "定时：剩余 ${formatMs(sleepRemainingMs ?: 0L)}" else "定时停止",
                    tint = if (sleepRemainingMs != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { PlayerManager.setQuality(context, if (state.quality == "low") "high" else "low") }) {
                Text(
                    if (state.quality == "high") "高音质" else "流畅",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.quality == "high") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 32.dp)
        ) {
            val naturalHeight = maxWidth * 3f / 4f
            val coverWidth = if (maxHeight < naturalHeight) maxHeight * 4f / 3f else maxWidth
            CoverImage(
                track.coverUrl,
                Modifier.align(Alignment.Center).width(coverWidth).aspectRatio(4f / 3f),
                contentScale = ContentScale.Fit
            )
            if (state.subtitleEnabled && !state.currentSubtitle.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Text(
                        state.currentSubtitle ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        // 不限制行数：字幕块底边贴着下面音频名，行数变多就往**上**长（可以盖住封面），
                        // 封面本身位置不变（始终在功能按钮与音频名的中点）。
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(
                track.title,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
            )
            val position = dragPosition?.toLong() ?: state.positionMs
            Slider(
                value = position.toFloat().coerceIn(0f, state.durationMs.toFloat().coerceAtLeast(1f)),
                onValueChange = { dragPosition = it },
                valueRange = 0f..state.durationMs.toFloat().coerceAtLeast(1f),
                onValueChangeFinished = {
                    dragPosition?.let { PlayerManager.seekTo(context, it.toLong()) }
                    dragPosition = null
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatMs(position), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(formatMs(state.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { PlayerManager.previous(context) }) { Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(34.dp)) }
                IconButton(onClick = { PlayerManager.seekBy(context, -settings.rewindSeekSeconds * 1000L) }) { Icon(Icons.Filled.FastRewind, "后退 ${settings.rewindSeekSeconds} 秒", Modifier.size(30.dp)) }
                IconButton(onClick = { PlayerManager.togglePlay(context) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.isPlaying) "暂停" else "播放", Modifier.size(56.dp))
                }
                IconButton(onClick = { PlayerManager.seekBy(context, settings.forwardSeekSeconds * 1000L) }) { Icon(Icons.Filled.FastForward, "前进 ${settings.forwardSeekSeconds} 秒", Modifier.size(30.dp)) }
                IconButton(onClick = { PlayerManager.next(context) }) { Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(34.dp)) }
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 点按 = 开关字幕；长按 = 手动指定字幕（默认当前音频同级目录）
                Box(
                    Modifier
                        .size(48.dp)
                        .pointerInput(track.id) {
                            detectTapGestures(
                                onTap = { PlayerManager.toggleSubtitle() },
                                onLongPress = {
                                    scope.launch {
                                        val nodes = runCatching {
                                            container.repository.getTracks(track.workId)
                                        }.getOrNull()
                                        if (nodes.isNullOrEmpty()) {
                                            Toast.makeText(context, "读取目录失败", Toast.LENGTH_SHORT).show()
                                        } else {
                                            pickerNodes = nodes
                                        }
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (state.subtitleEnabled) Icons.Filled.Subtitles else Icons.Filled.SubtitlesOff,
                        "字幕（长按可指定）",
                        tint = if (state.subtitleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.VolumeDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = state.volume,
                    onValueChange = { PlayerManager.setVolume(it) },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Icon(Icons.Filled.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text(
                "队列 ${state.currentIndex + 1}/${state.queueSize} · ${if (state.quality == "high") "高音质" else "流畅"}${if (state.subtitleLines.isNotEmpty()) " · 字幕" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            remainingMs = sleepRemainingMs,
            onDismiss = { showSleepDialog = false },
            onSetMinutes = { m ->
                PlayerManager.setSleepTimer(context, m)
                showSleepDialog = false
                Toast.makeText(context, "将在 $m 分钟后停止播放", Toast.LENGTH_SHORT).show()
            },
            onCancel = {
                PlayerManager.cancelSleepTimer()
                showSleepDialog = false
                Toast.makeText(context, "已取消定时", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // 手动指定字幕：默认停在当前音频所在目录；只列字幕可点
    pickerNodes?.let { nodes ->
        val allSubtitleTitles = remember(nodes) {
            val out = mutableListOf<String>()
            fun collect(list: List<Track>) {
                for (t in list) {
                    if (t.type == "text") t.title?.let { out += it }
                    if (t.type == "folder") collect(t.children ?: emptyList())
                }
            }
            collect(nodes)
            out
        }
        SubtitlePickerDialog(
            nodes = nodes,
            audioTitle = track.title,
            audioHash = track.id,
            autoSubtitleTitle = SubtitleMatch.best(track.title, allSubtitleTitles),
            onPick = { node ->
                val url = node.mediaStreamUrl
                if (url.isNullOrBlank()) {
                    Toast.makeText(context, "该字幕没有可用的地址", Toast.LENGTH_SHORT).show()
                } else {
                    // 这份字幕如果之前在详情页翻译过，直接把译文交给播放器（否则只会读原始日文）
                    val translated = container.subtitleTranslations[url]
                    PlayerManager.setSubtitleOverride(url, translated)
                    val suffix = if (translated != null) "（译文）" else ""
                    Toast.makeText(context, "已切换字幕$suffix：${node.title}", Toast.LENGTH_SHORT).show()
                }
                pickerNodes = null
            },
            onClearOverride = {
                PlayerManager.setSubtitleOverride(null, null)
                Toast.makeText(context, "已恢复自动匹配", Toast.LENGTH_SHORT).show()
                pickerNodes = null
            },
            onDismiss = { pickerNodes = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SleepTimerDialog(
    remainingMs: Long?,
    onDismiss: () -> Unit,
    onSetMinutes: (Int) -> Unit,
    onCancel: () -> Unit
) {
    var customText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("定时停止") },
        text = {
            Column {
                if (remainingMs != null) {
                    Text("剩余 ${formatMs(remainingMs)}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 15, 20, 30, 45, 60).forEach { m ->
                        SelectableChip("$m 分钟", false) { onSetMinutes(m) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    customText,
                    { customText = it },
                    label = { Text("自定义分钟（上限 180）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        val m = customText.toIntOrNull()
                        if (m == null || m <= 0) { return@TextButton }
                        if (m > 180) { customText = "180" }
                        onSetMinutes(m.coerceIn(1, 180))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("自定义时长") }
                if (remainingMs != null) {
                    TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                        Text("取消定时", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
