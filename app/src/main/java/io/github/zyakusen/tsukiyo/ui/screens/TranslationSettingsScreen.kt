package io.github.zyakusen.tsukiyo.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.zyakusen.tsukiyo.data.TranslationGlossary
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.SegmentedControl
import io.github.zyakusen.tsukiyo.ui.components.TopBar
import kotlinx.coroutines.launch

/**
 * 翻译设置。
 *
 * 目标语言放在最上面（第一条），因为它是"要不要翻、翻成哪种"的总开关：
 *  * **简 ⇄ 繁**：本地规则（OpenCC 词典 + ICU 字形），**不需要引擎、不花额度**；
 *  * **日文 / 其它语言**：需要 OpenAI 兼容接口。模型名**不能手填**，必须「拉取模型」后从列表选。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationSettingsScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val store = container.settingsStore
    val scope = rememberCoroutineScope()

    var engineIndex by remember { mutableIntStateOf(if (store.translateEngine == "openai") 1 else 0) }
    var baseUrl by remember { mutableStateOf(store.translateBaseUrl) }
    var apiKey by remember { mutableStateOf(store.translateApiKey) }
    var model by remember { mutableStateOf(store.translateModel) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var glossary by remember { mutableStateOf(store.translateGlossary) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    var cacheCount by remember { mutableStateOf(container.translation.cacheSize()) }
    var showLog by remember { mutableStateOf(false) }

    fun saveBasics() {
        store.translateEngine = if (engineIndex == 1) "openai" else "off"
        store.translateBaseUrl = baseUrl
        store.translateApiKey = apiKey
        store.translateModel = model
    }

    Column(Modifier.fillMaxSize()) {
        // 顶栏固定：下滑内容时不会被一起卷走
        TopBar("翻译设置", onBack = { navController.popBackStack() })

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
        Hint("目标语言在「设置 → 翻译」里切换。中文作品与目标语言一致时不翻译；简繁互转走本地词典（含台湾用词，如 國中↔初中），不消耗额度。")

        // ---------------- 引擎
        SectionLabel("翻译引擎（日文 / 其它语言需要）")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SegmentedControl(
                options = listOf("关闭", "OpenAI 兼容"),
                selectedIndex = engineIndex,
                onSelect = {
                    engineIndex = it
                    saveBasics()
                }
            )
        }
        Hint("兼容 DeepSeek / Qwen / Kimi / GLM 等云服务；也可以填自建端点（Ollama、llama.cpp、Sakura LLM 等）。Key 只保存在本机。")

        if (engineIndex == 1) {
            Field("接口地址", baseUrl) {
                baseUrl = it
                store.translateBaseUrl = it
            }
            Field("API Key", apiKey, password = true) {
                apiKey = it
                store.translateApiKey = it
            }

            // 模型名：只读 + 右侧下拉，必须先拉取模型
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    value = model,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(if (model.isBlank()) "模型名（请先拉取模型）" else "模型名") },
                    trailingIcon = {
                        IconButton(onClick = { modelMenuOpen = true }) {
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = "选择模型")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                DropdownMenu(
                    expanded = modelMenuOpen,
                    onDismissRequest = { modelMenuOpen = false }
                ) {
                    if (models.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("列表为空，请先「拉取模型」") },
                            onClick = { modelMenuOpen = false }
                        )
                    } else {
                        models.forEach { name ->
                            DropdownMenuItem(
                                text = { Text(name) },
                                onClick = {
                                    model = name
                                    store.translateModel = name
                                    modelMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(enabled = !fetching, onClick = {
                    saveBasics()
                    fetching = true
                    scope.launch {
                        val list = runCatching { container.translation.fetchModels() }.getOrDefault(emptyList())
                        models = list
                        testResult = if (list.isEmpty()) "拉取模型失败（检查地址/Key）" else "已拉取 ${list.size} 个模型"
                        fetching = false
                    }
                }) { Text(if (fetching) "拉取中…" else "拉取模型") }

                TextButton(enabled = !testing, onClick = {
                    saveBasics()
                    testing = true
                    testResult = null
                    scope.launch {
                        testResult = container.translation.test()
                        testing = false
                    }
                }) { Text(if (testing) "测试中…" else "测试翻译") }
            }
            testResult?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }

        // ---------------- 术语表
        SectionLabel("术语表")
        MarkdownHint("每行一条 ``原文=译文``，只列会被翻到的词条；文件名可以用它纯规则翻译（不调模型）。")
        OutlinedTextField(
            value = glossary,
            onValueChange = { glossary = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(220.dp),
            textStyle = MaterialTheme.typography.bodySmall
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                store.translateGlossary = glossary
                testResult = "术语表已保存"
            }) { Text("保存术语表") }
            TextButton(onClick = {
                glossary = TranslationGlossary.DEFAULT
                store.translateGlossary = TranslationGlossary.DEFAULT
            }) { Text("恢复默认") }
        }

        // ---------------- 缓存
        SectionLabel("缓存")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("已缓存 $cacheCount 条译文", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                container.translation.clearCache()
                cacheCount = 0
            }) { Text("清空缓存") }
        }

        // ---------------- 诊断日志
        SectionLabel("诊断日志")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("翻译请求与解析记录", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { showLog = true }) { Text("查看") }
        }

        // ---------------- 隐私
        SectionLabel("隐私")
        MarkdownHint("翻译只发送 **标题 / 文件名 / 文本内容** 本身，不会上传音频；请求发往你配置的接口。")
        Spacer(Modifier.height(32.dp))
        }
    }

    if (showLog) {
        val logText = remember(showLog) { io.github.zyakusen.tsukiyo.data.TranslationLog.read() }
        AlertDialog(
            onDismissRequest = { showLog = false },
            title = { Text("翻译日志") },
            text = {
                Column(Modifier.fillMaxWidth().height(420.dp)) {
                    Text(
                        logText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showLog = false }) { Text("关闭") } },
            dismissButton = {
                TextButton(onClick = {
                    io.github.zyakusen.tsukiyo.data.TranslationLog.clear()
                    showLog = false
                }) { Text("清空") }
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp)
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
}

@Composable
private fun MarkdownHint(markdown: String) {
    // 用应用的 Markdown 渲染器显示灰色小字（支持 **粗体** 与 ``代码``）
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        io.github.zyakusen.tsukiyo.ui.components.MarkdownText(
            markdown = markdown,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            baseStyle = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun Field(label: String, value: String, password: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    )
}
