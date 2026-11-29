package io.github.zyakusen.tsukiyo.data.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * 镜像自动切换。
 *
 * 背景：默认镜像在部分网络下不可达，表现为**所有请求都超时、点重试也一样**，
 * 而换个镜像立刻就好。让用户自己去设置里换镜像太不友好，所以这里自动做：
 *
 *  * 只对**幂等的 GET** 做切换重试（POST/PUT 重放可能重复提交评分、播放列表等）；
 *  * 当前镜像网络失败 → 依次换其它镜像重试，**最多换 2 个**，避免把超时叠加成几分钟；
 *  * 用别的镜像成功 → 回调 [onSwitched]，让上层把新镜像记下来并重建网络层
 *    （否则每次请求都要先超时一次才能切过去）。
 */
class MirrorFailoverInterceptor(
    private val mirrors: () -> List<String>,
    private val currentBase: () -> String,
    private val onSwitched: (String) -> Unit
) : Interceptor {

    private companion object {
        const val MAX_ALTERNATIVES = 2
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") return chain.proceed(request)

        var lastError: IOException? = null
        try {
            return chain.proceed(request)
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
            lastError = e
            // 首次失败可能是休眠留下的半开死连接，先驱逐空闲连接再切镜像重试
            NetworkModule.evictIdleConnections()
        }

        val base = currentBase().trimEnd('/')
        val alternatives = mirrors()
            .map { it.trimEnd('/') }
            .filter { it != base }
            .take(MAX_ALTERNATIVES)

        for (alt in alternatives) {
            if (chain.call().isCanceled()) break
            val url = rewrite(request.url, alt) ?: continue
            try {
                val resp = chain.proceed(request.newBuilder().url(url).build())
                if (resp.isSuccessful) onSwitched(alt)
                return resp
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                lastError = e
            }
        }
        throw lastError ?: IOException("网络请求失败")
    }

    /** 把请求 URL 的 scheme/host/port 换成目标镜像（路径与查询保持不变）。 */
    private fun rewrite(url: HttpUrl, base: String): HttpUrl? = runCatching {
        val b = base.toHttpUrlOrNull() ?: return@runCatching null
        url.newBuilder()
            .scheme(b.scheme)
            .host(b.host)
            .port(b.port)
            .build()
    }.getOrNull()
}
