package io.github.zyakusen.tsukiyo.util

import io.github.zyakusen.tsukiyo.data.model.Track
import io.github.zyakusen.tsukiyo.data.model.Work
import io.github.zyakusen.tsukiyo.player.LrcLine
import io.github.zyakusen.tsukiyo.player.PlayableTrack

fun Track.toPlayable(work: Work, subtitleUrl: String? = null): PlayableTrack = PlayableTrack(
    id = hash ?: title ?: "track",
    title = title ?: "",
    highUrl = mediaStreamUrl ?: "",
    lowUrl = streamLowQualityUrl,
    workTitle = work.title ?: "",
    workId = work.id ?: 0L,
    workCode = work.sourceId ?: "",
    coverUrl = work.coverUrl,
    durationMs = ((duration ?: 0.0) * 1000).toLong(),
    subtitleUrl = subtitleUrl
)

fun Track.extension(): String {
    val name = title ?: ""
    val ext = name.substringAfterLast('.', "")
    return if (ext.isNotBlank() && ext.length <= 5) ext.uppercase() else ""
}

fun isAudioFile(title: String): Boolean {
    val t = title.lowercase()
    return t.endsWith(".wav") || t.endsWith(".mp3") || t.endsWith(".m4a") || t.endsWith(".aac") ||
        t.endsWith(".flac") || t.endsWith(".ogg") || t.endsWith(".opus") || t.endsWith(".wma") ||
        t.endsWith(".mp4") || t.endsWith(".webm")
}

fun isVideoFile(title: String): Boolean {
    val t = title.lowercase()
    return t.endsWith(".mp4") || t.endsWith(".webm")
}

fun isSubtitleFile(title: String): Boolean {
    val t = title.lowercase()
    return t.endsWith(".lrc") || t.endsWith(".vtt") || t.endsWith(".srt") ||
        t.endsWith(".ass") || t.endsWith(".ssa") || t.endsWith(".txt")
}

fun isImageFile(title: String): Boolean {
    val t = title.lowercase()
    return t.endsWith(".jpg") || t.endsWith(".jpeg") || t.endsWith(".png") ||
        t.endsWith(".webp") || t.endsWith(".gif") || t.endsWith(".bmp")
}

/** 去除媒体/字幕扩展名，得到用于匹配字幕的基础名。 */
fun baseName(title: String): String {
    var name = title.trim()
    val exts = listOf(
        ".wav", ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".opus", ".wma",
        ".lrc", ".vtt", ".srt", ".ass", ".ssa", ".txt", ".pdf", ".mp4", ".webm"
    )
    var changed = true
    while (changed) {
        changed = false
        for (e in exts) {
            if (name.lowercase().endsWith(e)) {
                name = name.dropLast(e.length)
                changed = true
                break
            }
        }
    }
    return name.trim()
}

/**
 * 音频 ↔ 字幕的匹配规则已统一到 [SubtitleMatch]（播放 / 导出 / 手动指定字幕共用一份）。
 * 旧的固定候选名列表已删除：它漏了最常见的「基名 + .vtt」，也认不出 `xxx.ja.lrc`
 * 与 `（SE無し）` 这类括号标记，导致字幕明明就在同一作品里却不显示。
 */

private data class MutableLrcEntry(val timeMs: Long, val text: StringBuilder)

private fun mergeSameTimestamp(entries: List<LrcLine>): List<LrcLine> {
    if (entries.size <= 1) return entries
    val sorted = entries.sortedBy { it.timeMs }
    val merged = ArrayList<LrcLine>(sorted.size)
    for (entry in sorted) {
        val last = merged.lastOrNull()
        if (last != null && last.timeMs == entry.timeMs) {
            val combined = when {
                last.text.isEmpty() -> entry.text
                entry.text.isEmpty() -> last.text
                else -> "${last.text}\n${entry.text}"
            }
            merged[merged.lastIndex] = LrcLine(last.timeMs, combined)
        } else {
            merged.add(entry)
        }
    }
    return merged
}

/** 解析 .lrc 字幕文本（支持 [mm:ss.cc] 与 [hh:mm:ss.cc]，支持同时间戳多行与无时间戳续行）。 */
fun parseLrc(content: String): List<LrcLine> {
    val entries = mutableListOf<MutableLrcEntry>()
    val active = mutableListOf<MutableLrcEntry>()
    val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?::(\d{1,2}))?(?:[.:](\d{1,3}))?]""")
    val metaTag = Regex("""^\[[a-zA-Z#]+:.*]$""")
    for (raw in content.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty()) {
            active.clear()
            continue
        }
        val matches = timeTag.findAll(line).toList()
        if (matches.isEmpty()) {
            if (metaTag.matches(line)) {
                active.clear()
            } else if (active.isNotEmpty()) {
                for (entry in active) {
                    if (entry.text.isNotEmpty()) entry.text.append('\n')
                    entry.text.append(line)
                }
            }
            continue
        }
        active.clear()
        val text = line.substring(line.lastIndexOf(']') + 1).trim()
        for (m in matches) {
            val g1 = m.groupValues[1].toLongOrNull() ?: 0L
            val g2 = m.groupValues[2].toLongOrNull() ?: 0L
            val g3 = m.groupValues[3].takeIf { it.isNotEmpty() }?.toLongOrNull()
            val frac = m.groupValues[4].let { s ->
                if (s.isEmpty()) 0L else (s.padEnd(3, '0').take(3).toLongOrNull() ?: 0L)
            }
            val timeMs = if (g3 != null) {
                g1 * 3_600_000 + g2 * 60_000 + g3 * 1000 + frac
            } else {
                g1 * 60_000 + g2 * 1000 + frac
            }
            val entry = MutableLrcEntry(timeMs, StringBuilder(text))
            entries.add(entry)
            active.add(entry)
        }
    }
    return mergeSameTimestamp(entries.map { LrcLine(it.timeMs, it.text.toString()) })
}

