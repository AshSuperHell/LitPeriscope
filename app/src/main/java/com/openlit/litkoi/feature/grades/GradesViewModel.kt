package com.openlit.litkoi.feature.grades

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlit.litkoi.core.data.GradesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class GradesViewModel(
    private val repository: GradesRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val selectedTerm = MutableStateFlow("")
    private val loginRequests = MutableStateFlow(0L)

    val state: StateFlow<GradesUiState> = combine(
        repository.state,
        query,
        selectedTerm,
    ) { repositoryState, queryValue, termValue ->
        repositoryState.toGradesUiState(queryValue, termValue)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GradesUiState(isLoading = true),
    )

    val loginRequest: StateFlow<Long> = loginRequests

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onTermSelected(value: String) {
        selectedTerm.value = value
    }

    fun refresh() {
        val current = state.value
        if (current.isRefreshing) return
        if (current.requiresLogin || current.readOnly) {
            requestLogin()
            return
        }
        viewModelScope.launch { repository.refresh() }
    }

    fun requestLogin() {
        loginRequests.update { it + 1 }
    }

    fun consumeLoginRequest() {
        loginRequests.value = 0L
    }

    class Factory(
        private val repository: GradesRepository,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(GradesViewModel::class.java))
            @Suppress("UNCHECKED_CAST")
            return GradesViewModel(repository) as T
        }
    }
}
