package com.luolit.app.core.data.chaoxing

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
enum class ChaoxingStatus(val label: String) {
    Pending("未提交"),
    Reviewing("待批阅"),
    PeerPending("待互评"),
    PeerReviewed("已互评"),
    Finished("已完成"),
    Unknown("其他"),
    ;

    /** 已提交并进入批阅 / 互评 / 完成阶段，归入「已完成」筛选。 */
    val isHandedIn: Boolean
        get() = this == Reviewing || this == PeerPending || this == PeerReviewed || this == Finished

    companion object {
        fun of(raw: String): ChaoxingStatus =
            entries.firstOrNull { it.label == raw.trim() } ?: Unknown
    }
}

@Serializable
data class ChaoxingHomework(
    val id: String,
    val name: String,
    val course: String,
    val status: ChaoxingStatus,
    /** 页面原文，例如「剩余12小时30分钟」；已截止或未设截止时间时为空串。 */
    val remainRaw: String = "",
    /** 单条作业详情页 URL（若 HTML 中提取到）。 */
    val url: String = "",
    /** 超星课程 id（从详情链接提取），用于把列表页截断的课程名回填成完整名称。 */
    val courseId: String = "",
) {
    val isPending: Boolean get() = status == ChaoxingStatus.Pending
    val hasDeadline: Boolean get() = remainRaw.isNotBlank() && remainRaw.contains("剩余")

    /** 剩余分钟数，用于排序；无倒计时的排最后。 */
    val remainMinutes: Int
        get() {
            if (!hasDeadline) return Int.MAX_VALUE
            var total = 0
            numberBefore("天", remainRaw)?.let { total += it * 24 * 60 }
            numberBefore("小时", remainRaw)?.let { total += it * 60 }
            numberBefore("分钟", remainRaw)?.let { total += it }
            return if (total > 0) total else Int.MAX_VALUE
        }

    /** 是否属于 24 小时内的紧迫未提交作业。 */
    val isUrgent: Boolean get() = isPending && remainMinutes in 1 until 24 * 60

    /** 已明确截止或过期的未提交作业，不应再算「待完成」。 */
    val isExpired: Boolean
        get() = isPending && (
            remainRaw.contains("已截止") ||
                (remainRaw.contains("过期") && !remainRaw.contains("未过期"))
            )

    /** 未提交但没有截止倒计时（超星未设期限，或页面未返回倒计时）。 */
    val isNoDeadline: Boolean get() = isPending && !hasDeadline && !isExpired

    /** 未提交但已无「剩余xx」倒计时：可能是未设期限，也可能是已截止或往期。 */
    val isPastOrNoDeadline: Boolean get() = isPending && !hasDeadline

    /** 是否属于「未截止且未提交、还能继续完成」的待完成作业（含未设期限）。 */
    val isActivePending: Boolean
        get() = isPending && !isExpired && (!hasDeadline || remainMinutes in 1 until Int.MAX_VALUE)

    /** 右侧胶囊文案。 */
    val pillText: String
        get() = when {
            status != ChaoxingStatus.Pending -> status.label
            isExpired -> "已截止"
            isNoDeadline -> "未设期限"
            !hasDeadline -> remainRaw.take(10)
            else -> shortRemain(remainRaw)
        }

    private fun shortRemain(raw: String): String {
        val text = raw.removePrefix("剩余").trim()
        val days = numberBefore("天", text)
        val hours = numberBefore("小时", text)
        val minutes = numberBefore("分钟", text)
        return when {
            days != null && days > 0 -> "剩 ${days} 天"
            hours != null && hours > 0 -> "剩 ${hours} 小时"
            minutes != null && minutes > 0 -> "剩 ${minutes} 分钟"
            else -> text.ifBlank { "待提交" }
        }
    }

    private fun numberBefore(unit: String, text: String): Int? {
        val idx = text.indexOf(unit)
        if (idx <= 0) return null
        var start = idx - 1
        while (start >= 0 && text[start].isDigit()) start--
        val digits = text.substring(start + 1, idx)
        return digits.toIntOrNull()
    }
}

/**
 * 超星学习通作业服务（只读）。
 *
 * 链路：携带学校统一身份认证 `ids.lit.edu.cn` 的 Cookie 访问 `SSO_ENTRY`，
 * 顺着服务端 302 完成免登后拿到超星会话 Cookie，再拉取移动端作业列表页 HTML 解析。
 * 不复用任何抓包里写死的设备标识（`schild`/`device`），只使用通用移动浏览器 UA。
 */
