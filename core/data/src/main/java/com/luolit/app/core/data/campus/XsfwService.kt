package com.luolit.app.core.data.campus

import com.luolit.app.core.model.User
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import com.luolit.app.core.data.net.text

/**
 * 智慧学工「智能查寝」服务（`xsfw.sec.lit.edu.cn`）。
 *
 * 与校园卡 / 智慧用电共用 `ids.lit.edu.cn` CAS 认证，但业务侧会话要求同时持有
 * `JSESSIONID` 与 `_WEU`，且必须由真实 WebView 走完登录流程种下（纯 HTTP 登录会被判 403）。
 * 签到只采纳设备真实定位（WGS-84 → GCJ-02 → BD-09），绝不伪造固定坐标。
 *
 * **拿到会话还不够，必须先「选角色」。** 详见 [bindAppRole] —— 少了那一步，
 * 业务接口（`kqController` 与 `modules` 下所有 `.do`）一律返回 403 的
 * 金智异常页（2239 字节、无正文），而首页 `*default/index.do` 仍是 200，
 * 于是从状态码上完全看不出是「没选角色」而不是「登录过期」。
 */
object XsfwService {

    const val HOST = "xsfw.sec.lit.edu.cn"
    const val BASE = "https://xsfw.sec.lit.edu.cn"
    const val SERVICE_URL = "$BASE/xsfw/sys/swmzncqapp/*default/index.do"
    const val CHECKIN_PAGE_URL = "$SERVICE_URL#/xscq/kqqdx"
    const val API_CQFS = "$BASE/xsfw/sys/swmzncqapp/kqController/getCqfsAndFzr.do"
    const val API_INFO = "$BASE/xsfw/sys/swmzncqapp/kqController/getKqInfo.do"
    const val API_SIGN = "$BASE/xsfw/sys/swmzncqapp/kqController/addKqInfo.do"

    /**
     * 选角色用的三个接口。它们是**公共**接口（`swpubapp`，不属于查寝应用），
     * 任何已登录的会话都能调，正是官方前端 `init.js` 启动时走的那一串。
     */
    private const val API_ROLES = "$BASE/xsfw/sys/swpubapp/NewMobileAPIController/getUserRoles.do"
    private const val API_SET_ROLE = "$BASE/xsfw/sys/swpubapp/NewMobileAPIController/setAppRole.do"
    private const val API_MENU = "$BASE/xsfw/sys/swpubapp/NewMobileAPIController/getMenuInfo.do"

    /** 与 `WIS_CONFIG.APPID` 对应；`getUserRoles` 传别的值会返回空角色列表。 */
    private const val APP_ID = "5405362541914944"
    private const val APP_NAME = "swmzncqapp"

    /**
     * 业务请求的默认头。
     *
     * **不要加 `X-Requested-With`，也不要加别的 UA 之外的「Ajax 标记」。**
     * 实测（2026-12-04，真机 cookie + curl 对照）：业务接口只要带了
     * `X-Requested-With` 就返回 403 异常页；不带则正常。官方前端用 axios，
     * 同源请求本身并不发这个头 —— 我们凭「Ajax 就该带它」的直觉加上去，
     * 反而把自己拦在门外。`Referer`/`Accept` 无害，留着贴近浏览器。
     */
    private val API_HEADERS = mapOf(
        "Accept" to "application/json, text/plain, */*",
        "Origin" to BASE,
        "Referer" to CHECKIN_PAGE_URL,
    )

    private const val CAS_HOST = "ids.lit.edu.cn"
    private const val GATEWAY_RETRY_DELAY_MS = 400L
    private const val EARTH_RADIUS_M = 6_371_008.8
    private const val A = 6_378_245.0
    private const val EE = 0.00669342162296594323
    private const val X_PI = PI * 3000.0 / 180.0

    data class CheckinPoint(
        val lng: Double,
        val lat: Double,
        val radiusMeters: Double,
        val name: String,
    )

