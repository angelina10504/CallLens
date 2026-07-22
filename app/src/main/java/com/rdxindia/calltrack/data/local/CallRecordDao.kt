package com.rdxindia.calltrack.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Every database read and write in the app. Room generates the implementation of this
 * interface at build time (via KSP) — there is no code for you to write in the body,
 * only the SQL in the annotations, which Room validates at COMPILE time. A typo in a
 * column name is a build error, not a crash on a staff member's phone.
 *
 * HOW IT FITS
 * -----------
 * Only CallRepository talks to this. ViewModels talk to the repository.
 *
 * KOTLIN NOTE — `suspend` vs `Flow`
 * ---------------------------------
 * Two different shapes here, and the difference matters:
 *
 *  - `suspend fun` = "run this once, off the main thread, and give me the answer".
 *    The function can pause without blocking a thread. It can only be called from a
 *    coroutine. Think of it as a Future that reads like ordinary sequential code.
 *
 *  - `fun ...(): Flow<T>` = "keep giving me the answer, forever". Room re-runs the
 *    query and re-emits whenever the table changes, so the UI updates by itself after
 *    a sync. This is the reactive stream, roughly RxJava's Observable.
 *    Note it is NOT suspend — collecting the flow is what suspends.
 */
@Dao
interface CallRecordDao {

    /** Full history, newest first. Drives the dashboard and the summary counters. */
    @Query("SELECT * FROM call_records ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<CallRecordEntity>>

    /**
     * The "not yet returned" screen.
     *
     * The string literals must match CallType enum constant names exactly — that is the
     * trade-off for storing the name instead of the ordinal (see CallTypeConverters).
     * `returned = 0` because Room maps Boolean to INTEGER.
     */
    @Query(
        """
        SELECT * FROM call_records
        WHERE type IN ('MISSED', 'REJECTED') AND returned = 0
        ORDER BY timestamp DESC
        """
    )
    fun observeUnreturned(): Flow<List<CallRecordEntity>>

    /** Every call to or from one number — the per-number history screen. */
    @Query(
        """
        SELECT * FROM call_records
        WHERE normalizedNumber = :normalizedNumber
        ORDER BY timestamp DESC
        """
    )
    fun observeForNumber(normalizedNumber: String): Flow<List<CallRecordEntity>>

    /** One-shot read of everything. Used by the matcher, which needs the whole set. */
    @Query("SELECT * FROM call_records ORDER BY timestamp DESC")
    suspend fun getAll(): List<CallRecordEntity>

    /**
     * Newest call we have already stored, or null on an empty database.
     *
     * This is the incremental-sync watermark: CallLogReader is asked only for rows
     * newer than this, so a routine sync reads a handful of rows instead of years.
     * Nullable because MAX() over zero rows is SQL NULL.
     */
    @Query("SELECT MAX(timestamp) FROM call_records")
    suspend fun latestTimestamp(): Long?

    /**
     * Insert-or-replace. REPLACE is what makes re-reading the same call idempotent:
     * the call log's row id is our primary key, so the row is overwritten in place.
     *
     * CAUTION: REPLACE is a DELETE followed by an INSERT, so any column not present in
     * the object you pass is reset to its default — this is exactly how `syncedAt`
     * gets wiped if you are careless. CallRepository reads the old value first.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<CallRecordEntity>)

    /** The upload backlog: everything the backend has not acknowledged yet. */
    @Query("SELECT * FROM call_records WHERE syncedAt IS NULL ORDER BY timestamp ASC")
    suspend fun pendingSync(): List<CallRecordEntity>

    /** Called after the backend confirms a batch. */
    @Query("UPDATE call_records SET syncedAt = :syncedAt WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>, syncedAt: Long)

    /**
     * Applies CallMatcher's verdict.
     *
     * Also clears `syncedAt`, because a record whose `returned` flag just changed is no
     * longer what the backend holds and must be re-uploaded. Forgetting this is how the
     * server ends up permanently showing calls as unreturned after they were returned.
     */
    @Query("UPDATE call_records SET returned = :returned, syncedAt = NULL WHERE id = :id AND returned != :returned")
    suspend fun updateReturned(id: Long, returned: Boolean)

    /** Staff id is entered after the first sync, so existing rows need back-filling. */
    @Query("UPDATE call_records SET staffId = :staffId, syncedAt = NULL WHERE staffId IS NULL")
    suspend fun backfillStaffId(staffId: String)

    // TODO: Add a retention query before shipping, e.g.
    //  @Query("DELETE FROM call_records WHERE timestamp < :cutoff AND syncedAt IS NOT NULL")
    //  Call logs grow without bound and this is personal data — decide how long the
    //  office is allowed to keep it, and enforce it here.
}
