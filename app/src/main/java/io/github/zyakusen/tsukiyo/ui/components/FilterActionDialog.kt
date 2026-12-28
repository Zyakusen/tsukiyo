package io.github.zyakusen.tsukiyo.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 长按标签后的操作弹窗：正选（仅含此项）/ 反选（排除此项），外加可选的「包含低愿力标签」开关与「收藏 / 取消收藏」。
 *
 * 四个按钮的顺序（左 → 右）：**取消、收藏、反选、正选**
 *  * 两个筛选动作是最常用的主操作，保持原来"反选在左、正选在右"的相对顺序并放在最右；
 *  * 收藏是次要动作，夹在中间且文案随状态变化（收藏 / 取消收藏）；
 *  * 取消按 Material 惯例放最左（否定操作在前）。
 *
 * @param isFavorite 传 null 表示**不显示**收藏按钮
 * @param showLowVoteOption 是否显示「包含低愿力标签」勾选项（仅标签类型显示）
 * @param initialIncludeLowVote 初始勾选状态（普通标签默认 false，详情页灰色低愿力标签默认 true）
 */
@Composable
fun FilterActionDialog(
    title: String,
    onDismiss: () -> Unit,
    onInclude: (includeLowVote: Boolean) -> Unit,
    onExclude: (includeLowVote: Boolean) -> Unit,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
    showLowVoteOption: Boolean = false,
    initialIncludeLowVote: Boolean = false
) {
    var includeLowVote by remember(title, initialIncludeLowVote) {
        mutableStateOf(showLowVoteOption && initialIncludeLowVote)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("筛选：$title") },
        text = {
            Column {
                Text("选择正选（仅含此项）还是反选（排除此项）")
                if (showLowVoteOption) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { includeLowVote = !includeLowVote },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeLowVote,
                            onCheckedChange = { includeLowVote = it }
                        )
                        Text("包含低愿力标签", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                if (isFavorite != null && onToggleFavorite != null) {
                    TextButton(onClick = onToggleFavorite) { Text(if (isFavorite) "取消收藏" else "收藏") }
                }
                TextButton(onClick = { onExclude(showLowVoteOption && includeLowVote) }) { Text("反选") }
                TextButton(onClick = { onInclude(showLowVoteOption && includeLowVote) }) { Text("正选") }
            }
        }
    )
}
