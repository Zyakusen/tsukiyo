package io.github.zyakusen.tsukiyo.ui.screens

/** 作品详情页的文件树：文件类型判定、单行文件项与路径面包屑。 */

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.zyakusen.tsukiyo.data.model.Track
import io.github.zyakusen.tsukiyo.util.extension
import io.github.zyakusen.tsukiyo.util.formatDuration
import io.github.zyakusen.tsukiyo.util.formatSize

internal enum class FileKind { AUDIO, TEXT, IMAGE, PDF, OTHER }


internal fun fileKind(title: String): FileKind {
    val t = title.lowercase()
    return when {
        t.endsWith(".lrc") || t.endsWith(".vtt") || t.endsWith(".srt") || t.endsWith(".ass") || t.endsWith(".ssa") || t.endsWith(".txt") -> FileKind.TEXT
        t.endsWith(".jpg") || t.endsWith(".jpeg") || t.endsWith(".png") || t.endsWith(".webp") || t.endsWith(".gif") || t.endsWith(".bmp") -> FileKind.IMAGE
        t.endsWith(".pdf") -> FileKind.PDF
        t.endsWith(".wav") || t.endsWith(".mp3") || t.endsWith(".m4a") || t.endsWith(".aac") || t.endsWith(".flac") || t.endsWith(".ogg") || t.endsWith(".opus") || t.endsWith(".mp4") || t.endsWith(".webm") -> FileKind.AUDIO
        else -> FileKind.OTHER
    }
}

@Composable
internal fun FileRow(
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
internal fun PathBreadcrumb(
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
