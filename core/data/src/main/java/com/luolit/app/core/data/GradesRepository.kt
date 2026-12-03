package com.luolit.app.core.data

import com.luolit.app.core.model.Grades
import kotlinx.coroutines.flow.StateFlow

/** 成绩页所需的数据状态，不暴露 Store、Snapshot 或网络类型。 */
data class GradesRepositoryState(
    val grades: Grades? = null,
    val updatedAt: Long = 0L,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val requiresLogin: Boolean = false,
    val readOnly: Boolean = false,
    val error: String? = null,
)

/** 成绩数据端口。实现负责本地缓存、网络刷新与登录失效处理。 */
interface GradesRepository {
    val state: StateFlow<GradesRepositoryState>

    /** 仅刷新成绩，不触发课表、考试、校园卡等其他业务。 */
    suspend fun refresh()

    /** 其他业务写入快照或登录态变化后，从本地数据源重新同步。 */
    suspend fun reloadFromStore(isLoading: Boolean = false)
}
