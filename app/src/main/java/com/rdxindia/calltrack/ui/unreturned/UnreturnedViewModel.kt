package com.rdxindia.calltrack.ui.unreturned

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rdxindia.calltrack.ServiceLocator
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.repository.CallRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * WHAT THIS FILE DOES
 * -------------------
 * State holder for the screen that answers the actual complaint: "I called and nobody
 * picked up." It lists unanswered inbound calls that nobody has rung back.
 *
 * The list comes straight from a database query (`returned = 0`), not from re-running
 * the matcher — the flag was computed and stored during the last refresh, so this screen
 * stays fast no matter how much history the handset has.
 *
 * HOW IT FITS
 * -----------
 * CallRepository.observeUnreturnedCalls() -> here -> UnreturnedScreen.
 */
class UnreturnedViewModel(private val repository: CallRepository) : ViewModel() {

    val unreturnedCalls: StateFlow<List<CallRecord>> = repository.observeUnreturnedCalls()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    fun refresh() {
        viewModelScope.launch { repository.refreshFromCallLog() }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                UnreturnedViewModel(ServiceLocator.callRepository(app))
            }
        }
    }
}
