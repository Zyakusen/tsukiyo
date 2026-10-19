package io.github.zyakusen.tsukiyo.data.api

import io.github.zyakusen.tsukiyo.data.AuthManager
import io.github.zyakusen.tsukiyo.data.SettingsState
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.Cache
import okhttp3.Credentials
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * 网络层构建：OkHttp + Retrofit。
 * 所有 API 请求自动附加 Origin/Referer/UA 与认证 Token，支持代理。
 */
object NetworkModule {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    @Volatile
    var api: AsmrApi? = null
        private set

    @Volatile
    var authenticatedClient: OkHttpClient = OkHttpClient()
        private set

    @Volatile
    var downloadClient: OkHttpClient = buildOkHttp(null)
        private set

    /**
     * 图片（Coil）专用客户端：与 API 请求一样带上浏览器 UA / Referer / Origin，并应用代理设置。
     *
     * 之前 Coil 用的是它自己新建的默认客户端 —— **既不走设置里的代理，也不带这些请求头**，
     * 所以手机上开了系统代理之后图片会加载失败或极慢（API 走代理、图片直连）。
     */
    @Volatile
    var mediaClient: OkHttpClient = buildMediaOkHttp(null)
        private set

    fun build(
        baseUrl: String,
        authManager: AuthManager,
        settings: SettingsState? = null,
        cacheDir: File? = null,
        debug: Boolean = false,
        extraInterceptors: List<Interceptor> = emptyList()
    ): AsmrApi {
        val builder = baseOkHttpBuilder(settings)
            // 整个调用（**含 DNS 解析**）的超时上限：连接/读取超时管不到 DNS，
            // 弱网或切换网络后请求可能无限挂住；分发器槽位被占满后新请求永远排队
            //（表现：点刷新没反应、进详情页无限加载，只有重启应用才恢复）。
            // 20s 是"单次尝试"的预算，失败后由镜像切换拦截器换一个镜像再试一次。
            .callTimeout(20, TimeUnit.SECONDS)
            .connectTimeout(12, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val request = original.newBuilder()
                    .header("Origin", "https://www.asmr.one")
                    .header("Referer", "https://www.asmr.one/")
                    .header("User-Agent", USER_AGENT)
                    .apply {
                        authManager.token?.let { header("Authorization", "Bearer $it") }
                    }
                    .build()
                chain.proceed(request)
            }

        if (cacheDir != null) {
            runCatching { builder.cache(Cache(cacheDir, 50L * 1024 * 1024)) }
            builder.addInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (chain.request().method == "GET") {
                    response.newBuilder()
                        .header("Cache-Control", "public, max-age=300")
                        .build()
                } else {
                    response
                }
            }
        }

        if (debug) {
            builder.addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            })
        }

        // 调用方注入的拦截器（例如镜像自动切换）
        extraInterceptors.forEach { builder.addInterceptor(it) }

        val client = builder.build()

        val retrofit = Retrofit.Builder()
            .baseUrl(ensureTrailingSlash(baseUrl))
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()

        authenticatedClient = client
        val created = retrofit.create(AsmrApi::class.java)
        api = created
        return created
    }

    fun rebuildDownloadClient(settings: SettingsState?) {
        downloadClient = buildOkHttp(settings)
        mediaClient = buildMediaOkHttp(settings)
    }

    /** 共享 Gson（含 List 类型容错适配），供网络层与本地缓存复用。 */
    val gson: Gson by lazy {
        GsonBuilder()
            .registerTypeAdapter(List::class.java, FlexibleListDeserializer())
            .create()
    }

    private fun baseOkHttpBuilder(settings: SettingsState?): OkHttpClient.Builder {
        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        applyProxy(builder, settings)
        return builder
    }

    private fun buildOkHttp(settings: SettingsState?): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 4
            maxRequestsPerHost = 2
        }
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        applyProxy(builder, settings)
        return builder.build()
    }

    /** 图片加载用：代理 + 浏览器请求头（CDN 与 API 同一套伪装）。 */
    private fun buildMediaOkHttp(settings: SettingsState?): OkHttpClient {
        val builder = baseOkHttpBuilder(settings)
            // 单张封面最大约 2.7MB，60s 足够；同样加上"含 DNS"的整调用超时，
            // 避免网络切换后图片请求永远挂着（失败也没有，用户只能看到灰块）
            .callTimeout(60, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://www.asmr.one/")
                    .header("Origin", "https://www.asmr.one")
                    .build()
                chain.proceed(request)
            }
        return builder.build()
    }

    private fun applyProxy(builder: OkHttpClient.Builder, settings: SettingsState?) {
        if (settings == null || !settings.proxyEnabled || settings.proxyServer.isBlank()) return
        runCatching {
            val type = if (settings.proxyProtocol == "socks") Proxy.Type.SOCKS else Proxy.Type.HTTP
            builder.proxy(Proxy(type, InetSocketAddress(settings.proxyServer, settings.proxyPort.coerceIn(1, 65535))))
            if (settings.proxyUsername.isNotBlank()) {
                val credential = Credentials.basic(settings.proxyUsername, settings.proxyPassword)
                builder.proxyAuthenticator { _, response ->
                    response.request.newBuilder().header("Proxy-Authorization", credential).build()
                }
            }
        }
    }

    fun ensureTrailingSlash(url: String): String = if (url.endsWith("/")) url else "$url/"
}
