package io.github.zyakusen.tsukiyo.data

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 微软 Edge 在线翻译客户端（一步匿名直连端点）。
 *
 * 端点：`POST https://edge.microsoft.com/translate/translatetext?from=&to={zh-Hans|zh-Hant}`
 * 请求体：JSON 字符串数组 `["原文1", "原文2", ...]`
 * 响应体：`[{"translations":[{"text":"译文1", ...}]}, ...]`
 */
object EdgeTranslator {

    internal const val ENDPOINT = "https://edge.microsoft.com/translate/translatetext"
    private const val EDGE_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 Edg/124.0.0.0"

    internal const val MAX_BATCH_ITEMS = 40
    internal const val MAX_BATCH_CHARS = 4000

    class HttpStatusException(val code: Int) : IOException("Edge translate HTTP $code")

    /**
     * 批量翻译一组文本，返回与 [texts] 等长、下标一一对应的译文列表。
     * 超出单批条数或字符上限时自动切批请求并按序拼回。
     */
    fun translateBatch(
        client: OkHttpClient,
        texts: List<String>,
        targetLang: String
    ): List<String> {
        if (texts.isEmpty()) return emptyList()
        val toParam = if (targetLang.equals("zh-hant", ignoreCase = true)) "zh-Hant" else "zh-Hans"
        val chunks = splitBatches(texts)
        val out = ArrayList<String>(texts.size)
        val httpClient = client.newBuilder()
            .callTimeout(30, TimeUnit.SECONDS)
            .build()

        for (chunk in chunks) {
            out += postSingleBatch(httpClient, chunk, toParam)
        }
        return out
    }

    internal fun splitBatches(texts: List<String>): List<List<String>> {
        if (texts.isEmpty()) return emptyList()
        val batches = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var currentChars = 0
        for (item in texts) {
            val len = item.length
            if (current.isNotEmpty() && (current.size >= MAX_BATCH_ITEMS || currentChars + len > MAX_BATCH_CHARS)) {
                batches += current
                current = mutableListOf()
                currentChars = 0
            }
            current += item
            currentChars += len
        }
        if (current.isNotEmpty()) batches += current
        return batches
    }

    private fun postSingleBatch(
        client: OkHttpClient,
        chunk: List<String>,
        toParam: String
    ): List<String> {
        val reqJson = JsonArray(chunk.size).apply {
            chunk.forEach { add(it) }
        }.toString()

        val url = "$ENDPOINT?from=&to=$toParam"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", EDGE_UA)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(reqJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val startMs = System.currentTimeMillis()
        client.newCall(request).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - startMs
            if (!resp.isSuccessful) {
                TranslationLog.log("edge HTTP ${resp.code} items=${chunk.size} (${elapsed}ms)")
                throw HttpStatusException(resp.code)
            }
            val body = resp.body?.string().orEmpty()
            val parsed = parseResponse(body, chunk.size)
            TranslationLog.log(
                "edge ok items=${chunk.size} (${elapsed}ms) head=" +
                    parsed.firstOrNull().orEmpty().take(80).replace("\n", "⏎")
            )
            return parsed
        }
    }

    internal fun parseResponse(body: String, expectedSize: Int): List<String> {
        val root = runCatching { JsonParser.parseString(body).asJsonArray }.getOrElse {
            throw IOException("Invalid Edge response JSON", it)
        }
        if (root.size() != expectedSize) {
            throw IOException("Edge response size mismatch: expected $expectedSize, got ${root.size()}")
        }
        return List(expectedSize) { i ->
            val item = root[i].asJsonObject
            val translations = item.getAsJsonArray("translations")
            if (translations == null || translations.size() == 0) {
                ""
            } else {
                translations[0].asJsonObject.get("text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            }
        }
    }
}