    data class CheckinStatus(
        val cqfs: String = "",
        val inDate: Boolean = false,
        val inTime: Boolean = false,
        val kqrq: String = "",
        val hasQd: Boolean = false,
        val qdsj: String = "",
        val isZcgs: Boolean = false,
        val isWg: Boolean = false,
        val isQj: Boolean = false,
        val isCqmd: Boolean = false,
        val points: List<CheckinPoint> = emptyList(),
    ) {
        val canSign: Boolean
            get() = (cqfs.isBlank() || cqfs == "2") &&
                inDate &&
                inTime &&
                isCqmd &&
                !isQj &&
                !hasQd &&
                !isZcgs &&
                !isWg

        val needsReminderTonight: Boolean
            get() = inDate && isCqmd && !isQj && !hasQd && !isZcgs && !isWg

        fun statusBadge(): String = when {
            hasQd -> "已签到"
            isZcgs -> "已正常归宿"
            isWg -> "已记晚归"
            isQj -> "离校请假"
            !isCqmd -> "不在名单"
            !inDate -> "非考勤日"
            cqfs.isNotBlank() && cqfs != "2" -> if (cqfs == "1") "扫码查寝" else "非定位方式"
            !inTime -> "未到时段"
            else -> "可立即签到"
        }

        fun statusDetail(): String = when {
            hasQd -> if (qdsj.isNotBlank()) "今日已签到（$qdsj）" else "今日已完成查寝签到"
            isZcgs -> "系统已登记正常归宿，无需再签"
            isWg -> "系统已记录晚归"
            isQj -> "当前处于离校请假状态，无需签到"
            !isCqmd -> "今日不在查寝名单内，无需签到"
            !inDate -> "今天不是考勤日"
            cqfs == "1" -> "当前查寝方式为扫码签到，请用官方查寝页现场扫码"
            cqfs.isNotBlank() && cqfs != "2" -> "当前查寝方式不是定位签到（CQFS=$cqfs），请打开官方查寝页"
            !inTime -> "当前不在查寝签到时段内，到点后可一键定位签到"
            else -> "在考勤时段内，核对定位范围后即可一键签到"
        }
    }

    data class Coord(
        val lng: Double,
        val lat: Double,
    )

    data class NearestPoint(
        val point: CheckinPoint,
        val distanceMeters: Double,
        val inRange: Boolean,
    )

    /** 查寝接口需要 `JSESSIONID` 与 `_WEU` 两个非空 Cookie。 */
    fun hasSession(cookie: String?): Boolean {
        if (cookie.isNullOrBlank()) return false
        var hasJsession = false
        var hasWeu = false
        for (part in cookie.split(';')) {
            val eq = part.indexOf('=')
            val name = (if (eq >= 0) part.substring(0, eq) else part).trim()
            val value = if (eq >= 0) part.substring(eq + 1).trim() else ""
            if (value.isEmpty()) continue
            if (name == "JSESSIONID") hasJsession = true
            if (name == "_WEU") hasWeu = true
        }
        return hasJsession && hasWeu
    }

    fun wgs84ToGcj02(lng: Double, lat: Double): Coord {
        if (!(lng > 72.004 && lng < 137.8347 && lat > 0.8293 && lat < 55.8271)) {
            return Coord(lng, lat)
        }
        val x = lng - 105.0
        val y = lat - 35.0
        var dLat = transformLat(x, y)
        var dLng = transformLng(x, y)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return Coord(lng + dLng, lat + dLat)
    }

    fun gcj02ToBd09(lng: Double, lat: Double): Coord {
        val z = sqrt(lng * lng + lat * lat) + 0.00002 * sin(lat * X_PI)
        val theta = atan2(lat, lng) + 0.000003 * cos(lng * X_PI)
        return Coord(z * cos(theta) + 0.0065, z * sin(theta) + 0.006)
    }

    fun wgs84ToBd09(lng: Double, lat: Double): Coord {
        val gcj = wgs84ToGcj02(lng, lat)
        return gcj02ToBd09(gcj.lng, gcj.lat)
    }

    fun haversineMeters(lng1: Double, lat1: Double, lng2: Double, lat2: Double): Double {
        val rad = PI / 180.0
        val dLat = (lat2 - lat1) * rad
        val dLng = (lng2 - lng1) * rad
        val a = sin(dLat / 2.0).pow(2) +
            cos(lat1 * rad) * cos(lat2 * rad) * sin(dLng / 2.0).pow(2)
        return 2.0 * EARTH_RADIUS_M * asin(sqrt(a))
    }

    fun pickNearest(lngBd09: Double, latBd09: Double, points: List<CheckinPoint>): NearestPoint? {
        var best: NearestPoint? = null
        for (pt in points) {
            val dist = haversineMeters(lngBd09, latBd09, pt.lng, pt.lat)
            if (best == null || dist < best.distanceMeters) {
                best = NearestPoint(
                    point = pt,
                    distanceMeters = dist,
                    inRange = dist <= pt.radiusMeters,
                )
            }
        }
        return best
    }

