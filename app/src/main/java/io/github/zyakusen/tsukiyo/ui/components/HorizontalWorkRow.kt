package io.github.zyakusen.tsukiyo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zyakusen.tsukiyo.data.model.Work

/**
 * 横向作品行（首页「热门 / 推荐」与作品详情页「相似作品」共用）。
 *
 *  * 有数据 → 横向 [WorkCard] 列表；
 *  * 没数据且加载中 → 灰色骨架卡片占位；
 *  * 加载失败 → 一行可点击的「加载失败，点击重试」；
 *  * 无数据且无错误 → 「暂无内容」（调用方如需空时隐藏，可在外层判断不渲染本组件）。
 */
@Composable
fun HorizontalWorkRow(
    title: String,
    works: List<Work>,
    blurNsfw: Boolean,
    loading: Boolean = false,
    error: String? = null,
    horizontalPadding: Dp = 0.dp,
    titleStyle: TextStyle = MaterialTheme.typography.titleMedium,
    onRetry: (() -> Unit)? = null,
    onClick: (Work) -> Unit
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        ) {
            Text(
                title,
                style = titleStyle,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
            if (loading) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }
        when {
            works.isNotEmpty() -> LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(works, key = { it.id ?: 0L }) { work ->
                    Box(Modifier.width(128.dp)) {
                        WorkCard(work, blurNsfw = blurNsfw) { onClick(work) }
                    }
                }
            }

            loading -> Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = horizontalPadding)
            ) {
                repeat(3) { PlaceholderCard() }
            }

            error != null -> Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = onRetry != null) { onRetry?.invoke() }
                    .padding(horizontal = horizontalPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Refresh, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "加载失败，点击重试",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> Text(
                "暂无内容",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 12.dp)
            )
        }
    }
}

/** 骨架卡片：尺寸贴近 [WorkCard]，避免占位与真实内容高度差太多。 */
@Composable
private fun PlaceholderCard() {
    val grey = MaterialTheme.colorScheme.surfaceVariant
    Column(Modifier.width(128.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(grey)
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.92f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(grey))
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth(0.6f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(grey))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(0.45f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(grey))
    }
}
