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
import androidx.compose.material3.Switch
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
import io.github.zyakusen.tsukiyo.data.SettingsStore
import io.github.zyakusen.tsukiyo.data.TranslationGlossary
import io.github.zyakusen.tsukiyo.data.TranslationPrompt
import io.github.zyakusen.tsukiyo.data.api.CleartextBlockedException
import io.github.zyakusen.tsukiyo.ui.LocalContainer
import io.github.zyakusen.tsukiyo.ui.components.SegmentedControl
import io.github.zyakusen.tsukiyo.ui.components.TopBar
import kotlinx.coroutines.launch

/**
 * 翻译设置。
 *
 * 目标语言在「设置 → 翻译」里切换：
 *  * **简 ⇄ 繁**：本地规则（OpenCC 词典 + ICU 字形），**不需要在线引擎、不花额度**；
 *  * **日文 / 其它语言**：默认走 **微软 Edge** 免费在线翻译（开箱即用），也可切换至 **OpenAI 兼容** 接口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationSettingsScreen(navController: NavHostController) {
    val container = LocalContainer.current
    val store = container.settingsStore
    val scope = rememberCoroutineScope()

    var engineIndex by remember {
        mutableIntStateOf(if (store.translateEngine == SettingsStore.ENGINE_OPENAI) 1 else 0)
    }
    var baseUrl by remember { mutableStateOf(store.translateBaseUrl) }
    var allowHttp by remember { mutableStateOf(store.allowHttpTranslation) }
    var apiKey by remember { mutableStateOf(store.translateApiKey) }
    var model by remember { mutableStateOf(store.translateModel) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var glossary by remember { mutableStateOf(store.translateGlossary) }
    var prompt by remember { mutableStateOf(store.translatePrompt) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var fetching by remember { mutableStateOf(false) }
    var cacheCount by remember { mutableStateOf(container.translation.cacheSize()) }
    var showLog by remember { mutableStateOf(false) }
    var showResetGlossaryConfirm by remember { mutableStateOf(false) }
    var showResetPromptConfirm by remember { mutableStateOf(false) }

    fun saveBasics() {
        store.translateEngine = if (engineIndex == 1) SettingsStore.ENGINE_OPENAI else SettingsStore.ENGINE_EDGE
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
        SectionLabel("翻译引擎（日文 / 其它语言）")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SegmentedControl(
                options = listOf("微软 Edge", "OpenAI 兼容"),
                selectedIndex = engineIndex,
                onSelect = {
                    engineIndex = it
                    testResult = null
                    saveBasics()
                }
            )
        }
        if (engineIndex == 0) {
            Hint("默认直连微软 Edge 免费翻译端点：免配置 API Key、国内网络友好，且无敏感词审查；追求更自然译文可切换至 OpenAI 兼容接口。")
        } else {
            Hint("兼容 DeepSeek / Qwen / Kimi / GLM 等云服务；也可以填自建端点（Ollama、llama.cpp、Sakura LLM 等，自建服务使用 http:// 地址时需打开下方开关）。Key 只保存在本机。")
        }

        if (engineIndex == 1) {
            Field("接口地址", baseUrl) {
                baseUrl = it
                store.translateBaseUrl = it
            }
            val isHttpUrl = baseUrl.trim().startsWith("http://", ignoreCase = true)
            if (isHttpUrl && !allowHttp) {
                Text(
                    "当前为 http:// 明文地址，默认会被拦截；如需连接局域网自建服务请打开下方开关。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("允许 HTTP 地址", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "仅局域网自建服务（如 Ollama）需要",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = allowHttp,
                    onCheckedChange = {
                        allowHttp = it
                        store.allowHttpTranslation = it
                    }
                )
            }
            if (allowHttp) {
                Text(
                    "注意：HTTP 不加密，API Key 和翻译内容会以明文传输，只建议在自家局域网使用。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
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
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (engineIndex == 1) {
                TextButton(enabled = !fetching, onClick = {
                    saveBasics()
                    fetching = true
                    scope.launch {
                        runCatching { container.translation.fetchModels() }
                            .onSuccess { list ->
                                models = list
                                testResult = if (list.isEmpty()) "拉取模型失败（检查地址/Key）" else "已拉取 ${list.size} 个模型"
                            }
                            .onFailure { e ->
                                models = emptyList()
                                testResult = if (e is CleartextBlockedException || e.cause is CleartextBlockedException) {
                                    "已拦截明文 HTTP：如需局域网 Ollama 请打开上方「允许 HTTP 地址」"
                                } else {
                                    "拉取模型失败（检查地址/Key）"
                                }
                            }
                        fetching = false
                    }
                }) { Text(if (fetching) "拉取中…" else "拉取模型") }
            }

            TextButton(enabled = !testing, onClick = {
                saveBasics()
                testing = true
                testResult = null
                scope.launch {
                    testResult = container.translation.test()
                    cacheCount = container.translation.cacheSize()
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

        if (engineIndex == 1) {
            // ---------------- 提示词（仅 OpenAI 兼容模式）
            SectionLabel("提示词")
            MarkdownHint("发送给模型的系统提示词（修改即自动保存），支持 ``{{target}}`` 自动替换为当前目标语言；结构化字幕的格式协议与下方术语表会自动附加。")
            OutlinedTextField(
                value = prompt,
                onValueChange = {
                    prompt = it
                    store.translatePrompt = it
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(160.dp),
                textStyle = MaterialTheme.typography.bodySmall
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (prompt.isBlank()) "内容为空，翻译时将使用内置默认提示词" else "已自动保存",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showResetPromptConfirm = true }) { Text("恢复默认") }
            }
        }

        // ---------------- 术语表
        SectionLabel("术语表")
        MarkdownHint("每行一条 ``原文=译文``（修改即自动保存，兼容全角 ``＝``）：微软 Edge 与 OpenAI 两种引擎均会强制按此词表生效。")
        OutlinedTextField(
            value = glossary,
            onValueChange = {
                glossary = it
                store.translateGlossary = it
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(220.dp),
            textStyle = MaterialTheme.typography.bodySmall
        )
        val glossaryValidation = remember(glossary) { TranslationGlossary.validate(glossary) }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "已自动保存 · 共 ${glossaryValidation.validCount} 条生效",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (glossaryValidation.invalidLineNumbers.isNotEmpty()) {
                    val preview = glossaryValidation.invalidLineNumbers.take(5).joinToString("、")
                    val suffix = if (glossaryValidation.invalidLineNumbers.size > 5) " 等" else ""
                    Text(
                        "第 ${preview}${suffix} 行格式无效（需为 原文=译文），已自动忽略",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            TextButton(onClick = { showResetGlossaryConfirm = true }) { Text("恢复默认") }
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
        MarkdownHint("翻译只发送 **标题 / 文件名 / 文本内容** 本身，不会上传音频；请求直接由本机发往所选翻译服务（微软 Edge 或你配置的 OpenAI 兼容接口）。")
        Spacer(Modifier.height(32.dp))
        }
    }

    if (showResetPromptConfirm) {
        AlertDialog(
            onDismissRequest = { showResetPromptConfirm = false },
            title = { Text("恢复默认提示词") },
            text = { Text("确定要恢复为内置默认提示词吗？你自己修改的提示词将会丢失。") },
            confirmButton = {
                TextButton(onClick = {
                    showResetPromptConfirm = false
                    prompt = TranslationPrompt.DEFAULT
                    store.translatePrompt = TranslationPrompt.DEFAULT
                }) { Text("恢复默认", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showResetPromptConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showResetGlossaryConfirm) {
        AlertDialog(
            onDismissRequest = { showResetGlossaryConfirm = false },
            title = { Text("恢复默认术语表") },
            text = { Text("确定要恢复为内置默认术语表吗？你自己添加和修改的术语将会全部丢失。") },
            confirmButton = {
                TextButton(onClick = {
                    showResetGlossaryConfirm = false
                    glossary = TranslationGlossary.DEFAULT
                    store.translateGlossary = TranslationGlossary.DEFAULT
                }) { Text("恢复默认", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showResetGlossaryConfirm = false }) { Text("取消") }
            }
        )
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
