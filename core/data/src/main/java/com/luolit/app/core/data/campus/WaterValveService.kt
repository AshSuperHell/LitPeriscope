package com.luolit.app.core.data.campus

import com.luolit.app.core.data.card.CardApi
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * 新开普一卡通「绑定设备 / 远程开阀 / 远程关阀」服务。
 *
 * 协议来自 `ecard.lit.edu.cn` 官方前端脚本：
 * - `/js/water/waterCommon.js`（`getOftenUsetermList`）
 * - `/js/water/waterHomePage.js`（`termcodeOpenValve`、`selectCloseDeviceValve`）
 * - `/js/water/waterUsing.js`（`endUse`）
 * - `/js/water/waterManage.js`（`getBindTermList`、`bindTerm`、`cancelBindTerm`）
 */
object WaterValveService {

    const val API_OFTEN_LIST = "${CardApi.BASE}/bathroom/getOftenUsetermList"
    const val API_BIND_LIST = "${CardApi.BASE}/bathroom/getBindTermList"
    const val API_BIND_TERM = "${CardApi.BASE}/bathroom/bindTerm"
    const val API_CANCEL_BIND = "${CardApi.BASE}/bathroom/cancelBindTerm"
    const val API_OPEN_VALVE = "${CardApi.BASE}/boiling/termcodeOpenValve"
    const val API_END_USE = "${CardApi.BASE}/boiling/endUse"
    const val API_SELECT_CLOSE = "${CardApi.BASE}/bathroom/selectCloseDeviceValve"

    const val PAGE_WATER_HOME = "${CardApi.BASE}/waterpage/waterHomePage"
    const val PAGE_WATER_USING = "${CardApi.BASE}/waterpage/waterUsingPage"
    const val PAGE_WATER_MANAGE = "${CardApi.BASE}/waterpage/waterManagePage"

    /** 与 `CardRechargeService` 同口径，绕开服务端非微信 UA 门禁。 */
    const val UA_WECHAT = "${CardApi.UA} MicroMessenger/8.0.50"

    private const val TAG = "WaterValve"
    private const val AUTH_ERROR = "用水会话已失效，请重试或前往官方澡堂页"
    private const val NETWORK_GATE_ERROR = "校园网无法访问用水服务，请切换移动数据"

