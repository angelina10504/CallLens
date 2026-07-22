package com.rdxindia.calltrack

import android.content.Context
import com.rdxindia.calltrack.calllog.CallLogReader
import com.rdxindia.calltrack.data.local.CallTrackDatabase
import com.rdxindia.calltrack.data.local.SettingsStore
import com.rdxindia.calltrack.data.remote.CallSyncService
import com.rdxindia.calltrack.data.remote.HttpCallSyncService
import com.rdxindia.calltrack.data.repository.CallRepository

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Creates the app's long-lived objects (database, repository, settings) exactly once and
 * hands them out. This is hand-rolled dependency injection.
 *
 * WHY NOT HILT/DAGGER
 * -------------------
 * An app this size has four singletons and one dependency graph edge. Hilt would add a
 * second annotation processor, another set of version constraints, and a layer of
 * generated code to understand — for no benefit yet.
 *
 * TODO: Move to Hilt if this grows past ~10 injectable types or you start needing
 *  scoped (per-screen) dependencies. The seam is here, so it stays a contained change.
 *
 * HOW IT FITS
 * -----------
 * CallTrackApplication warms it up at process start. ViewModels, CallSyncWorker, and
 * CallStateMonitor all pull from it.
 *
 * KOTLIN NOTE — `object` again: a process-wide singleton. Everything below is therefore
 * effectively static state, which is why every method takes a Context and immediately
 * reduces it to applicationContext — holding an Activity here would leak a whole screen.
 */
object ServiceLocator {

    @Volatile
    private var database: CallTrackDatabase? = null

    @Volatile
    private var settings: SettingsStore? = null

    @Volatile
    private var repository: CallRepository? = null

    /** Swap point for tests: assign a fake before anything calls [callRepository]. */
    @Volatile
    var syncServiceOverride: CallSyncService? = null

    fun settingsStore(context: Context): SettingsStore =
        settings ?: synchronized(this) {
            settings ?: SettingsStore(context.applicationContext).also { settings = it }
        }

    fun callRepository(context: Context): CallRepository =
        repository ?: synchronized(this) {
            repository ?: build(context.applicationContext).also { repository = it }
        }

    private fun build(appContext: Context): CallRepository {
        val db = database ?: CallTrackDatabase.getInstance(appContext).also { database = it }
        return CallRepository(
            callLogReader = CallLogReader(appContext),
            dao = db.callRecordDao(),
            // `?:` — use the injected fake if a test set one, otherwise the real thing.
            // This is the only line in the app that names a concrete backend.
            syncService = syncServiceOverride ?: HttpCallSyncService(
                settingsStore = settingsStore(appContext)
            ),
            settingsStore = settingsStore(appContext)
        )
    }

    /** Test hook: drops every cached singleton so the next call rebuilds them. */
    fun reset() {
        synchronized(this) {
            database = null
            settings = null
            repository = null
        }
    }
}
