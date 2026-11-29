package io.github.zyakusen.tsukiyo.data.api

import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.TimeUnit

class HttpsOnlyInterceptorTest {

    private class FakeChain(private val req: Request) : Interceptor.Chain {
        var proceededCount = 0

        override fun request(): Request = req

        override fun proceed(request: Request): Response {
            proceededCount++
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("ok".toResponseBody())
                .build()
        }

        override fun connection(): Connection? = null
        override fun call(): Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }

    @Test
    fun `https requests always pass`() {
        val interceptor = HttpsOnlyInterceptor { false }
        val chain = FakeChain(Request.Builder().url("https://api.asmr-200.com/api/works").build())
        val resp = interceptor.intercept(chain)
        assertEquals(200, resp.code)
        assertEquals(1, chain.proceededCount)
    }

    @Test
    fun `untagged http requests are blocked even when toggle is enabled`() {
        val interceptor = HttpsOnlyInterceptor { true }
        val chain = FakeChain(Request.Builder().url("http://api.asmr-200.com/api/works").build())
        val err = assertThrows(CleartextBlockedException::class.java) {
            interceptor.intercept(chain)
        }
        assertEquals("api.asmr-200.com", err.host)
        assertEquals(0, chain.proceededCount)
    }

    @Test
    fun `tagged http requests are blocked when toggle is disabled`() {
        val interceptor = HttpsOnlyInterceptor { false }
        val req = Request.Builder()
            .url("http://192.168.1.10:11434/v1/models")
            .tag(AllowCleartext::class.java, AllowCleartext)
            .build()
        val chain = FakeChain(req)
        assertThrows(CleartextBlockedException::class.java) {
            interceptor.intercept(chain)
        }
        assertEquals(0, chain.proceededCount)
    }

    @Test
    fun `tagged http requests pass when toggle is enabled`() {
        val interceptor = HttpsOnlyInterceptor { true }
        val req = Request.Builder()
            .url("http://192.168.1.10:11434/v1/chat/completions")
            .tag(AllowCleartext::class.java, AllowCleartext)
            .build()
        val chain = FakeChain(req)
        val resp = interceptor.intercept(chain)
        assertEquals(200, resp.code)
        assertEquals(1, chain.proceededCount)
    }
}
