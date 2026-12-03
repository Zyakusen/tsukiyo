package io.github.zyakusen.tsukiyo.ui.screens

/** 作品详情页的对话框：评分、进度标记、加入播放列表、文本预览、图片预览。 */

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Scale
import io.github.zyakusen.tsukiyo.data.model.Playlist
import io.github.zyakusen.tsukiyo.util.ProgressOption
import io.github.zyakusen.tsukiyo.util.displayPlaylistName
import io.github.zyakusen.tsukiyo.util.progressOptions
import io.github.zyakusen.tsukiyo.util.saveImageToGallery
import io.github.zyakusen.tsukiyo.util.saveImageFileToGallery
import java.io.File
import kotlinx.coroutines.launch

@Composable
internal fun RatingDialog(current: Double?, currentText: String?, onDismiss: () -> Unit, onSubmit: (Double?, String?) -> Unit) {
    // 有效星级为 1–5 星，未评分用 null（不允许评 0 星，支持只评论不评分）
    var rating by remember { mutableStateOf(current?.takeIf { it > 0.0 }) }
    var text by remember { mutableStateOf(currentText ?: "") }
    val trimmedText = text.trim()
    val canSubmit = rating != null || trimmedText.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("评分 / 评论") },
        text = {
            Column {
                Row {
                    repeat(5) { i ->
                        val starValue = (i + 1).toDouble()
                        val filled = (rating ?: 0.0) >= starValue
                        IconButton(onClick = {
                            // 再次点击当前已选星级可取消评分（回到仅评论）
                            rating = if (rating == starValue) null else starValue
                        }) {
                            Icon(
                                if (filled) Icons.Filled.Star else Icons.Filled.StarBorder,
                                contentDescription = "${i + 1}星",
                                tint = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    if (rating == null) "未评分（可仅填写评论，不支持 0 星）" else "已选 ${rating!!.toInt()} 星（再次点击可取消）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("评论（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit,
                onClick = { onSubmit(rating, trimmedText.ifEmpty { null }) }
            ) { Text("提交") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun ProgressDialog(current: String?, onDismiss: () -> Unit, onPick: (ProgressOption) -> Unit, onUnmark: () -> Unit) {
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
internal fun AddToPlaylistDialog(playlists: List<Playlist>, onDismiss: () -> Unit, onToggle: (Playlist, Boolean) -> Unit) {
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

@Composable
internal fun TextPreviewDialog(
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
internal fun ImagePreviewDialog(model: Any?, onDismiss: () -> Unit) {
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
