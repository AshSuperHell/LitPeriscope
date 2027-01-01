package com.openlit.litkoi.core.data.campus

import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.text
import org.json.JSONArray
import org.json.JSONObject

object AttendanceService {

    const val HOST = XsfwService.HOST
    const val BASE = XsfwService.BASE
    const val SERVICE_URL = "$BASE/xsfw/sys/swmqdzsapp/*default/index.do"
    const val PAGE_URL = "$SERVICE_URL#/jrqd"

    const val APP_ID = "6390414391613368"
    const val APP_NAME = "swmqdzsapp"

    private const val API_ROLE = "$BASE/xsfw/sys/swpubapp/MobileCommon/getSelRoleConfig.do"
    private const val API_LIST = "$BASE/xsfw/sys/swmqdzsapp/MobileJrqdController/getJrqdList.do"
    private const val API_TODAY = "$BASE/xsfw/sys/swmqdzsapp/MobileJrqdController/getTodaySignInInfo.do"
    private const val API_SIGN = "$BASE/xsfw/sys/swmqdzsapp/MobileJrqdController/doSignIn.do"

    data class Point(
        val code: String,
        val name: String,
        val lng: Double,
        val lat: Double,
        val radiusMeters: Double,
    )

    data class Task(
        val rwbh: String,
        val title: String,
        val startDate: String,
        val endDate: String,
        val startTime: String,
        val endTime: String,
        val qdfs: String,
        val qdfsLabel: String,
        val qdpl: String,
        val qdplLabel: String,
        val sfqj: Boolean = false,
        val qjxssfqd: Boolean = false,
        val finished: Boolean = false,
        val todayNeeded: Boolean = false,
        val signed: Boolean = false,
        val signedAt: String = "",
        val signedPlace: String = "",
        val inWindow: Boolean = false,
        val allowOutOfRange: Boolean = false,
        val needsAdditional: Boolean = false,
        val curTime: String = "",
        val points: List<Point> = emptyList(),
    ) {
        val needsLocation: Boolean get() = qdfs.contains('1')
        val needsScan: Boolean get() = qdfs.contains('2') || qdfs.contains('3')
        val needsPhoto: Boolean get() = qdfs.contains('4')
        val nativeLocationOnly: Boolean get() = needsLocation && !needsScan && !needsPhoto && !needsAdditional

        //对应官方 onlyLocation：请假且不要求请假学生签到时不需要签。
        val blockedByLeave: Boolean get() = sfqj && !qjxssfqd

        val canSign: Boolean
            get() = todayNeeded && inWindow && !signed && !finished && !blockedByLeave
    }

    data class SignRequest(
        val rwbh: String,
        val inRange: Boolean,
        val pointCode: String?,
        val pointName: String,
        val lngBd09: Double,
        val latBd09: Double,
    )

    data class NearestPoint(
        val point: Point,
        val distanceMeters: Double,
    ) {
        val inRange: Boolean get() = distanceMeters <= point.radiusMeters
    }

    fun pickNearest(lngBd09: Double, latBd09: Double, points: List<Point>): NearestPoint? {
        var best: NearestPoint? = null
        for (point in points) {
            val dist = XsfwService.haversineMeters(lngBd09, latBd09, point.lng, point.lat)
            if (best == null || dist < best.distanceMeters) {
                best = NearestPoint(point = point, distanceMeters = dist)
            }
        }
        return best
    }

    fun pageUrl(rwbh: String? = null): String =
        if (rwbh.isNullOrBlank()) PAGE_URL else "$SERVICE_URL#/jrqdxq?RWBH=$rwbh"

    fun buildRoleJson(): String =
        JSONObject().put("APPID", APP_ID).put("APPNAME", APP_NAME).toString()

    fun buildListJson(): String =
        JSONObject()
            .put("querySetting", "[]")
            .put("pageNumber", 1)
            .put("pageSize", 50)
            .toString()

