package com.luolit.app.core.data.net

import com.luolit.app.core.model.User
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.data.jw.AuthLog

/**
 * 教务系统只读接口。
 *
 * 对应旧版本里的 LitApi.java，行为保持一致：只读、不写任何教务数据，
 * 登录态失效统一抛 ApiException(auth = true)。
 */
class LitApi(
    private val cookie: String,
    private val baseUrl: String = BASE,
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun connection(path: String, method: String): HttpURLConnection {
        val conn = URL(baseUrl + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 25_000
        conn.instanceFollowRedirects = false
        conn.requestMethod = method
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Cookie", cookie)
        conn.setRequestProperty("Referer", "$baseUrl/new/welcome.page")
        conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        conn.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
        return conn
    }

    private fun post(path: String, form: Map<String, String>): String {
        val body = form.entries.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
            .toByteArray(Charsets.UTF_8)
        return exec(path, "POST", body)
    }

    private fun get(path: String, query: String): String =
        exec(if (query.isEmpty()) path else "$path?$query", "GET", null)

    private fun exec(path: String, method: String, body: ByteArray?): String {
        var conn: HttpURLConnection? = null
        try {
            conn = connection(path, method)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                AuthLog.record("LitApi", "$method $path code=$code loc=${AuthLog.sanitizeUrl(conn.getHeaderField("Location"))}")
                throw ApiException(true, "登录态已失效，请重新登录")
            }
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
            val head = text.trimStart()
            if (head.isEmpty()) {
                AuthLog.record("LitApi", "$method $path empty body code=$code")
                throw ApiException(false, "接口返回空内容")
            }
            // 返回 HTML 不等于「掉登录」：教务维护页、500 错误页、网关拦截页都是一段
            // HTML。只有页面里出现统一身份认证的痕迹时才算掉登录态 —— 否则一次 502
            // 就会清掉用户的 cookie、把人踢进只读，还得重新登录一遍。
            if (head.first() == '<') {
                val auth = text.contains("ids.lit.edu.cn") || text.contains("统一身份认证") ||
                    text.contains("L_account") || text.contains("/new/login") || text.contains("/new/ssoLogin")
                AuthLog.record("LitApi", "$method $path html auth=$auth code=$code len=${text.length}")
                throw ApiException(auth, if (auth) "登录态已失效，请重新登录" else "接口返回了网页而不是数据")
            }
            if (code >= 400) {
                AuthLog.record("LitApi", "$method $path httpError code=$code")
                throw ApiException(false, "接口返回 HTTP $code")
            }
            return text
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } catch (e: Exception) {
            throw ApiException(false, "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun parse(text: String): JsonElement {
        val parsed = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw ApiException(false, "接口返回的不是 JSON")
        }
        if (parsed is JsonObject) {
            val code = parsed["code"]?.jsonPrimitive?.longOrNull
            if (code != null && code < 0) {
                val message = parsed["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val auth = code == -401L || code == -302L || code == -1L || message.contains("登录")
                AuthLog.record("LitApi", "json error code=$code auth=$auth msg=${AuthLog.sanitizeMessage(message).take(40)}")
                throw ApiException(auth, if (auth && message.isEmpty()) "登录态已失效，请重新登录" else "接口返回错误 $code：$message")
            }
        }
        return parsed
    }

    /** 课表区间接口。 */
    suspend fun calendar(start: LocalDate, end: LocalDate): List<JsonObject> = withContext(Dispatchers.IO) {
        val form = linkedMapOf(
            "d1" to start.atStartOfDay().format(FMT),
            "d2" to end.atTime(23, 59, 59).format(FMT),
        )
        val parsed = parse(post("/new/desktop/getCalendar", form))
        val rows: JsonArray? = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["data"] as? JsonArray
            else -> null
        }
        rows?.mapNotNull { it as? JsonObject } ?: emptyList()
    }

    /** 教学周 / 学期映射，key 是 yyyy-MM-dd。 */
    suspend fun monthWeekMap(day: LocalDate): Map<String, JsonObject> = withContext(Dispatchers.IO) {
        val month = "%04d-%02d".format(day.year, day.monthValue)
        val parsed = parse(get("/new/curMonthXnxq", "month=$month"))
        val rows = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["data"] as? JsonArray
            else -> null
        } ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, JsonObject>()
        for (row in rows) {
            val obj = row as? JsonObject ?: continue
            val rq = obj["rq"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (rq.isNotEmpty()) out[rq] = obj
        }
        out
    }

    /**
     * 枚举教务里存在的学期代码（xnxqdm）。
     *
     * 通过 curMonthXnxq 逐月回溯统计出现过的学期，覆盖最近约 3 年。
     * 用于「考试」页按学期切换查看历史考试安排。
     */
    suspend fun terms(months: Int = 36): List<String> = withContext(Dispatchers.IO) {
        val out = LinkedHashSet<String>()
        var month = LocalDate.now().withDayOfMonth(1)
        repeat(months) {
            val parsed = try {
                parse(get("/new/curMonthXnxq", "month=%04d-%02d".format(month.year, month.monthValue)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.auth) throw e
                null
            } catch (_: Exception) {
                null
            }
            val rows: JsonArray? = when (parsed) {
                is JsonArray -> parsed
                is JsonObject -> parsed["data"] as? JsonArray
                else -> null
            }
            rows?.forEach { row ->
                val code = str(row as? JsonObject ?: return@forEach, "xnxqdm")
                if (code.isNotBlank()) out.add(code)
            }
            month = month.minusMonths(1)
        }
        out.sortedDescending()
    }

    /**
     * 考试安排：日历接口里 lx=ks 的事件。
     *
     * 教务没有单独的考试接口，主页 /new/desktop 的日历 JS 明确定义了
     * `lx:'ks'` = 考试任务，并渲染考试时间/考场/座位号/考试人数等字段。
     * 这里按学期区间拉取，筛出 ks 事件交给 DataService 转模型。
     */
    suspend fun examEvents(start: LocalDate, end: LocalDate): List<JsonObject> = withContext(Dispatchers.IO) {
        val form = linkedMapOf(
            "d1" to start.atStartOfDay().format(FMT),
            "d2" to end.atTime(23, 59, 59).format(FMT),
        )
        val parsed = parse(post("/new/desktop/getCalendar", form))
        val rows: JsonArray? = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["data"] as? JsonArray
            else -> null
        }
        (rows?.mapNotNull { it as? JsonObject } ?: emptyList())
            .filter { str(it, "lx") == "ks" }
    }

    /** 历史成绩。 */
    suspend fun grades(): List<JsonObject> = withContext(Dispatchers.IO) {
        val form = linkedMapOf(
            "xnxqdm" to "",
            "source" to "kccjlist",
            "primarySort" to "+cjdm+desc+",
            "page" to "1",
            "rows" to "2000",
            "sort" to "xnxqdm,kcmc",
            "order" to "asc",
        )
        val parsed = parse(post("/new/student/xskccj/kccjDatas", form))
        val rows = (parsed as? JsonObject)?.get("rows")
        if (rows is JsonArray) rows.mapNotNull { it as? JsonObject } else emptyList()
    }

    /** 轻量探活：区分「登录失效」和「网络问题」。 */
    suspend fun alive(): Boolean = try {
        calendar(LocalDate.now(), LocalDate.now().plusDays(1))
        true
    } catch (e: ApiException) {
        !e.auth
    }

    companion object {
        const val BASE = "https://lljw.lit.edu.cn"

        const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"

        private val FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

        fun str(obj: JsonObject, key: String): String =
            (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        fun num(obj: JsonObject, key: String): Double? =
            (obj[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

        fun int(obj: JsonObject, key: String): Int =
            (obj[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() ?: 0
    }
}
