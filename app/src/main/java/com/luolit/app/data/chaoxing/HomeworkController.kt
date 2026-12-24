package com.luolit.app.data.chaoxing

import android.webkit.CookieManager
import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.feature.exams.HomeworkUiState
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 超星学习通作业控制器：懒加载、5 分钟本地缓存、跨天自动重拉、代际守卫。
 *
 * 与教务快照和校园卡独立，首次切到「作业」分段时才触发 SSO，
 * 不拖慢应用冷启动和首页下拉刷新。
 */
class HomeworkController(
    private val store: Store,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    @Serializable
    private data class CachePayload(
        val version: Int = CACHE_VERSION,
        val fetchedAt: Long = 0L,
        val fetchedDay: String = "",
        val items: List<ChaoxingHomework> = emptyList(),
    )

    @Serializable
    private data class IgnoredPayload(
        val ids: Set<String> = emptySet(),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cacheFile = File(store.appContext.filesDir, "chaoxing-homework.json")
    private val ignoredFile = File(store.appContext.filesDir, "chaoxing-homework-ignored.json")
    private val ignoredLock = Any()
    private var loadJob: Job? = null
    private var cacheLoaded = false
    private var cachedDay = ""
    private var cachedVersion = 0

    private val _ui = MutableStateFlow(HomeworkUiState())
    val ui: StateFlow<HomeworkUiState> = _ui.asStateFlow()

    /** 按需加载作业列表；[force] 为 true 时跳过 5 分钟新鲜期直接重拉。 */
    fun loadIfDue(force: Boolean = false) {
        if (loadJob?.isActive == true) return
        val gen = gate.current()
        loadJob = scope.launch {
            if (!cacheLoaded) {
                val (cached, ignored) = withContext(Dispatchers.IO) { readCache() to readIgnored() }
                cacheLoaded = true
                if (!gate.isCurrent(gen)) return@launch
                if (ignored.isNotEmpty()) {
                    _ui.update { it.copy(ignoredIds = it.ignoredIds + ignored) }
                }
                if (cached != null) {
                    cachedDay = cached.fetchedDay
                    cachedVersion = cached.version
                    _ui.update {
                        it.copy(
                            items = cached.items,
                            loaded = true,
                            fetchedAt = cached.fetchedAt,
                        )
                    }
                }
            }

            val today = LocalDate.now().toString()
            val now = System.currentTimeMillis()
            val current = _ui.value
            val isFresh = !force &&
                current.loaded &&
                cachedDay == today &&
                cachedVersion == CACHE_VERSION &&
                current.fetchedAt > 0L &&
                (now - current.fetchedAt) < FRESH_MS
            if (isFresh) return@launch

            val initialIds = CasSso.readIdsCookie()
            val hasTgc = CasSso.hasTgc(initialIds)
            val canAutoLogin = !hasTgc && CasAutoAuth.canAttempt(store, bypassCooldown = true)
            if (!hasTgc && !canAutoLogin) {
                _ui.update {
                    it.copy(
                        busy = false,
                        hasSso = false,
                        error = if (it.items.isNotEmpty()) "未登录学校统一身份认证，当前展示缓存" else null,
                    )
                }
                return@launch
            }

            _ui.update { it.copy(busy = true, hasSso = true, error = null) }
            try {
                val items = fetchWithWebSso()
                if (!gate.isCurrent(gen)) return@launch
                val at = System.currentTimeMillis()
                cachedDay = today
                cachedVersion = CACHE_VERSION
                withContext(Dispatchers.IO) {
                    writeCache(CachePayload(version = CACHE_VERSION, fetchedAt = at, fetchedDay = today, items = items))
                }
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(
                        items = items,
                        loaded = true,
                        busy = false,
                        hasSso = true,
                        error = null,
                        fetchedAt = at,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (!gate.isCurrent(gen)) return@launch
                val stillHasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
                _ui.update {
                    it.copy(
                        busy = false,
                        // 只有在确实没有 TGC 且未自动登回时才显示「未登录」空态；
                        // 否则把真实报错与重试按钮显示出来，不吞错误。
                        hasSso = stillHasTgc || !e.auth,
                        error = e.message ?: "读取学习通作业失败",
                    )
                }
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                _ui.update {
                    it.copy(
                        busy = false,
                        error = e.message ?: "读取学习通作业失败",
                    )
                }
            }
        }
    }

    private suspend fun fetchWithWebSso(): List<ChaoxingHomework> {
        // 1. 先复用 WebView CookieManager 里可能已有的超星登录态，省掉一次隐藏 WebView
        val existingCookie = readChaoxingCookie()
        if (ChaoxingService.hasAuthCookie(existingCookie)) {
            val first = runCatching {
                withContext(Dispatchers.IO) { ChaoxingService.fetchHomeworksWithCookie(existingCookie) }
            }
            first.getOrNull()?.let { return it }
            val failure = first.exceptionOrNull()
            if ((failure as? ApiException)?.auth != true) {
                throw failure ?: ApiException(false, "读取学习通作业失败")
            }
        }

        // 2. 学校 CAS 校验浏览器指纹，纯 OkHttp 换票 100% 失败，必须走隐藏 WebView 静默换票
        val hasTgc = CasSso.hasTgc(CasSso.readIdsCookie())
        var webCookie = if (hasTgc) {
            obtainChaoxingCookie()
        } else {
            null
        }
        if (webCookie.isNullOrBlank() && !hasTgc) {
            // 3. 确实没有 TGC 时才尝试一次自动重登，再换一次票
            val renewed = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)
            if (renewed !is CasAutoAuth.Result.Success) {
                throw ApiException(true, "统一身份认证已失效，请前往设置重新登录")
            }
            webCookie = obtainChaoxingCookie()
        }
        val finalCookie = readChaoxingCookie().takeIf { ChaoxingService.hasAuthCookie(it) }
            ?: webCookie
            ?: throw ApiException(false, "学习通免登回调未返回登录态，请稍后重试")
        return withContext(Dispatchers.IO) {
            ChaoxingService.fetchHomeworksWithCookie(finalCookie)
        }
    }

    private suspend fun obtainChaoxingCookie(): String? = CasSso.obtainSessionWeb(
        context = store.appContext,
        homeUrl = ChaoxingService.SSO_ENTRY,
        targetHost = ".chaoxing.com",
        fallbackCookieUrl = ChaoxingService.WORK_LIST_URL,
        logTag = "ChaoxingWeb",
        cookiePredicate = { ChaoxingService.hasAuthCookie(it) },
        postDelayMs = 1_500L,
        tolerateCasRedirect = true,
    )

    private fun readChaoxingCookie(): String = runCatching {
        CookieManager.getInstance().getCookie(ChaoxingService.WORK_LIST_URL).orEmpty()
    }.getOrDefault("")

    /** 忽略一项待完成作业；只改本机显示口径，不改超星数据。 */
    fun ignore(id: String) {
        if (id.isBlank()) return
        updateIgnored { it + id }
    }

    /** 把已忽略作业恢复到待完成列表。 */
    fun restore(id: String) {
        if (id.isBlank()) return
        updateIgnored { it - id }
    }

    private fun updateIgnored(transform: (Set<String>) -> Set<String>) {
        val before = _ui.value.ignoredIds
        val after = transform(before)
        if (after == before) return
        _ui.update { it.copy(ignoredIds = after) }
        scope.launch(Dispatchers.IO) {
            synchronized(ignoredLock) {
                writeIgnoredLocked(_ui.value.ignoredIds)
            }
        }
    }

    /** 退出统一身份认证 / 完全退出时清空内存与本机缓存。 */
    fun reset() {
        loadJob?.cancel()
        cacheLoaded = false
        cachedDay = ""
        cachedVersion = 0
        try {
            cacheFile.delete()
        } catch (_: Exception) {
        }
        _ui.value = HomeworkUiState()
        synchronized(ignoredLock) {
            try {
                ignoredFile.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun readCache(): CachePayload? {
        if (!cacheFile.exists()) return null
        return runCatching {
            json.decodeFromString(CachePayload.serializer(), cacheFile.readText())
        }.onFailure { e ->
            AuthLog.record("Homework", "read cache failed: ${e.message}")
        }.getOrNull()
    }

    private fun writeCache(payload: CachePayload) {
        val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
        try {
            tmp.writeText(json.encodeToString(CachePayload.serializer(), payload))
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.writeText(json.encodeToString(CachePayload.serializer(), payload))
                tmp.delete()
            }
        } catch (e: Exception) {
            try {
                tmp.delete()
            } catch (_: Exception) {
            }
            AuthLog.record("Homework", "write cache failed: ${e.message}")
        }
    }

    private fun readIgnored(): Set<String> = synchronized(ignoredLock) {
        if (!ignoredFile.exists()) return emptySet()
        runCatching {
            json.decodeFromString(IgnoredPayload.serializer(), ignoredFile.readText()).ids
        }.getOrElse { e ->
            AuthLog.record("Homework", "read ignored failed: ${e.message}")
            emptySet()
        }
    }

    private fun writeIgnoredLocked(ids: Set<String>) {
        try {
            if (ids.isEmpty()) {
                ignoredFile.delete()
                return
            }
            val text = json.encodeToString(IgnoredPayload.serializer(), IgnoredPayload(ids))
            val tmp = File(ignoredFile.parentFile, "${ignoredFile.name}.tmp")
            try {
                tmp.writeText(text)
                if (!tmp.renameTo(ignoredFile)) {
                    ignoredFile.writeText(text)
                    tmp.delete()
                }
            } catch (e: Exception) {
                try {
                    tmp.delete()
                } catch (_: Exception) {
                }
                throw e
            }
        } catch (e: Exception) {
            AuthLog.record("Homework", "write ignored failed: ${e.message}")
        }
    }

    companion object {
        private const val FRESH_MS = 5 * 60 * 1000L
        private const val CACHE_VERSION = 3
    }
}