private val VTT_TIME_TAG = Regex("""(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->""")

private fun parseVttStartMs(m: MatchResult): Long {
    val g1 = m.groupValues[1].takeIf { it.isNotEmpty() }?.toLongOrNull()
    val g2 = m.groupValues[2].toLongOrNull() ?: 0L
    val g3 = m.groupValues[3].toLongOrNull() ?: 0L
    val ms = m.groupValues[4].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
    return if (g1 != null) {
        g1 * 3_600_000 + g2 * 60_000 + g3 * 1000 + ms
    } else {
        g2 * 60_000 + g3 * 1000 + ms
    }
}

/** 解析 WebVTT / SRT 字幕文本（兼容多行台词、逗号毫秒与 mm:ss.mmm 短时间戳）。 */
fun parseVtt(content: String): List<LrcLine> {
    val result = mutableListOf<LrcLine>()
    val rawLines = content.removePrefix("\uFEFF").lines()
    var startMs: Long? = null
    val cueLines = mutableListOf<String>()
    var inIgnoredBlock = false

    fun flush() {
        val start = startMs
        if (start != null && cueLines.isNotEmpty()) {
            result.add(LrcLine(start, cueLines.joinToString("\n")))
        }
        startMs = null
        cueLines.clear()
    }

    for (i in rawLines.indices) {
        val line = rawLines[i].trim()
        val m = VTT_TIME_TAG.find(line)
        when {
            m != null -> {
                flush()
                inIgnoredBlock = false
                startMs = parseVttStartMs(m)
            }
            line.isEmpty() -> {
                flush()
                inIgnoredBlock = false
            }
            line.startsWith("NOTE") || line.startsWith("STYLE") || line.startsWith("REGION") -> {
                flush()
                inIgnoredBlock = true
            }
            inIgnoredBlock || line.startsWith("WEBVTT") || line.startsWith("Kind:") || line.startsWith("Language:") -> {
                // 跳过文件头与 NOTE/STYLE/REGION 块
            }
            startMs != null -> {
                // 兼容无空行分隔的 SRT：若当前行为纯数字且下一行是时间戳，则视为下一条的序号
                val nextLine = rawLines.getOrNull(i + 1)?.trim().orEmpty()
                if (line.all { it.isDigit() } && VTT_TIME_TAG.containsMatchIn(nextLine)) {
                    flush()
                } else {
                    cueLines.add(line)
                }
            }
        }
    }
    flush()
    return mergeSameTimestamp(result)
}

/** 根据内容自动识别 LRC / WebVTT 并解析。 */
fun parseSubtitle(content: String): List<LrcLine> {
    val trimmed = content.removePrefix("\uFEFF").trimStart()
    return if (trimmed.startsWith("WEBVTT") || trimmed.contains("-->")) parseVtt(content) else parseLrc(content)
}

/** 将 WebVTT / SRT 文本转换为 LRC 文本（时间戳换算为 [mm:ss.xx]，多行文本合并为一行）。 */
fun vttToLrc(content: String): String {
    val out = StringBuilder()
    var cueStart: Long? = null
    val cueText = StringBuilder()

    fun flush() {
        val start = cueStart ?: return
        if (cueText.isNotBlank()) {
            val cs = start / 10
            val min = cs / 6000
            val sec = (cs % 6000) / 100
            val c = cs % 100
            val text = cueText.toString().trim().replace(Regex("\\s*\n\\s*"), " ")
            out.append("[%02d:%02d.%02d]%s\n".format(min, sec, c, text))
        }
        cueStart = null
        cueText.clear()
    }

    for (raw in content.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        val m = VTT_TIME_TAG.find(line)
        when {
            m != null -> {
                flush()
                cueStart = parseVttStartMs(m)
            }
            line.isEmpty() -> flush()
            cueStart != null && !line.startsWith("WEBVTT") && !line.startsWith("NOTE") &&
                !line.startsWith("STYLE") && !line.startsWith("REGION") &&
                !line.startsWith("Kind:") && !line.startsWith("Language:") -> {
                if (cueText.isNotEmpty()) cueText.append('\n')
                cueText.append(line)
            }
        }
    }
    flush()
    return out.toString().trimEnd()
}

/** 根据播放位置查找当前字幕行索引 */
fun currentLrcIndex(lines: List<LrcLine>, positionMs: Long): Int {
    if (lines.isEmpty()) return -1
    var idx = -1
    for (i in lines.indices) {
        if (lines[i].timeMs <= positionMs) idx = i else break
    }
    return idx
}

// 智能路径（findSmartPath）已迁移到 util/SmartPath.kt：
//   SeNames（命名规则：段/文件/非正片）+ SmartPath（候选收集、分阶段过滤、确定性 tie-break）
//   + PathKey（可校验寻址键）。
// 旧的 isSeFolder + DFS 先序「第一个命中即返回」实现已删除。
