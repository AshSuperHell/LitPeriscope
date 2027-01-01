package com.openlit.litkoi.core.data

import com.openlit.litkoi.core.model.Grades
import kotlinx.coroutines.flow.StateFlow

data class GradesRepositoryState(
    val grades: Grades? = null,
    val updatedAt: Long = 0L,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val requiresLogin: Boolean = false,
    val readOnly: Boolean = false,
    val error: String? = null,
)

interface GradesRepository {
    val state: StateFlow<GradesRepositoryState>

    suspend fun refresh()

    suspend fun reloadFromStore(isLoading: Boolean = false)
}
