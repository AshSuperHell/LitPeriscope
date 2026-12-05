package com.luolit.app.core.data.net

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * 全应用唯一的 HTTP 出口。
 *
 * 以前每个服务各自 `URL(...).openConnection()`：教务、校园卡、一卡通、水电、WebDAV
 * 加起来十几份几乎一样的样板，连接不复用，gzip 要自己判断，WebDAV 甚至手写了
 * 三百行 socket 协议（因为 `HttpURLConnection` 的方法白名单里没有 MKCOL / PROPFIND）。
 *
 * 换成 OkHttp 之后这些理由都不成立了：
 *
 *  - 任意方法名：`Request.Builder.method("PROPFIND", body)` 直接放行，WebDAV 的四个动词不用再绕；
 *  - 连接复用与 HTTP/2：一个进程一条连接池，冷启动那一串请求不再逐个握手；
 *  - 透明 gzip：请求头自动带上 `Accept-Encoding: gzip`，响应体自动解压，流量和解析都省；
 *  - 协程友好：`enqueue` + `suspendCancellableCoroutine`，取消页面时请求跟着取消。
 *
 * 这里刻意**不**做自动重定向：教务用 302 表示「登录态失效」，必须让调用方看到原始状态码，
 * 否则会被静默跟到登录页再解析出一堆 HTML。
 */
object LitHttp {

    /** 表单编码，教务与校园卡的 POST 都是这个。 */
    val FormMedia: MediaType = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()

    private val jsonMedia: MediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        // 不跟随重定向：302 在教务语义里是「掉登录」，必须原样交给调用方判断
        .followRedirects(false)
        .followSslRedirects(false)
        .connectionPool(ConnectionPool(maxIdleConnections = 8, keepAliveDuration = 5, TimeUnit.MINUTES))
        .build()

    /** 测试与特殊场景（例如换超时）用。 */
    fun newClient(builder: OkHttpClient.Builder.() -> Unit = {}): OkHttpClient =
        client.newBuilder().apply(builder).build()

    /** 需要跟随 302 的场景（更新检查走 Gitee API，会跳到新地址）。 */
    val redirecting: OkHttpClient = client.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun request(
        url: String,
        method: String = "GET",
        body: RequestBody? = null,
        headers: Map<String, String> = emptyMap(),
    ): Request = Request.Builder()
        .url(url)
        .method(method, body)
        .apply { headers.forEach { (k, v) -> header(k, v) } }
        .build()

    /** 表单体：值由 OkHttp 负责 URL 编码，调用方不用再手写 `URLEncoder`。 */
    fun form(fields: Map<String, String>): RequestBody = FormBody.Builder()
        .apply { fields.forEach { (k, v) -> add(k, v) } }
        .build()

    fun json(body: String): RequestBody = body.toRequestBody(jsonMedia)

    /** 有些后端按 `Content-Type` 分流（查寝接口要求 `text/plain` 才认），用这个指定。 */
    fun text(body: String, mediaType: String = "text/plain; charset=UTF-8"): RequestBody =
        body.toRequestBody(mediaType.toMediaType())

    /**
     * 发一次请求。网络异常统一翻译成 [ApiException]，调用方只需要关心业务语义。
     *
     * 返回的 [Response] 由调用方负责关闭（`use { }`），否则连接不会回到池里。
     */
    suspend fun execute(request: Request): Response = execute(client, request)

    /** 需要自带 cookie 容器（登录流程）时用这个重载；连接池仍然共享。 */
    suspend fun execute(client: OkHttpClient, request: Request): Response = try {
        client.newCall(request).await()
    } catch (e: SocketTimeoutException) {
        throw ApiException(false, "网络超时，请稍后再试")
    } catch (e: IOException) {
        throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
    }

    suspend fun text(request: Request): String = execute(request).use { it.body.string() }

    suspend fun bytes(request: Request): ByteArray = execute(request).use { it.body.bytes() }

    /**
     * 给尚未 suspend 化的服务用：直接阻塞当前线程。
     *
     * 这些调用点历史上就是阻塞的（`HttpURLConnection`），且都在 `Dispatchers.IO` 上，
     * 换过来行为完全一致。M2 没有把它们一起改掉，仍是已知技术债：
     * 调用方必须保证自己在 IO 线程上，不能从主线程直接调。
     */
    fun blocking(request: Request): Response = blocking(client, request)

    fun blocking(client: OkHttpClient, request: Request): Response = try {
        client.newCall(request).execute()
    } catch (e: SocketTimeoutException) {
        throw ApiException(false, "网络超时，请稍后再试")
    } catch (e: IOException) {
        throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
    }

    /**
     * 只要字节的场景（验证码图片）。
     *
     * 故意不返回 `Response`：`app` 模块不依赖 okhttp，不该被迫把它的类型带进 classpath。
     * 非 2xx 返回 null，调用方只需要判断「有没有拿到图」。
     */
    fun bytesOrNull(url: String, headers: Map<String, String> = emptyMap()): ByteArray? =
        blocking(request(url, "GET", null, headers)).use { response ->
            if (response.code in 200..299) response.body.bytes() else null
        }
}

/**
 * `Call.execute()` 会阻塞线程；这里改成 enqueue + 协程挂起。
 *
 * 取消时同时 `cancel()` 底层 call，避免用户退出页面后请求还在后台跑完。
 */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isCancelled) return
            cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isCancelled) {
                response.close()
                return
            }
            cont.resume(response)
        }
    })
}
