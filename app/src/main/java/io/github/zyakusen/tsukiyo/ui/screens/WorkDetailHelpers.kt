package io.github.zyakusen.tsukiyo.ui.screens

/** 作品详情页的纯函数工具：字幕映射、本地字幕查找、PDF 打开、扩展名与相册文件名。 */

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.zyakusen.tsukiyo.data.entity.DownloadItem
import io.github.zyakusen.tsukiyo.data.model.Track
import io.github.zyakusen.tsukiyo.util.PathKey
import io.github.zyakusen.tsukiyo.util.SubtitleMatch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 目录寻址键已迁移到 util/PathKey.kt（可校验、失败返回 null 由调用方回退）。
// 旧的 serializePath / resolvePath（只存标题、缺段静默截断）已删除。

internal fun collectSubtitleMap(nodes: List<Track>): Map<String, String> {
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
internal fun localSubtitleFor(audioTitle: String, folderPath: String, downloads: List<DownloadItem>): String? {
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

internal suspend fun fetchText(url: String?): String = withContext(Dispatchers.IO) {
    if (url.isNullOrBlank()) return@withContext "（无内容）"
    runCatching {
        val req = okhttp3.Request.Builder().url(url).build()
        io.github.zyakusen.tsukiyo.data.api.NetworkModule.downloadClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() ?: "（空内容）" else "（加载失败 ${resp.code}）"
        }
    }.getOrElse { "（加载失败：${it.message}）" }
}

internal fun openPdf(context: android.content.Context, url: String?) {
    if (url.isNullOrBlank()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

internal fun openPdfFile(context: android.content.Context, file: File) {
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
internal fun titleExtension(title: String): String {
    val i = title.lastIndexOf('.')
    return if (i > 0 && i < title.length - 1) title.substring(i + 1).lowercase() else ""
}

/** 保存到相册的文件名：沿用原图扩展名（jpg/png/webp/gif/bmp），识别不出时回退 jpg。 */
internal fun galleryImageFileName(model: Any?): String {
    val raw = when (model) {
        is File -> model.name
        is String -> model.substringBefore('?').substringAfterLast('/')
        else -> ""
    }
    val ext = raw.substringAfterLast('.', "").lowercase()
        .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp") } ?: "jpg"
    return "asmr_${System.currentTimeMillis()}.$ext"
}
