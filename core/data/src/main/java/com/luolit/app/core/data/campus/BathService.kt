package com.luolit.app.core.data.campus

import com.luolit.app.core.model.User
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject
import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp

/**
 * 新开普一卡通「浴室预约 / 六位用水码」服务（`ecard.lit.edu.cn/bathroom`）。
 *
 * 与校园卡余额同域同会话（复用 `cardCookie` + `/homesso/openHomePage` 里提取的 96 位 `waterOpenId`），
 * 只需移动端 UA 即可直调，无需走微信 OAuth。
 */
object BathService {

    const val API_LIST = "${CardApi.BASE}/bathroom/getBathroomList"
    const val API_TERMINALS = "${CardApi.BASE}/bathroom/getNumberTerminals"
    const val API_ORDER = "${CardApi.BASE}/bathroom/orderBathroom"
    const val API_REVOKE = "${CardApi.BASE}/bathroom/revokeOrderBathroom"

    private val HHMM_FMT = DateTimeFormatter.ofPattern("HH:mm")

    data class Bathroom(
        val code: String,
        val name: String,
        val sex: String,
        val openTime: String,
        val closeTime: String,
        val slots: List<String>,
    )

    data class ActiveOrder(
        val orderNo: String,
        val bathroomCode: String,
        val bathroomName: String,
        val orderDate: String,
        val beginTime: String,
        val endTime: String,
        val verificationCode: String,
        val verificationType: String,
    )

    data class HistoryOrder(
        val bathroomName: String,
        val status: String,
        val orderDate: String,
        val beginTime: String,
        val endTime: String,
        val verificationCode: String,
    )

    data class BathOverview(
        val bathrooms: List<Bathroom>,
        val activeOrder: ActiveOrder?,
        val history: List<HistoryOrder>,
        val mySex: String,
        val currTime: String,
    )

    data class OrderResult(
        val ok: Boolean,
        val verificationCode: String = "",
        val message: String = "",
        val code: String = "",
    )

