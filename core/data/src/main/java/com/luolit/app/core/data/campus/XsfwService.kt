package com.luolit.app.core.data.campus

import com.luolit.app.core.model.User
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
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
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException

/**
 * 智慧学工「智能查寝」服务（`xsfw.sec.lit.edu.cn`）。
 *
 * 与校园卡 / 智慧用电共用 `ids.lit.edu.cn` CAS 认证，但业务侧会话要求同时持有
 * `JSESSIONID` 与 `_WEU`，且必须由真实 WebView 走完登录流程种下（纯 HTTP 登录会被判 403）。
 * 签到只采纳设备真实定位（WGS-84 → GCJ-02 → BD-09），绝不伪造固定坐标。
 */
object XsfwService {

    const val HOST = "xsfw.sec.lit.edu.cn"
    const val BASE = "https://xsfw.sec.lit.edu.cn"
    const val SERVICE_URL = "$BASE/xsfw/sys/swmzncqapp/*default/index.do"
    const val CHECKIN_PAGE_URL = "$SERVICE_URL#/xscq/kqqdx"
    const val API_CQFS = "$BASE/xsfw/sys/swmzncqapp/kqController/getCqfsAndFzr.do"
    const val API_INFO = "$BASE/xsfw/sys/swmzncqapp/kqController/getKqInfo.do"
    const val API_SIGN = "$BASE/xsfw/sys/swmzncqapp/kqController/addKqInfo.do"

    private const val CAS_HOST = "ids.lit.edu.cn"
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

    fun fetchStatus(cookie: String): CheckinStatus {
        val t0 = System.currentTimeMillis()
        val cqfsRaw = postForm(API_CQFS, cookie, """{"queryFzr":false,"queryCqfs":true}""")
        val cqfs = parseCqfs(cqfsRaw)
        val infoRaw = postForm(API_INFO, cookie, "{}")
        val status = parseKqInfo(infoRaw, cqfs)
        val ms = System.currentTimeMillis() - t0
        AuthLog.record(
            "XsfwService",
            "status ok ms=$ms cqfs=${status.cqfs.ifBlank { "-" }} inDate=${status.inDate} " +
                "inTime=${status.inTime} hasQd=${status.hasQd} zcgs=${status.isZcgs} " +
                "cqmd=${status.isCqmd} qj=${status.isQj} pts=${status.points.size}",
        )
        return status
    }

    fun submitSign(
        cookie: String,
        lngBd09: Double,
        latBd09: Double,
        address: String,
    ): Pair<Boolean, String> {
        val t0 = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("KQWZXX", address)
            put("JDZB", String.format(Locale.US, "%.6f", lngBd09).toDouble())
            put("WDZB", String.format(Locale.US, "%.6f", latBd09).toDouble())
        }
        val raw = postForm(API_SIGN, cookie, payload.toString())
        val (ok, msg) = parseSignResult(raw)
        val ms = System.currentTimeMillis() - t0
        AuthLog.record("XsfwService", "sign ok=$ok ms=$ms msg=${AuthLog.sanitizeMessage(msg)}")
        return ok to msg
    }

    fun parseCqfs(rawJson: String): String {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return ""
        val data = obj.optJSONObject("data") ?: return ""
        return data.opt("CQFS")?.toString()?.takeUnless { it == "null" }?.trim().orEmpty()
    }

    fun parseKqInfo(rawJson: String, cqfs: String = ""): CheckinStatus {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            throw ApiException(true, "查寝接口返回异常，请重新登录")
        }
        val code = root.opt("code")?.toString()?.trim().orEmpty()
        if (code != "0") {
            val msg = root.optString("msg").trim().ifBlank { "查寝接口返回 code=$code" }
            if (code == "401" || code == "403" || msg.contains("登录") || msg.contains("会话")) {
                throw ApiException(true, msg)
            }
            throw ApiException(false, msg)
        }
        val data = root.optJSONObject("data") ?: JSONObject()
        val cfg = data.optJSONObject("CONFIG_INFO") ?: JSONObject()
        val qd = data.optJSONObject("QD_INFO") ?: JSONObject()
        val dd = data.optJSONArray("DD_LIST") ?: JSONArray()
        val points = ArrayList<CheckinPoint>(dd.length())
        for (i in 0 until dd.length()) {
            val item = dd.optJSONObject(i) ?: continue
            val lng = item.opt("JDZB")?.toString()?.toDoubleOrNull() ?: continue
            val lat = item.opt("WDZB")?.toString()?.toDoubleOrNull() ?: continue
            val radius = item.opt("YXFW")?.toString()?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 100.0
            val name = item.optString("QDDD").trim()
            points.add(CheckinPoint(lng = lng, lat = lat, radiusMeters = radius, name = name))
        }
        return CheckinStatus(
            cqfs = cqfs,
            inDate = optFlag(cfg, "IN_DATE"),
            inTime = optFlag(cfg, "IN_TIME"),
            kqrq = cfg.optString("KQRQ").trim(),
            hasQd = optFlag(qd, "hasQd"),
            qdsj = qd.optString("QDSJ").trim().ifBlank { qd.optString("QSSJ").trim() },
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
        val code = root.opt("code")?.toString()?.trim().orEmpty()
        val msg = root.optString("msg").trim()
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

    private fun postForm(url: String, cookie: String, jsonParams: String): String {
        if (!hasSession(cookie)) {
            throw ApiException(true, "查寝未登录")
        }
        val bodyBytes = ("data=" + URLEncoder.encode(jsonParams, "UTF-8")).toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        val t0 = System.currentTimeMillis()
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("User-Agent", CardApi.UA)
                setRequestProperty("Content-Type", "text/plain;charset=UTF-8")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("Origin", BASE)
                setRequestProperty("Referer", CHECKIN_PAGE_URL)
                setRequestProperty("Cookie", cookie)
                setFixedLengthStreamingMode(bodyBytes.size)
                outputStream.use { it.write(bodyBytes) }
            }
            val code = conn.responseCode
            val ms = System.currentTimeMillis() - t0
            if (code in 300..399 || code == 401 || code == 403) {
                AuthLog.record(
                    "XsfwService",
                    "post auth-err code=$code ms=$ms loc=${AuthLog.sanitizeUrl(conn.getHeaderField("Location"))} keys=${AuthLog.cookieKeys(cookie)}",
                )
                throw ApiException(true, "查寝登录已失效")
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code !in 200..299) {
                AuthLog.record("XsfwService", "post http-err code=$code ms=$ms")
                throw ApiException(false, "查寝服务返回 HTTP $code")
            }
            if (text.contains(CAS_HOST) || !text.trimStart().startsWith("{")) {
                AuthLog.record("XsfwService", "post non-json code=$code ms=$ms keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, "查寝登录已失效")
            }
            return text
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } finally {
            conn?.disconnect()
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