    private val OPEN_APP_ID_INPUT = Regex(
        """<input\b[^>]*\bid\s*=\s*["']openappid["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val VALUE_ATTR = Regex(
        """\bvalue\s*=\s*["']([^"']*)["']""",
        RegexOption.IGNORE_CASE,
    )

    data class BoundDevice(val poscode: String)

    data class ActiveValve(
        val poscode: String,
        val openAppId: String = "",
        val openedAt: Long = 0L,
    )

    data class ValveResult(
        val ok: Boolean,
        val code: String = "",
        val message: String = "",
        val openAppId: String = "",
        val alreadyClosed: Boolean = false,
    )

    data class UnclosedRecord(
        val poscode: String = "",
        val openAppId: String = "",
    )

    /** 6 位纯数字设备号。 */
    fun isValidPoscode(raw: String): Boolean {
        val clean = raw.trim()
        return clean.length == 6 && clean.all(Char::isDigit)
    }

    /** 拉取绑定设备列表：先查常用设备列表，为空时再查绑定列表兜底。 */
    fun fetchBoundDevices(cookie: String, waterOpenId: String): List<BoundDevice> {
        val t0 = System.currentTimeMillis()
        val body = JSONObject().put("openid", waterOpenId)
        val encodedOpenId = encodeOpenId(waterOpenId)
        val referer = "$PAGE_WATER_HOME?openid=$encodedOpenId&id=16"
        val oftenRaw = postJson(API_OFTEN_LIST, cookie, waterOpenId, body, referer)
        val oftenList = parseBoundDevices(oftenRaw)
        if (oftenList.isNotEmpty()) {
            AuthLog.record(TAG, "often ok ms=${System.currentTimeMillis() - t0} count=${oftenList.size}")
            return oftenList
        }
        val manageReferer = "$PAGE_WATER_MANAGE?openid=$encodedOpenId"
        val bindRaw = postJson(API_BIND_LIST, cookie, waterOpenId, body, manageReferer)
        val bindList = parseBoundDevices(bindRaw)
        AuthLog.record(TAG, "bindList fallback ok ms=${System.currentTimeMillis() - t0} count=${bindList.size}")
        return bindList
    }

    fun bindDevice(cookie: String, waterOpenId: String, bindCode: String): ValveResult {
        val code = bindCode.trim()
        if (!isValidPoscode(code)) {
            return ValveResult(ok = false, message = "请输入 6 位数字设备号")
        }
        val t0 = System.currentTimeMillis()
        val body = JSONObject()
            .put("openid", waterOpenId)
            .put("bindcode", code)
        val referer = "$PAGE_WATER_MANAGE?openid=${encodeOpenId(waterOpenId)}"
        val raw = postJson(API_BIND_TERM, cookie, waterOpenId, body, referer)
        val result = parseBindResult(raw, isUnbind = false)
        AuthLog.record(
            TAG,
            "bind ok=${result.ok} code=${result.code} ms=${System.currentTimeMillis() - t0} msg=${AuthLog.sanitizeMessage(result.message)}",
        )
        return result
    }

    fun unbindDevice(cookie: String, waterOpenId: String, poscode: String): ValveResult {
        val code = poscode.trim()
        if (code.isBlank()) {
            return ValveResult(ok = false, message = "请选择要解除绑定的设备")
        }
        val t0 = System.currentTimeMillis()
        val body = JSONObject()
            .put("openid", waterOpenId)
            .put("poscode", code)
        val referer = "$PAGE_WATER_MANAGE?openid=${encodeOpenId(waterOpenId)}"
        val raw = postJson(API_CANCEL_BIND, cookie, waterOpenId, body, referer)
        val result = parseBindResult(raw, isUnbind = true)
        AuthLog.record(
            TAG,
            "unbind ok=${result.ok} code=${result.code} ms=${System.currentTimeMillis() - t0} msg=${AuthLog.sanitizeMessage(result.message)}",
        )
        return result
    }

    /** 尽力而为读取使用中页的隐藏域 `#openappid`，失败绝不抛异常阻断主流程。 */
    fun fetchOpenAppId(cookie: String, waterOpenId: String, poscode: String): String {
        if (!CardApi.hasSession(cookie) || waterOpenId.isBlank() || poscode.isBlank()) return ""
        return runCatching {
            val encodedOpenId = encodeOpenId(waterOpenId)
            val encodedPos = URLEncoder.encode(poscode.trim(), "UTF-8")
            val request = LitHttp.request(
                url = "$PAGE_WATER_USING?openid=$encodedOpenId&poscode=$encodedPos",
                method = "GET",
                headers = mapOf(
                    "User-Agent" to UA_WECHAT,
                    "Accept" to "text/html,application/xhtml+xml",
                    "Referer" to "$PAGE_WATER_HOME?openid=$encodedOpenId&id=16",
                    "Cookie" to cookie,
                ),
            )
            LitHttp.blocking(request).use { resp ->
                if (resp.code !in 200..299) {
                    AuthLog.record(TAG, "openAppId skip code=${resp.code}")
                    return@use ""
                }
                val html = resp.body.string()
                if (BathService.isNetworkGate(html) || html.contains(CardApi.CAS_HOST)) {
                    return@use ""
                }
                val appId = parseOpenAppIdFromHtml(html)
                AuthLog.record(TAG, "openAppId fetched present=${appId.isNotEmpty()}")
                appId
            }
        }.getOrDefault("")
    }

    fun openValve(cookie: String, waterOpenId: String, poscode: String): ValveResult {
        val code = poscode.trim()
        if (!isValidPoscode(code)) {
            return ValveResult(ok = false, message = "请输入 6 位数字设备号")
        }
        val t0 = System.currentTimeMillis()
        val body = JSONObject()
            .put("openid", waterOpenId)
            .put("poscode", code)
        val referer = "$PAGE_WATER_HOME?openid=${encodeOpenId(waterOpenId)}&id=16"
        val raw = postJson(API_OPEN_VALVE, cookie, waterOpenId, body, referer)
        val parsed = parseOpenValveResult(raw)
        val resolvedAppId = if (parsed.ok && parsed.openAppId.isBlank()) {
            fetchOpenAppId(cookie, waterOpenId, code)
        } else {
            parsed.openAppId
        }
        AuthLog.record(
            TAG,
            "open ok=${parsed.ok} code=${parsed.code} hasAppId=${resolvedAppId.isNotBlank()} ms=${System.currentTimeMillis() - t0}",
        )
        return parsed.copy(openAppId = resolvedAppId)
    }

    fun closeValve(
        cookie: String,
        waterOpenId: String,
        poscode: String,
        openAppId: String,
    ): ValveResult {
        val code = poscode.trim()
        if (code.isBlank()) {
            return ValveResult(ok = false, message = "缺少设备号，请手动在机器上关水")
        }
        val t0 = System.currentTimeMillis()
        val resolvedAppId = openAppId.trim().ifBlank {
            fetchOpenAppId(cookie, waterOpenId, code)
        }
        val body = JSONObject()
            .put("openid", waterOpenId)
            .put("poscode", code)
            .put("openappid", resolvedAppId)
        val encodedOpenId = encodeOpenId(waterOpenId)
        val encodedPos = URLEncoder.encode(code, "UTF-8")
        val referer = "$PAGE_WATER_USING?openid=$encodedOpenId&poscode=$encodedPos"
        val raw = postJson(API_END_USE, cookie, waterOpenId, body, referer)
        val result = parseEndUseResult(raw)
        AuthLog.record(
            TAG,
            "close ok=${result.ok} alreadyClosed=${result.alreadyClosed} code=${result.code} " +
                "hasAppId=${resolvedAppId.isNotBlank()} ms=${System.currentTimeMillis() - t0}",
        )
        return result
    }

    /** 尽力而为查询未关阀记录，仅记录日志辅助排错。 */
    fun fetchUnclosedRecords(cookie: String, waterOpenId: String): List<UnclosedRecord> {
        return runCatching {
            val body = JSONObject().put("openid", waterOpenId)
            val referer = "$PAGE_WATER_HOME?openid=${encodeOpenId(waterOpenId)}&id=16"
            val raw = postJson(API_SELECT_CLOSE, cookie, waterOpenId, body, referer)
            val list = parseUnclosedRecords(raw)
            AuthLog.record(TAG, "unclosed count=${list.size}")
            list
        }.getOrElse { e ->
            AuthLog.record(TAG, "unclosed skip=${AuthLog.sanitizeMessage(e.message.orEmpty())}")
            emptyList()
        }
    }

    fun parseBoundDevices(rawJson: String): List<BoundDevice> {
        val root = checkCommonJson(rawJson)
        if (!root.optBoolean("success", true)) {
            val msg = root.optString("message").trim()
            if (msg.contains("资源受限")) throw ApiException(true, AUTH_ERROR)
            throw ApiException(false, msg.ifBlank { "获取绑定设备失败" })
        }
        val rd = root.optJSONObject("resultData") ?: return emptyList()
        val result = rd.optString("result").trim()
        if (result.isNotEmpty() && result != "000000") {
            throw ApiException(false, errorMessage(result, rd.optString("message")))
        }
        val arr = rd.optJSONArray("data") ?: return emptyList()
        val seen = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val code = item.optString("poscode").trim()
            if (code.isNotEmpty()) seen.add(code)
        }
        return seen.map { BoundDevice(it) }
    }

    fun parseOpenValveResult(rawJson: String): ValveResult {
        val root = checkCommonJson(rawJson)
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").trim()
            return ValveResult(ok = false, message = msg.ifBlank { "开阀失败" })
        }
        val rd = root.optJSONObject("resultData") ?: JSONObject()
        val result = rd.optString("result").trim()
        if (result == "000000") {
            val dataObj = rd.optJSONObject("data")
            val appId = rd.optString("openappid").trim()
                .ifBlank { dataObj?.optString("openappid")?.trim().orEmpty() }
            return ValveResult(ok = true, code = result, message = "已开启水阀", openAppId = appId)
        }
        return ValveResult(
            ok = false,
            code = result,
            message = errorMessage(result, rd.optString("message")),
        )
    }

    /**
     * 解析远程关阀结果。
     *
     * 大多数人会直接在机器上关水：此时页面还停留在使用中，再点「远程关阀」服务端通常会回
     * `WATER10005`（开阀记录不存在）。这种情况必须判成 `ok = true, alreadyClosed = true`，
     * 把本地开阀态顺手同步清掉，而不是报错把用户卡死在「使用中」。
     */
    fun parseEndUseResult(rawJson: String): ValveResult {
        val root = checkCommonJson(rawJson)
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").trim()
            if (isAlreadyClosedMessage(msg)) {
                return ValveResult(
                    ok = true,
                    message = "水阀已在机器端关闭，本地状态已同步",
                    alreadyClosed = true,
                )
            }
            return ValveResult(ok = false, message = "关阀失败：${msg.ifBlank { "请终端关阀" }}")
        }
        val rd = root.optJSONObject("resultData") ?: JSONObject()
        val result = rd.optString("result").trim()
        val msg = rd.optString("message").trim()
        if (result == "000000") {
            return ValveResult(ok = true, code = result, message = "已远程关闭水阀")
        }
        if (result == "WATER10005" || isAlreadyClosedMessage(msg)) {
            return ValveResult(
                ok = true,
                code = result,
                message = "水阀已在机器端关闭，本地状态已同步",
                alreadyClosed = true,
            )
        }
        return ValveResult(
            ok = false,
            code = result,
            message = "关阀失败：${errorMessage(result, msg)}",
        )
    }

    fun parseBindResult(rawJson: String, isUnbind: Boolean): ValveResult {
        val root = checkCommonJson(rawJson)
        val fallbackFail = if (isUnbind) "解绑失败" else "绑定失败"
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message").trim()
            return ValveResult(ok = false, message = msg.ifBlank { fallbackFail })
        }
        val rd = root.optJSONObject("resultData") ?: JSONObject()
        val result = rd.optString("result").trim()
        val msg = rd.optString("message").trim()
        if (result == "000000") {
            val okMsg = if (isUnbind) {
                "已解除设备绑定"
            } else {
                msg.ifBlank { "绑定设备成功" }
            }
            return ValveResult(ok = true, code = result, message = okMsg)
        }
        return ValveResult(
            ok = false,
            code = result,
            message = errorMessage(result, msg),
        )
    }

    fun parseOpenAppIdFromHtml(html: String): String {
        val tag = OPEN_APP_ID_INPUT.find(html)?.value ?: return ""
        return VALUE_ATTR.find(tag)?.groupValues?.get(1)?.trim().orEmpty()
    }

    fun parseUnclosedRecords(rawJson: String): List<UnclosedRecord> {
        if (BathService.isNetworkGate(rawJson) || rawJson.contains(CardApi.CAS_HOST)) {
            return emptyList()
        }
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val arr: JSONArray = root.optJSONArray("wcrList") ?: return emptyList()
        val out = ArrayList<UnclosedRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            out += UnclosedRecord(
                poscode = item.optString("poscode").trim(),
                openAppId = item.optString("openappid").trim(),
            )
        }
        return out
    }

    fun errorMessage(code: String, fallback: String = ""): String = when (code.trim()) {
        "WATER10001" -> "参数异常：业务类型无效"
        "WATER10002" -> "设备号长度校验失败，请检查 6 位数字"
        "WATER10003" -> "设备状态异常"
        "WATER10004" -> "绑定关系不存在"
        "WATER10005" -> "开阀记录不存在"
        "WATER10006" -> "设备没有绑定商户"
        "CORE20165" -> "请选择要解除绑定的设备"
        "CORE20259" -> "设备信息不存在"
        "CORE90009" -> "此设备没有注册"
        "CORE90010" -> "此设备没有绑定区域关系"
        else -> BathService.errorMessage(code, fallback)
    }

    private fun isAlreadyClosedMessage(msg: String): Boolean {
        if (msg.isBlank()) return false
        return msg.contains("开阀记录不存在") ||
            msg.contains("已关闭") ||
            msg.contains("已结束") ||
            msg.contains("未开阀")
    }

    private fun checkCommonJson(rawJson: String): JSONObject {
        if (BathService.isNetworkGate(rawJson)) {
            throw ApiException(false, NETWORK_GATE_ERROR)
        }
        if (rawJson.contains(CardApi.CAS_HOST) || !rawJson.trimStart().startsWith("{")) {
            throw ApiException(true, AUTH_ERROR)
        }
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            throw ApiException(true, AUTH_ERROR)
        }
        if (!root.optBoolean("success", true) && root.optString("message").contains("资源受限")) {
            throw ApiException(true, AUTH_ERROR)
        }
        return root
    }

    private fun encodeOpenId(openId: String): String = URLEncoder.encode(openId, "UTF-8")

    private fun postJson(
        apiUrl: String,
        cookie: String,
        waterOpenId: String,
        body: JSONObject,
        referer: String,
    ): String {
        if (!CardApi.hasSession(cookie) || waterOpenId.isBlank()) {
            throw ApiException(true, "校园卡未登录或会话已失效")
        }
        val encodedOpenId = encodeOpenId(waterOpenId)
        val targetUrl = if (apiUrl.contains("?")) "$apiUrl&openid=$encodedOpenId" else "$apiUrl?openid=$encodedOpenId"
        val request = LitHttp.request(
            url = targetUrl,
            method = "POST",
            body = LitHttp.json(body.toString()),
            headers = mapOf(
                "User-Agent" to UA_WECHAT,
                "Accept" to "application/json, text/plain, */*",
                "X-Requested-With" to "XMLHttpRequest",
                "Origin" to CardApi.BASE,
                "Referer" to referer,
                "Cookie" to cookie,
            ),
        )
        val response = try {
            LitHttp.blocking(request)
        } catch (e: ApiException) {
            AuthLog.record(TAG, "post io-error=${e.message}")
            throw e
        }
        return response.use { resp ->
            val code = resp.code
            val text = resp.body.string()
            if (BathService.isNetworkGate(text)) {
                AuthLog.record(TAG, "post network-gate code=$code keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(false, NETWORK_GATE_ERROR)
            }
            val noAuth = resp.header("Noauthentication").equals("true", ignoreCase = true)
            if (code in 300..399 || code == 401 || code == 403 || noAuth) {
                AuthLog.record(
                    TAG,
                    "post auth-err code=$code noauth=$noAuth loc=${AuthLog.sanitizeUrl(resp.header("Location"))} " +
                        "keys=${AuthLog.cookieKeys(cookie)}",
                )
                throw ApiException(true, AUTH_ERROR)
            }
            if (code !in 200..299) {
                AuthLog.record(TAG, "post http-err code=$code")
                throw ApiException(false, "用水服务返回 HTTP $code")
            }
            if (text.contains(CardApi.CAS_HOST) || !text.trimStart().startsWith("{")) {
                AuthLog.record(TAG, "post non-json code=$code keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, AUTH_ERROR)
            }
            val root = runCatching { JSONObject(text) }.getOrNull()
            if (root != null && !root.optBoolean("success", true) && root.optString("message").contains("资源受限")) {
                AuthLog.record(TAG, "post resource-restricted keys=${AuthLog.cookieKeys(cookie)}")
                throw ApiException(true, AUTH_ERROR)
            }
            text
        }
    }
}
