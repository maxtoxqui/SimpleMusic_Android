package com.simpleopen.music.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simpleopen.music.audio.PlaybackController
import com.simpleopen.music.data.local.prefs.PreferencesRepository
import com.simpleopen.music.data.repository.ListeningStatsRepository
import com.simpleopen.music.data.repository.ScrobbleFlushResult
import com.simpleopen.music.data.repository.ScrobbleRepository
import com.simpleopen.music.domain.model.LibrarySourceMode
import com.simpleopen.music.domain.model.ListeningStatsSummary
import com.simpleopen.music.domain.model.StatsPeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StatsUiState(
    val period: StatsPeriod = StatsPeriod.WEEKLY,
    val summary: ListeningStatsSummary = ListeningStatsSummary(period = StatsPeriod.WEEKLY),
    val pendingScrobbleCount: Int = 0,
    val isSyncingScrobbles: Boolean = false,
    val currentTrackId: Long? = null,
    val sourceMode: LibrarySourceMode = LibrarySourceMode.BOTH,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val listeningStatsRepository: ListeningStatsRepository,
    private val scrobbleRepository: ScrobbleRepository,
    preferencesRepository: PreferencesRepository,
    private val playbackController: PlaybackController,
) : ViewModel() {

    private val periodFlow = MutableStateFlow(StatsPeriod.WEEKLY)
    private val isSyncingScrobblesFlow = MutableStateFlow(false)

    private val sourceModeFlow = preferencesRepository.preferences
        .map { it.librarySourceMode }
        .distinctUntilChanged()

    private val statsFlow = combine(periodFlow, sourceModeFlow) { period, mode ->
        period to mode
    }.flatMapLatest { (period, mode) ->
        listeningStatsRepository.observeStats(period = period, sourceMode = mode, topLimit = 10)
    }

    val uiState: StateFlow<StatsUiState> = combine(
        statsFlow,
        scrobbleRepository.observePendingScrobbleCount(),
        isSyncingScrobblesFlow,
        playbackController.playbackState.map { it.currentTrack?.id }.distinctUntilChanged(),
        sourceModeFlow,
    ) { summary, pendingCount, isSyncing, currentTrackId, mode ->
        StatsUiState(
            period = summary.period,
            summary = summary,
            pendingScrobbleCount = pendingCount,
            isSyncingScrobbles = isSyncing,
            currentTrackId = currentTrackId,
            sourceMode = mode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StatsUiState(),
    )

    fun selectPeriod(period: StatsPeriod) {
        periodFlow.value = period
    }

    fun playTopTrackAt(index: Int) {
        val list = uiState.value.summary.topTracks.map { it.track }
        if (index in list.indices) {
            playbackController.playTracks(list, index)
        }
    }

    fun syncPendingScrobbles(onResult: (ScrobbleFlushResult) -> Unit) {
        if (isSyncingScrobblesFlow.value) return
        viewModelScope.launch {
            isSyncingScrobblesFlow.value = true
            try {
                val result = scrobbleRepository.flushPendingScrobbles()
                onResult(result)
            } finally {
                isSyncingScrobblesFlow.value = false
            }
        }
    }
}
