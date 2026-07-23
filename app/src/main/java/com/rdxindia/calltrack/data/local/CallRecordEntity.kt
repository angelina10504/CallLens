package com.rdxindia.calltrack.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.model.CallType

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The database row. Room turns this class into a SQLite table called `call_records`,
 * and it also holds the two mapping functions between the database shape and the
 * domain shape ([CallRecord]).
 *
 * WHY TWO NEARLY IDENTICAL CLASSES?
 * ---------------------------------
 * [CallRecord] is the app's language and has no framework annotations, which is what
 * lets CallMatcher be unit-tested without an emulator. [CallRecordEntity] is storage,
 * and carries storage-only concerns ([syncedAt]) the rest of the app should not see.
 * Keeping them apart means a schema change never ripples into the matching logic.
 *
 * HOW IT FITS
 * -----------
 * CallRepository converts at the boundary: entity -> domain on the way out,
 * domain -> entity on the way in.
 */
@Entity(
    tableName = "call_records",
    indices = [
        // The matcher and the history screen both look calls up by number, and the
        // lists are sorted by time. Without these two indices those queries do a full
        // table scan on what becomes a many-thousand-row table.
        Index(value = ["normalizedNumber"]),
        Index(value = ["timestamp"])
    ]
)
data class CallRecordEntity(

    /**
     * Reuses the system call log's row id. Combined with OnConflictStrategy.REPLACE in
     * the DAO, re-reading the same call is an update rather than a duplicate row —
     * which is what makes the incremental sync safe to run over and over.
     */
    @PrimaryKey
    val id: Long,

    val number: String?,
    val normalizedNumber: String?,

    /** Dialer's cached caller name; see CallRecord.cachedName. Display-only. */
    val cachedName: String?,

    /**
     * Stored as the enum's *name* ("MISSED") by CallTypeConverters, not its ordinal.
     * Ordinals would silently corrupt every existing row the moment someone reorders
     * the enum constants.
     */
    val type: CallType,

    val timestamp: Long,
    val durationSec: Long,
    val simSubscriptionId: String?,
    val staffId: String?,

    /** Room stores Boolean as INTEGER 0/1, so raw SQL below compares against 0/1. */
    val returned: Boolean,

    /**
     * When this row was accepted by the backend, epoch millis; null = not yet uploaded.
     * This is the sync queue: "everything WHERE syncedAt IS NULL" is the backlog.
     * Storage-only, which is why it has no counterpart on [CallRecord].
     */
    val syncedAt: Long? = null
)

/**
 * KOTLIN NOTE — extension functions
 * ---------------------------------
 * `fun CallRecordEntity.toDomain()` adds a method to a class you don't own, without
 * subclassing it. Call it exactly like a real method: `entity.toDomain()`. Under the
 * hood the compiler emits a static method taking the receiver as its first argument —
 * so it is really just Java's `Mapper.toDomain(entity)` with nicer syntax.
 */
fun CallRecordEntity.toDomain(): CallRecord = CallRecord(
    id = id,
    number = number,
    normalizedNumber = normalizedNumber,
    cachedName = cachedName,
    type = type,
    timestamp = timestamp,
    durationSec = durationSec,
    simSubscriptionId = simSubscriptionId,
    staffId = staffId,
    returned = returned
)

/**
 * Domain -> storage.
 *
 * @param syncedAt preserved explicitly by the caller. It is NOT on [CallRecord], so a
 *        naive round-trip would reset it to null and re-upload rows forever — see
 *        CallRepository, which reads the existing value before writing.
 */
fun CallRecord.toEntity(syncedAt: Long? = null): CallRecordEntity = CallRecordEntity(
    id = id,
    number = number,
    normalizedNumber = normalizedNumber,
    cachedName = cachedName,
    type = type,
    timestamp = timestamp,
    durationSec = durationSec,
    simSubscriptionId = simSubscriptionId,
    staffId = staffId,
    returned = returned,
    syncedAt = syncedAt
)
