package com.luolit.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.ApiException
import com.luolit.app.data.DataService
import com.luolit.app.data.Snapshot
import com.luolit.app.data.Store
import com.luolit.app.data.SyncCodec
import com.luolit.app.data.SyncPayload
import com.luolit.app.data.UpdateChecker
import com.luolit.app.data.UpdateInfo
import com.luolit.app.data.compareVersions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Phase { Boot, NeedLogin, Loading, Ready, Failed }

/** 刷新按钮的瞬时反馈：空闲 / 成功 / 失败。 */
enum class RefreshMark { None, Success, Failure }

data class UiState(
    val phase: Phase = Phase.Boot,
    val snapshot: Snapshot? = null,
    val error: String? = null,
    val refreshing: Boolean = false,
    val theme: String = "system",
    val fontScale: FontScale = FontScale.Large,
    val toast: String? = null,
    val weekIndex: Int = 0,
    val route: Route = Route.Overview,
    /** 「考试」页当前选中的学期代码，空串 = 全部学期。 */
    val examTerm: String = "",
    val gradeQuery: String = "",
    val lastSyncAt: Long = 0L,
    /** 待展示的同步二维码；非空时弹窗。 */
    val syncPayload: SyncPayload? = null,
    /** 扫码导入的结果提示。 */
    val scanMessage: String? = null,
    val scanning: Boolean = false,
    /** 刷新按钮上的成功/失败标记。 */
    val refreshMark: RefreshMark = RefreshMark.None,
    /** 检查更新的状态。 */
    val updateState: UpdateState = UpdateState.Idle,
)

