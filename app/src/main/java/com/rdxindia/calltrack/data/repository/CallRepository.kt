package com.rdxindia.calltrack.data.repository

import android.annotation.SuppressLint
import android.util.Log
import com.rdxindia.calltrack.calllog.CallLogReader
import com.rdxindia.calltrack.data.local.CallRecordDao
import com.rdxindia.calltrack.data.local.SettingsStore
import com.rdxindia.calltrack.data.local.toDomain
import com.rdxindia.calltrack.data.local.toEntity
import com.rdxindia.calltrack.data.model.CallAuditSummary
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.remote.CallSyncService
import com.rdxindia.calltrack.data.remote.SyncResult
import com.rdxindia.calltrack.util.CallMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The single front door to all call data. It owns the pipeline:
 *
 *     system call log ──CallLogReader──> CallMatcher ──> Room ──> UI
 *                                                         └────> Firestore
 *
 * Everything above it (ViewModels, the sync worker, the call-state monitor) asks this
 * class for data and never touches Room, the ContentResolver, or Firebase directly.
 * That is what keeps the "where does this number come from?" question answerable.
 *
 * HOW IT FITS
 * -----------
 * Created once by ServiceLocator. Read paths are Flows (auto-updating); write paths are
 * suspend functions called from a coroutine.
 */
