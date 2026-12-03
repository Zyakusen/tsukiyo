package io.github.zyakusen.tsukiyo.data

import android.content.Context
import com.google.gson.reflect.TypeToken
import io.github.zyakusen.tsukiyo.data.api.NetworkModule
import java.io.File

/**
 * 译文缓存（文件级 JSON，键 = 类型|目标语言|引擎|术语表版本|原文）。
 *
 * 为什么用文件而不是 Room：翻译条目很小、只做"取/存/清空"，加表就要改数据库版本与迁移，
 * 收益不大。文件方案对已有数据零风险。
 */
class TranslationStore(context: Context) {

    private val gson = NetworkModule.gson
    private val file = File(context.filesDir, "translations.json")
    private val type = object : TypeToken<MutableMap<String, String>>() {}.type
    private val map: MutableMap<String, String> = load()

    private fun load(): MutableMap<String, String> =
        runCatching {
            if (!file.exists()) mutableMapOf()
            else gson.fromJson<MutableMap<String, String>>(file.readText(), type) ?: mutableMapOf()
        }.getOrDefault(mutableMapOf())

    @Synchronized
    fun get(key: String): String? = map[key]

    @Synchronized
    fun put(key: String, value: String) {
        map[key] = value
        persist()
    }

    @Synchronized
    fun remove(key: String) {
        map.remove(key)
        persist()
    }

    @Synchronized
    fun clear() {
        map.clear()
        persist()
    }

    @Synchronized
    fun size(): Int = map.size

    private fun persist() {
        runCatching { file.writeText(gson.toJson(map)) }
    }

    companion object {
        /** 缓存键：把会影响结果的参数都放进去，任何一项变了都算未命中。 */
        fun key(
            kind: String,
            targetLang: String,
            engine: String,
            glossary: String,
            source: String,
            prompt: String = ""
        ): String {
            val promptPart = if (prompt.isEmpty()) "" else "|${prompt.hashCode()}"
            return "$kind|$targetLang|$engine|${glossary.hashCode()}$promptPart|$source"
        }
    }
}