/** 检查更新的四种状态。 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    /** 已是最新版本。 */
    data object UpToDate : UpdateState
    /** 发现新版本。 */
    data class Available(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

enum class Route(val label: String) {
    Overview("概览"),
    Week("课表"),
    Exam("考试"),
    Grades("成绩"),
    Settings("设置"),
}

/**
 * 单一状态源：页面只读 [state]，所有动作走这个 ViewModel。
 *
 * 和旧版相比，登录状态不再是「Java 静态变量 + JS 轮询 /api/login/status」，
 * 而是登录页直接把 Cookie 交回来，拿不到就带上原因返回。
 */
open class TaskViewModel(private val store: Store) : ViewModel() {

    private val _state = MutableStateFlow(
        UiState(theme = store.theme, fontScale = FontScale.of(store.fontScale)),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        restore()
    }

    fun restore() {
        val snapshot = store.readSnapshot()
        val loggedIn = store.loggedIn
        _state.update {
            when {
                !loggedIn -> it.copy(phase = Phase.NeedLogin)
                snapshot != null -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                else -> it.copy(phase = Phase.Loading)
            }
        }
        if (loggedIn && snapshot == null) refresh(silent = true)
        else if (loggedIn) {
            val age = (System.currentTimeMillis() - store.dataAt) / 1000
            if (age > 300) refresh(silent = true)
        }
    }

    open fun setRoute(route: Route) = _state.update {
        val index = if (route == Route.Week && it.weekIndex == 0) weekIndexOfToday(it.snapshot) else it.weekIndex
        it.copy(route = route, weekIndex = index)
    }

    open fun onRoute(route: Route) = _state.update { it.copy(route = route) }

    open fun onGradeQuery(query: String) = _state.update { it.copy(gradeQuery = query) }

    /** 「考试」页切换学期：code 为空串表示全部学期。 */
    open fun onExamTerm(code: String) = _state.update { it.copy(examTerm = code) }

    open fun onWeek(index: Int) = _state.update {
        val size = it.snapshot?.data?.weeks?.size ?: 0
        if (size == 0) it else it.copy(weekIndex = index.coerceIn(0, size - 1))
    }

    open fun jumpToWeekOfToday() = _state.update {
        it.copy(weekIndex = weekIndexOfToday(it.snapshot))
    }

    /** 生成同步二维码。 */
    open fun requestSyncQr() {
        val cookie = store.cookie
        if (cookie.isBlank()) {
            _state.update { it.copy(toast = "还没有登录，无法生成同步码") }
            return
        }
        val payload = SyncPayload(
            cookie = cookie,
            name = store.userName,
            id = store.userId,
            at = System.currentTimeMillis(),
        )
        _state.update { it.copy(syncPayload = payload) }
    }

    open fun dismissSyncQr() = _state.update { it.copy(syncPayload = null) }

    /** 扫码返回后导入登录态。 */
    open fun onScanResult(text: String?) {
        _state.update { it.copy(scanning = false) }
        if (text.isNullOrBlank()) {
            _state.update { it.copy(scanMessage = "已取消扫码") }
            return
        }
        val payload = SyncCodec.decode(text)
        if (payload == null) {
            _state.update { it.copy(scanMessage = "不是有效的洛lit同步码") }
            return
        }
        if (payload.isExpired()) {
            _state.update { it.copy(scanMessage = "同步码已过期，请在原设备上重新生成") }
            return
        }
        store.cookie = payload.cookie
        store.clearData()
        _state.update {
            it.copy(
                phase = Phase.Loading,
                snapshot = null,
                scanMessage = "已导入登录态，正在读取…",
                toast = "同步成功",
            )
        }
        refresh(silent = true)
    }

    open fun setScanning(value: Boolean) = _state.update { it.copy(scanning = value) }

    open fun setTheme(theme: String) {
        store.theme = theme
        _state.update { it.copy(theme = theme) }
    }

    open fun setFontScale(value: FontScale) {
        store.fontScale = value.name
        _state.update { it.copy(fontScale = value) }
    }

    open fun consumeToast() = _state.update { it.copy(toast = null) }

    /** 手动检查更新：拉 Gitee Releases，与当前版本比较。 */
    open fun checkUpdate(currentVersion: String) {
        _state.update { it.copy(updateState = UpdateState.Checking) }
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { UpdateChecker.latest() }
                if (info == null) {
                    _state.update {
                        it.copy(updateState = UpdateState.Failed("还没有发布过版本"))
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        updateState = if (compareVersions(info.version, currentVersion) > 0) {
                            UpdateState.Available(info)
                        } else {
                            UpdateState.UpToDate
                        },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(updateState = UpdateState.Failed(e.message ?: "检查更新失败"))
                }
            }
        }
    }

    open fun dismissUpdateState() = _state.update { it.copy(updateState = UpdateState.Idle) }

    open fun onLoginResult(cookie: String?) {
        if (cookie.isNullOrBlank() || !cookie.contains("JSESSIONID")) {
            _state.update { it.copy(phase = Phase.NeedLogin, toast = "没有拿到登录态，请重试") }
            return
        }
        store.cookie = cookie
        store.clearData()
        _state.update { it.copy(phase = Phase.Loading, snapshot = null, toast = "登录成功") }
        refresh(silent = true)
    }

    open fun logout() {
        store.clearAll()
        _state.update {
            UiState(phase = Phase.NeedLogin, theme = store.theme, toast = "已退出登录")
        }
    }

    open fun refresh(silent: Boolean = false) {
        val cookie = store.cookie
        if (cookie.isBlank()) {
            _state.update { it.copy(phase = Phase.NeedLogin, refreshing = false) }
            return
        }
        _state.update { it.copy(refreshing = true, error = null, refreshMark = RefreshMark.None) }
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { DataService.build(cookie) }
                withContext(Dispatchers.IO) { store.writeSnapshot(snapshot) }
                _state.update {
                    it.copy(
                        phase = Phase.Ready,
                        snapshot = snapshot,
                        refreshing = false,
                        error = null,
                        lastSyncAt = System.currentTimeMillis(),
                        weekIndex = weekIndexOfToday(snapshot),
                        // 成功不再弹 snackbar，按钮自己变对号
                        refreshMark = RefreshMark.Success,
                    )
                }
                clearMarkLater()
            } catch (e: ApiException) {
                if (e.auth) {
                    store.clearCookie()
                    store.clearData()
                    _state.update {
                        it.copy(
                            phase = Phase.NeedLogin,
                            snapshot = null,
                            refreshing = false,
                            error = null,
                            refreshMark = RefreshMark.Failure,
                            toast = e.message ?: "登录态已失效，请重新登录",
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            phase = if (it.snapshot != null) Phase.Ready else Phase.Failed,
                            refreshing = false,
                            error = e.message,
                            refreshMark = RefreshMark.Failure,
                        )
                    }
                }
                clearMarkLater()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = if (it.snapshot != null) Phase.Ready else Phase.Failed,
                        refreshing = false,
                        error = e.message ?: "未知错误",
                        refreshMark = RefreshMark.Failure,
                    )
                }
                clearMarkLater()
            }
        }
    }

    /** 成功/失败标记停留 2 秒后自动回到普通图标。 */
    private fun clearMarkLater() {
        viewModelScope.launch {
            delay(2000)
            _state.update { it.copy(refreshMark = RefreshMark.None) }
        }
    }

    open fun dismissToast(message: String?) =
        _state.update { if (it.toast == message) it.copy(toast = null) else it }

    companion object {
        fun factory(store: Store) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = TaskViewModel(store) as T
        }

        fun weekIndexOfToday(snapshot: Snapshot?): Int {
            val data = snapshot?.data ?: return 0
            if (data.weeks.isEmpty()) return 0
            val byCurrent = data.weeks.indexOfFirst { it.no == data.currentWeek }
            if (byCurrent >= 0) return byCurrent
            val today = LocalDate.now().toString()
            val byDate = data.weeks.indexOfFirst { week -> week.days.any { it.date == today } }
            return if (byDate >= 0) byDate else 0
        }
    }
}
