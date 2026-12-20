package com.luolit.app.data.chaoxing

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
        val fetchedAt: Long = 0L,
        val fetchedDay: String = "",
        val items: List<ChaoxingHomework> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cacheFile = File(store.appContext.filesDir, "chaoxing-homework.json")
    private var loadJob: Job? = null
    private var cacheLoaded = false
    private var cachedDay = ""

    private val _ui = MutableStateFlow(HomeworkUiState())
    val ui: StateFlow<HomeworkUiState> = _ui.asStateFlow()

    /** 按需加载作业列表；[force] 为 true 时跳过 5 分钟新鲜期直接重拉。 */
    fun loadIfDue(force: Boolean = false) {
        if (loadJob?.isActive == true) return
        val gen = gate.current()
        loadJob = scope.launch {
            if (!cacheLoaded) {
                val cached = withContext(Dispatchers.IO) { readCache() }
                cacheLoaded = true
                if (!gate.isCurrent(gen)) return@launch
                if (cached != null) {
                    cachedDay = cached.fetchedDay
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
                val items = fetchWithRenew(initialIds)
                if (!gate.isCurrent(gen)) return@launch
                val at = System.currentTimeMillis()
                cachedDay = today
                withContext(Dispatchers.IO) {
                    writeCache(CachePayload(fetchedAt = at, fetchedDay = today, items = items))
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
                _ui.update {
                    it.copy(
                        busy = false,
                        hasSso = !e.auth,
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

    private suspend fun fetchWithRenew(initialIds: String): List<ChaoxingHomework> {
        var ids = initialIds
        if (CasSso.hasTgc(ids)) {
            val first = runCatching {
                withContext(Dispatchers.IO) { ChaoxingService.fetchHomeworks(ids) }
            }
            first.getOrNull()?.let { return it }
            val failure = first.exceptionOrNull()
            if ((failure as? ApiException)?.auth != true) {
                throw failure ?: ApiException(false, "读取学习通作业失败")
            }
        }
        // TGC 失效或缺失时，尝试一次自动重登再重走 SSO
        val renewed = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)
        if (renewed !is CasAutoAuth.Result.Success) {
            throw ApiException(true, "统一身份认证已失效，请前往设置重新登录")
        }
        ids = CasSso.readIdsCookie().ifBlank { ids }
        return withContext(Dispatchers.IO) { ChaoxingService.fetchHomeworks(ids) }
    }

    /** 退出统一身份认证 / 完全退出时清空内存与本机缓存。 */
    fun reset() {
        loadJob?.cancel()
        cacheLoaded = false
        cachedDay = ""
        try {
            cacheFile.delete()
        } catch (_: Exception) {
        }
        _ui.value = HomeworkUiState()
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

    companion object {
        private const val FRESH_MS = 5 * 60 * 1000L
    }
}
