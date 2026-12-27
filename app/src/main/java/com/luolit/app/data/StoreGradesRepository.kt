package com.luolit.app.data

import com.luolit.app.core.data.GradesRepository
import com.luolit.app.core.data.GradesRepositoryState
import com.luolit.app.core.data.SnapshotRecalculator
import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitApi
import com.luolit.app.core.model.Grades
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.TimetableData
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * 成绩页的数据实现：本地读取 Store，刷新只调用成绩接口。
 *
 * 当前 Store 仍是 app 的兼容门面，快照模型与文件存储已迁入核心模块；对外只暴露 core:data 端口。
 */
class StoreGradesRepository(
    private val store: Store,
    private val onSnapshotChanged: () -> Unit = {},
) : GradesRepository {

    private val mutableState = MutableStateFlow(readState())
    private val refreshGuard = AtomicBoolean(false)

    override val state = mutableState.asStateFlow()

    private fun readState(): GradesRepositoryState {
        val snapshot = store.readSnapshot()
        val grades = snapshot?.data?.grades
        val loggedIn = store.session.loggedIn
        return GradesRepositoryState(
            grades = grades,
            updatedAt = if (grades != null) store.dataAt else 0L,
            requiresLogin = grades == null && !loggedIn,
            readOnly = grades != null && (!loggedIn || store.session.eduCachePending),
        )
    }

    override suspend fun reloadFromStore(isLoading: Boolean) {
        val loaded = withContext(Dispatchers.IO) { readState() }
        mutableState.update { current ->
            current.copy(
                grades = loaded.grades,
                updatedAt = loaded.updatedAt,
                isLoading = isLoading,
                requiresLogin = loaded.requiresLogin,
                readOnly = loaded.readOnly,
            )
        }
    }

    override suspend fun refresh() {
        if (!refreshGuard.compareAndSet(false, true)) return
        var cookie = ""
        try {
            cookie = store.session.cookie
            if (cookie.isBlank() || store.session.eduCachePending) {
                reloadFromStore()
                return
            }
            mutableState.update { it.copy(isRefreshing = true, error = null) }
            val rows = LitApi(cookie).grades()
            val grades = DataService.buildGrades(rows)
            val user = DataService.gradeOwner(rows)
            DataService.validateGrades(grades, user)
            // 用户可能在请求期间切换账号；旧请求结果不能覆盖新账号。
            if (store.session.cookie != cookie) {
                reloadFromStore()
                return
            }

            val snapshot = withContext(Dispatchers.IO) {
                store.updateSnapshot { cached ->
                    if (store.session.cookie != cookie || store.session.eduCachePending) {
                        throw CancellationException()
                    }
                    val sameOwner = cached?.user?.id.isNullOrBlank() ||
                        user.id.equals(cached.user.id, ignoreCase = true)
                    if (!sameOwner) throw ApiException(false, "成绩与本地课表账号不同，请先刷新教务")
                    val current = cached ?: Snapshot(TimetableData())
                    SnapshotRecalculator.snapshotOf(
                        current.copy(data = current.data.copy(grades = grades), user = user),
                    )
                }
            }
            if (store.session.cookie != cookie || store.session.eduCachePending) return
            store.session.sessionExpired = false
            onSnapshotChanged()
            mutableState.update {
                it.copy(
                    grades = snapshot.data.grades,
                    updatedAt = store.dataAt,
                    isRefreshing = false,
                    requiresLogin = false,
                    readOnly = false,
                    error = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.auth && cookie.isNotBlank() && store.session.cookie == cookie) {
                store.session.expireEduSession()
            }
            mutableState.update {
                it.copy(
                    isRefreshing = false,
                    error = e.message ?: "成绩刷新失败",
                )
            }
            reloadFromStore()
        } catch (e: Exception) {
            mutableState.update {
                it.copy(
                    isRefreshing = false,
                    error = e.message ?: "成绩刷新失败",
                )
            }
        } finally {
            mutableState.update { it.copy(isRefreshing = false) }
            refreshGuard.set(false)
        }
    }
}
