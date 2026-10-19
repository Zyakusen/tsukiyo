package io.github.zyakusen.tsukiyo.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * 中部省略：放不下时保留首尾、掐掉中间，且**首部保留得比尾部多**（默认 6:4）。
 *
 * 不用 `TextOverflow.Ellipsis` 的原因：尾省略会把文件名的结尾（`wav`/`mp3`、`SEなし`、`.vtt`）
 * 这类真正的区分信息切掉，而中部省略能同时看到开头与结尾。
 * 这里用 [TextMeasurer] 二分收敛，保证结果**恰好**放得下（中日英混排也算得准，不靠字符数估算）。
 */
fun middleEllipsis(
    text: String,
    measurer: TextMeasurer,
    style: TextStyle,
    maxWidthPx: Int,
    maxLines: Int,
    headRatio: Float = HEAD_RATIO
): String {
    if (text.isEmpty() || maxWidthPx <= 0) return text
    val constraints = Constraints(maxWidth = maxWidthPx)
    fun fits(s: String): Boolean {
        if (s.isEmpty()) return true
        // 关键：必须用 Int.MAX_VALUE 量**自然排版**的行数。
        // 传 maxLines 的话 measure 会把结果截到那个行数，lineCount 永远 <= maxLines，省略逻辑就不触发。
        val r = measurer.measure(
            text = AnnotatedString(s),
            style = style,
            maxLines = Int.MAX_VALUE,
            constraints = constraints
        )
        return r.lineCount <= maxLines && r.size.width <= maxWidthPx
    }
    if (fits(text)) return text

    var lo = 1
    var hi = text.length
    var best = "…"
    while (lo <= hi) {
        val keep = (lo + hi) / 2
        val head = (keep * headRatio).toInt().coerceIn(1, keep)
        val tail = (keep - head).coerceAtLeast(0)
        val candidate = text.take(head) + "…" + if (tail > 0) text.takeLast(tail) else ""
        if (fits(candidate)) {
            best = candidate
            lo = keep + 1
        } else {
            hi = keep - 1
        }
    }
    return best
}

/** 首部占比：前面留 60%、后面留 40%。 */
const val HEAD_RATIO = 0.6f

/** 按实际可用宽度做中部省略的文本（宽度由 [BoxWithConstraints] 拿到）。 */
@Composable
fun MiddleEllipsisText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    headRatio: Float = HEAD_RATIO
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }.toInt()
        val shown = remember(text, widthPx, maxLines, headRatio, style) {
            if (maxWidth == Dp.Infinity) text
            else middleEllipsis(text, measurer, style, widthPx, maxLines, headRatio)
        }
        Text(shown, style = style, color = color, maxLines = maxLines)
    }
}

/**
 * 作品内的父目录路径：**先给每一级各自限长**，再给整条路径兜底限长，保证一行放得下。
 *
 * 没有改成横向滑动：那一行只是小灰字提示，没人会去滑；而且外层整行是"点击预览"，
 * 横滑手势会和它抢。
 */
@Composable
fun PathEllipsisText(
    folderPath: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
    color: Color = Color.Unspecified
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }.toInt()
        val shown = remember(folderPath, widthPx, style) {
            if (maxWidth == Dp.Infinity) folderPath
            else {
                // 单级最多占 1/3 行宽，这样至少能同时看到 2-3 级
                val segMax = (widthPx / 3).coerceAtLeast(24)
                val joined = folderPath.split("/").filter { it.isNotBlank() }
                    .joinToString(" / ") { middleEllipsis(it, measurer, style, segMax, 1) }
                middleEllipsis(joined, measurer, style, widthPx, 1)
            }
        }
        Text(shown, style = style, color = color, maxLines = 1)
    }
}
