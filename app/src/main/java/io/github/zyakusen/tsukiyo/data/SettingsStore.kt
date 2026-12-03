package io.github.zyakusen.tsukiyo.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 应用设置，基于 SharedPreferences 存储。
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        // 清理已移除的代理配置（含可能残留的代理口令）
        prefs.edit()
            .remove("proxyEnabled")
            .remove("proxyProtocol")
            .remove("proxyServer")
            .remove("proxyPort")
            .remove("proxyUsername")
            .remove("proxyPassword")
            .apply()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.asmr-200.com"
        val MIRRORS = listOf(
            "https://api.asmr-200.com",
            "https://api.asmr.one",
            "https://api.asmr-100.com",
            "https://api.asmr-300.com"
        )
        const val QUALITY_LOW = "low"
        const val QUALITY_HIGH = "high"

        // 效果音偏好：三态（替代旧的布尔 sePreference）
        const val SE_MODE_ANY = "any"
        const val SE_MODE_WITH = "with"
        const val SE_MODE_WITHOUT = "without"

        // 翻译引擎
        const val ENGINE_EDGE = "edge"
        const val ENGINE_OPENAI = "openai"

        // 详情页相似作品本地策略：三态
        const val SIMILAR_MODE_OFF = "off"
        const val SIMILAR_MODE_FALLBACK = "fallback"
        const val SIMILAR_MODE_ALWAYS = "always"

        /**
         * 读取效果音偏好模式，并兼容旧键。
         *
         * 旧开关 `sePreference` 在旧版里**几乎不生效**（实测 405 部作品中 94.8% 的结果
         * 不因它而改变），所以无论它当时是开是关，都迁移为 `with`；
         * 否则升级后新的 SE 逻辑会完全不起作用，用户会以为"没修好"。
         * 需要"不限"的用户可以在设置里显式选择。
         */
        fun readSeMode(prefs: android.content.SharedPreferences): String {
            prefs.getString("seMode", null)?.let { return it }
            return SE_MODE_WITH
        }

        /**
         * 音频类型偏好顺序的可选集合，**顺序取自 asmr.one 网站设置的默认值**
         * （`audioTypePreference: ["mp3","flac","wav","opus","m4a","aac"]`），
         * 这样默认行为与网页端一致：优先 mp3（体积小、起播快），再考虑无损。
         * 与网站的另一处一致：网站上同一扩展名内是**按码率从高到低**挑（我们由智能路径的格式比较承担）。
         */
        val AUDIO_TYPES = listOf("mp3", "flac", "wav", "opus", "m4a", "aac")
        val DEFAULT_AUDIO_ORDER = AUDIO_TYPES.joinToString(",")
    }

    private val _state = MutableStateFlow(SettingsState.load(prefs))
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    var baseUrl: String
        get() = prefs.getString("baseUrl", DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
        set(value) {
            prefs.edit().putString("baseUrl", value).apply()
            _state.value = _state.value.copy(baseUrl = value)
        }

    var audioQuality: String
        get() = prefs.getString("audioQuality", QUALITY_LOW) ?: QUALITY_LOW
        set(value) {
            prefs.edit().putString("audioQuality", value).apply()
            _state.value = _state.value.copy(audioQuality = value)
        }

    var showNsfw: Boolean
        get() = prefs.getBoolean("showNsfw", true)
        set(value) {
            prefs.edit().putBoolean("showNsfw", value).apply()
            _state.value = _state.value.copy(showNsfw = value)
        }

    var subtitlesOnly: Boolean
        get() = prefs.getBoolean("subtitlesOnly", false)
        set(value) {
            prefs.edit().putBoolean("subtitlesOnly", value).apply()
            _state.value = _state.value.copy(subtitlesOnly = value)
        }

    var defaultSort: String
        get() = prefs.getString("defaultSort", "create_date") ?: "create_date"
        set(value) {
            prefs.edit().putString("defaultSort", value).apply()
            _state.value = _state.value.copy(defaultSort = value)
        }

    var tagLanguage: String
        get() = prefs.getString("tagLanguage", "zh-cn") ?: "zh-cn"
        set(value) {
            prefs.edit().putString("tagLanguage", value).apply()
            _state.value = _state.value.copy(tagLanguage = value)
        }

    var showPopularAtHome: Boolean
        get() = prefs.getBoolean("showPopularAtHome", true)
        set(value) {
            prefs.edit().putBoolean("showPopularAtHome", value).apply()
            _state.value = _state.value.copy(showPopularAtHome = value)
        }

    var showRecommendAtHome: Boolean
        get() = prefs.getBoolean("showRecommendAtHome", true)
        set(value) {
            prefs.edit().putBoolean("showRecommendAtHome", value).apply()
            _state.value = _state.value.copy(showRecommendAtHome = value)
        }

    /** 登录后是否使用客户端本地个性化推荐代替官方「推荐作品」。 */
    var useLocalRecommend: Boolean
        get() = prefs.getBoolean("useLocalRecommend", false)
        set(value) {
            prefs.edit().putBoolean("useLocalRecommend", value).apply()
            _state.value = _state.value.copy(useLocalRecommend = value)
        }

    /** 详情页相似作品本地策略：`off`（仅官方）/ `fallback`（默认，官方无结果时补全）/ `always`（始终本地）。 */
    var localSimilarMode: String
        get() = when (prefs.getString("localSimilarMode", SIMILAR_MODE_FALLBACK)) {
            SIMILAR_MODE_OFF -> SIMILAR_MODE_OFF
            SIMILAR_MODE_ALWAYS -> SIMILAR_MODE_ALWAYS
            else -> SIMILAR_MODE_FALLBACK
        }
        set(value) {
            prefs.edit().putString("localSimilarMode", value).apply()
            _state.value = _state.value.copy(localSimilarMode = value)
        }

    /** 本地推荐与本地相似作品是否开启高口碑优先筛选（贝叶斯评分 + 下载热度过滤）。 */
    var localRecommendHighQuality: Boolean
        get() = prefs.getBoolean("localRecommendHighQuality", true)
        set(value) {
            prefs.edit().putBoolean("localRecommendHighQuality", value).apply()
            _state.value = _state.value.copy(localRecommendHighQuality = value)
        }

    // 快进 30s / 后退 5s：与 asmr.one 网站设置默认值一致（forwardSeekTime=30、rewindSeekTime=5）
    var forwardSeekSeconds: Int
        get() = prefs.getInt("forwardSeekSeconds", 30)
        set(value) {
            prefs.edit().putInt("forwardSeekSeconds", value).apply()
            _state.value = _state.value.copy(forwardSeekSeconds = value)
        }

    var rewindSeekSeconds: Int
        get() = prefs.getInt("rewindSeekSeconds", 5)
        set(value) {
            prefs.edit().putInt("rewindSeekSeconds", value).apply()
            _state.value = _state.value.copy(rewindSeekSeconds = value)
        }

    var audioTypeOrder: List<String>
        get() {
            val raw = prefs.getString("audioTypeOrder", DEFAULT_AUDIO_ORDER) ?: DEFAULT_AUDIO_ORDER
            val order = raw.split(",").filter { it.isNotBlank() }
            return if (order.isEmpty()) AUDIO_TYPES else order
        }
        set(value) {
            prefs.edit().putString("audioTypeOrder", value.joinToString(",")).apply()
            _state.value = _state.value.copy(audioTypeOrder = value)
        }

    var smartPathEnabled: Boolean
        get() = prefs.getBoolean("smartPathEnabled", true)
        set(value) {
            prefs.edit().putBoolean("smartPathEnabled", value).apply()
            _state.value = _state.value.copy(smartPathEnabled = value)
        }

    var seMode: String
        get() = readSeMode(prefs)
        set(value) {
            prefs.edit().putString("seMode", value).apply()
            _state.value = _state.value.copy(seMode = value)
        }

    var themeMode: String
        get() = prefs.getString("themeMode", "system") ?: "system"
        set(value) {
            prefs.edit().putString("themeMode", value).apply()
            _state.value = _state.value.copy(themeMode = value)
        }

    var exportDirUri: String
        get() = prefs.getString("exportDirUri", "") ?: ""
        set(value) {
            prefs.edit().putString("exportDirUri", value).apply()
            _state.value = _state.value.copy(exportDirUri = value)
        }

    var lastMirrorCheckAt: Long
        get() = prefs.getLong("lastMirrorCheckAt", 0)
        set(value) {
            prefs.edit().putLong("lastMirrorCheckAt", value).apply()
        }

    /**
     * 用户点了「不再提示」的那个版本号。
     *
     * 语义是**只忽略这一个版本**：判断用的是"最新版本 != 已忽略版本"，
     * 所以忽略 1.3.2 之后出了 1.3.3 仍会提示；更新到 1.3.2 之后自然也不再提示。
     */
    var ignoredUpdateVersion: String
        get() = prefs.getString("ignoredUpdateVersion", "") ?: ""
        set(value) {
            prefs.edit().putString("ignoredUpdateVersion", value).apply()
        }

    // ---------------------------------------------------------------- 翻译

    /** 目标语言：`zh-hans`（简体）/ `zh-hant`（繁體）。 */
    var translateTarget: String
        get() = prefs.getString("translateTarget", "zh-hans") ?: "zh-hans"
        set(value) {
            prefs.edit().putString("translateTarget", value).apply()
        }

    /** 引擎：`edge`（默认，微软 Edge 免费在线翻译）/ `openai`（OpenAI 兼容接口）。旧版 `off` 自动迁移为 `edge`。 */
    var translateEngine: String
        get() = when (prefs.getString("translateEngine", ENGINE_EDGE)) {
            ENGINE_OPENAI -> ENGINE_OPENAI
            else -> ENGINE_EDGE
        }
        set(value) {
            prefs.edit().putString("translateEngine", value).apply()
        }

    var translateBaseUrl: String
        get() = prefs.getString("translateBaseUrl", "https://api.deepseek.com/v1") ?: "https://api.deepseek.com/v1"
        set(value) {
            prefs.edit().putString("translateBaseUrl", value).apply()
        }

    /** 是否允许翻译接口使用明文 `http://`（仅建议局域网自建 Ollama 等场景开启）。 */
    var allowHttpTranslation: Boolean
        get() = prefs.getBoolean("allowHttpTranslation", false)
        set(value) {
            prefs.edit().putBoolean("allowHttpTranslation", value).apply()
            _state.value = _state.value.copy(allowHttpTranslation = value)
        }

    var translateApiKey: String
        get() = prefs.getString("translateApiKey", "") ?: ""
        set(value) {
            prefs.edit().putString("translateApiKey", value).apply()
        }

    /** 模型名：**没有默认值**，必须从「拉取模型」的列表里选。 */
    var translateModel: String
        get() = prefs.getString("translateModel", "") ?: ""
        set(value) {
            prefs.edit().putString("translateModel", value).apply()
        }

    /** 术语表（`原文=译文` 多行）；未自定义时返回内置默认。 */
    var translateGlossary: String
        get() = prefs.getString("translateGlossary", null) ?: TranslationGlossary.DEFAULT
        set(value) {
            prefs.edit().putString("translateGlossary", value).apply()
        }

    /** OpenAI 兼容接口翻译提示词；未自定义时返回内置默认。 */
    var translatePrompt: String
        get() = prefs.getString("translatePrompt", null) ?: TranslationPrompt.DEFAULT
        set(value) {
            prefs.edit().putString("translatePrompt", value).apply()
        }

    /** OpenAI 兼容引擎配置是否完整（地址 + Key + 模型都要有）。 */
    val isOpenAiReady: Boolean
        get() = translateBaseUrl.isNotBlank() &&
            translateApiKey.isNotBlank() &&
            translateModel.isNotBlank()

    /** 当前选中的在线引擎是否可用（Edge 开箱即用；OpenAI 需配齐参数）。 */
    val isTranslateEngineReady: Boolean
        get() = translateEngine == ENGINE_EDGE || (translateEngine == ENGINE_OPENAI && isOpenAiReady)
}

