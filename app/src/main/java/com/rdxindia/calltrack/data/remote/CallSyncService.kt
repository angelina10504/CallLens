package com.rdxindia.calltrack.data.remote

import com.rdxindia.calltrack.data.model.CallRecord

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The contract for "send these call records to the backend". Firestore is the intended
 * implementation, but the rest of the app only ever sees this interface.
 *
 * WHY AN INTERFACE
 * ----------------
 * Firebase is not configured yet (no google-services.json). Because CallRepository
 * depends on this abstraction rather than on Firestore directly, the app builds, runs,
 * and stores call data locally today — and swapping in the real backend later is a
 * one-line change in ServiceLocator. It also means tests can use a fake.
 *
 * HOW IT FITS
 * -----------
 * CallSyncWorker -> CallRepository.syncPending() -> CallSyncService.upload()
 */
interface CallSyncService {

    /**
     * Uploads a batch of records. Implementations must be idempotent — the same record
     * may be sent twice after a crash or a retry, and the backend must not end up with
     * duplicates. Keying on (staffId, call id) is the intended approach.
     *
     * KOTLIN NOTE — `suspend` marks a function that can pause without blocking its
     * thread. Callers must be inside a coroutine. This is how network I/O is expressed
     * in Kotlin instead of callbacks or a Future.
     *
     * @return [SyncResult.Success] with the ids the backend accepted, so the caller can
     *         mark exactly those rows as synced. Partial success is normal on a flaky
     *         connection, so do NOT assume all-or-nothing.
     */
    suspend fun upload(records: List<CallRecord>): SyncResult

    /** True when the backend is actually configured and reachable enough to try. */
    fun isConfigured(): Boolean
}

/**
 * KOTLIN NOTE — `sealed interface`
 * --------------------------------
 * A sealed type restricts its implementations to this file. The payoff: a `when` over
 * a SyncResult needs no `else` branch, and if you add a third outcome later the
 * compiler flags every `when` that does not handle it. This is Kotlin's version of a
 * tagged union / algebraic data type, and it is much safer than returning a boolean
 * plus an out-parameter.
 *
 * `data object` is a singleton with a nice toString() — used where the case carries no
 * data of its own.
 */
sealed interface SyncResult {

    /** @param acceptedIds call-log ids the backend confirmed. May be a subset. */
    data class Success(val acceptedIds: List<Long>) : SyncResult

    /** Offline, or the backend rejected the batch. The worker should retry later. */
    data class Failure(val reason: String, val cause: Throwable? = null) : SyncResult

    /** No backend configured yet. Not an error — records simply stay local. */
    data object NotConfigured : SyncResult

    /**
     * This handset has no staff ID yet, so nothing may be uploaded.
     *
     * The server's `call_records` table declares `staff_id VARCHAR(64) NOT NULL` and
     * uses `(staff_id, call_log_id)` as its primary key. A record with a null staffId
     * therefore cannot be stored — and worse, without it two different handsets both
     * send `call_log_id = 1, 2, 3…` and would collide with each other.
     *
     * So sync is blocked outright rather than partially uploading. Records keep queuing
     * locally (syncedAt stays NULL) and go up in one batch once Settings is filled in.
     * Nothing is lost; it is only deferred.
     */
    data object StaffIdMissing : SyncResult
}
