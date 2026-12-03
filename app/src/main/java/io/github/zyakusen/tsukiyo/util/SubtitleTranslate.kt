package io.github.zyakusen.tsukiyo.util

/**
 * 字幕 / 文本文件的"结构保真"翻译。
 *
 * 为什么不能整段丢给模型：
 *  * 时间戳、序号、cue 设置、ASS 的 `{\pos(...)}`、VTT 的 `<i>` 都会被翻坏或吞掉；
 *  * 这些结构性内容占了字幕文件的大半，白花 token，还容易让模型"跑偏"。
 *
 * 做法：把每一行切成「前缀 / 要翻的文本 / 换行」三类片段，**只把文本片段**送去翻译，
 * 翻完按顺序填回，其余字节原样保留。文本片段里的行内标记（`{...}`、`<...>`、`\N`、`&amp;`）
 * 先替换成 `{{n}}` 占位，翻完再还原，尽量不让模型碰到它们。
 *
 * 支持：`.lrc` `.vtt` `.srt` `.ass/.ssa` `.txt`；其它后缀按纯文本处理。
 */
private class Span(val payload: String, val isSlot: Boolean)

object SubtitleTranslate {

    /** 需要保护的行内标记（顺序固定，extract/rebuild 必须一致）。 */
    private val PROTECTORS = listOf(
        Regex("\\\\N|\\\\n"),            // ASS 换行 \N
        Regex("\\{[^}]*\\}"),            // ASS 覆盖标签 {\pos(...)} {\i1}
        Regex("</?[a-zA-Z][^>]*>"),      // VTT/HTML 内联标签 <i> <c.yellow> <v Name>
        Regex("&[a-zA-Z#0-9]+;")         // HTML 实体 &amp;
    )

    private val LRC_PREFIX = Regex("^(\\[[^\\]]*\\])+")
    private val LRC_META = Regex("^\\[[a-zA-Z#]+:.*]$")

    // ---------------------------------------------------------------- 对外

    /** 抽出可翻译的文本片段（已把行内标记换成占位符）。 */
    fun extract(ext: String, content: String): List<String> {
        val out = ArrayList<String>()
        for (span in split(ext, content)) {
            if (span.isSlot) out.add(protect(span.payload))
        }
        return out
    }

    /** 把译文按顺序填回去；译文条数不足/为空时保留原文。 */
    fun rebuild(ext: String, content: String, translated: List<String>): String {
        val sb = StringBuilder(content.length + 256)
        var index = 0
        for (span in split(ext, content)) {
            if (!span.isSlot) {
                sb.append(span.payload)
            } else {
                val raw = translated.getOrNull(index)
                index++
                sb.append(if (raw.isNullOrBlank()) span.payload else unprotect(raw, span.payload))
            }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- 切分

    private fun split(ext: String, content: String): List<Span> {
        val spans = mutableListOf<Span>()
        val parts = content.split("\n")
        var inNoteBlock = false
        var inLrcCue = false
        val e = ext.lowercase()

        for (i in parts.indices) {
            val raw = parts[i]
            val hadCr = raw.endsWith("\r")
            val line = if (hadCr) raw.dropLast(1) else raw
            val newline = if (i < parts.lastIndex) (if (hadCr) "\r\n" else "\n") else ""
            val trimmed = line.trim()
            val nextTrimmed = parts.getOrNull(i + 1)?.trim().orEmpty()

            fun keepWhole() {
                spans += Span(line + newline, false)
            }

            fun emitText(text: String) {
                if (text.isEmpty()) return
                spans += Span(text, true)
                spans += Span(newline, false)
            }

            when (e) {
                "lrc" -> {
                    val prefix = LRC_PREFIX.find(line)
                    when {
                        trimmed.isEmpty() || LRC_META.matches(trimmed) -> {
                            inLrcCue = false
                            keepWhole()
                        }
                        prefix != null -> {
                            inLrcCue = true
                            val cut = prefix.range.last + 1
                            val rest = line.substring(cut)
                            if (rest.isBlank()) {
                                keepWhole()
                            } else {
                                spans += Span(line.substring(0, cut), false)
                                emitText(rest)
                            }
                        }
                        inLrcCue -> emitText(line)
                        else -> keepWhole()
                    }
                }

                "ass", "ssa" -> {
                    val start = assTextStart(line)
                    if (start == null) keepWhole()
                    else {
                        spans += Span(line.substring(0, start), false)
                        emitText(line.substring(start))
                    }
                }

                "vtt" -> {
                    if (trimmed.startsWith("NOTE") || trimmed.startsWith("STYLE") || trimmed.startsWith("REGION")) {
                        inNoteBlock = true
                    } else if (trimmed.isEmpty()) {
                        inNoteBlock = false
                    }
                    val isTiming = trimmed.contains("-->")
                    val isMeta = trimmed.startsWith("WEBVTT") || trimmed.startsWith("Kind:") || trimmed.startsWith("Language:")
                    val isCueId = trimmed.isNotEmpty() && !isTiming && nextTrimmed.isNotEmpty() && nextTrimmed.contains("-->")
                    if (!inNoteBlock && trimmed.isNotEmpty() && !isTiming && !isMeta && !isCueId) emitText(line)
                    else keepWhole()
                }

                "srt" -> {
                    val isTiming = trimmed.contains("-->")
                    val isIndex = trimmed.isNotEmpty() && trimmed.all { it.isDigit() } && nextTrimmed.contains("-->")
                    if (trimmed.isNotEmpty() && !isTiming && !isIndex) emitText(line) else keepWhole()
                }

                else -> if (trimmed.isEmpty()) keepWhole() else emitText(line)
            }
        }
        return spans
    }

    /**
     * ASS/SSA 的文本字段起始位置：`Dialogue: layer,start,end,style,name,ml,mr,mv,effect,text`
     * —— 从 `Dialogue:` 之后数到第 9 个逗号，后面就是文本（文本里可以有逗号）。
     */
    private fun assTextStart(line: String): Int? {
        val head = when {
            line.startsWith("Dialogue:", ignoreCase = true) -> "Dialogue:"
            line.startsWith("Comment:", ignoreCase = true) -> "Comment:"
            else -> return null
        }
        var commas = 0
        for (i in head.length until line.length) {
            if (line[i] == ',') {
                commas++
                if (commas == 9) return i + 1
            }
        }
        return null
    }

    // ---------------------------------------------------------------- 占位符

    private fun protect(text: String): String {
        val found = mutableListOf<String>()
        var out = text
        for (regex in PROTECTORS) {
            out = regex.replace(out) { m ->
                found += m.value
                "{{${found.lastIndex}}}"
            }
        }
        return out
    }

    /** 把译文里的 `{{n}}` 还原成原文对应的标记；多余的占位符直接去掉。 */
    private fun unprotect(translated: String, original: String): String {
        val tokens = mutableListOf<String>()
        var probe = original
        for (regex in PROTECTORS) {
            probe = regex.replace(probe) { m ->
                tokens += m.value
                "{{${tokens.lastIndex}}}"
            }
        }
        var out = translated
        tokens.forEachIndexed { i, token -> out = out.replace("{{$i}}", token) }
        // 模型自己编出来的占位符（或溢出的编号）清掉。
        // 注意：**两个 `}` 都必须转义** —— Android 的 java.util.regex 对未转义的 `}`
        // 会抛 PatternSyntaxException（桌面 JDK 宽松，编译期发现不了，实测就栽在这里）。
        return Regex("\\{\\{\\d+\\}\\}").replace(out, "")
    }
}
