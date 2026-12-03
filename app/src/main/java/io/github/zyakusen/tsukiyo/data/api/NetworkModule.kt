package io.github.zyakusen.tsukiyo.data.api

import io.github.zyakusen.tsukiyo.data.AuthManager
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 网络层构建：OkHttp + Retrofit。
 * 所有 API 请求自动附加 Origin/Referer/UA 与认证 Token。
 */
object NetworkModule {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    @Volatile
    var translationHttpAllowed: () -> Boolean = { false }

    @Volatile
    var api: AsmrApi? = null
        private set

    @Volatile
    var authenticatedClient: OkHttpClient = OkHttpClient.Builder()
        .addNetworkInterceptor(HttpsOnlyInterceptor { translationHttpAllowed() })
        .build()
        private set

    @Volatile
    var downloadClient: OkHttpClient = buildOkHttp()
        private set

    /**
     * 图片（Coil）专用客户端：与 API 请求一样带上浏览器 UA / Referer / Origin。
     *
     * 之前 Coil 用的是它自己新建的默认客户端，**不带这些请求头**，
     * 部分 CDN 会因此拒绝请求或返回极慢。
     */
    @Volatile
    var mediaClient: OkHttpClient = buildMediaOkHttp()
        private set

    private val cacheLock = Any()
    private var sharedCacheDir: File? = null
    private var sharedCache: Cache? = null

    private fun getOrCreateCache(cacheDir: File): Cache? = synchronized(cacheLock) {
        if (sharedCache != null && sharedCacheDir == cacheDir) return sharedCache
        runCatching { sharedCache?.close() }
        sharedCache = runCatching { Cache(cacheDir, 50L * 1024 * 1024) }.getOrNull()
        sharedCacheDir = if (sharedCache != null) cacheDir else null
        sharedCache
    }

    /** 关闭并重置共享 HTTP 缓存句柄（仅在用户主动「清理缓存」删除目录前调用）。 */
    fun resetSharedCache() = synchronized(cacheLock) {
        runCatching { sharedCache?.close() }
        sharedCache = null
        sharedCacheDir = null
    }

    /**
     * 驱逐全部活跃客户端的空闲连接池（锁屏亮屏 / 切回前台 / 网络失败重试时调用）：
     * 清除系统省电或代理隧道悄悄掐断的半开死连接，强制下一次请求建立全新连接。
     */
    fun evictIdleConnections() {
        runCatching { authenticatedClient.connectionPool.evictAll() }
        runCatching { downloadClient.connectionPool.evictAll() }
        runCatching { mediaClient.connectionPool.evictAll() }
    }

    fun build(
        baseUrl: String,
        authManager: AuthManager,
        cacheDir: File? = null,
        debug: Boolean = false,
        extraInterceptors: List<Interceptor> = emptyList()
    ): AsmrApi {
        val builder = baseOkHttpBuilder()
            // 单次连接/读取快速失败（8s/12s），整调用预算 30s 留足空间给 MirrorFailoverInterceptor 换镜像重试
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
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
            getOrCreateCache(cacheDir)?.let { builder.cache(it) }
            builder.addInterceptor { chain ->
                val req = chain.request()
                val response = chain.proceed(req)
                if (req.method == "GET") {
                    val path = req.url.encodedPath
                    // 用户实时可变的个人接口（评分/进度/播放列表）不强加 5 分钟缓存，避免操作后短时间读到旧数据
                    val isUserMutable = path.contains("/api/review") || path.contains("/api/playlist/")
                    val cacheControl = if (isUserMutable) "no-cache, no-store" else "public, max-age=300"
                    response.newBuilder()
                        .header("Cache-Control", cacheControl)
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

        val oldClient = authenticatedClient
        val client = builder.build()

        val retrofit = Retrofit.Builder()
            .baseUrl(ensureTrailingSlash(baseUrl))
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()

        authenticatedClient = client
        runCatching { oldClient.connectionPool.evictAll() }
        val created = retrofit.create(AsmrApi::class.java)
        api = created
        return created
    }

    fun rebuildDownloadClient() {
        val oldDl = downloadClient
        val oldMedia = mediaClient
        downloadClient = buildOkHttp()
        mediaClient = buildMediaOkHttp()
        runCatching { oldDl.connectionPool.evictAll() }
        runCatching { oldMedia.connectionPool.evictAll() }
    }

    /** 共享 Gson（含 List 类型容错适配），供网络层与本地缓存复用。 */
    val gson: Gson by lazy {
        GsonBuilder()
            .registerTypeAdapter(List::class.java, FlexibleListDeserializer())
            .create()
    }

    private fun baseOkHttpBuilder(): OkHttpClient.Builder {
        return OkHttpClient.Builder()
            .connectionPool(ConnectionPool(5, 1, TimeUnit.MINUTES))
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addNetworkInterceptor(HttpsOnlyInterceptor { translationHttpAllowed() })
    }

    private fun buildOkHttp(): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 4
            maxRequestsPerHost = 2
        }
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(5, 1, TimeUnit.MINUTES))
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addNetworkInterceptor(HttpsOnlyInterceptor { translationHttpAllowed() })
        return builder.build()
    }

    /** 图片加载用：浏览器请求头（CDN 与 API 同一套伪装）。 */
    private fun buildMediaOkHttp(): OkHttpClient {
        val builder = baseOkHttpBuilder()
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


    fun ensureTrailingSlash(url: String): String = if (url.endsWith("/")) url else "$url/"
}
