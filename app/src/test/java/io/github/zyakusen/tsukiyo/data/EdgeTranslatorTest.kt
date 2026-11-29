package io.github.zyakusen.tsukiyo.data

import com.google.gson.JsonParser
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class EdgeTranslatorTest {

    private fun fakeClient(handler: (Request, String) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                handler(req, buf.readUtf8())
            })
            .build()
    }

    @Test
    fun `translates batch and maps target language parameter`() {
        val capturedUrls = mutableListOf<String>()
        val client = fakeClient { req, body ->
            capturedUrls += req.url.toString()
            val arr = JsonParser.parseString(body).asJsonArray
            val respJson = arr.mapIndexed { idx, el ->
                """{"detectedLanguage":{"language":"ja","score":1.0},"translations":[{"text":"译$idx:${el.asString}","to":"zh-Hans"}]}"""
            }.joinToString(",", "[", "]")
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_2)
                .code(200)
                .message("OK")
                .body(respJson.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val hans = EdgeTranslator.translateBatch(client, listOf("耳舐め", "ささやき"), "zh-hans")
        assertEquals(listOf("译0:耳舐め", "译1:ささやき"), hans)
        assertTrue(capturedUrls[0].endsWith("?from=&to=zh-Hans"))

        val hant = EdgeTranslator.translateBatch(client, listOf("おはよう"), "zh-hant")
        assertEquals(listOf("译0:おはよう"), hant)
        assertTrue(capturedUrls[1].endsWith("?from=&to=zh-Hant"))
    }

    @Test
    fun `splits large input into multiple batches and preserves order`() {
        var callCount = 0
        val client = fakeClient { req, body ->
            callCount++
            val arr = JsonParser.parseString(body).asJsonArray
            assertTrue(arr.size() <= EdgeTranslator.MAX_BATCH_ITEMS)
            val respJson = arr.map { el ->
                """{"translations":[{"text":"T_${el.asString}"}]}"""
            }.joinToString(",", "[", "]")
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_2)
                .code(200)
                .message("OK")
                .body(respJson.toResponseBody("application/json".toMediaType()))
                .build()
        }

        val inputs = (1..95).map { "line_$it" }
        val result = EdgeTranslator.translateBatch(client, inputs, "zh-hans")
        assertEquals(3, callCount) // 40 + 40 + 15
        assertEquals(95, result.size)
        assertEquals("T_line_1", result.first())
        assertEquals("T_line_95", result.last())
    }

    @Test
    fun `splits when character budget is exceeded`() {
        val longA = "あ".repeat(2500)
        val longB = "い".repeat(2000)
        val batches = EdgeTranslator.splitBatches(listOf(longA, longB))
        assertEquals(2, batches.size)
        assertEquals(listOf(longA), batches[0])
        assertEquals(listOf(longB), batches[1])
    }

    @Test
    fun `throws HttpStatusException on non-2xx status`() {
        val client = fakeClient { req, _ ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_2)
                .code(429)
                .message("Too Many Requests")
                .body("".toResponseBody())
                .build()
        }

        val ex = assertThrows(EdgeTranslator.HttpStatusException::class.java) {
            EdgeTranslator.translateBatch(client, listOf("テスト"), "zh-hans")
        }
        assertEquals(429, ex.code)
    }

    @Test
    fun `throws IOException when response size mismatches input`() {
        assertThrows(IOException::class.java) {
            EdgeTranslator.parseResponse("""[{"translations":[{"text":"only one"}]}]""", expectedSize = 2)
        }
    }
}