class CallRepository(
    private val callLogReader: CallLogReader,
    private val dao: CallRecordDao,
    private val syncService: CallSyncService,
    private val settingsStore: SettingsStore
) {

    // ---------------------------------------------------------------- read paths

    /**
     * KOTLIN NOTE — the two `map`s here are different functions and it trips everyone up.
     * The outer one is `Flow.map`: "each time the database emits a new list, transform
     * it". The inner one is `List.map`: "convert each entity in that list to a domain
     * object". Same name, one operates over time, the other over a collection.
     */
    fun observeAllCalls(): Flow<List<CallRecord>> =
        dao.observeAll().map { entities -> entities.map { it.toDomain() } }

    /** Backing data for the "Missed calls not yet returned" screen. */
    fun observeUnreturnedCalls(): Flow<List<CallRecord>> =
        dao.observeUnreturned().map { entities -> entities.map { it.toDomain() } }

    /** Every call to/from one number, for the per-number history screen. */
    fun observeCallsForNumber(normalizedNumber: String): Flow<List<CallRecord>> =
        dao.observeForNumber(normalizedNumber).map { entities -> entities.map { it.toDomain() } }

    /**
     * Dashboard counters. `alreadyFlagged = true` because the `returned` column was
     * computed during [refreshFromCallLog] — re-running the matcher on every emission
     * would burn CPU redoing settled work.
     */
    fun observeSummary(): Flow<CallAuditSummary> =
        observeAllCalls().map { records -> CallMatcher.summarize(records, alreadyFlagged = true) }

    // --------------------------------------------------------------- write paths

    /**
     * Pulls anything new out of the system call log, stores it, and re-runs the matcher.
     * This is THE refresh operation — called from the sync worker, from CallStateMonitor
     * when a call ends, and from pull-to-refresh in the UI.
     *
     * Safe to call repeatedly: the read is incremental and inserts are upserts.
     *
     * KOTLIN NOTE — `@SuppressLint("MissingPermission")`: lint cannot see that
     * `callLogReader` checks the permission itself and returns an empty list instead of
     * throwing. The runtime behaviour is safe; only the static check is fooled.
     */
    @SuppressLint("MissingPermission")
    suspend fun refreshFromCallLog(): RefreshResult = withContext(Dispatchers.IO) {
        if (!callLogReader.hasPermission()) {
            return@withContext RefreshResult.PermissionMissing
        }

        // The watermark: newest call we already know about. Reading only past it turns
        // a multi-second full-history scan into a few-millisecond one.
        //
        // Floored at captureFromTimestamp (set on first launch) so the app NEVER imports
        // calls that predate its installation. Without this floor, an empty database
        // means "read everything", which on a real handset means months of a staff
        // member's personal call history — unwanted, and not what the office is auditing.
        val watermark = dao.latestTimestamp() ?: 0L
        val since = maxOf(watermark, settingsStore.captureFromTimestamp)

        val newRecords = callLogReader.readCalls(
            sinceTimestamp = since,
            staffId = settingsStore.staffId.value
        )

        if (newRecords.isNotEmpty()) {
            dao.upsertAll(newRecords.map { it.toEntity() })
        }

        val rematched = recomputeReturnedFlags()

        Log.d(TAG, "Refresh: ${newRecords.size} new, $rematched match flag(s) changed.")
        RefreshResult.Success(newRecords = newRecords.size, updatedMatches = rematched)
    }

    /**
     * Re-runs [CallMatcher] over the whole table and persists any `returned` flags that
     * changed. Returns how many rows changed.
     *
     * WHY OVER *EVERYTHING* AND NOT JUST THE NEW ROWS
     * -----------------------------------------------
     * A single new OUTGOING call can flip a missed call from yesterday to "returned" —
     * that call is old, already stored, and would never be revisited if we only looked
     * at new rows. Matching is inherently a whole-set question, so we ask it that way.
     *
     * TODO: This loads every record into memory. Fine for one handset's history; if it
     *  ever gets slow, bound it to records newer than
     *  (now - CallMatcher.MATCH_WINDOW_MS - somePadding) — anything older can no longer
     *  change its verdict, because nothing can be returned outside the window.
     */
    private suspend fun recomputeReturnedFlags(): Int {
        val stored = dao.getAll().map { it.toDomain() }
        val flagged = CallMatcher.flagReturnedCalls(stored)

        // Only write the differences. `updateReturned` also clears syncedAt, so writing
        // unchanged rows would needlessly re-queue every record for upload on every sync.
        // KOTLIN NOTE — `associate` turns a list into a Map by producing a Pair (`to`)
        // per element. Here: id -> the flag as it currently stands in the database.
        val previous = stored.associate { it.id to it.returned }

        var changed = 0
        for (record in flagged) {
            if (previous[record.id] != record.returned) {
                dao.updateReturned(record.id, record.returned)
                changed++
            }
        }
        return changed
    }

    /**
     * Ships everything the backend has not acknowledged.
     *
     * Marks only the ids the service reports as accepted, so a partial upload on a bad
     * connection leaves the rest queued rather than silently dropping them.
     */
    suspend fun syncPending(): SyncResult = withContext(Dispatchers.IO) {
        val pending = dao.pendingSync()
        if (pending.isEmpty()) return@withContext SyncResult.Success(emptyList())

        // Hard gate: the backend keys rows on (staff_id, call_log_id) and rejects a null
        // staff_id. Uploading unattributed records would either fail the NOT NULL
        // constraint or, worse, let two handsets overwrite each other — both phones
        // number their calls from 1. Refuse the whole batch instead.
        if (settingsStore.staffId.value.isNullOrBlank()) {
            Log.i(TAG, "No staff ID set; holding ${pending.size} record(s) locally.")
            return@withContext SyncResult.StaffIdMissing
        }

        // KOTLIN NOTE — `when` used as an expression again, this time over a sealed
        // interface. Because SyncResult is sealed and all three cases are covered, no
        // `else` branch is required; add a fourth case and this stops compiling until
        // you handle it. That is the feature, not an inconvenience.
        when (val result = syncService.upload(pending.map { it.toDomain() })) {
            is SyncResult.Success -> {
                if (result.acceptedIds.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    dao.markSynced(result.acceptedIds, now)
                    settingsStore.lastSyncAt = now
                }
                result
            }

            is SyncResult.Failure -> {
                Log.w(TAG, "Sync failed: ${result.reason}")
                result
            }

            SyncResult.NotConfigured -> {
                // Expected until the backend is wired up. Records stay queued in Room,
                // which is the whole reason syncedAt is nullable rather than a boolean.
                result
            }

            // Unreachable: the gate above returns before we ever call upload(). Listed
            // because SyncResult is sealed and the compiler requires every case.
            SyncResult.StaffIdMissing -> result
        }
    }

    /**
     * Called when the user sets their staff id for the first time. Records captured
     * before that point have a null staffId and would be unattributable in the backend.
     */
    suspend fun applyStaffId(staffId: String) = withContext(Dispatchers.IO) {
        settingsStore.setStaffId(staffId)
        dao.backfillStaffId(staffId)
    }

    companion object {
        private const val TAG = "CallRepository"
    }
}

/**
 * Outcome of [CallRepository.refreshFromCallLog], so callers can tell "nothing new" from
 * "we were never allowed to look".
 */
sealed interface RefreshResult {
    data class Success(val newRecords: Int, val updatedMatches: Int) : RefreshResult
    data object PermissionMissing : RefreshResult
}