    fun fetchStatus(cookie: String): CheckinStatus = fetchStatusWithCookie(cookie).second

    /**
     * 读状态，并**带回本次实际生效的 cookie**。
     *
     * 如果手里的 cookie 已经绑定过角色（带角色版 `_WEU`），直接请求业务接口即可，
     * 省掉每次刷新/探活都重复打 `getUserRoles -> setAppRole -> getMenuInfo`（也能避开
     * 21:00 查寝高峰期 `swpubapp` 公共网关的 502 拥堵）；仅在首次未选角色或角色态失效
     * 收到 auth/403 错误时，再自动补跑一次 [bindAppRole] 并重试。
     */
    fun fetchStatusWithCookie(cookie: String): Pair<String, CheckinStatus> {
        if (!hasSession(cookie)) throw ApiException(true, "查寝未登录")
        val t0 = System.currentTimeMillis()
        val (live, status) = try {
            cookie to fetchStatusDirect(cookie, retryOnGatewayError = true, logAuthError = false)
        } catch (e: ApiException) {
            if (!e.auth) throw e
            val bound = bindAppRole(cookie)
            bound to fetchStatusDirect(bound, retryOnGatewayError = true, logAuthError = true)
        }
        val ms = System.currentTimeMillis() - t0
        AuthLog.record(
            "XsfwService",
            "status ok ms=$ms cqfs=${status.cqfs.ifBlank { "-" }} kqrq=${status.kqrq.ifBlank { "-" }} " +
                "inDate=${status.inDate} inTime=${status.inTime} hasQd=${status.hasQd} zcgs=${status.isZcgs} " +
                "cqmd=${status.isCqmd} qj=${status.isQj} pts=${status.points.size}",
        )
        return live to status
    }

    private fun fetchStatusDirect(
        cookie: String,
        retryOnGatewayError: Boolean,
        logAuthError: Boolean,
    ): CheckinStatus {
        val cqfsRaw = postForm(
            url = API_CQFS,
            cookie = cookie,
            jsonParams = """{"queryFzr":false,"queryCqfs":true}""",
            retryOnGatewayError = retryOnGatewayError,
            logAuthError = logAuthError,
        )
        val cqfs = parseCqfs(cqfsRaw)
        val infoRaw = postForm(
            url = API_INFO,
            cookie = cookie,
            jsonParams = "{}",
            retryOnGatewayError = retryOnGatewayError,
            logAuthError = logAuthError,
        )
        return parseKqInfo(infoRaw, cqfs)
    }

    /**
     * 让会话进入「已选角色」状态，返回应当继续使用的 cookie。
     *
     * 官方前端在 `init.js` 里固定走三步：`getUserRoles` → `setAppRole` → `getMenuInfo`。
     * 第二步会给 `/xsfw` 路径**重新下发一个 `_WEU`**，其中带着角色与数据权限；
     * 没做过这一步的会话，业务接口全部返回 403（首页却仍是 200，因为首页只是静态路由）。
     *
     * 实测对照（2026-12-04，同一份真机 cookie）：
     *  - 只开首页 → `getKqInfo` 403；
     *  - 再调 `getUserRoles` → 仍 403；
     *  - 再调 `setAppRole` → `getKqInfo` 200，返回 10384 字节真实数据。
     *
     * 所以这不是「可选预热」，是业务请求的**前置条件**。失败时抛原文（多半是会话
     * 真的过期了），由上层决定要不要重新登录。
     *
     * 角色只有一组时（学生组）直接用；多组时优先 `学生组`，没有再取第一组 ——
     * 签到页属于学生角色，选错角色会看到「无权限」而不是数据。
     */
    fun bindAppRole(cookie: String): String {
        if (!hasSession(cookie)) throw ApiException(true, "查寝未登录")

        // setAppRole 会用 Set-Cookie 重发 /xsfw 下的 _WEU（带角色）。OkHttp 不维护
        // cookie 罐，所以这里自己攒：每发一次就把响应里的 Set-Cookie 合进来，
        // 下一步自然带的是新值。用局部变量而不是字段 —— 字段会在两次不同会话之间串味。
        var jar = cookie

        val (rolesRaw, jar1) = postPublic(API_ROLES, cookie, """{"APPID":"$APP_ID"}""")
        jar = jar1
        val roles = runCatching { JSONObject(rolesRaw).optJSONArray("data") }.getOrNull()
            ?: throw ApiException(true, "查寝角色信息读取失败")
        if (roles.length() == 0) throw ApiException(true, "当前账号没有查寝角色，请联系宿管老师授权")

        var picked: String? = null
        for (i in 0 until roles.length()) {
            val item = roles.optJSONObject(i) ?: continue
            val roleId = item.text("ROLEID")
            if (roleId.isBlank()) continue
            if (picked == null) picked = roleId
            if (item.text("ROLENAME") == "学生组") {
                picked = roleId
                break
            }
        }
        val roleId = picked ?: throw ApiException(true, "当前账号没有查寝角色，请联系宿管老师授权")

        val (setRaw, jar2) = postPublic(
            API_SET_ROLE,
            jar,
            """{"APPID":"$APP_ID","APPNAME":"$APP_NAME","ROLEID":"$roleId"}""",
        )
        jar = jar2
        val setCode = runCatching { JSONObject(setRaw).text("code") }.getOrNull()
        if (setCode != "0") {
            // code 形如 `#E101080000000`，会被 AuthLog 的「学号」脱敏规则打成 `#***`，
            // 诊断时反倒看不见 —— 拆开成字母/数字两段记录，绕开那条正则。
            AuthLog.record(
                "XsfwService",
                "setAppRole 失败 code=${setCode?.replace("#", "hash-")} " +
                    "roles=${roles.length()} roleId=${roleId.take(8)} keys=${AuthLog.cookieKeys(jar)} " +
                    "body=${AuthLog.sanitizeMessage(setRaw.take(160))}",
            )
            throw ApiException(true, "查寝角色绑定失败，请重新登录")
        }

        // 菜单本身不参与签到判断，调它只是对齐官方前端的启动顺序；
        // 失败不影响后续请求，但若带回 Set-Cookie 也合并进来避免丢失最新会话标记。
        runCatching { postPublic(API_MENU, jar, """{"APPNAME":"$APP_NAME"}""") }
            .getOrNull()
            ?.let { jar = it.second }

        AuthLog.record("XsfwService", "bindAppRole ok keys=${AuthLog.cookieKeys(jar)}")
        return jar
    }