    fun buildTodayJson(rwbh: String): String = JSONObject().put("RWBH", rwbh).toString()

    fun buildSignJson(request: SignRequest): String {
        val obj = JSONObject()
        obj.put("SFFWN", if (request.inRange) "1" else "0")
        if (request.inRange && !request.pointCode.isNullOrBlank()) obj.put("DDDM", request.pointCode)
        obj.put("DDMC", request.pointName)
        obj.put("QDJD", request.lngBd09)
        obj.put("QDWD", request.latBd09)
        obj.put("RWBH", request.rwbh)
        return obj.toString()
    }

    fun fetchTasksWithCookie(cookie: String): Pair<String, List<Task>> {
        if (!XsfwService.hasSession(cookie)) throw ApiException(true, "签到未登录")
        val t0 = System.currentTimeMillis()
        val (roleRaw, roleJar) = XsfwService.postJsonWithCookie(
            url = API_ROLE,
            cookie = cookie,
            jsonParams = buildRoleJson(),
            referer = PAGE_URL,
            serviceLabel = "签到",
            retryOnGatewayError = true,
            logAuthError = false,
        )
        val role = parseRoot(roleRaw, "签到角色信息读取失败")
        val roleCode = role.text("code")
        if (roleCode != "0") {
            val msg = role.text("msg").ifBlank { "签到角色读取失败" }
            throw ApiException(roleCode == "401" || roleCode == "403" || msg.contains("登录") || msg.contains("会话"), msg)
        }

        var live = roleJar
        val (listRaw, listJar) = XsfwService.postJsonWithCookie(
            url = API_LIST,
            cookie = live,
            jsonParams = buildListJson(),
            referer = PAGE_URL,
            serviceLabel = "签到",
            retryOnGatewayError = true,
            logAuthError = true,
        )
        live = listJar
        val metas = parseTaskList(listRaw)

        val tasks = ArrayList<Task>(metas.size)
        for (meta in metas) {
            val (todayRaw, todayJar) = XsfwService.postJsonWithCookie(
                url = API_TODAY,
                cookie = live,
                jsonParams = buildTodayJson(meta.rwbh),
                referer = pageUrl(meta.rwbh),
                serviceLabel = "签到",
                retryOnGatewayError = true,
                logAuthError = true,
            )
            live = todayJar
            tasks += parseToday(todayRaw, meta)
        }
        AuthLog.record(
            "AttendanceService",
            "tasks ok ms=${System.currentTimeMillis() - t0} count=${tasks.size}",
        )
        return live to tasks
    }

    fun submitSignWithCookie(
        cookie: String,
        request: SignRequest,
    ): Pair<Pair<Boolean, String>, String> {
        if (!XsfwService.hasSession(cookie)) throw ApiException(true, "签到未登录")
        val t0 = System.currentTimeMillis()
        val (raw, live) = XsfwService.postJsonWithCookie(
            url = API_SIGN,
            cookie = cookie,
            jsonParams = buildSignJson(request),
            referer = pageUrl(request.rwbh),
            serviceLabel = "签到",
            retryOnGatewayError = false,
            logAuthError = true,
        )
        val (ok, msg) = parseSignResult(raw)
        AuthLog.record(
            "AttendanceService",
            "sign ok=$ok ms=${System.currentTimeMillis() - t0} msg=${AuthLog.sanitizeMessage(msg)}",
        )
        return (ok to msg) to live
    }