data class SettingsState(
    val baseUrl: String = SettingsStore.DEFAULT_BASE_URL,
    val audioQuality: String = SettingsStore.QUALITY_LOW,
    val showNsfw: Boolean = true,
    val subtitlesOnly: Boolean = false,
    val defaultSort: String = "create_date",
    val tagLanguage: String = "zh-cn",
    val showPopularAtHome: Boolean = true,
    val showRecommendAtHome: Boolean = true,
    val useLocalRecommend: Boolean = false,
    val localSimilarMode: String = SettingsStore.SIMILAR_MODE_FALLBACK,
    val localRecommendHighQuality: Boolean = true,
    val forwardSeekSeconds: Int = 30,
    val rewindSeekSeconds: Int = 5,
    val audioTypeOrder: List<String> = SettingsStore.AUDIO_TYPES,
    val smartPathEnabled: Boolean = true,
    val seMode: String = SettingsStore.SE_MODE_WITH,
    val themeMode: String = "system",
    val exportDirUri: String = "",
    val allowHttpTranslation: Boolean = false
) {
    companion object {
        fun load(prefs: android.content.SharedPreferences): SettingsState {
            val rawOrder = prefs.getString("audioTypeOrder", SettingsStore.DEFAULT_AUDIO_ORDER) ?: SettingsStore.DEFAULT_AUDIO_ORDER
            val order = rawOrder.split(",").filter { it.isNotBlank() }.ifEmpty { SettingsStore.AUDIO_TYPES }
            return SettingsState(
                baseUrl = prefs.getString("baseUrl", SettingsStore.DEFAULT_BASE_URL) ?: SettingsStore.DEFAULT_BASE_URL,
                audioQuality = prefs.getString("audioQuality", SettingsStore.QUALITY_LOW) ?: SettingsStore.QUALITY_LOW,
                showNsfw = prefs.getBoolean("showNsfw", true),
                subtitlesOnly = prefs.getBoolean("subtitlesOnly", false),
                defaultSort = prefs.getString("defaultSort", "create_date") ?: "create_date",
                tagLanguage = prefs.getString("tagLanguage", "zh-cn") ?: "zh-cn",
                showPopularAtHome = prefs.getBoolean("showPopularAtHome", true),
                showRecommendAtHome = prefs.getBoolean("showRecommendAtHome", true),
                useLocalRecommend = prefs.getBoolean("useLocalRecommend", false),
                localSimilarMode = when (prefs.getString("localSimilarMode", SettingsStore.SIMILAR_MODE_FALLBACK)) {
                    SettingsStore.SIMILAR_MODE_OFF -> SettingsStore.SIMILAR_MODE_OFF
                    SettingsStore.SIMILAR_MODE_ALWAYS -> SettingsStore.SIMILAR_MODE_ALWAYS
                    else -> SettingsStore.SIMILAR_MODE_FALLBACK
                },
                localRecommendHighQuality = prefs.getBoolean("localRecommendHighQuality", true),
                forwardSeekSeconds = prefs.getInt("forwardSeekSeconds", 30),
                rewindSeekSeconds = prefs.getInt("rewindSeekSeconds", 5),
                audioTypeOrder = order,
                smartPathEnabled = prefs.getBoolean("smartPathEnabled", true),
                seMode = SettingsStore.readSeMode(prefs),
                themeMode = prefs.getString("themeMode", "system") ?: "system",
                exportDirUri = prefs.getString("exportDirUri", "") ?: "",
                allowHttpTranslation = prefs.getBoolean("allowHttpTranslation", false)
            )
        }
    }
}
