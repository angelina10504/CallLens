package com.rdxindia.calltrack.data.model

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The single domain model for one row of the phone's call log. Everything in the app
 * speaks in terms of `CallRecord`:
 *
 *   CallLogReader  -> produces CallRecord from the system call log
 *   CallMatcher    -> consumes CallRecords, sets `returned`
 *   CallRecordEntity -> the Room (database) mirror of this class
 *   FirestoreCallSyncService -> uploads these
 *   ui screens     -> display these
 *
 * Deliberately framework-free: no Android imports, no Room annotations. That keeps it
 * usable from plain JVM unit tests (see CallMatcherTest). The Room-specific copy lives
 * in data/local/CallRecordEntity.kt.
 *
 * KOTLIN NOTE (vs Java) — `data class`
 * ------------------------------------
 * `data class` is roughly Java's `record`. The compiler generates equals(), hashCode(),
 * toString(), destructuring, and copy() for the properties in the constructor.
 * `copy()` matters here: our objects are immutable (`val` = `final`), so CallMatcher
 * "changes" the returned flag by producing a copy rather than mutating in place:
 *
 *     val flagged = record.copy(returned = true)
 *
 * KOTLIN NOTE — `?` on a type
 * ---------------------------
 * `String?` means "may be null"; plain `String` means the compiler guarantees non-null.
 * That is why `number` is `String?` (withheld/private callers really do arrive as null)
 * but `type` is not.
 */
data class CallRecord(

    /**
     * The system call log's own row id (CallLog.Calls._ID). We reuse it as our primary
     * key so re-reading the same call twice updates one row instead of duplicating it.
     */
    val id: Long,

    /**
     * The number exactly as the phone recorded it: "+91 98765 43210", "09876543210",
     * "98765 43210"… Null when the caller withheld their number.
     * Kept verbatim so the audit trail shows what the device actually saw.
     */
    val number: String?,

    /**
     * The same number reduced to one canonical E.164 form ("+919876543210") by
     * PhoneNumberNormalizer. This — never `number` — is what CallMatcher compares,
     * because the same person shows up in three different formats otherwise.
     * Null when the number was withheld or could not be parsed.
     */
    val normalizedNumber: String?,

    /**
     * The caller's name as the phone had it at call time (CallLog.Calls.CACHED_NAME).
     *
     * Reliable ONLY for numbers saved in the phone's contacts — for those it is the
     * contact name. For unsaved numbers it is usually null: the name shown on screen by
     * "Caller ID & Spam" is painted live by the dialer and, on stock Android, is NOT
     * written into the call log. A few OEM dialers with built-in caller ID do persist
     * it here, which is exactly what we are capturing this field to find out empirically.
     *
     * Never used for matching — CallMatcher only trusts normalizedNumber. This is a
     * display label, nothing more.
     */
    val cachedName: String?,

    val type: CallType,

    /** Call start time, epoch millis (CallLog.Calls.DATE). */
    val timestamp: Long,

    /** Talk time in seconds. A MISSED call is always 0. */
    val durationSec: Long,

    /**
     * Which SIM took the call, on dual-SIM handsets. This is the phone-account id from
     * the call log; on most devices it is the subscription id, but some OEMs put an
     * ICCID or a vendor string here — so it is a String, not an Int.
     * Null on single-SIM devices or when the OEM omits the column.
     */
    val simSubscriptionId: String?,

    /**
     * Which staff member's handset this record came off. Entered once in Settings and
     * stamped on every record so the backend can attribute calls to a person.
     * Null until the user fills it in.
     */
    val staffId: String?,

    /**
     * Set by CallMatcher, not by CallLogReader. Only meaningful for MISSED / REJECTED
     * calls: true means "somebody rang this number back within the match window".
     * Always false for INCOMING and OUTGOING — the question doesn't apply to them.
     *
     * KOTLIN NOTE: `= false` is a default parameter value. Java would need an
     * overloaded constructor for this; Kotlin lets callers simply omit the argument.
     */
    val returned: Boolean = false
)