    /**
     * 公共接口（`swpubapp`）用：不带业务侧的 `Origin`，也不校验登录态 ——
     * `getUserRoles` 正是用来判断「这个会话到底算不算登录」的。
     *
     * **必须用表单编码 `application/x-www-form-urlencoded`。** 业务接口那边
     * （[postForm]）用 `text/plain` 才认，这里正好相反：同一个 `data=...` 用
     * `text/plain` 发过来，`setAppRole` 会返回 `#E101080000000 设置角色异常！`，
     * 角色列表倒是照常返回 —— 于是看起来像「有角色但绑不上」。
     *
     * 返回「响应正文」与「合并 Set-Cookie 之后的 cookie」，两者都要往下传。
     */
    private fun postPublic(url: String, cookie: String, jsonParams: String): Pair<String, String> {
        val body = LitHttp.form(mapOf("data" to jsonParams))
        val request = LitHttp.request(
            url = url,
            method = "POST",
            body = body,
            headers = mapOf("Cookie" to cookie),
        )
        var attempt = 0
        while (true) {
            val response = LitHttp.blocking(request)
            val result = response.use { resp ->
                val code = resp.code
                if (code !in 200..299) {
                    AuthLog.record("XsfwService", "public-err url=${AuthLog.sanitizeUrl(url)} code=$code")
                    if (isTransientGatewayCode(code) && attempt == 0) {
                        return@use null
                    }
                    throw httpStatusException(code)
                }
                val text = resp.body.string()
                text to mergeSetCookie(cookie, resp.headers("Set-Cookie"))
            }
            if (result != null) return result
            attempt++
            Thread.sleep(GATEWAY_RETRY_DELAY_MS)
        }
    }

    /** 把非 2xx HTTP 状态码映射为准确的异常：只有 401/403 才算登录失效，502/503/504 明确提示高峰拥堵。 */
    fun httpStatusException(code: Int): ApiException = when {
        code == 401 || code == 403 -> ApiException(true, "查寝登录已失效（HTTP $code）")
        isTransientGatewayCode(code) -> ApiException(false, "查寝服务高峰拥堵（HTTP $code），请稍后重试")
        else -> ApiException(false, "查寝服务返回 HTTP $code")
    }

    private fun isTransientGatewayCode(code: Int): Boolean = code == 502 || code == 503 || code == 504

