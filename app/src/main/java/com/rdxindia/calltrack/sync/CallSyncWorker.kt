package com.rdxindia.calltrack.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rdxindia.calltrack.ServiceLocator
import com.rdxindia.calltrack.data.remote.SyncResult
import com.rdxindia.calltrack.data.repository.RefreshResult
import java.util.concurrent.TimeUnit

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The background job. Every ~15 minutes it re-reads the call log into Room and pushes
 * anything unsynced to the backend.
 *
 * WHY A PERIODIC JOB AT ALL, GIVEN CallStateMonitor EXISTS
 * --------------------------------------------------------
 * CallStateMonitor only fires while our process is alive. Android kills background
 * processes aggressively, so on a real handset it will miss calls — during the night,
 * after a reboot, after the system reclaims memory. This worker is the safety net that
 * makes the audit trustworthy: even if every real-time signal is missed, the call log
 * is still fully captured within 15 minutes. WorkManager persists its schedule across
 * reboots and process death, which is exactly the property we need.
 *
 * HOW IT FITS
 * -----------
 * CallTrackApplication.onCreate -> schedulePeriodicSync() -> this worker
 *   -> CallRepository.refreshFromCallLog() (call log -> matcher -> Room)
 *   -> CallRepository.syncPending()        (Room -> Firestore)
 *
 * KOTLIN NOTE — CoroutineWorker
 * -----------------------------
 * `doWork()` is a `suspend` function, so it can call the repository's suspend functions
 * directly with no callbacks or threads. Java's Worker forces blocking code onto a
 * background thread manually; CoroutineWorker handles that for you (it runs on
 * Dispatchers.Default unless you say otherwise).
 */
class CallSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repository = ServiceLocator.callRepository(applicationContext)

        // Step 1: system call log -> Room (this also re-runs CallMatcher).
        when (val refresh = repository.refreshFromCallLog()) {
            RefreshResult.PermissionMissing -> {
                // Nothing we can do in the background — only the user can grant this,
                // and only from the UI. Return success, NOT retry: retrying on a loop
                // would drain the battery to accomplish precisely nothing.
                Log.w(TAG, "READ_CALL_LOG missing; skipping this run.")
                return Result.success()
            }

            is RefreshResult.Success -> {
                Log.d(TAG, "Captured ${refresh.newRecords} new call(s).")
            }
        }

        // Step 2: Room -> backend.
        return when (val sync = repository.syncPending()) {
            is SyncResult.Success -> Result.success()

            // Transient by assumption (offline, backend down). WorkManager will retry
            // with the backoff configured below.
            is SyncResult.Failure -> {
                Log.w(TAG, "Sync failed, will retry: ${sync.reason}")
                Result.retry()
            }

            // Backend not set up yet. The local capture above still succeeded, so this
            // run genuinely did its job — retrying would be pointless.
            SyncResult.NotConfigured -> Result.success()

            // Only the user can fix this, and only from the Settings screen. Retrying in
            // the background would burn battery forever without changing anything, so
            // report success — the call log was still captured locally, which is the
            // part that must never be missed.
            SyncResult.StaffIdMissing -> {
                Log.w(TAG, "No staff ID set; upload deferred until Settings is filled in.")
                Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "CallSyncWorker"

        /** Unique names stop duplicate jobs piling up across app launches. */
        private const val PERIODIC_WORK_NAME = "calltrack_periodic_sync"
        private const val ONE_SHOT_WORK_NAME = "calltrack_immediate_sync"

        /**
         * 15 minutes is WorkManager's hard floor for periodic work — asking for less is
         * silently rounded up. Doze mode can stretch it further on an idle phone; that
         * is expected and is why the app must never assume an exact cadence.
         */
        private const val SYNC_INTERVAL_MINUTES = 15L

        /** Registers the recurring job. Safe to call on every app start. */
        fun schedulePeriodicSync(context: Context) {
            val request = PeriodicWorkRequestBuilder<CallSyncWorker>(
                SYNC_INTERVAL_MINUTES, TimeUnit.MINUTES
            )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                // TODO: Consider .setConstraints(Constraints.Builder()
                //   .setRequiredNetworkType(NetworkType.CONNECTED).build())
                //  Deliberately absent right now: a network constraint would also block
                //  step 1, which is purely local. Capturing the call log offline matters
                //  more than saving a failed upload attempt. Revisit once the Firestore
                //  path is real — the cleanest fix is splitting this into two workers.
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                // KEEP preserves the existing schedule instead of resetting the timer on
                // every launch. UPDATE would restart the interval each time the user
                // opens the app, which on a frequently-opened app means it never runs.
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        /**
         * Fires one sync as soon as the system allows.
         *
         * @param delaySeconds grace period before running. CallStateMonitor passes a few
         *        seconds because the telephony stack writes its call log row slightly
         *        *after* the call ends — querying instantly can miss the row we came for.
         */
        fun syncNow(context: Context, delaySeconds: Long = 0L) {
            val request = OneTimeWorkRequestBuilder<CallSyncWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_SHOT_WORK_NAME,
                // REPLACE: if three calls end in quick succession we only need the last
                // request — they would all read the same call log anyway.
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
