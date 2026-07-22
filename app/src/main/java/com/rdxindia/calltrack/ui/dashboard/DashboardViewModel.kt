package com.rdxindia.calltrack.ui.dashboard

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rdxindia.calltrack.ServiceLocator
import com.rdxindia.calltrack.data.local.SettingsStore
import com.rdxindia.calltrack.data.model.CallAuditSummary
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.repository.CallRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * WHAT THIS FILE DOES
 * -------------------
 * State holder for the dashboard: the summary counters plus a short list of recent
 * calls, and the manual "refresh now" action.
 *
 * WHY A VIEWMODEL AT ALL
 * ----------------------
 * A ViewModel survives configuration changes (rotation, dark-mode toggle, resize). The
 * Activity is destroyed and recreated; this object is not, so the screen does not lose
 * its data or restart its database subscriptions.
 *
 * HOW IT FITS
 * -----------
 * CallRepository (Flows) -> DashboardViewModel (StateFlows) -> DashboardScreen.
 *
 * KOTLIN NOTE — `stateIn`
 * -----------------------
 * Converts a cold Flow (does nothing until someone collects, and re-runs per collector)
 * into a hot StateFlow (one shared subscription, always holds a current value). This is
 * what stops two Composables reading the same data from opening two database queries.
 *
 * `SharingStarted.WhileSubscribed(5_000)` keeps the upstream alive for 5 seconds after
 * the last collector leaves — long enough to survive a rotation without tearing down
 * and rebuilding the query, short enough not to leak work while the app is backgrounded.
 */
class DashboardViewModel(
    private val repository: CallRepository,
    settingsStore: SettingsStore
) : ViewModel() {

    /**
     * True when no staff ID has been set, which blocks all uploading — the backend keys
     * rows on (staff_id, call_log_id) and rejects a null staff_id.
     *
     * Surfaced on the dashboard because otherwise the failure is completely silent: calls
     * keep being captured, the counters keep moving, and nothing ever reaches the server.
     */
    val staffIdMissing: StateFlow<Boolean> = settingsStore.staffId
        .map { it.isNullOrBlank() }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            settingsStore.staffId.value.isNullOrBlank()
        )

    val summary: StateFlow<CallAuditSummary> = repository.observeSummary()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            // Zeroed summary shown for the instant before the first database read lands.
            initialValue = CallAuditSummary()
        )

    val recentCalls: StateFlow<List<CallRecord>> = repository.observeAllCalls()
        .map { calls -> calls.take(RECENT_CALL_COUNT) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /**
     * Re-reads the system call log right now.
     *
     * KOTLIN NOTE — `viewModelScope.launch { }` starts a coroutine tied to this
     * ViewModel's lifetime; it is cancelled automatically when the ViewModel is cleared.
     * `launch` returns immediately — the block runs concurrently — which is why the UI
     * does not freeze even though `refreshFromCallLog()` touches the database.
     */
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                repository.refreshFromCallLog()
            } finally {
                // `finally` so a thrown exception cannot strand the spinner forever.
                _isRefreshing.value = false
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val RECENT_CALL_COUNT = 25

        /**
         * Teaches Compose how to build this ViewModel, since it has a constructor
         * argument. Used as `viewModel(factory = DashboardViewModel.Factory)`.
         *
         * APPLICATION_KEY gets us the Application instance without passing a Context in
         * — important, because holding an Activity Context in a ViewModel outlives the
         * Activity and leaks it.
         */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                DashboardViewModel(
                    repository = ServiceLocator.callRepository(app),
                    settingsStore = ServiceLocator.settingsStore(app)
                )
            }
        }
    }
}
