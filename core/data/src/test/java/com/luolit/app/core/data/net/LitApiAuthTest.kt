package com.luolit.app.core.data.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitApi

/**
 * [LitApi] 登录态失效熔断测试：遇到 -401 立刻中止批量循环，不再连发请求风暴。
 */
class LitApiAuthTest {

    @Test
    fun `terms 遇到首个 -401 时立即熔断不再继续枚举剩余月份`() {
        val hits = AtomicInteger(0)
        val running = AtomicBoolean(true)
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true) {
            val payload = """{"code":-401,"data":"","message":"对不起，您的帐号[B24041316]已在别处登录"}"""
                .toByteArray(Charsets.UTF_8)
            while (running.get()) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    hits.incrementAndGet()
                    val header = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: application/json; charset=UTF-8\r\n" +
                            "Content-Length: ${payload.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.US_ASCII)
                    s.getOutputStream().apply {
                        write(header)
                        write(payload)
                        flush()
                    }
                }
            }
        }

        try {
            val api = LitApi("JSESSIONID=dead", baseUrl = "http://127.0.0.1:${server.localPort}")
            val err = runCatching {
                runBlocking { api.terms(24) }
            }.exceptionOrNull() as? ApiException

            assertTrue("应抛出 auth=true 的 ApiException", err?.auth == true)
            assertEquals("遇到首个 -401 应立刻熔断，只发 1 次请求", 1, hits.get())
        } finally {
            running.set(false)
            runCatching { server.close() }
            worker.join(1_000)
        }
    }
}
