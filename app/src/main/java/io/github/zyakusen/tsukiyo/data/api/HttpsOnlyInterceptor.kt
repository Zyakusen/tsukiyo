package io.github.zyakusen.tsukiyo.data.api

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** 翻译请求打上这个 tag 才有资格走 http（还需用户打开开关）。 */
object AllowCleartext

/**
 * 应用层强制 HTTPS 拦截器（作为 Network Interceptor 安装，对重定向的每一跳都会生效）。
 *
 * 系统级 `network_security_config.xml` 放行明文是为了支持运行时动态开关；
 * 实际所有请求默认仍只允许 HTTPS，仅带 [AllowCleartext] 标记且用户开启开关时放行 HTTP。
 */
class HttpsOnlyInterceptor(
    private val translationHttpAllowed: () -> Boolean
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!req.url.isHttps) {
            val allowed = req.tag(AllowCleartext::class.java) != null && translationHttpAllowed()
            if (!allowed) throw CleartextBlockedException(req.url.host)
        }
        return chain.proceed(req)
    }
}

class CleartextBlockedException(val host: String) :
    IOException("已拦截明文 HTTP 请求（$host），仅支持 https")
