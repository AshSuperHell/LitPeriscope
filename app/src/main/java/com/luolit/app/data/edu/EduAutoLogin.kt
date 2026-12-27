package com.luolit.app.data.edu

import com.luolit.app.core.data.jw.JwAuth
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.Store
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

internal object EduAutoLogin {
    fun canAttempt(store: Store, now: Long = System.currentTimeMillis()): Boolean {
        val pref = store.preference
        val lastFail = pref.eduAutoLastFailAt
        return pref.eduAutoBlockedReason.isBlank() &&
            (lastFail == 0L || now - lastFail !in 0 until CasAutoAuth.FAIL_COOLDOWN_MS) &&
            !CasAutoAuth.withinOkGap(now, pref.eduAutoLastOkAt) &&
            !(lastFail > 0L && dayOf(lastFail) == dayOf(now) &&
                pref.eduAutoFailureCount >= CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY)
    }

    // 调用方持有教务续签锁，前台与后台共用同一份失败计数。
    suspend fun attempt(
        store: Store,
        isCurrent: () -> Boolean,
        credentials: SecretStore.Credentials,
        login: suspend (SecretStore.Credentials) -> JwAuth.Session,
    ): JwAuth.Session? {
        if (!isCurrent() || !canAttempt(store)) return null
        val pref = store.preference
        return try {
            login(credentials).takeIf { isCurrent() }?.also {
                pref.eduAutoLastOkAt = System.currentTimeMillis()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCurrent()) {
                val now = System.currentTimeMillis()
                val previous = pref.eduAutoLastFailAt
                val count = if (previous > 0L && dayOf(previous) == dayOf(now)) pref.eduAutoFailureCount else 0
                pref.eduAutoFailureCount = count + 1
                pref.eduAutoLastFailAt = now
                if (e is ApiException) {
                    if (e.credentialsRejected) pref.eduAutoBlockedReason = CasAutoAuth.BLOCKED_BAD_CREDENTIALS
                    if (e.codeRequired) pref.eduAutoBlockedReason = CasAutoAuth.BLOCKED_DYNAMIC_CODE
                }
            }
            throw e
        }
    }

    fun clear(store: Store) {
        store.preference.eduAutoBlockedReason = ""
        store.preference.eduAutoLastFailAt = 0L
        store.preference.eduAutoLastOkAt = 0L
        store.preference.eduAutoFailureCount = 0
    }

    private fun dayOf(time: Long) =
        Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
}
