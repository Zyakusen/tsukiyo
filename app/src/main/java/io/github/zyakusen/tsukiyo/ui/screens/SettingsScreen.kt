package io.github.zyakusen.tsukiyo.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.SettingsStore
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.MiddleEllipsisText
import io.github.zyakusen.tsukiyo.ui.components.SegmentedControl
import io.github.zyakusen.tsukiyo.ui.components.TopBar
import io.github.zyakusen.tsukiyo.ui.components.UpdateDialog
import io.github.zyakusen.tsukiyo.util.UpdateInfo
import io.github.zyakusen.tsukiyo.util.compareVersions
import io.github.zyakusen.tsukiyo.util.currentVersionName
import io.github.zyakusen.tsukiyo.util.fetchLatestRelease
import kotlinx.coroutines.launch

/** 项目主页（「关于 → 打开项目」用）。 */
private const val PROJECT_URL = "https://github.com/Zyakusen/tsukiyo"

@Composable
fun SettingsScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settingsStore.state.collectAsState()
    val auth by container.authManager.state.collectAsState()

    var showChangePassword by remember { mutableStateOf(false) }
    var showProxy by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }

    val exportDirLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                container.settingsStore.exportDirUri = uri.toString()
                Toast.makeText(context, "已设置导出目录", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "设置失败：${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val currentVersion = remember { currentVersionName(context) }

    fun checkUpdate() {
        scope.launch {
            checkingUpdate = true
            val info = fetchLatestRelease()
            checkingUpdate = false
            if (info == null) {
                Toast.makeText(context, "检查更新失败", Toast.LENGTH_SHORT).show()
            } else if (compareVersions(info.version, currentVersion) > 0) {
                updateInfo = info
            } else {
                Toast.makeText(context, "已是最新版", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 顶栏固定在顶部：下滑内容时不会被一起卷走
        TopBar("设置", onBack = { navController.popBackStack() })

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {

        SectionTitle("账号")
        // 账号卡片：头像（用户名首字母）+ 名字 + 状态副标题，比一行"当前用户：xxx"更像设置项
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clickable { navController.navigate(io.github.zyakusen.tsukiyo.ui.navigation.Routes.LOGIN) }
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 头像：有用户名取首字母，未登录用"访客"
                val displayName = if (auth.isRealUser) auth.userName else "访客"
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        displayName.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (auth.isRealUser) "已登录" else "未登录 · 点击登录或注册",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (auth.isRealUser) {
            SettingsLinkCard("修改密码", onClick = { showChangePassword = true })
        }

        SectionTitle("外观")
        SettingsChipRow {
            items(listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色")) { (k, label) ->
                SelectableChip(label, settings.themeMode == k) {
                    container.settingsStore.themeMode = k
                }
            }
        }

        SectionTitle("网络")
        SettingRow("使用代理") {
            Switch(
                checked = settings.proxyEnabled,
                onCheckedChange = { container.settingsStore.proxyEnabled = it; container.applyProxySettings() }
            )
        }
        if (settings.proxyEnabled) {
            SettingsLinkCard(
                title = "配置代理",
                subtitle = if (settings.proxyServer.isBlank()) "未填写服务器"
                else "${settings.proxyProtocol.uppercase()} ${settings.proxyServer}:${settings.proxyPort}",
                onClick = { showProxy = true }
            )
        }

        SectionTitle("播放")
        SettingRow("音频质量") {
            SegmentedControl(
                options = listOf("流畅", "高音质"),
                selectedIndex = if (settings.audioQuality == SettingsStore.QUALITY_HIGH) 1 else 0,
                onSelect = { index ->
                    container.settingsStore.audioQuality =
                        if (index == 1) SettingsStore.QUALITY_HIGH else SettingsStore.QUALITY_LOW
                }
            )
        }

        SectionTitle("跳转时长")
        SettingsChipRow {
            items(listOf(5, 10, 15, 30, 60)) { s ->
                SelectableChip("前进 ${s} 秒", settings.forwardSeekSeconds == s) {
                    container.settingsStore.forwardSeekSeconds = s
                }
            }
        }
        SettingsChipRow {
            items(listOf(5, 10, 15, 30, 60)) { s ->
                SelectableChip("后退 ${s} 秒", settings.rewindSeekSeconds == s) {
                    container.settingsStore.rewindSeekSeconds = s
                }
            }
        }

        SectionTitle("智能路径")
        SettingRow("智能路径") {
            Switch(
                checked = settings.smartPathEnabled,
                onCheckedChange = { container.settingsStore.smartPathEnabled = it }
            )
        }
        // 效果音偏好（标签 + chips + 说明）合成一张卡片
        SettingsCard {
            Text(
                "效果音偏好",
                style = MaterialTheme.typography.bodyLarge,
                color = if (settings.smartPathEnabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    listOf(
                        SettingsStore.SE_MODE_ANY to "不限",
                        SettingsStore.SE_MODE_WITH to "优先含 SE",
                        SettingsStore.SE_MODE_WITHOUT to "优先无 SE"
                    )
                ) { (key, label) ->
                    SelectableChip(label, settings.seMode == key, enabled = settings.smartPathEnabled) {
                        container.settingsStore.seMode = key
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "先确保进入正片目录，再按此偏好选择含/不含效果音的目录；未标注的作品默认视为含效果音。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SettingsCard {
            Text(
                "音频类型偏好顺序",
                style = MaterialTheme.typography.bodyLarge,
                color = if (settings.smartPathEnabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(settings.audioTypeOrder) { type ->
                    val idx = settings.audioTypeOrder.indexOf(type)
                    SelectableChip("${idx + 1}. ${type.uppercase()}", idx == 0, enabled = settings.smartPathEnabled) {
                        val newOrder = listOf(type) + settings.audioTypeOrder.filter { it != type }
                        container.settingsStore.audioTypeOrder = newOrder
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "含/不含效果音确定后，再按此顺序选格式；以音频文件的真实扩展名为准，与目录名无关。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionTitle("内容")
        SettingRow("显示 NSFW 封面") {
            Switch(
                checked = settings.showNsfw,
                onCheckedChange = { container.settingsStore.showNsfw = it }
            )
        }
        SettingRow("仅显示带字幕作品") {
            Switch(
                checked = settings.subtitlesOnly,
                onCheckedChange = { container.settingsStore.subtitlesOnly = it }
            )
        }

        SectionTitle("首页")
        SettingRow("显示热门作品") {
            Switch(
                checked = settings.showPopularAtHome,
                onCheckedChange = { container.settingsStore.showPopularAtHome = it }
            )
        }
        SettingRow("显示推荐作品") {
            Switch(
                checked = settings.showRecommendAtHome,
                onCheckedChange = { container.settingsStore.showRecommendAtHome = it }
            )
        }

        SectionTitle("默认排序")
        SettingsChipRow {
            items(sortOptions) { option ->
                SelectableChip(option.label, settings.defaultSort == option.key) {
                    container.settingsStore.defaultSort = option.key
                }
            }
        }

        SectionTitle("标签语言")
        SettingsChipRow {
            items(io.github.zyakusen.tsukiyo.util.tagLanguageOptions) { (lang, label) ->
                SelectableChip(label, settings.tagLanguage == lang) {
                    container.settingsStore.tagLanguage = lang
                }
            }
        }

        SectionTitle("翻译")
        // 目标语言：本地 state（直接读 SettingsStore 属性 Compose 观察不到，点了不刷新）
        var targetLang by remember { mutableStateOf(container.settingsStore.translateTarget) }
        SettingRow("目标语言") {
            SegmentedControl(
                options = listOf("简体中文", "繁體中文"),
                selectedIndex = if (targetLang == "zh-hant") 1 else 0,
                onSelect = {
                    targetLang = if (it == 1) "zh-hant" else "zh-hans"
                    container.settingsStore.translateTarget = targetLang
                }
            )
        }
        SettingsLinkCard(
            title = "翻译设置",
            onClick = { navController.navigate(io.github.zyakusen.tsukiyo.ui.navigation.Routes.TRANSLATION) }
        )

        SectionTitle("下载")
        // 导出目录：副标题是完整路径（中部省略），右侧只留箭头
        val exportSegments = exportDirSegments(settings.exportDirUri)
        SettingsLinkCard(
            title = "导出目录",
            subtitle = if (exportSegments.isEmpty()) "未设置" else exportSegments.joinToString(" / "),
            onClick = { exportDirLauncher.launch(null) }
        )

        SectionTitle("API 镜像")
        // 4 个镜像合成一张卡片，中间用细分隔线
        SettingsCard {
            SettingsStore.MIRRORS.forEachIndexed { index, mirror ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        container.switchBaseUrl(mirror)
                        Toast.makeText(context, "已切换到 $mirror", Toast.LENGTH_SHORT).show()
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = settings.baseUrl == mirror, onClick = {
                        container.switchBaseUrl(mirror)
                        Toast.makeText(context, "已切换到 $mirror", Toast.LENGTH_SHORT).show()
                    })
                    Text(mirror, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp))
                }
                if (index < SettingsStore.MIRRORS.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }

        SectionTitle("缓存")
        SettingRow("清理缓存") {
            TextButton(onClick = {
                scope.launch {
                    val freed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        container.clearCache(context)
                    }
                    val text = if (freed > 0) "已清理 ${io.github.zyakusen.tsukiyo.util.formatSize(freed)}" else "缓存已清理"
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
            }) { Text("清理") }
        }

        SectionTitle("检查更新")
        SettingsLinkCard(
            title = "检查更新",
            enabled = !checkingUpdate,
            onClick = { checkUpdate() },
            trailing = {
                if (checkingUpdate) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )

        SectionTitle("关于")
        SettingsLinkCard(
            title = "打开项目",
            onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_URL)))
                }
            },
            trailing = {
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "在浏览器中打开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        )
        Text(
            "Tsukiyo（月夜）v$currentVersion\n数据来源：asmr.one\n仅供个人学习交流使用。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
        )
        Spacer(Modifier.height(24.dp))
    }
    }

    if (showChangePassword) {
        ChangePasswordDialog(
            onDismiss = { showChangePassword = false },
            onSubmit = { old, new ->
                scope.launch {
                    runCatching { container.repository.changePassword(old, new) }
                        .onSuccess { Toast.makeText(context, "密码修改成功", Toast.LENGTH_SHORT).show(); showChangePassword = false }
                        .onFailure { Toast.makeText(context, "修改失败：${it.message}", Toast.LENGTH_SHORT).show() }
                }
            }
        )
    }

    if (showProxy) {
        ProxyDialog(
            container = container,
            onDismiss = { showProxy = false }
        )
    }

    // 更新弹窗与启动时自动检查共用同一个组件（设置页里手动检查不给「不再提示」）
    updateInfo?.let { info ->
        UpdateDialog(info = info, onDismiss = { updateInfo = null })
    }
}

@Composable
private fun ChangePasswordDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    val context = LocalContext.current
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改密码") },
        text = {
            Column {
                OutlinedTextField(old, { old = it }, label = { Text("当前密码") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(new, { new = it }, label = { Text("新密码") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(confirm, { confirm = it }, label = { Text("确认新密码") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (new.length < 5) { Toast.makeText(context, "密码长度至少 5 位", Toast.LENGTH_SHORT).show(); return@TextButton }
                if (new != confirm) { Toast.makeText(context, "两次密码不一致", Toast.LENGTH_SHORT).show(); return@TextButton }
                onSubmit(old, new)
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ProxyDialog(container: io.github.zyakusen.tsukiyo.data.AppContainer, onDismiss: () -> Unit) {
    val settings by container.settingsStore.state.collectAsState()
    var protocol by remember { mutableStateOf(settings.proxyProtocol) }
    var server by remember { mutableStateOf(settings.proxyServer) }
    var port by remember { mutableStateOf(settings.proxyPort.toString()) }
    var username by remember { mutableStateOf(settings.proxyUsername) }
    var password by remember { mutableStateOf(settings.proxyPassword) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("代理设置") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectableChip("HTTP", protocol == "http") { protocol = "http" }
                    SelectableChip("SOCKS", protocol == "socks") { protocol = "socks" }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(server, { server = it }, label = { Text("服务器") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(port, { port = it }, label = { Text("端口") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(username, { username = it }, label = { Text("用户名（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(password, { password = it }, label = { Text("密码（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                container.settingsStore.proxyProtocol = protocol
                container.settingsStore.proxyServer = server.trim()
                container.settingsStore.proxyPort = port.trim().toIntOrNull() ?: 0
                container.settingsStore.proxyUsername = username.trim()
                container.settingsStore.proxyPassword = password
                container.applyProxySettings()
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp)
    )
}

/**
 * 设置项卡片：统一圆角/底色/内边距，与「账号」卡片完全一致。
 * 设置页所有条目都用它包一层，视觉才统一。
 */
@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    var m = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = m
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            content = content
        )
    }
}

/** 卡片里的一行：标题 + 右侧控件。 */
@Composable
private fun SettingRow(label: String, content: @Composable () -> Unit) {
    SettingsCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            content()
        }
    }
}

/** 可点击的"链接式"卡片：标题（可带副标题灰字）+ 右侧尾部控件。 */
@Composable
private fun SettingsLinkCard(
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
) {
    SettingsCard(onClick = if (enabled) onClick else null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            trailing()
        }
    }
}

/** 卡片里的一组 chips（横向可滚动）。 */
@Composable
private fun SettingsChipRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    SettingsCard {
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

/** 从 SAF 目录 URI 解析出可读的路径显示（如 primary:Download/ASMR → Download/ASMR）。 */
private fun exportDirDisplayName(uri: String): String {
    val docId = uri.substringAfterLast('/')
    val decoded = Uri.decode(docId)
    val name = decoded.substringAfterLast(':')
    return if (name.isBlank()) "已设置" else name
}

/**
 * SAF 目录 URI → 分段可读路径。
 * `primary:我的/歌曲/音声` → `["内部存储", "我的", "歌曲", "音声"]`，界面用 ` / ` 连接显示。
 */
private fun exportDirSegments(uri: String): List<String> {
    if (uri.isBlank()) return emptyList()
    val docId = runCatching { Uri.decode(uri.substringAfterLast('/')) }.getOrDefault("")
    if (docId.isBlank()) return emptyList()
    val afterColon = docId.substringAfter(':', docId)
    val parts = afterColon.split('/').filter { it.isNotBlank() }
    val root = when {
        docId.startsWith("primary:") -> "内部存储"
        docId.startsWith("home:") -> "文档"
        else -> null
    }
    return (if (root != null) listOf(root) else emptyList()) + parts
}
