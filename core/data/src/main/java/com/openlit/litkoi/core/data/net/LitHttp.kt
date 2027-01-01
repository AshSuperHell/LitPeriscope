package com.openlit.litkoi.core.data.net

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

//这里刻意不做自动重定向：教务用 302 表示「登录态失效」，必须让调用方看到原始状态码，否则会被静默跟到登录页再解析出一堆 HTML。
object LitHttp {

    val FormMedia: MediaType = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()

    private val jsonMedia: MediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        //不跟随重定向：302 在教务语义里是「掉登录」，必须原样交给调用方判断
        .followRedirects(false)
        .followSslRedirects(false)
        .connectionPool(ConnectionPool(maxIdleConnections = 8, keepAliveDuration = 5, TimeUnit.MINUTES))
        .build()

    fun newClient(builder: OkHttpClient.Builder.() -> Unit = {}): OkHttpClient =
        client.newBuilder().apply(builder).build()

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

    fun form(fields: Map<String, String>): RequestBody = FormBody.Builder()
        .apply { fields.forEach { (k, v) -> add(k, v) } }
        .build()

    fun json(body: String): RequestBody = body.toRequestBody(jsonMedia)

    fun text(body: String, mediaType: String = "text/plain; charset=UTF-8"): RequestBody =
        body.toRequestBody(mediaType.toMediaType())

    //返回的 Response 由调用方负责关闭（use { }），否则连接不会回到池里。
    suspend fun execute(request: Request): Response = execute(client, request)

    suspend fun execute(client: OkHttpClient, request: Request): Response = try {
        client.newCall(request).await()
    } catch (e: SocketTimeoutException) {
        throw ApiException(false, "网络超时，请稍后再试")
    } catch (e: IOException) {
        throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
    }

    suspend fun text(request: Request): String = execute(request).use { it.body.string() }

    suspend fun bytes(request: Request): ByteArray = execute(request).use { it.body.bytes() }

    //给尚未 suspend 化的服务用：直接阻塞当前线程。
    //调用方必须保证自己在 IO 线程上，不能从主线程直接调。
    fun blocking(request: Request): Response = blocking(client, request)

    fun blocking(client: OkHttpClient, request: Request): Response = try {
        client.newCall(request).execute()
    } catch (e: SocketTimeoutException) {
        throw ApiException(false, "网络超时，请稍后再试")
    } catch (e: IOException) {
        throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
    }

    fun bytesOrNull(url: String, headers: Map<String, String> = emptyMap()): ByteArray? =
        blocking(request(url, "GET", null, headers)).use { response ->
            if (response.code in 200..299) response.body.bytes() else null
        }
}

//用 enqueue 加协程挂起，避免 Call.execute 阻塞线程。
//取消时同时 cancel() 底层 call，避免用户退出页面后请求还在后台跑完。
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
