package com.rdxindia.calltrack

import android.app.Application
import com.rdxindia.calltrack.sync.CallSyncWorker

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The process entry point — created before any Activity, every time the app starts,
 * including when Android restarts it in the background to run a WorkManager job.
 *
 * That last part is why the periodic sync is scheduled here and not in MainActivity:
 * this runs even when the user never opens a screen.
 *
 * HOW IT FITS
 * -----------
 * Registered as `android:name=".CallTrackApplication"` in AndroidManifest.xml — without
 * that attribute this class is simply never used, which is a genuinely easy mistake to
 * make and a confusing one to debug.
 */
class CallTrackApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Marks "now" as the start of the audit period, but only the very first time the
        // app ever runs. Everything already in the call log at this instant predates the
        // tool and is deliberately ignored — see SettingsStore.captureFromTimestamp.
        ServiceLocator.settingsStore(this).initialiseCaptureStartIfUnset()

        // Idempotent (ExistingPeriodicWorkPolicy.KEEP), so calling it on every process
        // start is correct and cheap — it re-asserts the schedule after a reboot or a
        // force-stop without disturbing an already-running job.
        CallSyncWorker.schedulePeriodicSync(this)

        // TODO: Initialise Firebase here once google-services.json is in place.
        //  The google-services plugin normally auto-initialises FirebaseApp via a
        //  ContentProvider, so usually no code is needed — but if you ever switch to
        //  manual init (multiple environments, staging vs production), this is the spot.
    }
}
