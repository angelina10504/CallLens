package com.rdxindia.calltrack.data.model

import android.provider.CallLog

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The Android call log stores the kind of call as a raw `int` constant
 * (CallLog.Calls.INCOMING_TYPE == 1, and so on). Passing bare ints around the app
 * is error-prone, so we convert them once — at the edge, in CallLogReader — into
 * this enum and use the enum everywhere else.
 *
 * HOW IT FITS
 * -----------
 * CallLogReader (raw int) -> CallType -> CallRecord -> CallMatcher / UI / Room.
 *
 * KOTLIN NOTE (vs Java)
 * ---------------------
 * A Kotlin `enum class` is essentially a Java enum. The differences you'll notice:
 *  - the constant list ends with a `;` only because we add members after it;
 *  - `companion object` is Kotlin's stand-in for Java's `static` members. Anything
 *    inside it is reached as `CallType.fromCallLogType(...)`, exactly like a Java
 *    static method.
 */
enum class CallType {
    INCOMING,
    OUTGOING,

    /** Rang, was never answered, and the caller gave up. This is the one we audit. */
    MISSED,

    /** Staff actively declined the call. Deliberate, so it is NOT the same as MISSED. */
    REJECTED,

    /** Went to voicemail / was blocked / anything we don't specifically care about. */
    VOICEMAIL,
    BLOCKED,

    /** OEM-specific or future constant we don't recognise. Kept so nothing is dropped. */
    UNKNOWN;

    /**
     * True for call types that represent "someone rang us and we did not talk to them".
     *
     * KOTLIN NOTE: a single-expression function using `=` instead of a body with
     * `return`. `this in setOf(...)` compiles to a `contains` call — Kotlin's `in`
     * operator is sugar for `Collection.contains()`.
     */
    fun isUnansweredInbound(): Boolean = this in setOf(MISSED, REJECTED)

    companion object {
        /**
         * Maps the raw call-log int onto this enum.
         *
         * KOTLIN NOTE: `when` is Java's `switch` with two upgrades — it is an
         * *expression* (it produces a value, so we can `return` it directly), and it
         * needs no `break`. Because we supply an `else` branch it is exhaustive.
         */
        fun fromCallLogType(raw: Int): CallType = when (raw) {
            CallLog.Calls.INCOMING_TYPE -> INCOMING
            CallLog.Calls.OUTGOING_TYPE -> OUTGOING
            CallLog.Calls.MISSED_TYPE -> MISSED
            CallLog.Calls.REJECTED_TYPE -> REJECTED
            CallLog.Calls.VOICEMAIL_TYPE -> VOICEMAIL
            CallLog.Calls.BLOCKED_TYPE -> BLOCKED
            else -> UNKNOWN
        }
    }
}
