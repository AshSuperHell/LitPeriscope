package com.openlit.litkoi.core.data.auth

sealed interface RenewBackoffDecision {
    data class Retry(val failureCount: Int, val delayMs: Long) : RenewBackoffDecision
    data class Exhausted(val failureCount: Int) : RenewBackoffDecision
}

object RenewBackoff {
    val DELAYS_MS: LongArray = longArrayOf(90_000L, 300_000L, 900_000L)
    const val MAX_FAILURE_COUNT = 4

    fun canAutoRenew(failureCount: Int): Boolean = failureCount < MAX_FAILURE_COUNT

    fun onFailure(failureCount: Int): RenewBackoffDecision = next(failureCount)

    fun onSuccessStillExpired(failureCount: Int): RenewBackoffDecision = next(failureCount)

    private fun next(failureCount: Int): RenewBackoffDecision {
        val next = failureCount.coerceAtLeast(0) + 1
        return if (next <= DELAYS_MS.size) {
            RenewBackoffDecision.Retry(next, DELAYS_MS[next - 1])
        } else {
            RenewBackoffDecision.Exhausted(next)
        }
    }
}

object SessionCookieFreshness {
    private val SESSION_COOKIE_NAMES: Map<String, Set<String>> = mapOf(
        CampusService.EDU to setOf("JSESSIONID"),
        CampusService.CARD to setOf("JSESSIONID"),
        CampusService.POWER to setOf("JSESSIONID"),
        CampusService.CHECKIN to setOf("JSESSIONID", "_WEU"),
        CampusService.CHAOXING to setOf("p_auth_token", "_uid", "UID"),
    )

    fun sessionValues(service: String, cookie: String): Map<String, String> {
        if (cookie.isBlank()) return emptyMap()
        val wanted = SESSION_COOKIE_NAMES[service]
        val result = LinkedHashMap<String, String>()
        for (part in cookie.split(';')) {
            val index = part.indexOf('=')
            if (index <= 0) continue
            val name = part.substring(0, index).trim()
            val value = part.substring(index + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            if (wanted == null || name in wanted) result[name] = value
        }
        return result
    }

    fun isReady(service: String, cookie: String): Boolean {
        val values = sessionValues(service, cookie)
        return when (service) {
            CampusService.EDU, CampusService.CARD, CampusService.POWER ->
                values["JSESSIONID"].orEmpty().isNotEmpty()
            CampusService.CHECKIN ->
                values["JSESSIONID"].orEmpty().isNotEmpty() && values["_WEU"].orEmpty().isNotEmpty()
            CampusService.CHAOXING -> values.isNotEmpty()
            else -> values.isNotEmpty()
        }
    }

    fun isFresh(
        service: String,
        before: String,
        after: String,
        confirmedByLanding: Boolean = false,
    ): Boolean {
        val afterValues = sessionValues(service, after)
        if (afterValues.isEmpty()) return false
        val beforeValues = sessionValues(service, before)
        if (beforeValues.isEmpty()) return true
        if (beforeValues != afterValues) return true
        return confirmedByLanding
    }
}

enum class LoginFailureKind {
    BAD_CREDENTIALS,
    SESSION_EXPIRED,
    TIMEOUT,
    NETWORK,
    CAS_ERROR,
    SLIDER,
    DYNAMIC_CODE_FALLBACK,
    UNKNOWN;

    companion object {
        fun fromBridge(kind: String): LoginFailureKind = when (kind.trim().lowercase()) {
            "bad_credentials" -> BAD_CREDENTIALS
            "cas_error", "cas_reload" -> CAS_ERROR
            "capture_failed", "captcha_timeout", "slider_failed", "slider_closed", "no_slider_btn" -> SLIDER
            "no_dynamic_input", "no_dynamic_submit", "no_login_btn" -> DYNAMIC_CODE_FALLBACK
            else -> UNKNOWN
        }
    }
}

object AutoLoginRetryPolicy {
    val DELAYS_MS: LongArray = longArrayOf(30_000L, 120_000L, 300_000L)

    fun shouldRetry(
        kind: LoginFailureKind,
        userCancelled: Boolean,
        message: String = "",
    ): Boolean = !userCancelled && kind != LoginFailureKind.BAD_CREDENTIALS
}
