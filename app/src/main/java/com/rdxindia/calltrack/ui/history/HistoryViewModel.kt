package com.rdxindia.calltrack.ui.history

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rdxindia.calltrack.ServiceLocator
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.repository.CallRepository
import com.rdxindia.calltrack.ui.navigation.Destinations
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.stateIn

/**
 * WHAT THIS FILE DOES
 * -------------------
 * State holder for the per-number history screen: every call to and from one number, so
 * a dispute can be settled by scrolling one list ("you rang at 14:02, we rang back at
 * 14:40").
 *
 * HOW IT FITS
 * -----------
 * UnreturnedScreen / DashboardScreen tap -> navigate to Destinations.History
 *   -> this ViewModel reads the number out of the navigation arguments -> HistoryScreen.
 *
 * KOTLIN NOTE — SavedStateHandle
 * ------------------------------
 * A key/value map holding this screen's navigation arguments, which also survives the
 * process being killed and restored. Reading the argument here rather than passing it
 * into the Composable means the ViewModel is self-sufficient and testable.
 */
class HistoryViewModel(
    repository: CallRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    /**
     * The number this screen is about, in normalized E.164 form.
     *
     * KOTLIN NOTE — `get<String>(...)` returns `String?`. There is genuinely no
     * guarantee the argument is present (a malformed deep link, a restored state from an
     * older build), so the type is nullable and the code below handles null rather than
     * using `!!` to force it. `!!` throws a NullPointerException on null and should be a
     * last resort — it is the one Kotlin operator that re-introduces the Java problem.
     */
    val normalizedNumber: String? = savedStateHandle.get<String>(Destinations.ARG_NUMBER)

    val calls: StateFlow<List<CallRecord>> =
        // KOTLIN NOTE — `?.let { } ?: fallback` reads as "if non-null do this, else that".
        (normalizedNumber?.let { repository.observeCallsForNumber(it) } ?: emptyFlow())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                HistoryViewModel(
                    repository = ServiceLocator.callRepository(app),
                    // Builds the SavedStateHandle from the navigation arguments Compose
                    // already has. Only valid inside this initializer block.
                    savedStateHandle = createSavedStateHandle()
                )
            }
        }
    }
}
