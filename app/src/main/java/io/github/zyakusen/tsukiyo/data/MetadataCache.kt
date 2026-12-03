package io.github.zyakusen.tsukiyo.data

import android.content.Context
import com.google.gson.reflect.TypeToken
import io.github.zyakusen.tsukiyo.data.api.NetworkModule
import io.github.zyakusen.tsukiyo.data.model.Circle
import io.github.zyakusen.tsukiyo.data.model.Tag
import io.github.zyakusen.tsukiyo.data.model.Va
import java.io.File

/**
 * 静态元数据（标签/社团/声优）缓存，TTL 内直接复用、离线时回退旧缓存。
 */
class MetadataCache(context: Context) {

    private val gson = NetworkModule.gson
    private val file = File(context.filesDir, "metadata_cache.json")
    // 24 小时过期：兼顾日常复用与新社团/标签修正的及时更新（离线时仍回退 stale）
    private val ttlMs = 24L * 3600 * 1000

    private data class Entry<T>(val time: Long = 0L, val data: T? = null)
    private data class CacheData(
        val version: Int = CACHE_VERSION,
        val tags: Entry<List<Tag>>? = null,
        val circles: Entry<List<Circle>>? = null,
        val vas: Entry<List<Va>>? = null
    )

    private val type = object : TypeToken<CacheData>() {}.type
    private var mem: CacheData = load()

    private fun load(): CacheData {
        val loaded = runCatching {
            gson.fromJson<CacheData>(file.readText(), type)
        }.getOrNull()
        if (loaded == null || loaded.version != CACHE_VERSION) {
            runCatching { file.delete() }
            return CacheData(version = CACHE_VERSION)
        }
        return loaded
    }

    private fun save() = runCatching { file.writeText(gson.toJson(mem)) }

    private fun <T> fresh(entry: Entry<T>?): T? =
        entry?.data?.takeIf { System.currentTimeMillis() - entry.time < ttlMs }

    fun freshTags(): List<Tag>? = fresh(mem.tags)
    fun freshCircles(): List<Circle>? = fresh(mem.circles)
    fun freshVas(): List<Va>? = fresh(mem.vas)

    fun staleTags(): List<Tag>? = mem.tags?.data
    fun staleCircles(): List<Circle>? = mem.circles?.data
    fun staleVas(): List<Va>? = mem.vas?.data

    fun putTags(data: List<Tag>) { mem = mem.copy(version = CACHE_VERSION, tags = Entry(System.currentTimeMillis(), data)); save() }
    fun putCircles(data: List<Circle>) { mem = mem.copy(version = CACHE_VERSION, circles = Entry(System.currentTimeMillis(), data)); save() }
    fun putVas(data: List<Va>) { mem = mem.copy(version = CACHE_VERSION, vas = Entry(System.currentTimeMillis(), data)); save() }

    /** 清空内存与磁盘中的元数据缓存（供「设置 → 清理缓存」调用）。 */
    fun clear() {
        mem = CacheData(version = CACHE_VERSION)
        runCatching { file.delete() }
    }

    companion object {
        // 递增版本号可在升级时自动淘汰旧版可能污染的本地缓存（如上游 zh-cn 标签异常期缓存）
        private const val CACHE_VERSION = 2
    }
}
