package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.StoryEvaluationResult
import com.example.data.remote.StoryPickerPresets
import com.example.data.remote.StoryPickerService
import com.example.data.remote.StoryRecommendation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StoryPickerUiState(
    val selectedTab: Int = 0, // 0 = Link Evaluator, 1 = Story Finder
    val urlInput: String = "",
    val isEvaluating: Boolean = false,
    val evaluation: StoryEvaluationResult? = null,
    val selectedGenreId: String = StoryPickerPresets.genres.first().id,
    val customGenreQuery: String = "",
    val isSearching: Boolean = false,
    val recommendations: List<StoryRecommendation> = emptyList(),
    val errorMessage: String? = null,
)

class StoryPickerViewModel(application: Application) : AndroidViewModel(application) {

    private val service = StoryPickerService()

    private val _uiState = MutableStateFlow(StoryPickerUiState())
    val uiState: StateFlow<StoryPickerUiState> = _uiState.asStateFlow()

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index.coerceIn(0, 1), errorMessage = null) }
    }

    fun updateUrlInput(url: String) {
        _uiState.update { it.copy(urlInput = url, errorMessage = null) }
    }

    fun selectGenre(genreId: String) {
        _uiState.update { it.copy(selectedGenreId = genreId, errorMessage = null) }
    }

    fun updateCustomGenreQuery(query: String) {
        _uiState.update { it.copy(customGenreQuery = query, errorMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun evaluateLink(apiKeys: List<String>) {
        val url = _uiState.value.urlInput.trim()
        if (url.isBlank()) {
            _uiState.update { it.copy(errorMessage = "စစ်ဆေးမည့် Video Link အရင်ထည့်ပါ။") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isEvaluating = true, errorMessage = null) }
            val result = service.evaluateLink(getApplication(), apiKeys, url)
            result.onSuccess { eval ->
                _uiState.update { it.copy(isEvaluating = false, evaluation = eval) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isEvaluating = false,
                        errorMessage = err.message ?: "Link စစ်ဆေးမှု မအောင်မြင်ပါ။",
                    )
                }
            }
        }
    }

    fun searchStories(apiKeys: List<String>) {
        val state = _uiState.value
        val preset = StoryPickerPresets.genres.firstOrNull { it.id == state.selectedGenreId }
            ?: StoryPickerPresets.genres.first()
        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, errorMessage = null) }
            val result = service.findStoriesByGenre(
                apiKeys = apiKeys,
                genreLabel = "${preset.labelEn} (${preset.labelMm})",
                genreHint = preset.queryHint,
                customQuery = state.customGenreQuery,
            )
            result.onSuccess { list ->
                _uiState.update { it.copy(isSearching = false, recommendations = list) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        errorMessage = err.message ?: "ဇာတ်လမ်း ရှာဖွေမှု မအောင်မြင်ပါ။",
                    )
                }
            }
        }
    }
}
