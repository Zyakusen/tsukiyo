package io.github.zyakusen.tsukiyo.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zyakusen.tsukiyo.data.model.Track
import io.github.zyakusen.tsukiyo.util.SubtitleMatch

/**
 * 手动为当前音频指定字幕。
 *
 * 结构：**可点击的面包屑**（当前所在目录）+ 该目录下的全部内容，
 * 其中**只有字幕类型的文件可点**（音频/图片/PDF 灰着不可点），文件夹可点进入。
 * 默认打开的是**当前音频所在的那一级目录**。
 *
 * @param nodes 作品的音轨树
 * @param audioTitle 当前音频标题（用于定位所在目录、以及"自动匹配"的标记）
 * @param audioHash 当前音频的 hash（优先用它定位，标题可能重名）
 * @param autoSubtitleTitle 自动匹配到的字幕文件名（用于打「自动」标记）
 * @param onPick 选中某个字幕文件
 * @param onClearOverride 恢复自动匹配
 */
@Composable
fun SubtitlePickerDialog(
    nodes: List<Track>,
    audioTitle: String,
    audioHash: String?,
    autoSubtitleTitle: String?,
    onPick: (Track) -> Unit,
    onClearOverride: () -> Unit,
    onDismiss: () -> Unit
) {
    // 音频所在目录（默认打开这里）
    val initialPath = remember(nodes, audioHash, audioTitle) {
        findAudioPath(nodes, audioHash, audioTitle)
    }
    var path by remember(initialPath) { mutableStateOf(initialPath) }

    fun childrenOf(p: List<Track>): List<Track> =
        if (p.isEmpty()) nodes else (p.last().children ?: emptyList())

    val current = childrenOf(path)
    val folders = current.filter { it.type == "folder" }
    val subtitles = current.filter { it.type == "text" && SubtitleMatch.isSubtitle(it.title ?: "") }
    val others = current.filter { it.type != "folder" && !(it.type == "text" && SubtitleMatch.isSubtitle(it.title ?: "")) }
    val autoTitle = autoSubtitleTitle

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择字幕", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                // 面包屑：根 › … › 当前目录，每一级可点
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BreadcrumbSegment("根", active = path.isEmpty()) { path = emptyList() }
                    path.forEachIndexed { i, seg ->
                        Text(" › ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BreadcrumbSegment(
                            seg.title ?: "",
                            active = i == path.lastIndex
                        ) { path = path.take(i + 1) }
                    }
                }
                MiddleEllipsisText(
                    text = "音频：$audioTitle",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                )

                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(folders, key = { "f_" + (it.title ?: "") + folders.indexOf(it) }) { f ->
                        PickerRow(
                            label = f.title ?: "",
                            icon = { Icon(Icons.Filled.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) },
                            enabled = true
                        ) { path = path + f }
                    }
                    items(subtitles, key = { "s_" + (it.title ?: "") + it.hash }) { s ->
                        val title = s.title ?: ""
                        PickerRow(
                            label = if (title == autoTitle) "$title（自动）" else title,
                            icon = {
                                Icon(
                                    Icons.Filled.Subtitles, null,
                                    tint = if (title == autoTitle) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            enabled = true
                        ) { onPick(s) }
                    }
                    items(others, key = { "o_" + (it.title ?: "") + it.hash }) { o ->
                        // 非字幕文件：不显示类型、也不给箭头，只是灰着不可点
                        PickerRow(
                            label = o.title ?: "",
                            icon = null,
                            enabled = false
                        ) {}
                    }
                    if (folders.isEmpty() && subtitles.isEmpty() && others.isEmpty()) {
                        item { Text("（此目录为空）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp)) }
                    }
                    if (subtitles.isEmpty() && (folders.isNotEmpty() || others.isNotEmpty())) {
                        item { Text("此目录没有字幕文件", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp)) }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (autoTitle != null) {
                    TextButton(onClick = onClearOverride) { Text("自动匹配") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
private fun BreadcrumbSegment(text: String, active: Boolean, onClick: () -> Unit) {
    // 与列表一致的中部省略（首 60% / 尾 40%），避免长目录名把面包屑撑爆
    MiddleEllipsisText(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .widthIn(max = 120.dp)
            .clickable(enabled = !active, onClick = onClick)
            .padding(vertical = 2.dp)
    )
}

@Composable
private fun PickerRow(
    label: String,
    icon: (@Composable () -> Unit)?,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                icon()
                Spacer(Modifier.width(8.dp))
            }
            MiddleEllipsisText(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.weight(1f)
            )
            if (enabled) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** 找到音频所在的目录路径（优先按 hash，其次按标题）；找不到就返回空表（= 作品根）。 */
private fun findAudioPath(nodes: List<Track>, hash: String?, title: String): List<Track> {
    var found: List<Track>? = null

    fun walk(list: List<Track>, path: List<Track>) {
        if (found != null) return
        for (t in list) {
            if (t.type == "audio") {
                val hit = if (!hash.isNullOrBlank()) t.hash == hash else (t.title ?: "") == title
                if (hit) {
                    found = path
                    return
                }
            }
            if (t.type == "folder") {
                walk(t.children ?: emptyList(), path + t)
                if (found != null) return
            }
        }
    }
    walk(nodes, emptyList())
    return found ?: emptyList()
}
