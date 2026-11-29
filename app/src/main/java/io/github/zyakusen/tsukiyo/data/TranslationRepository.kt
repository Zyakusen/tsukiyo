package io.github.zyakusen.tsukiyo.data

import io.github.zyakusen.tsukiyo.data.api.AllowCleartext
import io.github.zyakusen.tsukiyo.data.api.CleartextBlockedException
import io.github.zyakusen.tsukiyo.data.api.NetworkModule
import io.github.zyakusen.tsukiyo.util.LanguageDetect
import io.github.zyakusen.tsukiyo.util.SubtitleTranslate
import io.github.zyakusen.tsukiyo.util.TextLang
import io.github.zyakusen.tsukiyo.util.ZhConvert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 翻译：判断语言 → 选路径（中文互转走本地规则 / 其余走模型）→ 缓存 → 校验。
 *
 * ## 路径
 * * 目标语言与原文相同 → [Outcome.Skipped]（"已是中文就不翻"）
 * * 简 ↔ 繁 → **本地规则**（ICU 字形转换 + 用词表），不调模型、不花额度
 * * 日文 / 其它 → 默认走 **微软 Edge 在线翻译**（免配置、无敏感词审查），也可切换至 **OpenAI 兼容接口**
 */
class TranslationRepository(
    private val settings: SettingsStore,
    private val store: TranslationStore,
    private val zh: ZhConvert,
    private val clientProvider: () -> OkHttpClient = { NetworkModule.downloadClient }
) {

    sealed interface Outcome {
        data class Done(val text: String, val fromCache: Boolean, val ruleBased: Boolean) : Outcome
        data class Failed(val reason: FailReason) : Outcome
        data object Skipped : Outcome
    }

    enum class FailReason {
        /** 没配置引擎（或引擎关闭） */
        NO_ENGINE,

        /** 没选模型 */
        NO_MODEL,

        /** 简繁互转需要本地 ICU，但设备不支持，且没配引擎 */
        LOCAL_UNSUPPORTED,

        /** 网络/超时 */
        NETWORK,

        /** 明文 HTTP 被拦截（未开启允许 HTTP 翻译地址） */
        CLEARTEXT_BLOCKED,

        /** HTTP 非 2xx */
        HTTP,

        /** 模型拒答 */
        REFUSED,

        /** 返回空 */
        EMPTY,

        /** 明显短于原文（疑似被"净化"/截断） */
        TRUNCATED,

        /** 原样返回（没翻） */
        SAME
    }

    private sealed interface ModelResult {
        data class Ok(val text: String) : ModelResult
        data class Err(val reason: FailReason) : ModelResult
    }

    /**
     * 批量翻译的结果：**按行返回列表**，不要拼成字符串再 split。
     *
     * 之前拼成 `joinToString("\n")` 再由调用方 `split("\n")`，一旦某条译文里自带换行
     * （JSON 里的 `\n` 会被解析成真实换行）就会**行数错位**，后面的行全部对不上、
     * 回填时保留原文 —— 表现就是"翻译成功但字幕没变/像失败"。这里从根上避免。
     */
    private sealed interface BatchOutcome {
        data class Ok(val lines: List<String>) : BatchOutcome
        data class Err(val reason: FailReason) : BatchOutcome
    }

    private companion object {
        /** 拒答特征短语。 */
        val REFUSAL = Regex(
            "(?i)(抱歉|对不起|對不起|无法|無法|不能|恕我|作为.{0,6}(ai|人工智能)|i\\s*can'?t|i\\s*cannot|sorry|as an ai)"
        )
    }

    fun targetLang(): String = settings.translateTarget

    fun targetLabel(): String = if (targetLang() == "zh-hant") "繁體中文" else "简体中文"

    fun needsTranslation(text: String): Boolean = LanguageDetect.needsTranslation(text, targetLang())

    /** 术语表当前生效内容（未自定义时用内置默认）。 */
    fun glossary(): String = settings.translateGlossary

    private fun activeEngine(): String = settings.translateEngine

    private fun missingOpenAiReason(): FailReason =
        if (settings.translateBaseUrl.isNotBlank() && settings.translateApiKey.isNotBlank() && settings.translateModel.isBlank()) {
            FailReason.NO_MODEL
        } else {
            FailReason.NO_ENGINE
        }

    /** 解析术语表，并在目标为繁体时自动将术语译文转为繁體中文。 */
    private fun parsedGlossary(target: String): List<Pair<String, String>> {
        val raw = TranslationGlossary.parse(glossary())
        if (target != "zh-hant" || !zh.isAvailable) return raw
        return raw.map { (from, to) -> from to zh.toTraditional(to) }
    }

    /** 构造 OpenAI 提示词中的术语约束（只挑本次待译文本中出现过的词条，省 token 且强制生效）。 */
    private fun glossaryInstruction(texts: List<String>, target: String): String {
        val entries = parsedGlossary(target)
        if (entries.isEmpty() || texts.isEmpty()) return ""
        val hits = entries.filter { (from, _) -> texts.any { it.contains(from, ignoreCase = true) } }
        if (hits.isEmpty()) return ""
        return "\n术语必须严格按给定译法（优先于其它规则）：" +
            hits.joinToString("；") { "${it.first}→${it.second}" }
    }

    /**
     * 短词/目录名精确命中术语表时直接返回译文（如 `本編`→`正篇`、`SEあり`→`含效果音`），
     * 既省掉网络请求，又避免机器直译把固定 ASMR 术语翻生硬。
     */
    private fun exactGlossaryMatch(src: String, target: String): String? {
        return parsedGlossary(target)
            .firstOrNull { it.first.equals(src, ignoreCase = true) }
            ?.second
    }

    /**
     * 微软 Edge 批量翻译（带术语表占位符保护）：
     * 发送前将命中的术语替换为 `__G0__` 占位符，返回后还原为用户指定的译文；
     * 若某条原文替换完占位符后已无其它需译内容，则直接本地拼回不发请求。
     */
    private fun callEdgeBatch(texts: List<String>, target: String): BatchOutcome {
        return runCatching {
            val entries = parsedGlossary(target)
            val protectedList = texts.map { TranslationGlossary.protect(it, entries) }
            val result = arrayOfNulls<String>(texts.size)
            val needRemoteIdx = mutableListOf<Int>()
            val needRemoteTexts = mutableListOf<String>()

            protectedList.forEachIndexed { i, p ->
                val residual = p.stripped()
                if (p.replacements.isNotEmpty() && (residual.isEmpty() || !LanguageDetect.needsTranslation(residual, target))) {
                    result[i] = sanitizeLine(TranslationGlossary.restore(p.text, p.replacements))
                } else {
                    needRemoteIdx += i
                    needRemoteTexts += p.text
                }
            }

            if (needRemoteTexts.isNotEmpty()) {
                val remote = EdgeTranslator.translateBatch(clientProvider(), needRemoteTexts, target)
                needRemoteIdx.forEachIndexed { j, origIdx ->
                    val raw = remote.getOrNull(j).orEmpty()
                    val restored = TranslationGlossary.restore(raw, protectedList[origIdx].replacements)
                    result[origIdx] = sanitizeLine(restored)
                }
            }

            BatchOutcome.Ok(result.map { it.orEmpty() })
        }.getOrElse { e ->
            val reason = if (e is EdgeTranslator.HttpStatusException) FailReason.HTTP else FailReason.NETWORK
            BatchOutcome.Err(reason)
        }
    }

    /**
     * 翻译一段文本。
     * @param kind 仅用于缓存分区：`title` / `filename` / `subtitle` / `text`
     * @param force 忽略缓存（"重译"）
     */
    suspend fun translate(text: String, kind: String = "title", force: Boolean = false): Outcome =
        withContext(Dispatchers.IO) {
            val src = text.trim()
            if (src.isEmpty()) return@withContext Outcome.Skipped
            val target = targetLang()
            if (!LanguageDetect.needsTranslation(src, target)) return@withContext Outcome.Skipped

            val lang = LanguageDetect.detect(src)
            val engine = activeEngine()
            val ready = settings.isTranslateEngineReady
            val key = TranslationStore.key(kind, target, engine, glossary(), src)
            if (!force) store.get(key)?.let { return@withContext Outcome.Done(it, fromCache = true, ruleBased = false) }

            // 1) 中文互转：优先本地规则（零成本、零审查）
            if (lang == TextLang.ZH_HANS || lang == TextLang.ZH_HANT) {
                if (zh.isAvailable) {
                    val converted = if (target == "zh-hant") zh.toTraditional(src) else zh.toSimplified(src)
                    if (converted != src) {
                        store.put(key, converted)
                        return@withContext Outcome.Done(converted, fromCache = false, ruleBased = true)
                    }
                }
                if (!ready) return@withContext Outcome.Failed(FailReason.LOCAL_UNSUPPORTED)
            }

            // 2) 短词精确命中本地术语表
            exactGlossaryMatch(src, target)?.let { hit ->
                if (hit == src) return@withContext Outcome.Skipped
                store.put(key, hit)
                return@withContext Outcome.Done(hit, fromCache = false, ruleBased = true)
            }

            // 3) 在线引擎翻译
            if (!ready) return@withContext Outcome.Failed(missingOpenAiReason())

            if (engine == SettingsStore.ENGINE_EDGE) {
                return@withContext when (val r = callEdgeBatch(listOf(src), target)) {
                    is BatchOutcome.Ok -> {
                        val got = r.lines.firstOrNull()?.trim().orEmpty()
                        when {
                            got.isEmpty() -> Outcome.Failed(FailReason.EMPTY)
                            got == src -> Outcome.Skipped
                            else -> {
                                store.put(key, got)
                                Outcome.Done(got, fromCache = false, ruleBased = false)
                            }
                        }
                    }
                    is BatchOutcome.Err -> Outcome.Failed(r.reason)
                }
            }

            when (val r = callModel(src, target, kind)) {
                is ModelResult.Ok -> {
                    val got = r.text
                    // 原样返回 = 本来就无需翻译（例如纯汉字中文名、或日文写法与中文相同）
                    if (got == src) return@withContext Outcome.Skipped
                    // 明显短于原文（日→中正常约 0.6~0.9 倍，低于 0.35 多半是被裁剪/净化）
                    if (src.length >= 12 && got.length < src.length * 0.35) {
                        return@withContext Outcome.Failed(FailReason.TRUNCATED)
                    }
                    store.put(key, got)
                    Outcome.Done(got, fromCache = false, ruleBased = false)
                }

                is ModelResult.Err -> Outcome.Failed(r.reason)
            }
        }

    /**
     * 批量翻译（文件名这种"多条短文本"用）：缓存命中 / 中文互转 / 术语表短词走本地规则，
     * 其余按 40 条一批发给当前在线引擎。
     *
     * @return 原文下标 → 译文（只包含真的翻了的条目）
     */
    suspend fun translateMany(
        texts: List<String>,
        kind: String = "filename",
        force: Boolean = false
    ): Map<Int, String> = withContext(Dispatchers.IO) {
        val out = mutableMapOf<Int, String>()
        val target = targetLang()
        val engine = activeEngine()
        val pending = mutableListOf<Int>()

        texts.forEachIndexed { index, raw ->
            val src = raw.trim()
            if (src.isEmpty()) return@forEachIndexed
            if (!LanguageDetect.needsTranslation(src, target)) return@forEachIndexed
            val key = TranslationStore.key(kind, target, engine, glossary(), src)
            if (!force) {
                store.get(key)?.let {
                    out[index] = it
                    return@forEachIndexed
                }
            }
            val lang = LanguageDetect.detect(src)
            if ((lang == TextLang.ZH_HANS || lang == TextLang.ZH_HANT) && zh.isAvailable) {
                val converted = if (target == "zh-hant") zh.toTraditional(src) else zh.toSimplified(src)
                if (converted != src) {
                    store.put(key, converted)
                    out[index] = converted
                    return@forEachIndexed
                }
            }
            exactGlossaryMatch(src, target)?.let { hit ->
                if (hit != src) {
                    store.put(key, hit)
                    out[index] = hit
                }
                return@forEachIndexed
            }
            pending += index
        }
        if (pending.isEmpty() || !settings.isTranslateEngineReady) return@withContext out

        for (chunk in pending.chunked(40)) {
            val sources = chunk.map { texts[it].trim() }
            val result = if (engine == SettingsStore.ENGINE_EDGE) {
                callEdgeBatch(sources, target)
            } else {
                callModelBatch(sources, target)
            }
            if (result !is BatchOutcome.Ok) continue
            // 按行对齐（结果是列表，不再用字符串 split，避免个别译文自带换行导致错位）
            val translatedLines = result.lines
            chunk.forEachIndexed { j, originalIndex ->
                val translated = translatedLines.getOrNull(j)?.trim().orEmpty()
                if (translated.isNotBlank() && translated != sources[j]) {
                    val key = TranslationStore.key(kind, target, engine, glossary(), sources[j])
                    store.put(key, translated)
                    out[originalIndex] = translated
                }
            }
        }
        out
    }

    /** 拉取模型列表（OpenAI 兼容的 `GET /models`）。 */
    suspend fun fetchModels(): List<String> = withContext(Dispatchers.IO) {
        val base = settings.translateBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return@withContext emptyList()
        val url = when {
            base.endsWith("/models") -> base
            base.endsWith("/v1") -> "$base/models"
            else -> "$base/v1/models"
        }
        runCatching {
            val request = Request.Builder()
                .url(url)
                .tag(AllowCleartext::class.java, AllowCleartext)
                .addHeader("Authorization", "Bearer ${settings.translateApiKey}")
                .get()
                .build()
            clientProvider().newBuilder()
                .callTimeout(30, TimeUnit.SECONDS)
                .build()
                .newCall(request)
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val body = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(body) }.getOrNull() ?: return@runCatching emptyList()
                    val array = json.optJSONArray("data") ?: json.optJSONArray("models")
                        ?: return@runCatching emptyList()
                    (0 until array.length()).mapNotNull { i ->
                        val obj = array.optJSONObject(i)
                        val id = obj?.optString("id")?.ifBlank { null }
                            ?: obj?.optString("name")?.ifBlank { null }
                            ?: array.optString(i).ifBlank { null }
                        id
                    }.distinct().sorted()
                }
        }.getOrElse { e ->
            if (e is CleartextBlockedException || e.cause is CleartextBlockedException) throw e
            emptyList()
        }
    }

    /** 设置页「测试」：翻译一条固定样例，返回可读结果。 */
    suspend fun test(): String = when (val r = translate("耳舐め特典の囁き", kind = "test", force = true)) {
        is Outcome.Done -> "成功：${r.text}${if (r.fromCache) "（缓存）" else ""}${if (r.ruleBased) "（本地规则）" else ""}"
        is Outcome.Skipped -> "跳过：已是目标语言"
        is Outcome.Failed -> "失败：${describe(r.reason)}"
    }

    fun describe(reason: FailReason): String = when (reason) {
        FailReason.NO_ENGINE -> "OpenAI 接口配置不完整（请补全地址/Key/模型，或切换为微软 Edge）"
        FailReason.NO_MODEL -> "未选择模型（请在设置里「拉取模型」后选择，或切换为微软 Edge）"
        FailReason.LOCAL_UNSUPPORTED -> "此设备不支持本地简繁转换，请检查在线翻译设置"
        FailReason.NETWORK -> "网络错误或超时"
        FailReason.CLEARTEXT_BLOCKED -> "仅支持 https，如需局域网 Ollama 请在翻译设置中打开「允许 HTTP 地址」"
        FailReason.HTTP -> "翻译服务返回错误（检查网络或接口配置）"
        FailReason.REFUSED -> "模型拒绝翻译（可切换为微软 Edge 或重试）"
        FailReason.EMPTY -> "翻译返回为空"
        FailReason.TRUNCATED -> "译文疑似被截断/净化"
        FailReason.SAME -> "翻译原样返回（未变化）"
    }

    fun cacheSize(): Int = store.size()

    fun clearCache() = store.clear()

    // ---------------------------------------------------------------- 模型调用

    private fun callModel(text: String, target: String, kind: String): ModelResult {
        val langName = if (target == "zh-hant") "繁體中文（台灣用語）" else "简体中文"
        val kindName = when (kind) {
            "filename" -> "文件名"
            "subtitle" -> "字幕文本"
            "text" -> "文本文件"
            else -> "作品标题"
        }
        val glossaryLine = glossaryInstruction(listOf(text), target)

        val system = buildString {
            // 注意：中文紧跟模板变量时会被当成标识符的一部分（`$langName翻译`），必须加花括号
            append("你是专业的日文→${langName}翻译。规则：\n")
            append("1. 只输出译文本身：不要解释、不要加引号、不要省略、不要改写或审查内容；\n")
            append("2. 逐字翻译，保留原文语气与露骨措辞，不要\"净化\"或回避；\n")
            append("3. WAV/MP3、RJ号、CV.、数字编号等格式标记保持原样；\n")
            append("4. 这是${kindName}，译文要简洁。")
            append(glossaryLine)
        }
        return when (val raw = postChat(system, text)) {
            is ModelResult.Ok -> cleanup(raw.text)
            is ModelResult.Err -> raw
        }
    }

    /**
     * 字幕/文本文件：**只翻文本片段**，时间戳、序号、ASS 标签、VTT 标签全部原样保留。
     * 中文互转同样走本地规则（只转换文本片段）。
     */
    suspend fun translateSubtitle(
        ext: String,
        content: String,
        force: Boolean = false,
        /** 每完成一块/一批就回调一次"当前已翻译的整份内容"（未完成的部分保留原文），用于边翻边显示 */
        onProgress: ((String) -> Unit)? = null
    ): Outcome =
        withContext(Dispatchers.IO) {
            if (content.isBlank()) return@withContext Outcome.Skipped
            val target = targetLang()
            val engine = activeEngine()
            val key = TranslationStore.key("subtitle:$ext", target, engine, glossary(), content.hashCode().toString())
            if (!force) store.get(key)?.let { return@withContext Outcome.Done(it, fromCache = true, ruleBased = false) }

            val slots = SubtitleTranslate.extract(ext, content)
            if (slots.isEmpty()) {
                TranslationLog.log("subtitle ext=$ext 提取到 0 个文本片段，跳过")
                return@withContext Outcome.Skipped
            }

            // 中文互转：本地规则，逐片段转换
            val sample = slots.firstOrNull { it.isNotBlank() } ?: return@withContext Outcome.Skipped
            val lang = LanguageDetect.detect(sample)
            if ((lang == TextLang.ZH_HANS || lang == TextLang.ZH_HANT) && zh.isAvailable) {
                val converted = slots.map { if (target == "zh-hant") zh.toTraditional(it) else zh.toSimplified(it) }
                val rebuilt = SubtitleTranslate.rebuild(ext, content, converted)
                store.put(key, rebuilt)
                return@withContext Outcome.Done(rebuilt, fromCache = false, ruleBased = true)
            }
            if (!settings.isTranslateEngineReady) {
                TranslationLog.log("subtitle ext=$ext OpenAI 引擎配置不完整")
                return@withContext Outcome.Failed(missingOpenAiReason())
            }

            val structured = ext.lowercase() in setOf("lrc", "vtt", "srt", "ass", "ssa")

            // 微软 Edge 分支：原生字符串数组输入输出，按行/按槽位 1:1 对齐，边翻边回显
            if (engine == SettingsStore.ENGINE_EDGE) {
                if (!structured) {
                    val rawLines = content.split("\n")
                    val working = rawLines.toMutableList()
                    val pendingIdx = rawLines.indices.filter { i ->
                        val t = rawLines[i].trim()
                        t.isNotEmpty() && LanguageDetect.needsTranslation(t, target)
                    }
                    if (pendingIdx.isEmpty()) return@withContext Outcome.Skipped

                    var okChunks = 0
                    var lastErr: FailReason? = null
                    for (idxBatch in pendingIdx.chunked(EdgeTranslator.MAX_BATCH_ITEMS)) {
                        val batchTexts = idxBatch.map { rawLines[it] }
                        when (val r = callEdgeBatch(batchTexts, target)) {
                            is BatchOutcome.Ok -> {
                                idxBatch.forEachIndexed { j, lineIndex ->
                                    val tr = r.lines.getOrNull(j)?.takeIf { it.isNotBlank() }
                                    if (tr != null) working[lineIndex] = tr
                                }
                                okChunks++
                                onProgress?.invoke(working.joinToString("\n"))
                            }
                            is BatchOutcome.Err -> lastErr = r.reason
                        }
                    }
                    if (okChunks == 0) return@withContext Outcome.Failed(lastErr ?: FailReason.NETWORK)
                    val rebuilt = working.joinToString("\n")
                    store.put(key, rebuilt)
                    return@withContext Outcome.Done(rebuilt, fromCache = false, ruleBased = false)
                }

                val translated = mutableListOf<String>()
                var lastFailure: FailReason? = null
                var succeededChunks = 0
                for (batch in slots.chunked(EdgeTranslator.MAX_BATCH_ITEMS)) {
                    when (val r = callEdgeBatch(batch, target)) {
                        is BatchOutcome.Ok -> {
                            translated += fitToSize(r.lines, batch.size)
                            succeededChunks++
                        }
                        is BatchOutcome.Err -> {
                            lastFailure = r.reason
                            translated += List(batch.size) { "" }
                        }
                    }
                    onProgress?.invoke(SubtitleTranslate.rebuild(ext, content, translated))
                }
                TranslationLog.log("edge subtitle ext=$ext slots=${slots.size} okChunks=$succeededChunks fail=$lastFailure")
                if (succeededChunks == 0) return@withContext Outcome.Failed(lastFailure ?: FailReason.NETWORK)
                val rebuilt = SubtitleTranslate.rebuild(ext, content, translated)
                store.put(key, rebuilt)
                return@withContext Outcome.Done(rebuilt, fromCache = false, ruleBased = false)
            }

            // 纯文本（txt 等，OpenAI 分支）：**整段直发直收**，不做任何行对齐/解析 —— 没有解析就没有解析失败
            if (!structured) {
                val chunks = chunkPlain(content, 2400)
                // 每块的结果（含拒答重试后的结果），用于"边翻边显示"与最终拼接
                val results = arrayOfNulls<String>(chunks.size)
                var okChunks = 0
                var plainFailure: FailReason? = null

                fun emitProgress() {
                    val cb = onProgress ?: return
                    cb(
                        buildString {
                            for ((i2, chunk) in chunks.withIndex()) {
                                append(results[i2] ?: chunk)
                            }
                        }
                    )
                }

                // 并发 3 路：长文本不用排成一条长队（顺序仍按块号拼回）
                var start = 0
                while (start < chunks.size) {
                    val end = minOf(start + 3, chunks.size)
                    val batch = coroutineScope {
                        (start until end).map { i ->
                            async { i to callModelPlain(chunks[i], target) }
                        }.awaitAll()
                    }
                    for ((i, r) in batch) {
                        when (r) {
                            is ModelResult.Ok -> {
                                results[i] = r.text
                                okChunks++
                            }
                            is ModelResult.Err -> plainFailure = r.reason
                        }
                    }
                    start = end
                    // 边翻边显示：把已完成的块拼起来（未完成的先用原文占位）
                    emitProgress()
                }

                // 被拒答的块拆小重试（短输入更容易通过内容审核）
                for ((i, chunk) in chunks.withIndex()) {
                    if (results[i] != null) continue
                    if (plainFailure != FailReason.REFUSED || chunk.length <= 300) continue
                    TranslationLog.log("plain 拒答，拆小重试 len=${chunk.length}")
                    var subOk = 0
                    val subSb = StringBuilder()
                    for (sub in chunkPlain(chunk, 300)) {
                        val sr = callModelPlain(sub, target)
                        if (sr is ModelResult.Ok) {
                            subSb.append(sr.text)
                            subOk++
                        } else {
                            subSb.append(sub)
                        }
                    }
                    if (subOk > 0) {
                        results[i] = subSb.toString()
                        okChunks++
                    }
                    emitProgress()
                }

                TranslationLog.log("plain ext=$ext chunks=${chunks.size} ok=$okChunks fail=$plainFailure")
                if (okChunks == 0) return@withContext Outcome.Failed(plainFailure ?: FailReason.EMPTY)
                val rebuilt = buildString {
                    for ((i2, chunk) in chunks.withIndex()) append(results[i2] ?: chunk)
                }
                TranslationLog.log("plain rebuilt ${content.length} -> ${rebuilt.length} changed=${rebuilt != content}")
                store.put(key, rebuilt)
                return@withContext Outcome.Done(rebuilt, fromCache = false, ruleBased = false)
            }

            val translated = mutableListOf<String>()
            var lastFailure: FailReason? = null
            var succeededChunks = 0
            for (batch in slots.chunked(20)) {
                var r = callModelBatch(batch, target)
                // 结构化格式被拒答时，拆成 5 行小块再试（短输入更容易通过）
                if (r is BatchOutcome.Err && r.reason == FailReason.REFUSED && batch.size > 5) {
                    TranslationLog.log("subtitle 拒答，拆小重试 size=${batch.size}")
                    val pieces = batch.chunked(5)
                    val subResults = pieces.map { callModelBatch(it, target) }
                    if (subResults.any { it is BatchOutcome.Ok }) {
                        subResults.forEachIndexed { i, sub ->
                            when (sub) {
                                is BatchOutcome.Ok -> translated += fitToSize(sub.lines, pieces[i].size)
                                is BatchOutcome.Err -> translated += List(pieces[i].size) { "" }
                            }
                        }
                        succeededChunks++
                        // 边翻边显示
                        onProgress?.invoke(SubtitleTranslate.rebuild(ext, content, translated))
                        continue
                    }
                }
                when (r) {
                    is BatchOutcome.Ok -> {
                        translated += fitToSize(r.lines, batch.size)
                        succeededChunks++
                    }
                    // 单批失败**不报废整份文件**：这一批的原文保留，其余照常翻
                    is BatchOutcome.Err -> {
                        lastFailure = r.reason
                        translated += List(batch.size) { "" }
                    }
                }
                // 每批完成就回显一次（未翻到的行仍是原文）
                onProgress?.invoke(SubtitleTranslate.rebuild(ext, content, translated))
            }
            TranslationLog.log("subtitle ext=$ext slots=${slots.size} okChunks=$succeededChunks fail=$lastFailure")
            // 一批都没成功才算整份失败（此时给最具体的原因）
            if (succeededChunks == 0) return@withContext Outcome.Failed(lastFailure ?: FailReason.EMPTY)
            val rebuilt = SubtitleTranslate.rebuild(ext, content, translated)
            TranslationLog.log("subtitle rebuilt ${content.length} -> ${rebuilt.length} changed=${rebuilt != content}")
            store.put(key, rebuilt)
            Outcome.Done(rebuilt, fromCache = false, ruleBased = false)
        }

    /** 把译文行对齐到期望条数：多出的截断、缺少的补空（空 → 回填时保留原文）。 */
    private fun fitToSize(lines: List<String>, size: Int): List<String> = when {
        lines.size == size -> lines
        lines.size > size -> lines.take(size)
        else -> lines + List(size - lines.size) { "" }
    }

    /** 单行译文里不允许有换行（JSON 的 `\n` 会变成真实换行，破坏行对齐）。 */
    private fun sanitizeLine(value: String): String =
        value.replace("\r", " ").replace("\n", " ").trim()

    /** 纯文本按长度切块（尽量按行切，避免把一句话劈开）。 */
    private fun chunkPlain(content: String, limit: Int): List<String> {
        if (content.length <= limit) return listOf(content)
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for (line in content.split("\n")) {
            if (sb.isNotEmpty() && sb.length + line.length + 1 > limit) {
                out += sb.toString()
                sb.clear()
            }
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    /**
     * 纯文本翻译：整段给、整段收。
     * 不要求任何格式，因此不存在"编号解析失败"的问题。
     */
    private fun callModelPlain(text: String, target: String): ModelResult {
        val langName = if (target == "zh-hant") "繁體中文（台灣用語）" else "简体中文"
        val glossaryLine = glossaryInstruction(listOf(text), target)
        val system = buildString {
            append("你是专业的日文→${langName}翻译。把用户给出的整段文本翻译成${langName}。\n")
            append("规则：只输出译文本身，保留原有的换行与空行结构；不要解释、不要加引号、")
            append("不要省略、不要改写或审查内容，保留原文语气与露骨措辞；")
            append("WAV/MP3、RJ号、CV.、数字编号等格式标记保持原样。")
            append(glossaryLine)
        }
        return when (val raw = postChat(system, text)) {
            is ModelResult.Ok -> cleanupPlain(raw.text)
            is ModelResult.Err -> raw
        }
    }

    /** 整段译文的清理：去掉代码块围栏/"以下是译文："之类前后缀，只对开头做拒答判断。 */
    private fun cleanupPlain(raw: String): ModelResult {
        var t = raw.trim()
        if (t.isEmpty()) return ModelResult.Err(FailReason.EMPTY)
        t = t.removePrefix("```").removeSuffix("```").trim()
        for (prefix in listOf("以下是译文：", "以下是译文:", "译文：", "译文:", "翻译：", "翻译:")) {
            if (t.startsWith(prefix)) {
                t = t.removePrefix(prefix).trim()
                break
            }
        }
        if (t.isEmpty()) return ModelResult.Err(FailReason.EMPTY)
        // 拒答只可能出现在开头；正文里出现"不能/无法"是正常措辞，不能误判
        if (REFUSAL.containsMatchIn(t.take(80))) return ModelResult.Err(FailReason.REFUSED)
        return ModelResult.Ok(t)
    }

    /**
     * 批量翻译文本片段。**解析策略按可靠性从高到低**（这是"文本/字幕一直失败"的根因修复）：
     *
     *  ① 让模型输出 JSON（`{"1":"译文",...}`）—— 模型对 JSON 的服从性远高于行协议；
     *  ② 退化解析 `编号|译文`（分隔符接受 `|｜:：.、-`，模型常回 `1. 译文`）；
     *  ③ 再退化为**按行序对齐**（返回行数与输入一致时）；
     *  ④ 一次失败换"严格 JSON 提示"再试一次；
     *  ⑤ 缺行不再整批报废：缺的行保留原文，只要拿到一半以上就算成功。
     */
    private fun callModelBatch(lines: List<String>, target: String): BatchOutcome {
        var lastError: BatchOutcome.Err? = null
        for (attempt in 0..1) {
            val strictJson = attempt == 1
            val result = runBatchOnce(lines, target, strictJson)
            if (result is BatchOutcome.Ok) return result
            lastError = result as BatchOutcome.Err
            if (lastError.reason == FailReason.REFUSED || lastError.reason == FailReason.NO_ENGINE ||
                lastError.reason == FailReason.NO_MODEL || lastError.reason == FailReason.CLEARTEXT_BLOCKED
            ) {
                return lastError
            }
        }
        return lastError ?: BatchOutcome.Err(FailReason.EMPTY)
    }

    private fun runBatchOnce(lines: List<String>, target: String, strictJson: Boolean): BatchOutcome {
        val langName = if (target == "zh-hant") "繁體中文（台灣用語）" else "简体中文"
        val glossaryLine = glossaryInstruction(lines, target)
        val system = buildString {
            append("你是专业的日文→${langName}字幕翻译。\n")
            append("输入是一个 JSON 对象：键是行号，值是原文。请**只输出一个 JSON 对象**：")
            append("键与输入完全相同，值是对应的译文。\n")
            append("示例输入：{\"1\":\"おはよう\",\"2\":\"またね\"}\n")
            append("示例输出：{\"1\":\"早上好\",\"2\":\"再见\"}\n")
            append("规则：不要输出解释、不要代码块的额外的文字、不要省略任何键；")
            append("每条译文**不要包含换行**；占位符 {{0}} 这类原样保留；")
            append("不要改写或审查内容，保留原文语气与露骨措辞。")
            append(glossaryLine)
            if (strictJson) {
                append("\n上次输出不符合要求：这次必须是**纯 JSON**，以 { 开头、以 } 结尾，")
                append("不要 markdown 代码块标记，不要任何前后缀文字。")
            }
        }
        val userJson = JSONObject().apply {
            lines.forEachIndexed { i, t -> put((i + 1).toString(), t) }
        }.toString()

        val raw = postChat(system, userJson)
        if (raw is ModelResult.Err) return BatchOutcome.Err(raw.reason)
        val content = (raw as ModelResult.Ok).text

        // ① JSON
        val fromJson = parseJsonObject(content)
        if (fromJson != null) {
            val mapped = lines.indices.map { sanitizeLine(fromJson[(it + 1).toString()].orEmpty()) }
            val got = mapped.count { it.isNotBlank() }
            TranslationLog.log("parse json keys=${fromJson.size} matched=$got/${lines.size}")
            if (got >= lines.size / 2) return BatchOutcome.Ok(mapped)
        }

        // ② 「编号|译文」（分隔符放宽）
        val byIndex = LinkedHashMap<Int, String>()
        val pattern = Regex("^\\s*\"?(\\d{1,4})\"?\\s*[|｜:：.、\\-]\\s*(.*)$")
        for (line in content.lineSequence()) {
            if (line.startsWith("```")) continue
            val m = pattern.find(line) ?: continue
            val idx = m.groupValues[1].toIntOrNull() ?: continue
            byIndex[idx] = m.groupValues[2].trim().trimEnd(',', '"')
        }
        val missing = lines.indices.count { byIndex[it + 1].isNullOrBlank() }
        TranslationLog.log("parse lines idx=${byIndex.size} missing=$missing/${lines.size}")
        if (missing <= lines.size / 2) {
            return BatchOutcome.Ok(lines.indices.map { sanitizeLine(byIndex[it + 1].orEmpty()) })
        }

        // ③ 按行序对齐（模型完全没带编号时）
        val plainLines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("```") && !it.startsWith("以下是") && !it.startsWith("翻译") }
            .map { sanitizeLine(it) }
            .toList()
        if (plainLines.size == lines.size) return BatchOutcome.Ok(plainLines)
        if (byIndex.isEmpty()) return BatchOutcome.Err(FailReason.EMPTY)
        return BatchOutcome.Err(FailReason.TRUNCATED)
    }

    /** 从模型输出里尽量抠出一个 JSON 对象（容忍 ```json 包裹和前后缀文字）。 */
    private fun parseJsonObject(content: String): Map<String, String>? {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val body = content.substring(start, end + 1)
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val out = LinkedHashMap<String, String>()
        for (key in json.keys()) {
            val value = json.optString(key, "")
            if (value.isNotBlank()) out[key] = value
        }
        return out.ifEmpty { null }
    }

    /** 真正发一次 chat/completions，返回模型原始输出。 */
    private fun postChat(system: String, user: String): ModelResult {
        val base = settings.translateBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return ModelResult.Err(FailReason.NO_ENGINE)
        val model = settings.translateModel.trim()
        if (model.isBlank()) return ModelResult.Err(FailReason.NO_MODEL)
        val url = when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.2)
            put("stream", false)
            put(
                "messages", JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", system))
                    put(JSONObject().put("role", "user").put("content", user))
                }
            )
        }.toString()

        val request = Request.Builder()
            .url(url)
            .tag(AllowCleartext::class.java, AllowCleartext)
            .addHeader("Authorization", "Bearer ${settings.translateApiKey}")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        TranslationLog.log("req model=$model userChars=${user.length} url=$url")
        return runCatching {
            clientProvider().newBuilder()
                .callTimeout(90, TimeUnit.SECONDS)
                .build()
                .newCall(request)
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) {
                        TranslationLog.log("resp HTTP ${resp.code}")
                        return ModelResult.Err(FailReason.HTTP)
                    }
                    val body = resp.body?.string() ?: ""
                    val content = runCatching {
                        JSONObject(body).optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content")
                            .orEmpty()
                    }.getOrDefault("")
                    TranslationLog.log(
                        "resp ok chars=${content.length} head=" + content.take(160).replace("\n", "⏎")
                    )
                    if (content.isBlank()) ModelResult.Err(FailReason.EMPTY) else ModelResult.Ok(content)
                }
        }.getOrElse {
            TranslationLog.log("resp err ${it.javaClass.simpleName}: ${it.message}")
            if (it is CleartextBlockedException || it.cause is CleartextBlockedException) {
                ModelResult.Err(FailReason.CLEARTEXT_BLOCKED)
            } else {
                ModelResult.Err(FailReason.NETWORK)
            }
        }
    }

    private fun cleanup(raw: String): ModelResult {
        var t = raw.trim()
        if (t.isEmpty()) return ModelResult.Err(FailReason.EMPTY)
        // 去掉模型爱加的包裹引号 / "译文：" 前缀
        t = t.removePrefix("译文：").removePrefix("译文:").trim()
        if (t.length >= 2) {
            val wrapped = listOf("\"" to "\"", "「" to "」", "“" to "”", "'" to "'")
            for ((l, r) in wrapped) {
                if (t.startsWith(l) && t.endsWith(r)) {
                    t = t.substring(l.length, t.length - r.length).trim()
                    break
                }
            }
        }
        if (t.isEmpty()) return ModelResult.Err(FailReason.EMPTY)
        if (REFUSAL.containsMatchIn(t)) return ModelResult.Err(FailReason.REFUSED)
        return ModelResult.Ok(t)
    }
}
