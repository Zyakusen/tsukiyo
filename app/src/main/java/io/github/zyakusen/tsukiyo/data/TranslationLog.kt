package io.github.zyakusen.tsukiyo.data

import android.content.Context
import java.io.File

/**
 * 翻译诊断日志（设置页可查看 / 复制）。
 *
 * 记录：请求地址（不含 Key）、模型、文本长度、HTTP 状态码、返回长度与**开头片段**、
 * 解析结果与最终失败原因。用于排查"某类文件翻译一直失败"这类问题。
 *
 * 只保留最近约 64KB，自动裁剪，避免无限增长。
 */
object TranslationLog {

    private var file: File? = null
    private val lock = Any()
    private const val MAX_BYTES = 64 * 1024

    fun init(context: Context) {
        file = File(context.filesDir, "translation.log")
    }

    fun log(message: String) {
        // 同时进 logcat（adb logcat -s TsukiyoTL），方便连电脑排查
        runCatching { android.util.Log.d("TsukiyoTL", message) }
        val target = file ?: return
        val line = "${timestamp()}  $message\n"
        synchronized(lock) {
            runCatching {
                target.appendText(line)
                if (target.length() > MAX_BYTES) {
                    val tail = target.readText().takeLast(MAX_BYTES / 2)
                    target.writeText("…（日志过长，已裁剪）…\n" + tail)
                }
            }
        }
    }

    fun read(): String {
        val target = file ?: return "（日志未初始化）"
        return runCatching { target.readText() }.getOrDefault("").ifBlank { "（暂无日志）" }
    }

    fun clear() {
        val target = file ?: return
        synchronized(lock) { runCatching { target.writeText("") } }
    }

    private fun timestamp(): String {
        val now = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        return "[$now]"
    }
}