object ChaoxingService {

    const val SSO_ENTRY = "http://lit.fysso.chaoxing.com/sso/lit"
    const val PORTAL_ENTRY = "http://lit1.fanya.chaoxing.com/portal"
    const val WORK_LIST_URL = "https://mooc1-api.chaoxing.com/mooc-ans/work/stu-work"
    const val COURSE_LIST_URL = "https://mooc1-api.chaoxing.com/mycourse/backclazzdata"
    const val APP_PACKAGE = "com.chaoxing.mobile"

    private const val TAG = "Chaoxing"
    private val AUTH_COOKIE_NAMES = setOf("p_auth_token", "_uid", "UID")
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val LI_BLOCK = Regex("""<li\b([^>]*)>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
    private val DATA_URL_ATTR = Regex("""\bdata(?:-url)?\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val HREF_ATTR = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ONCLICK_URL = Regex("""https?://[^\s'"\\)]+chaoxing\.com[^\s'"\\)]*""", RegexOption.IGNORE_CASE)
    private val COURSE_ID_PARAM = Regex("""[?&]courseId=(\d+)""", RegexOption.IGNORE_CASE)
    private val P_TAG = Regex("""<p\b[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
    private val SPAN_TAG = Regex("""<span\b[^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
    private val HTML_TAG = Regex("""<[^>]+>""")
    private val WHITESPACE = Regex("""\s+""")
    private val COURSE_PAREN = Regex("""\([^)]*\)""")
    private val COURSE_PREFIX = Regex(
        """^(?:20\d{2}\s*[-–]\s*20\d{2}\s*[-–]?\s*[12秋春]?\s*|20\d{2}[秋春上下学期]*\s*|\d{2}[秋春级]\s*|\d{2}(?=[\u4e00-\u9fa5a-z]))""",
    )
    private val COURSE_NOISE = Regex("""[\s\-_—·.,，。、:：;；/\\]+""")

    /**
     * 归一化课程名用于跨平台比对（教务课表 vs 超星《26概率论与数理统计》）。
     */
    fun normalizeCourseName(raw: String): String {
        var s = raw.trim()
            .removePrefix("《")
            .removeSuffix("》")
            .replace('（', '(')
            .replace('）', ')')
            .lowercase()
        s = COURSE_PAREN.replace(s, "")
        s = COURSE_PREFIX.replace(s, "")
        s = COURSE_NOISE.replace(s, "")
        return s
    }

    /**
     * 按教务当前学期课表过滤超星作业；课表快照为空时不过滤，避免空白。
     */
    fun filterByCurrentTerm(
        items: List<ChaoxingHomework>,
        termCourses: List<String>,
    ): List<ChaoxingHomework> {
        val normalizedRefs = termCourses
            .map(::normalizeCourseName)
            .filter { it.isNotEmpty() }
            .toSet()
        if (normalizedRefs.isEmpty()) return items
        return items.filter { item ->
            val target = normalizeCourseName(item.course)
            if (target.isEmpty()) return@filter false
            if (target in normalizedRefs) return@filter true
            normalizedRefs.any { ref ->
                minOf(target.length, ref.length) >= 3 && (target.contains(ref) || ref.contains(target))
            }
        }
    }

    /**
     * 从超星「我的课程」接口解析 courseId -> 完整课程名。
     *
     * 作业列表 HTML 里的课程名会被服务端截成 5 个字（如《Hadoop...》），
     * 截断名无法和教务课表里的「大数据技术」比对，必须回查完整名称。
     */
    fun parseCourseNames(payload: String): Map<String, String> {
        return runCatching {
            val root = json.parseToJsonElement(payload).jsonObject
            val channels = root["channelList"]?.jsonArray ?: return emptyMap()
            val result = LinkedHashMap<String, String>()
            for (channel in channels) {
                val content = channel.jsonObject["content"]?.jsonObject ?: continue
                val data = content["course"]?.jsonObject?.get("data")?.jsonArray ?: continue
                for (entry in data) {
                    val obj = entry.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (id.isNotEmpty() && name.isNotEmpty()) result.putIfAbsent(id, name)
                }
            }
            result
        }.getOrElse { e ->
            AuthLog.record(TAG, "course-names parse failed: ${AuthLog.sanitizeMessage(e.message)}")
            emptyMap()
        }
    }

    /** 用完整课程名替换列表页截断的《...》标签；id 保持不变，已忽略记录仍能对应。 */
    fun applyCourseNames(
        items: List<ChaoxingHomework>,
        namesByCourseId: Map<String, String>,
    ): List<ChaoxingHomework> = items.map { item ->
        val fullName = namesByCourseId[item.courseId]?.trim().orEmpty()
        if (fullName.isEmpty()) {
            item
        } else {
            val label = if (fullName.startsWith("《") && fullName.endsWith("》")) {
                fullName
            } else {
                "《$fullName》"
            }
            item.copy(course = label)
        }
    }

    /**
     * 筛选「当前学期 + 未提交 + 未截止（含未设期限）」的待完成作业，
     * 并按截止时间最早排在最上面；未设期限的排在最后。学业页与概览页共用这一份口径。
     */
    fun activePendingHomeworks(
        items: List<ChaoxingHomework>,
        termCourses: List<String>,
    ): List<ChaoxingHomework> = filterByCurrentTerm(items, termCourses)
        .filter { it.isActivePending }
        .sortedWith(
            compareBy<ChaoxingHomework> { it.remainMinutes }
                .thenBy { it.name },
        )

    /** 检查 Cookie 字符串中是否已包含超星登录态。 */
    fun hasAuthCookie(cookie: String?): Boolean {
        if (cookie.isNullOrBlank()) return false
        return cookie.split(';').any { part ->
            val eq = part.indexOf('=')
            val name = (if (eq >= 0) part.substring(0, eq) else part).trim()
            val value = if (eq >= 0) part.substring(eq + 1).trim() else ""
            name in AUTH_COOKIE_NAMES && value.isNotEmpty()
        }
    }

    /**
     * 使用隐藏 WebView 通过学校 CAS 指纹校验后拿到的超星 Cookie 拉取作业列表。
     * 不携带任何写死的设备标识（`schild`/`device`），只使用通用移动浏览器 UA。
     */
    fun fetchHomeworksWithCookie(chaoxingCookie: String): List<ChaoxingHomework> {
        if (!hasAuthCookie(chaoxingCookie)) {
            throw ApiException(true, "学习通登录态缺失，请下拉重试")
        }
        val t0 = System.currentTimeMillis()
        val client = LitHttp.newClient {
            connectTimeout(8, TimeUnit.SECONDS)
            readTimeout(15, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
        }
        val listRequest = Request.Builder()
            .url(WORK_LIST_URL)
            .header("User-Agent", MOBILE_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", PORTAL_ENTRY)
            .header("Cookie", chaoxingCookie)
            .build()

        val items = LitHttp.blocking(client, listRequest).use { resp ->
            val finalUrl = resp.request.url.toString()
            val code = resp.code
            val html = resp.body.string()
            val ms = System.currentTimeMillis() - t0
            if (isLoginPage(finalUrl, html) || html.contains("passport2.chaoxing.com/login")) {
                AuthLog.record(TAG, "list auth-expired code=$code ms=$ms final=${AuthLog.sanitizeUrl(finalUrl)}")
                throw ApiException(true, "学习通登录已失效，请下拉重试")
            }
            if (code !in 200..299) {
                AuthLog.record(TAG, "list http-error code=$code ms=$ms")
                throw ApiException(false, "学习通返回异常（HTTP $code）")
            }
            val parsed = parse(html)
            if (parsed.isEmpty() && !html.contains("<ul class=\"nav\">")) {
                val snippet = html.replace(WHITESPACE, " ").take(120)
                AuthLog.record(TAG, "list structure-unknown len=${html.length} ms=$ms head=$snippet")
                throw ApiException(false, "学习通作业页结构有变化或暂不可用")
            }
            val withUrl = parsed.count { it.url.isNotBlank() }
            val withDeadline = parsed.count { it.hasDeadline }
            val firstLiAttrs = LI_BLOCK.findAll(html)
                .firstOrNull { it.groupValues[2].contains("未提交") || it.groupValues[2].contains("已完成") }
                ?.groupValues?.get(1)?.trim()?.take(120).orEmpty()
                .replace(Regex("""=[^ ]+"""), "=***")
            AuthLog.record(
                TAG,
                "list ok count=${parsed.size} withUrl=$withUrl withDl=$withDeadline ms=$ms liAttrs=[$firstLiAttrs]",
            )
            parsed
        }
        return enrichCourseNames(client, chaoxingCookie, items)
    }

    private fun enrichCourseNames(
        client: OkHttpClient,
        cookieHeader: String?,
        items: List<ChaoxingHomework>,
    ): List<ChaoxingHomework> {
        if (items.isEmpty()) return items
        val courseNames = runCatching { fetchCourseNames(client, cookieHeader) }
            .onFailure { AuthLog.record(TAG, "course-names failed: ${AuthLog.sanitizeMessage(it.message)}") }
            .getOrDefault(emptyMap())
        val resolved = applyCourseNames(items, courseNames)
        val mapped = resolved.count { it.courseId in courseNames }
        AuthLog.record(TAG, "course-names ok mapped=$mapped/${items.size} names=${courseNames.size}")
        return resolved
    }

    private fun fetchCourseNames(client: OkHttpClient, cookieHeader: String?): Map<String, String> {
        val builder = Request.Builder()
            .url(COURSE_LIST_URL)
            .header("User-Agent", MOBILE_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", PORTAL_ENTRY)
        if (cookieHeader != null) builder.header("Cookie", cookieHeader)
        return LitHttp.blocking(client, builder.build()).use { resp ->
            if (resp.code !in 200..299) {
                AuthLog.record(TAG, "course-names http-error code=${resp.code}")
                emptyMap()
            } else {
                parseCourseNames(resp.body.string())
            }
        }
    }

    /** 用 `ids.lit.edu.cn` 的现有会话静默换取超星登录态并拉取全部作业。 */
    fun fetchHomeworks(idsCookie: String): List<ChaoxingHomework> {
        if (idsCookie.isBlank()) {
            throw ApiException(true, "请先登录学校统一身份认证")
        }
        val t0 = System.currentTimeMillis()
        val jar = MemoryCookieJar(idsCookie)
        val client = LitHttp.newClient {
            connectTimeout(8, TimeUnit.SECONDS)
            readTimeout(15, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
            cookieJar(jar)
        }

        val ssoRequest = Request.Builder()
            .url(SSO_ENTRY)
            .header("User-Agent", MOBILE_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val ssoOk = LitHttp.blocking(client, ssoRequest).use { resp ->
            val finalUrl = resp.request.url.toString()
            val body = resp.body.string()
            if (isLoginPage(finalUrl, body)) {
                AuthLog.record(TAG, "sso expired final=${AuthLog.sanitizeUrl(finalUrl)}")
                throw ApiException(true, "统一身份认证已失效，请重新登录")
            }
            jar.hasChaoxingAuth()
        }
        if (!ssoOk) {
            AuthLog.record(TAG, "sso missing chaoxing cookie ms=${System.currentTimeMillis() - t0}")
            throw ApiException(false, "未能完成学习通免登，请稍后重试")
        }

        val listRequest = Request.Builder()
            .url(WORK_LIST_URL)
            .header("User-Agent", MOBILE_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", PORTAL_ENTRY)
            .build()

        val items = LitHttp.blocking(client, listRequest).use { resp ->
            val finalUrl = resp.request.url.toString()
            val code = resp.code
            val html = resp.body.string()
            val ms = System.currentTimeMillis() - t0
            if (isLoginPage(finalUrl, html) || html.contains("passport2.chaoxing.com/login")) {
                AuthLog.record(TAG, "list auth-expired code=$code ms=$ms")
                throw ApiException(true, "学习通登录已失效，请下拉重试")
            }
            if (code !in 200..299) {
                AuthLog.record(TAG, "list http-error code=$code ms=$ms")
                throw ApiException(false, "学习通返回异常（HTTP $code）")
            }
            val parsed = parse(html)
            if (parsed.isEmpty() && !html.contains("<ul class=\"nav\">")) {
                AuthLog.record(TAG, "list structure-unknown len=${html.length} ms=$ms")
                throw ApiException(false, "学习通作业页结构有变化或暂不可用")
            }
            AuthLog.record(TAG, "list ok count=${parsed.size} ms=$ms")
            parsed
        }
        return enrichCourseNames(client, null, items)
    }

    /** 解析 `stu-work` HTML，按剩余时间由近到远排序（无倒计时的排最后）。 */
    fun parse(html: String): List<ChaoxingHomework> {
        val result = mutableListOf<ChaoxingHomework>()
        for (liMatch in LI_BLOCK.findAll(html)) {
            val openAttrs = liMatch.groupValues[1]
            val block = liMatch.groupValues[2]
            val rawName = P_TAG.find(block)?.groupValues?.get(1) ?: continue
            val name = cleanText(rawName)
            if (name.isBlank()) continue

            var status = ChaoxingStatus.Unknown
            var course = ""
            var remain = ""
            for (spanMatch in SPAN_TAG.findAll(block)) {
                val text = cleanText(spanMatch.groupValues[1])
                if (text.isBlank()) continue
                val matched = ChaoxingStatus.of(text)
                when {
                    matched != ChaoxingStatus.Unknown -> status = matched
                    text.contains("《") -> course = text
                    text.contains("剩余") -> remain = text
                    remain.isBlank() && (text.contains("截止") || text.contains("过期")) -> remain = text
                }
            }
            // 没有状态字样的列表项（例如导航菜单）一律忽略
            if (status == ChaoxingStatus.Unknown) continue
            val detailUrl = extractDetailUrl(openAttrs, block)
            val courseId = COURSE_ID_PARAM.find(openAttrs)?.groupValues?.get(1)
                ?: COURSE_ID_PARAM.find(detailUrl)?.groupValues?.get(1)
                ?: COURSE_ID_PARAM.find(block)?.groupValues?.get(1)
                ?: ""
            val id = "${name}|${course}|${status.name}"
            result += ChaoxingHomework(
                id = id,
                name = name,
                course = course,
                status = status,
                remainRaw = remain,
                url = detailUrl,
                courseId = courseId,
            )
        }
        return result.sortedWith(
            compareBy<ChaoxingHomework> { it.remainMinutes }
                .thenBy { it.name },
        )
    }

    private fun extractDetailUrl(openAttrs: String, block: String): String {
        val raw = DATA_URL_ATTR.find(openAttrs)?.groupValues?.get(1)
            ?: HREF_ATTR.find(block)?.groupValues?.get(1)
            ?: ONCLICK_URL.find(openAttrs)?.value
            ?: ONCLICK_URL.find(block)?.value
            ?: return ""
        val decoded = decodeEntities(raw).trim()
        val resolved = when {
            decoded.startsWith("https://", ignoreCase = true) ||
                decoded.startsWith("http://", ignoreCase = true) -> decoded
            decoded.startsWith("/") -> "https://mooc1-api.chaoxing.com$decoded"
            else -> return ""
        }
        return resolved.takeIf { it.contains("chaoxing.com", ignoreCase = true) }.orEmpty()
    }

    private fun isLoginPage(url: String, html: String): Boolean =
        url.contains("authserver/login", ignoreCase = true) ||
            html.contains("id=\"loginForm\"") ||
            html.contains("id='loginForm'")

    private fun cleanText(raw: String): String =
        decodeEntities(HTML_TAG.replace(raw, " "))
            .replace(WHITESPACE, " ")
            .trim()

    private fun decodeEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")

    /** 仅用于单次 SSO 跳转链的内存 Cookie 容器，不污染全局 WebView。 */
    private class MemoryCookieJar(initialIdsCookie: String) : CookieJar {
        private val lock = Any()
        private val store = mutableListOf<Cookie>()

        init {
            initialIdsCookie.split(';')
                .map { it.trim() }
                .filter { it.contains('=') }
                .forEach { pair ->
                    val idx = pair.indexOf('=')
                    val name = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim()
                    if (name.isNotEmpty()) {
                        store += Cookie.Builder()
                            .name(name)
                            .value(value)
                            .domain("ids.lit.edu.cn")
                            .path("/")
                            .build()
                    }
                }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(lock) {
                for (incoming in cookies) {
                    store.removeAll {
                        it.name == incoming.name &&
                            it.domain == incoming.domain &&
                            it.path == incoming.path
                    }
                    store += incoming
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            synchronized(lock) {
                store.removeAll { it.expiresAt < now }
                return store.filter { it.matches(url) }
            }
        }

        fun hasChaoxingAuth(): Boolean = synchronized(lock) {
            store.any { cookie ->
                cookie.domain.contains("chaoxing.com", ignoreCase = true) &&
                    cookie.name in AUTH_COOKIE_NAMES &&
                    cookie.value.isNotBlank()
            }
        }

        companion object {
            private val AUTH_COOKIE_NAMES = setOf("p_auth_token", "_uid", "UID")
        }
    }
}