    /** 把响应里的 `Set-Cookie` 合并进 [cookie]，返回新串。 */
    fun mergeSetCookie(cookie: String, setCookies: List<String>): String {
        if (setCookies.isEmpty()) return cookie
        val jar = LinkedHashMap<String, String>()
        for (part in cookie.split(';')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            jar[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
        }
        var changed = false
        for (raw in setCookies) {
            // 只看 "名字=值" 这一段，后面可能是 Path=/xsfw; HttpOnly; Secure
            val pair = raw.substringBefore(';')
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val name = pair.substring(0, eq).trim()
            val value = pair.substring(eq + 1).trim()
            // 空值 + Max-Age=0 是「删掉这个 cookie」，不该塞进请求头
            if (value.isEmpty()) {
                if (jar.remove(name) != null) changed = true
                continue
            }
            if (jar[name] != value) {
                jar[name] = value
                changed = true
            }
        }
        if (!changed) return cookie
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /**
     * 提交签到，并带回本次实际生效的 cookie（理由同 [fetchStatusWithCookie]）。
     *
     * 返回 `((是否成功, 提示文案), 生效 cookie)` —— 签到被接受后紧接着要再读一次状态
     * 做验证，那份 cookie 直接用这里的，省掉一次角色绑定。
     *
     * **不要再加一个只返回结果的版本**：曾经有过 `submitSign(...) = ...first`，
     * 零调用，而且它把刷新后的 cookie 丢了 —— 谁顺手用了它，签到后的状态就会读旧会话。
     * 那不是死代码，是陷阱（`docs/DEFECTS.md` D18）。
     */
    fun submitSignWithCookie(
        cookie: String,
        lngBd09: Double,
        latBd09: Double,
        address: String,
    ): Pair<Pair<Boolean, String>, String> {
        if (!hasSession(cookie)) throw ApiException(true, "查寝未登录")
        val t0 = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("KQWZXX", address)
            put("JDZB", String.format(Locale.US, "%.6f", lngBd09).toDouble())
            put("WDZB", String.format(Locale.US, "%.6f", latBd09).toDouble())
        }.toString()
        // 调用方刚读完状态，手里的 cookie 通常已经带角色；直接提交可避开 21:00 高峰期
        // 多打一轮 getUserRoles/setAppRole 导致的 502。仅遇到 403/auth 时才补绑角色后重试一次。
        val (live, raw) = try {
            cookie to postForm(
                url = API_SIGN,
                cookie = cookie,
                jsonParams = payload,
                retryOnGatewayError = false,
                logAuthError = false,
            )
        } catch (e: ApiException) {
            if (!e.auth) throw e
            val bound = bindAppRole(cookie)
            bound to postForm(
                url = API_SIGN,
                cookie = bound,
                jsonParams = payload,
                retryOnGatewayError = false,
                logAuthError = true,
            )
        }
        val (ok, msg) = parseSignResult(raw)
        val ms = System.currentTimeMillis() - t0
        AuthLog.record("XsfwService", "sign ok=$ok ms=$ms msg=${AuthLog.sanitizeMessage(msg)}")
        return (ok to msg) to live
    }

    fun parseCqfs(rawJson: String): String {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return ""
        val data = obj.optJSONObject("data") ?: return ""
        return data.text("CQFS")
    }

    fun parseKqInfo(rawJson: String, cqfs: String = ""): CheckinStatus {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            throw ApiException(true, "查寝接口返回异常，请重新登录")
        }
        val code = root.text("code")
        if (code != "0") {
            val msg = root.text("msg").ifBlank { "查寝接口返回 code=$code" }
            if (code == "401" || code == "403" || msg.contains("登录") || msg.contains("会话")) {
                throw ApiException(true, msg)
            }
            throw ApiException(false, msg)
        }
        val data = root.optJSONObject("data") ?: throw ApiException(false, "查寝返回空数据")
        val cfg = data.optJSONObject("CONFIG_INFO")
        if ((cfg == null || cfg.length() == 0) && data.isNull("IS_CQMD") && data.isNull("IS_QJ")) {
            throw ApiException(false, "查寝未返回考勤状态")
        }
        if (cfg == null) {
            AuthLog.record("XsfwService", "parseKqInfo missing CONFIG_INFO hasCqmd=${data.has("IS_CQMD")}")
        }
        val cfgObj = cfg ?: JSONObject()
        val qd = data.optJSONObject("QD_INFO") ?: JSONObject()
        val dd = data.optJSONArray("DD_LIST") ?: JSONArray()
        val points = ArrayList<CheckinPoint>(dd.length())
        for (i in 0 until dd.length()) {
            val item = dd.optJSONObject(i) ?: continue
            val lng = item.text("JDZB").toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: continue
            val lat = item.text("WDZB").toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: continue
            val radius = item.text("YXFW").toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10_000.0 } ?: 100.0
            val name = item.text("QDDD")
            points.add(CheckinPoint(lng = lng, lat = lat, radiusMeters = radius, name = name))
        }
        return CheckinStatus(
            cqfs = cqfs,
            inDate = optFlag(cfgObj, "IN_DATE"),
            inTime = optFlag(cfgObj, "IN_TIME"),
            kqrq = cfgObj.text("KQRQ"),
            hasQd = optFlag(qd, "hasQd"),
            qdsj = qd.text("QDSJ").ifBlank { qd.text("QSSJ") },
            isZcgs = optFlag(qd, "IS_ZCGS"),
            isWg = optFlag(qd, "IS_WG"),
            isQj = optFlag(data, "IS_QJ"),
            isCqmd = optFlag(data, "IS_CQMD"),
            points = points,
        )
    }

    fun parseSignResult(rawJson: String): Pair<Boolean, String> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return false to "签到返回异常，可能登录态已失效"
        val code = root.text("code")
        val msg = root.text("msg")
        return (code == "0") to msg.ifBlank { if (code == "0") "签到成功" else "code=$code" }
    }

    private fun optFlag(obj: JSONObject, key: String): Boolean {
        val v = obj.opt(key) ?: return false
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.equals("true", ignoreCase = true) || v == "1"
            else -> false
        }
    }

    private fun postForm(
        url: String,
        cookie: String,
        jsonParams: String,
        retryOnGatewayError: Boolean = false,
        logAuthError: Boolean = true,
    ): String {
        if (!hasSession(cookie)) {
            throw ApiException(true, "查寝未登录")
        }
        // 服务端把整个 `data=<urlencoded json>` 当表单参数读，所以手动拼。
        //
        // 请求头只有 Referer/Accept/Origin，**刻意不带 `X-Requested-With`**：
        // 2026-12-04 实测，业务接口带上它就 403（金智 403 异常页），去掉才通。
        // 官方前端走 axios，同源请求本来也不发这个头。
        val body = LitHttp.text("data=" + URLEncoder.encode(jsonParams, "UTF-8"), "text/plain;charset=UTF-8")
        val request = LitHttp.request(
            url = url,
            method = "POST",
            body = body,
            headers = API_HEADERS + mapOf("Cookie" to cookie),
        )
        var attempt = 0
        while (true) {
            val t0 = System.currentTimeMillis()
            val response = LitHttp.blocking(request)
            val result = response.use { resp ->
                val code = resp.code
                val ms = System.currentTimeMillis() - t0
                if (code in 300..399 || code == 401 || code == 403) {
                    if (logAuthError) {
                        // 403 不带 Location，光看状态码分不清「会话失效」「没选角色」和「请求被拦」。
                        // 把响应体开头记下来，真机上才能判断是谁拒的。
                        val snippet = runCatching { resp.peekBody(512).string() }.getOrNull().orEmpty()
                        AuthLog.record(
                            "XsfwService",
                            "post auth-err code=$code ms=$ms loc=${AuthLog.sanitizeUrl(resp.header("Location"))} " +
                                "keys=${AuthLog.cookieKeys(cookie)} ct=${resp.header("Content-Type")} " +
                                "body=${AuthLog.sanitizeMessage(snippet)}",
                        )
                    }
                    throw ApiException(true, "查寝登录已失效")
                }
                if (code !in 200..299) {
                    AuthLog.record("XsfwService", "post http-err code=$code ms=$ms")
                    if (retryOnGatewayError && isTransientGatewayCode(code) && attempt == 0) {
                        return@use null
                    }
                    throw httpStatusException(code)
                }
                val text = resp.body.string()
                if (text.contains(CAS_HOST) || !text.trimStart().startsWith("{")) {
                    if (logAuthError) {
                        AuthLog.record("XsfwService", "post non-json code=$code ms=$ms keys=${AuthLog.cookieKeys(cookie)}")
                    }
                    throw ApiException(true, "查寝登录已失效")
                }
                text
            }
            if (result != null) return result
            attempt++
            Thread.sleep(GATEWAY_RETRY_DELAY_MS)
        }
    }

    private fun transformLat(x: Double, y: Double): Double {
        var r = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        r += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        r += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        r += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return r
    }

    private fun transformLng(x: Double, y: Double): Double {
        var r = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        r += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        r += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        r += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return r
    }
}
