package com.rdxindia.calltrack.ui.settings

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rdxindia.calltrack.ServiceLocator
import com.rdxindia.calltrack.data.local.SettingsStore
import com.rdxindia.calltrack.data.repository.CallRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * WHAT THIS FILE DOES
 * -------------------
 * State holder for Settings: the staff id that identifies this handset, and the
 * last-sync timestamp.
 *
 * HOW IT FITS
 * -----------
 * SettingsStore (SharedPreferences) <-> here <-> SettingsScreen.
 * Saving also back-fills the staff id onto records captured before it was set — see
 * CallRepository.applyStaffId.
 */
class SettingsViewModel(
    private val repository: CallRepository,
    private val settingsStore: SettingsStore
) : ViewModel() {

    /** Persisted value. The text field edits [draftStaffId] until the user saves. */
    val savedStaffId: StateFlow<String?> = settingsStore.staffId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), settingsStore.staffId.value)

    /**
     * What is currently typed into the text field.
     *
     * Kept separate from [savedStaffId] so a half-typed id is never written to disk and
     * never stamped onto call records. Nothing is persisted until [save].
     */
    private val _draftStaffId = MutableStateFlow(settingsStore.staffId.value.orEmpty())
    val draftStaffId: StateFlow<String> = _draftStaffId.asStateFlow()

    private val _saved = MutableStateFlow(false)
    /** Flips true briefly after a successful save so the UI can confirm it. */
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    fun onStaffIdChanged(value: String) {
        _draftStaffId.value = value
        _saved.value = false
    }

    fun save() {
        val value = _draftStaffId.value.trim()
        if (value.isEmpty()) return

        viewModelScope.launch {
            repository.applyStaffId(value)
            _saved.value = true
        }
    }

    /** Epoch millis of the last successful backend sync; 0 means "never". */
    fun lastSyncAt(): Long = settingsStore.lastSyncAt

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                SettingsViewModel(
                    repository = ServiceLocator.callRepository(app),
                    settingsStore = ServiceLocator.settingsStore(app)
                )
            }
        }
    }
}