    fun fetchOverview(
        cookie: String,
        waterOpenId: String,
        today: LocalDate = LocalDate.now(),
        now: LocalDateTime = LocalDateTime.now(),
    ): BathOverview {
        val t0 = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("openid", waterOpenId)
            put("usertype", "1")
        }
        val raw = postJson(API_LIST, cookie, waterOpenId, body)
        val rawOrderCount = runCatching {
            JSONObject(raw).optJSONObject("data")?.optJSONArray("orderbathroomlist")?.length() ?: 0
        }.getOrDefault(0)
        val parsed = parseBathroomList(raw, today = today, now = now)
        val ms = System.currentTimeMillis() - t0
        val activeDay = parsed.activeOrder?.orderDate?.take(10)?.ifBlank { "-" } ?: "-"
        AuthLog.record(
            "BathService",
            "list ok ms=$ms rooms=${parsed.bathrooms.size} rawOrders=$rawOrderCount " +
                "active=${parsed.activeOrder != null} activeDay=$activeDay curr=${parsed.currTime.ifBlank { "-" }} " +
                "hist=${parsed.history.size}",
        )
        return parsed
    }

    fun fetchFreeTerminals(
        cookie: String,
        waterOpenId: String,
        bathroomCode: String,
        startDate: String,
        endDate: String,
    ): Int {
        val t0 = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("bathroomcode", bathroomCode)
            put("startdate", startDate.trim())
            put("enddate", endDate.trim())
        }
        val raw = postJson(API_TERMINALS, cookie, waterOpenId, body)
        val count = parseTerminalCount(raw)
        val ms = System.currentTimeMillis() - t0
        AuthLog.record("BathService", "terminals ok ms=$ms code=$bathroomCode free=$count")
        return count
    }

    fun orderBathroom(
        cookie: String,
        waterOpenId: String,
        bathroomCode: String,
        orderDate: String,
        beginTime: String,
        endTime: String,
    ): OrderResult {
        val t0 = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("openid", waterOpenId)
            put("orderbegintime", beginTime.trim())
            put("orderendtime", endTime.trim())
            put("orderdate", orderDate.trim())
            put("verificationtype", "1")
            put("validtype", "0")
            put("bathroomcode", bathroomCode)
            put("usertype", "1")
        }
        val raw = postJson(API_ORDER, cookie, waterOpenId, body)
        val res = parseOrderResult(raw)
        val ms = System.currentTimeMillis() - t0
        AuthLog.record("BathService", "order ok=${res.ok} ms=$ms code=$bathroomCode msg=${AuthLog.sanitizeMessage(res.message)}")
        return res
    }

    fun revokeOrder(
        cookie: String,
        waterOpenId: String,
        orderNo: String,
    ): Pair<Boolean, String> {
        val t0 = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("openid", waterOpenId)
            put("orderno", orderNo.trim())
        }
        val raw = postJson(API_REVOKE, cookie, waterOpenId, body)
        val res = parseRevokeResult(raw)
        val ms = System.currentTimeMillis() - t0
        AuthLog.record("BathService", "revoke ok=${res.first} ms=$ms msg=${AuthLog.sanitizeMessage(res.second)}")
        return res
    }

    fun parseBathroomList(
        rawJson: String,
        today: LocalDate = LocalDate.now(),
        now: LocalDateTime = LocalDateTime.now(),
    ): BathOverview {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            throw ApiException(true, "浴室预约数据解析失败，请重新登录")
        }
        val result = root.optString("result").trim()
        if (result != "000000") {
            val msg = root.optString("message").trim()
            throw ApiException(false, errorMessage(result, msg))
        }
        val boilingRoom = root.optString("boilingRoom").trim()
        val mySex = root.optString("mysex").trim()
        val currTime = root.optString("currTime").trim()
        val groupObj = root.optJSONObject("grouptime") ?: JSONObject()
        val delayMinutes = groupObj.optInt("delay", 0)
        val girlGroup = groupObj.optInt("girl", 0)
        val boyGroup = groupObj.optInt("boy", 0)
        val banObj = root.optJSONObject("bantime") ?: JSONObject()
        val banGirl = banObj.optString("girl").trim()
        val banBoy = banObj.optString("boy").trim()

        val data = root.optJSONObject("data") ?: JSONObject()
        val rawRooms = data.optJSONArray("bathroomlist") ?: JSONArray()
        val bathrooms = ArrayList<Bathroom>(rawRooms.length())
        for (i in 0 until rawRooms.length()) {
            val item = rawRooms.optJSONObject(i) ?: continue
            val code = item.optString("bathroomcode").trim()
            if (code.isBlank() || (boilingRoom.isNotBlank() && code == boilingRoom)) continue
            val name = item.optString("bathroomname").trim().ifBlank { "浴室 $code" }
            val sex = item.optString("sex").trim()
            val openTime = item.optString("businessopentime").trim().ifBlank { "00:00" }
            val closeTime = item.optString("businessclosetime").trim().ifBlank { "23:59" }
            val (groupMin, banTime) = if (sex == "0") {
                (girlGroup + delayMinutes) to banGirl
            } else {
                (boyGroup + delayMinutes) to banBoy
            }
            val slots = computeSlots(
                orderDate = today,
                groupMinutes = groupMin,
                delayMinutes = delayMinutes,
                openTime = openTime,
                closeTime = closeTime,
                banTime = banTime,
                now = now,
            )
            bathrooms.add(
                Bathroom(
                    code = code,
                    name = name,
                    sex = sex,
                    openTime = openTime,
                    closeTime = closeTime,
                    slots = slots,
                ),
            )
        }
        // 性别码是 "0"/"1" 这两个看不出含义的值，而浴室名里并不都带「男浴」「女浴」字样
        // （「开元校区第二浴池」就没有）。界面**不带**这个字段 —— 猜错的性别会把用户
        // 引到错误的浴室，`BathUiState.BathroomUi` 连字段都不留，由反射测试守住。
        // 这里只把 code、sex 与名字成对记一行，供以后真要重做判定时对照。
        // 2026-12-04 实测：109=0(第二浴池) 111=1(九都男浴) 110=0(九都女浴)
        // 103=0(开元女浴) 102=1(开元男浴) 107=1 108=1 106=0 105=0
        if (bathrooms.isNotEmpty()) {
            AuthLog.record(
                "BathService",
                "sex map: " + bathrooms.joinToString(", ") { "${it.code}=${it.sex}(${it.name})" },
            )
        }

        val currMinutes = parseClockMinutes(currTime) ?: (now.hour * 60 + now.minute)
        val rawOrders = data.optJSONArray("orderbathroomlist") ?: JSONArray()
        var todayOrder: ActiveOrder? = null
        var fallbackOrder: ActiveOrder? = null
        for (i in 0 until rawOrders.length()) {
            val item = rawOrders.optJSONObject(i) ?: continue
            if (isInactiveOrder(item)) continue
            val code = item.optString("verificationcodestr").trim()
                .ifBlank { item.optString("verificationcode").trim() }
            if (code.isBlank()) continue
            val orderDatetime = item.optString("orderdatetime").trim()
            val parsedDay = parseOrderDate(orderDatetime)
            val beginTime = item.optString("orderbegintime").trim()
            val endTime = item.optString("orderendtime").trim()
            val candidate = ActiveOrder(
                orderNo = item.opt("orderno")?.toString()?.takeUnless { it == "null" }?.trim().orEmpty(),
                bathroomCode = item.optString("bathroomcode").trim(),
                bathroomName = item.optString("bathroomname").trim(),
                orderDate = orderDatetime,
                beginTime = beginTime,
                endTime = endTime,
                verificationCode = code,
                verificationType = item.optString("verificationtypestr").trim().ifBlank { "六位预约码" },
            )
            // 服务端已将有效单放在 orderbathroomlist、历史单放在 orderbathroomhislist。
            // validtype="0" 场景下未核销用水码会跨天停留在 orderbathroomlist 且阻止再次申请（WATER10007）；
            // 当天未过时段的单优先展示，若当天时段明确已过则跳过；跨天仍在有效列表里的单保留作兜底展示与退订入口。
            if (parsedDay == today) {
                if (isSlotExpiredToday(beginTime, endTime, currMinutes)) continue
                todayOrder = candidate
                break
            } else if (fallbackOrder == null) {
                fallbackOrder = candidate
            }
        }
        val activeOrder = todayOrder ?: fallbackOrder

        val rawHistory = data.optJSONArray("orderbathroomhislist") ?: JSONArray()
        val history = ArrayList<HistoryOrder>(minOf(12, rawHistory.length()))
        for (i in 0 until rawHistory.length()) {
            if (history.size >= 12) break
            val item = rawHistory.optJSONObject(i) ?: continue
            history.add(
                HistoryOrder(
                    bathroomName = item.optString("bathroomname").trim(),
                    status = item.optString("revokestr").trim(),
                    orderDate = item.optString("orderdatetime").trim(),
                    beginTime = item.optString("orderbegintime").trim(),
                    endTime = item.optString("orderendtime").trim(),
                    verificationCode = item.optString("verificationcodestr").trim()
                        .ifBlank { item.optString("verificationcode").trim() },
                ),
            )
        }

        return BathOverview(
            bathrooms = bathrooms,
            activeOrder = activeOrder,
            history = history,
            mySex = mySex,
            currTime = currTime,
        )
    }

    /**
     * 复刻官方 `waterCommon.js` `getTimeGroupPoint` + `getTimeGroupSlot` 算法：
     * - 必须用字符串字典序排 `timeList`（学校下发 `bantime="9:00-9:01"` 时 `"0000" < "2359" < "900" < "901"`，
     *   若按整数排序会把 `00:00-23:59` 切碎导致无时段）。
     */
    fun computeSlots(
        orderDate: LocalDate,
        groupMinutes: Int,
        delayMinutes: Int,
        openTime: String,
        closeTime: String,
        banTime: String,
        now: LocalDateTime = LocalDateTime.now(),
    ): List<String> {
        if (groupMinutes <= 0) return emptyList()
        val timeList = mutableListOf<String>()
        if (openTime.isNotBlank()) timeList.add(openTime.trim())
        if (closeTime.isNotBlank()) timeList.add(closeTime.trim())
        if (banTime.isNotBlank()) {
            for (seg in banTime.split(';')) {
                val parts = seg.split('-')
                if (parts.size == 2) {
                    val a = parts[0].trim()
                    val b = parts[1].trim()
                    if (a.isNotBlank() && b.isNotBlank() && a != b) {
                        timeList.add(a)
                        timeList.add(b)
                    }
                }
            }
        }
        // 官方前端按字符串比较 `a.replace(":","") > b.replace(":","")`
        timeList.sortWith { a, b -> a.replace(":", "").compareTo(b.replace(":", "")) }

        val openIntervals = ArrayList<Pair<String, String>>(timeList.size / 2)
        var idx = 0
        while (idx + 1 < timeList.size) {
            openIntervals.add(timeList[idx] to timeList[idx + 1])
            idx += 2
        }

        val datePoints = mutableListOf<String>()
        for ((startStr, endStr) in openIntervals) {
            val startParsed = parseHm(startStr) ?: continue
            val endParsed = parseHm(endStr) ?: continue
            var cur = orderDate.atTime(startParsed)
            val end = orderDate.atTime(endParsed)
            var guard = 0
            while (!cur.isAfter(end) && guard++ < 500) {
                datePoints.add(cur.toLocalTime().format(HHMM_FMT))
                cur = cur.plusMinutes(groupMinutes.toLong())
            }
        }

        // datePoints 在区间内是升序的，官方 JS 先 unshift 再逆序遍历并 reverse，最终仍为升序
        val out = mutableListOf<String>()
        for (i in 0 until datePoints.size - 1) {
            val p1 = datePoints[i]
            val p2 = datePoints[i + 1]
            val t2 = parseHm(p2) ?: continue
            val deadline = orderDate.atTime(t2).minusMinutes(delayMinutes.toLong())
            if (!now.isBefore(deadline)) continue

            val k1 = p1.replace(":", "")
            val k2 = p2.replace(":", "")
            val fitsAnyOpen = openIntervals.any { (s, e) ->
                val sk = s.replace(":", "")
                val ek = e.replace(":", "")
                k1 >= sk && k1 < ek && k2 > sk && k2 <= ek
            }
            if (fitsAnyOpen) {
                out.add("$p1 - $p2")
            }
        }
        return out
    }

    fun parseTerminalCount(rawJson: String): Int {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            throw ApiException(false, "剩余喷头数返回异常")
        }
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").trim().ifBlank { "获取喷头数量失败" }
            throw ApiException(false, msg)
        }
        val rd = root.optJSONObject("resultData") ?: JSONObject()
        val result = rd.optString("result").trim()
        if (result != "000000") {
            throw ApiException(false, errorMessage(result, rd.optString("message")))
        }
        val data = rd.optJSONObject("data") ?: JSONObject()
        return data.optInt("number", 0)
    }

    fun parseOrderResult(rawJson: String): OrderResult {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            return OrderResult(ok = false, message = "预约接口返回异常")
        }
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").trim().ifBlank { "预约失败" }
            return OrderResult(ok = false, message = msg)
        }
        val rd = root.optJSONObject("resultData") ?: JSONObject()
        val result = rd.optString("result").trim()
        if (result == "000000") {
            val data = rd.optJSONObject("data") ?: JSONObject()
            val code = data.optString("verificationcode").trim()
                .ifBlank { data.optString("verificationcodestr").trim() }
            return OrderResult(ok = true, verificationCode = code, message = "预约成功", code = result)
        }
        return OrderResult(ok = false, message = errorMessage(result, rd.optString("message")), code = result)
    }

    fun parseRevokeResult(rawJson: String): Pair<Boolean, String> {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            return false to "取消预约返回异常"
        }
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").trim().ifBlank { "取消预约失败" }
            return false to msg
        }
        val rd = root.optJSONObject("resultData") ?: JSONObject()
        val result = rd.optString("result").trim()
        return if (result == "000000") {
            true to "已取消本次预约"
        } else {
            false to errorMessage(result, rd.optString("message"))
        }
    }

    /**
     * 这份内容是不是「校园网出口改写」造成的，而不是真的没登录。
     *
     * 校园 Wi-Fi 下访问 `/waterpage`、`/bathroom` 下的接口，服务端（或出口设备）一律回
     * 「请使用微信客户端访问」；同一账号切移动数据立刻恢复。所以它跟 cookie、openid
     * 都无关，不能拿去触发静默换票。
     */
    fun isNetworkGate(body: String): Boolean = body.contains("请使用微信客户端访问")

    fun errorMessage(code: String, fallback: String = ""): String = when (code.trim()) {
        "WATER10007" -> "您当前已有用水码，请勿重复申请"
        "WATER10008" -> "当前浴室状态异常，不可预约"
        "WATER10009" -> "您爽约次数过多，已禁止预约"
        "WATER10010" -> "预约时间小于当前时间，禁止预约"
        "WATER10011" -> "不在浴室开放时间，禁止申请"
        "WATER10012" -> "手机号为空，请先完善手机号再申请"
        "WATER10013" -> "空闲终端数不足，无法申请"
        "WATER10014" -> "操作异常，洗浴码预约失败"
        "WATER10015" -> "预约信息不存在"
        "WATER10016" -> "存在多个订单"
        "WATER10018" -> "生成用水验证码失败"
        "WATER10019" -> "浴室信息不存在"
        "WATER10020" -> "订单未提交"
        else -> fallback.trim().ifBlank { "操作失败（$code）" }
    }

    private fun isInactiveOrder(item: JSONObject): Boolean {
        val status = listOf(
            item.optString("revokestr"),
            item.optString("orderstatusstr"),
            item.optString("statusstr"),
        ).joinToString(" ").trim()
        if (status.isEmpty()) return false
        return status.contains("已取消") ||
            status.contains("已退订") ||
            status.contains("已使用") ||
            status.contains("已结束") ||
            status.contains("已过期") ||
            status.contains("已失效")
    }

    private fun isSlotExpiredToday(beginTime: String, endTime: String, currMinutes: Int): Boolean {
        val toMin = parseClockMinutes(endTime) ?: return false
        val fromMin = parseClockMinutes(beginTime) ?: 0
        // 全天配置 00:00 - 23:59 在 23:59 当分钟仍有效，不提前一分钟隐藏
        if (fromMin == 0 && toMin >= 23 * 60 + 59) return false
        val endAbs = if (toMin < fromMin) toMin + 24 * 60 else toMin
        return currMinutes >= endAbs
    }

    /** 兼容 "1219"、"905"、"12:19"、"12:19:30"、"121930" 等服务端时间格式，统一转当日分钟数。 */
    fun parseClockMinutes(raw: String): Int? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.contains(':')) {
            val parts = cleaned.split(':')
            val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
            val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return null
            return if (h in 0..23 && m in 0..59) h * 60 + m else null
        }
        val digits = cleaned.filter(Char::isDigit)
        val (h, m) = when (digits.length) {
            3 -> digits.substring(0, 1).toInt() to digits.substring(1, 3).toInt()
            4 -> digits.substring(0, 2).toInt() to digits.substring(2, 4).toInt()
            5 -> digits.substring(0, 1).toInt() to digits.substring(1, 3).toInt()
            6 -> digits.substring(0, 2).toInt() to digits.substring(2, 4).toInt()
            else -> return null
        }
        return if (h in 0..23 && m in 0..59) h * 60 + m else null
    }

    /** 兼容 "2026-12-03 12:10:00"、"2026/12/3"、"2026-12-3" 等订单日期格式。 */
    fun parseOrderDate(raw: String): LocalDate? {
        val token = raw.trim().substringBefore(' ').substringBefore('T')
        if (token.isEmpty()) return null
        val parts = token.replace('/', '-').split('-')
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, m, d) }.getOrNull()
    }

    private fun parseHm(raw: String): LocalTime? {
        val parts = raw.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return LocalTime.of(h, m)
    }

    private fun postJson(
        apiUrl: String,
        cookie: String,
        waterOpenId: String,
        body: JSONObject,
    ): String {
        if (!CardApi.hasSession(cookie) || waterOpenId.isBlank()) {
            throw ApiException(true, "校园卡未登录或会话已失效")
        }
        val encodedOpenId = URLEncoder.encode(waterOpenId, "UTF-8")
        val targetUrl = if (apiUrl.contains("?")) "$apiUrl&openid=$encodedOpenId" else "$apiUrl?openid=$encodedOpenId"
        val request = LitHttp.request(
            url = targetUrl,
            method = "POST",
            body = LitHttp.json(body.toString()),
            headers = mapOf(
                "User-Agent" to CardApi.UA,
                "Accept" to "application/json, text/plain, */*",
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to CardApi.BASE,
                "Referer" to "${CardApi.BASE}/waterpage/bathroomOrderPage?openid=$encodedOpenId&usertype=1",
                "Cookie" to cookie,
            ),
        )
        val response = try {
            LitHttp.blocking(request)
        } catch (e: ApiException) {
            AuthLog.record("BathService", "post io-error=${e.message}")
            throw e
        }
        return response.use { resp ->
            val code = resp.code
            val text = resp.body.string()
            // 校园网出口会把用水服务改写成「请使用微信客户端访问」。这是网络侧的限制，
            // 跟会话没关系（实测同一台手机切移动数据立刻正常）。当成登录失效去换票、
            // 重试全是白费，还会在界面上说假话，所以先单独认这一种。
            if (isNetworkGate(text)) {
                AuthLog.record("BathService", "post network-gate code=$code keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(false, "校园网无法访问用水服务，请切换移动数据")
            }
            val noAuth = resp.header("Noauthentication").equals("true", ignoreCase = true)
            if (code in 300..399 || code == 401 || code == 403 || noAuth) {
                AuthLog.record(
                    "BathService",
                    "post auth-err code=$code noauth=$noAuth loc=${AuthLog.sanitizeUrl(resp.header("Location"))} keys=${AuthLog.cookieKeys(cookie)}",
                )
                throw ApiException(true, "浴室会话已失效，请打开官方澡堂页重试")
            }
            if (code !in 200..299) {
                AuthLog.record("BathService", "post http-err code=$code")
                throw ApiException(false, "浴室预约服务返回 HTTP $code")
            }
            if (text.contains(CardApi.CAS_HOST) || !text.trimStart().startsWith("{")) {
                AuthLog.record("BathService", "post non-json code=$code keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, "浴室会话已失效，请打开官方澡堂页重试")
            }
            val root = runCatching { JSONObject(text) }.getOrNull()
            if (root != null && !root.optBoolean("success", true) && root.optString("message").contains("资源受限")) {
                AuthLog.record("BathService", "post resource-restricted keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, "浴室会话已失效，请打开官方澡堂页重试")
            }
            text
        }
    }
}
