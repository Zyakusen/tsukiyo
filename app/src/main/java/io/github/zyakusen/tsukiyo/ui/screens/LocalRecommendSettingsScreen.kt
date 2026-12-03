package io.github.zyakusen.tsukiyo.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.HomeFeedCache
import io.github.zyakusen.tsukiyo.data.SettingsStore
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.SegmentedControl
import io.github.zyakusen.tsukiyo.ui.components.TopBar

/**
 * 本地个性化推荐设置页：
 * 独立控制首页「推荐作品」覆盖、作品详情页「相似作品」三态策略、高口碑筛选与缓存清理。
 */
@Composable
fun LocalRecommendSettingsScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val settings by container.settingsStore.state.collectAsState()
    val auth by container.authManager.state.collectAsState()

    val homeOverrideEnabled = auth.isRealUser && settings.showRecommendAtHome
    val similarModes = listOf(
        SettingsStore.SIMILAR_MODE_OFF to "仅官方",
        SettingsStore.SIMILAR_MODE_FALLBACK to "无结果补全",
        SettingsStore.SIMILAR_MODE_ALWAYS to "始终本地"
    )
    val similarIndex = similarModes.indexOfFirst { it.first == settings.localSimilarMode }.coerceAtLeast(0)

    Column(Modifier.fillMaxSize()) {
        TopBar("本地个性化推荐", onBack = { navController.popBackStack() })

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            RecommendSectionLabel("首页推荐")
            RecommendCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            "覆盖首页「推荐作品」",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (homeOverrideEnabled) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            when {
                                !auth.isRealUser -> "需登录后使用，未登录时不提供首页推荐作品。"
                                !settings.showRecommendAtHome -> "请先在「设置 → 首页」中开启「显示推荐作品」。"
                                else -> "依据收藏进度（重听/已听/在听/想听等分权重）、个人评分、收藏的标签/声优/社团与播放列表，在本地结合大众口碑与多样性算法计算推荐。"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.useLocalRecommend,
                        enabled = homeOverrideEnabled,
                        onCheckedChange = { container.settingsStore.useLocalRecommend = it }
                    )
                }
            }

            RecommendSectionLabel("作品详情页 · 相似作品")
            RecommendCard {
                Text("相似作品来源", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                SegmentedControl(
                    options = similarModes.map { it.second },
                    selectedIndex = similarIndex,
                    onSelect = { idx ->
                        container.settingsStore.localSimilarMode = similarModes[idx].first
                    }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    when (settings.localSimilarMode) {
                        SettingsStore.SIMILAR_MODE_OFF -> "仅使用官方相似作品接口；未建立索引的新作将自动隐藏该栏。"
                        SettingsStore.SIMILAR_MODE_ALWAYS -> "始终在本地根据当前作品的核心特色标签、声优、社团与口碑生成相似作品，不依赖官方索引（无需登录）。"
                        else -> "优先展示官方相似作品；当官方返回为空（如 2025 年下半年后的新作）时，自动在本地补全相似作品（无需登录）。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            RecommendSectionLabel("质量与筛选")
            RecommendCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("高口碑优先筛选", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "结合全站评分、评价人数（贝叶斯平滑）与下载量筛选高质量作品，同时对高频泛用标签做 IDF 抑制与多样性重排，避免只推荐单一标签。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.localRecommendHighQuality,
                        onCheckedChange = { container.settingsStore.localRecommendHighQuality = it }
                    )
                }
            }

            RecommendSectionLabel("缓存")
            RecommendCard {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("清空本地推荐缓存", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "新增收藏或调整筛选后，可立即清空缓存使首页重新计算。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = {
                        container.homeFeedCache.clear(HomeFeedCache.KEY_LOCAL_RECOMMEND)
                        container.markLocalRecommendDirty()
                        Toast.makeText(context, "已清空缓存，返回首页将自动重新计算", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("清空")
                    }
                }
            }

            RecommendSectionLabel("计算说明")
            Text(
                "所有偏好画像与候选重排均在本机完成，不依赖参考价值较低的纯浏览历史，仅基于你的收藏作品进度与评分、播放列表及收藏的标签/声优/社团，通过官方公开搜索与排行接口召回高质量作品。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun RecommendSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp)
    )
}

@Composable
private fun RecommendCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            content = content
        )
    }
}