    fun parseTaskList(rawJson: String): List<Task> {
        val root = parseRoot(rawJson, "签到任务读取失败")
        val code = root.text("code")
        if (code != "0") {
            val msg = root.text("msg").ifBlank { "签到接口返回 code=$code" }
            throw ApiException(code == "401" || code == "403" || msg.contains("登录") || msg.contains("会话"), msg)
        }
        val array = root.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Task>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val rwbh = item.text("RWBH")
            if (rwbh.isBlank()) continue
            out += Task(
                rwbh = rwbh,
                title = item.text("RWMC"),
                startDate = item.text("QDKSRQ"),
                endDate = item.text("QDJSRQ"),
                startTime = item.text("QDKSSJ"),
                endTime = item.text("QDJSSJ"),
                qdfs = item.text("QDFS"),
                qdfsLabel = item.text("QDFS_DISPLAY"),
                qdpl = item.text("QDPL"),
                qdplLabel = item.text("QDPL_DISPLAY"),
                sfqj = flag(item, "SFQJ"),
                qjxssfqd = flag(item, "QJXSSFQD"),
            )
        }
        return out
    }

    fun parseToday(rawJson: String, meta: Task): Task {
        val root = parseRoot(rawJson, "签到状态读取失败")
        val code = root.text("code")
        if (code != "0") {
            val msg = root.text("msg").ifBlank { "签到接口返回 code=$code" }
            throw ApiException(code == "401" || code == "403" || msg.contains("登录") || msg.contains("会话"), msg)
        }
        val data = root.optJSONObject("data") ?: throw ApiException(false, "签到返回空数据")
        val rw = data.optJSONObject("RWXX") ?: JSONObject()
        val qd = data.optJSONObject("QDXX") ?: JSONObject()
        val dd = data.optJSONArray("DDLIST") ?: JSONArray()
        val points = ArrayList<Point>(dd.length())
        for (i in 0 until dd.length()) {
            val item = dd.optJSONObject(i) ?: continue
            val lng = item.text("JD").toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: continue
            val lat = item.text("WD").toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: continue
            val radius = item.text("YXFW").toDoubleOrNull()?.takeIf { it > 0.0 && it <= 100_000.0 } ?: 100.0
            points += Point(
                code = item.text("DDDM"),
                name = item.text("DDMC"),
                lng = lng,
                lat = lat,
                radiusMeters = radius,
            )
        }
        return meta.copy(
            title = rw.text("RWMC").ifBlank { meta.title },
            startDate = rw.text("QDKSRQ").ifBlank { meta.startDate },
            endDate = rw.text("QDJSRQ").ifBlank { meta.endDate },
            startTime = rw.text("QDKSSJ").ifBlank { meta.startTime },
            endTime = rw.text("QDJSSJ").ifBlank { meta.endTime },
            qdfs = rw.text("QDFS").ifBlank { meta.qdfs },
            qdfsLabel = rw.text("QDFS_DISPLAY").ifBlank { meta.qdfsLabel },
            qdpl = rw.text("QDPL").ifBlank { meta.qdpl },
            qdplLabel = rw.text("QDPL_DISPLAY").ifBlank { meta.qdplLabel },
            finished = flag(rw, "SFJS"),
            todayNeeded = flag(rw, "JRSFXYQD"),
            signed = flag(rw, "SFQD"),
            signedAt = qd.text("QDSJ"),
            signedPlace = qd.text("DDMC"),
            inWindow = flag(rw, "SFZSJDN"),
            allowOutOfRange = flag(rw, "SFFWWQD"),
            needsAdditional = flag(rw, "FJXX"),
            curTime = rw.text("CURTIME"),
            points = points,
        )
    }

    fun parseSignResult(rawJson: String): Pair<Boolean, String> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return false to "签到返回异常，可能登录态已失效"
        val code = root.text("code")
        val msg = root.optJSONObject("data")?.text("prompt").orEmpty().ifBlank { root.text("msg") }
        return (code == "0") to msg.ifBlank { if (code == "0") "签到成功" else "code=$code" }
    }

    private fun parseRoot(rawJson: String, fallback: String): JSONObject {
        return runCatching { JSONObject(rawJson) }.getOrElse {
            throw ApiException(true, fallback)
        }
    }

    private fun flag(obj: JSONObject, key: String): Boolean {
        val v = obj.opt(key) ?: return false
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.equals("true", ignoreCase = true) || v == "1"
            else -> false
        }
    }
}
