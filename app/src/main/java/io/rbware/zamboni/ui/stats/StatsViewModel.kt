package io.rbware.zamboni.ui.stats

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.rbware.zamboni.ZamboniApplication
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.data.stats.StatsNotAvailableException
import io.rbware.zamboni.data.stats.StatsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StatsError { NOT_AVAILABLE, LOAD_FAILED }

/** @param key what [stats] are for; see [StatsLoader.show]. */
data class StatsUiState<K, T>(
    val key: K? = null,
    val stats: T? = null,
    val isRefreshing: Boolean = false,
    /** Set only when there are no stats to show. */
    val error: StatsError? = null,
)

/** Loads the stats of one team or player at a time, keeping them until another is shown. */
class StatsLoader<K : Any, T : Any>(private val scope: CoroutineScope, private val load: suspend (K) -> T) {
    private val _state = MutableStateFlow(StatsUiState<K, T>())
    val state: StateFlow<StatsUiState<K, T>> = _state.asStateFlow()
    private var job: Job? = null

    /** Does nothing if [key] is already shown, unless it failed to load. */
    fun show(key: K) {
        val current = _state.value
        if (current.key == key && current.error != StatsError.LOAD_FAILED) return
        _state.value = StatsUiState(key = key)
        start(key)
    }

    fun refresh() {
        val key = _state.value.key ?: return
        _state.update { it.copy(isRefreshing = true) }
        start(key)
    }

    private fun start(key: K) {
        job?.cancel()
        job = scope.launch {
            try {
                _state.value = StatsUiState(key = key, stats = load(key))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Stats", "Failed to load stats for $key: $e")
                val error = if (e is StatsNotAvailableException) StatsError.NOT_AVAILABLE else StatsError.LOAD_FAILED
                // Keep showing older stats if there are any.
                _state.update { it.copy(isRefreshing = false, error = if (it.stats == null) error else null) }
            }
        }
    }
}

/** The team and player are kept apart, so going back from a player finds the team as it was. */
class StatsViewModel(repository: StatsRepository) : ViewModel() {
    val team = StatsLoader<Team, TeamStats>(viewModelScope) { repository.getTeamStats(it) }
    val player = StatsLoader<PlayerKey, PlayerStats>(viewModelScope) { repository.getPlayerStats(it.team, it.player) }

    data class PlayerKey(val team: Team, val player: PlayerRef)

    companion object {
        val Factory = viewModelFactory {
            initializer { StatsViewModel((this[APPLICATION_KEY] as ZamboniApplication).container.statsRepository) }
        }
    }
}
