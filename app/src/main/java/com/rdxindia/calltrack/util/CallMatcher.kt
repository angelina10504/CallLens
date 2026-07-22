package com.rdxindia.calltrack.util

import com.rdxindia.calltrack.data.model.CallAuditSummary
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.model.CallType
import java.util.concurrent.TimeUnit

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The core of the product. Given a flat list of call-log records, it answers:
 *
 *     "This call was missed. Did anyone ring that person back?"
 *
 * A missed call counts as RETURNED when there is an OUTGOING call
 *   - to the same normalized number,
 *   - that started strictly AFTER the missed call,
 *   - within MATCH_WINDOW_MS (24 hours) of it.
 *
 * HOW IT FITS
 * -----------
 * CallRepository loads records (from Room / CallLogReader), passes them through
 * flagReturnedCalls(), and stores the result. The "unreturned" screen then just filters
 * for `returned == false`.
 *
 * DESIGN CONSTRAINT
 * -----------------
 * Pure and framework-free on purpose: no Android imports, no coroutines, no I/O, no
 * clock reads. Same input always gives the same output, so it is fully unit-testable —
 * see app/src/test/.../CallMatcherTest.kt. Do not add Android dependencies to this file.
 */
object CallMatcher {

    /**
     * How long a callback still counts as "returning" the missed call.
     *
     * 24 hours is a business rule, not a technical one: a client who rang at 6pm and
     * got a callback at 10am next morning was, in practice, called back. Widening this
     * hides genuinely dropped calls; narrowing it produces false accusations against
     * staff who did call back the next morning.
     *
     * TODO: If the office wants "same working day" instead, this needs to become a
     *  configurable setting AND account for weekends/holidays — which changes the
     *  signature to take a calendar, so decide before building the settings UI.
     */
    val MATCH_WINDOW_MS: Long = TimeUnit.HOURS.toMillis(24)

    /**
     * Returns a copy of [records] with the `returned` flag filled in on every
     * unanswered inbound call (MISSED / REJECTED). All other call types come back with
     * `returned = false`, because the question does not apply to them.
     *
     * The input list may be in any order; ordering of the output matches the input.
     *
     * @param windowMs how long after the missed call a callback still counts.
     * @param requireAnsweredCallback when true, an outgoing call only counts if it was
     *        actually connected (durationSec > 0). Default false: dialling back and
     *        getting no answer still shows the staff member did their part.
     *
     * KOTLIN NOTE — `List<T>` is read-only. It is not `java.util.List`'s mutable
     * contract: there is no `add()` on it. To "modify" we build a new list with `map`,
     * which is why this returns a value instead of mutating the argument.
     */
    fun flagReturnedCalls(
        records: List<CallRecord>,
        windowMs: Long = MATCH_WINDOW_MS,
        requireAnsweredCallback: Boolean = false
    ): List<CallRecord> {
        // Index every outgoing call by number, once, so the loop below is O(log n) per
        // missed call instead of re-scanning the whole list each time. With a year of
        // call history on a busy handset the naive nested loop is genuinely slow.
        val outgoingByNumber: Map<String, List<Long>> = records
            .asSequence()
            .filter { it.type == CallType.OUTGOING }
            .filter { !requireAnsweredCallback || it.durationSec > 0 }
            // KOTLIN NOTE — `mapNotNull` maps and drops nulls in one pass. Here it also
            // narrows the type: `normalizedNumber` is String?, but after this the
            // compiler knows the pairs hold a non-null String.
            .mapNotNull { record ->
                // A withheld number cannot be dialled back, so it can never be evidence
                // of a callback. Dropping nulls here is what stops two unknown callers
                // from being treated as the same person.
                record.normalizedNumber?.let { number -> number to record.timestamp }
            }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            // Sorted so we can binary-search for "first callback after X".
            .mapValues { entry -> entry.value.sorted() }

        return records.map { record ->
            record.copy(returned = isReturned(record, outgoingByNumber, windowMs))
        }
    }

    /** True only for unanswered inbound calls that have a qualifying callback. */
    private fun isReturned(
        record: CallRecord,
        outgoingByNumber: Map<String, List<Long>>,
        windowMs: Long
    ): Boolean {
        if (!record.type.isUnansweredInbound()) return false

        // Withheld caller: nothing to ring back, so it can never be marked returned.
        // These are exactly the rows the office has to chase by other means.
        val number = record.normalizedNumber ?: return false

        val callbacks = outgoingByNumber[number] ?: return false

        val index = firstIndexAfter(callbacks, record.timestamp)
        if (index !in callbacks.indices) return false

        // Note we compare against the EARLIEST qualifying callback. If that one is
        // outside the window, every later one is too, so there is nothing else to check.
        return callbacks[index] - record.timestamp <= windowMs
    }

    /**
     * Binary search for the index of the first timestamp strictly greater than [value].
     * Returns [sorted].size when there is none.
     *
     * "Strictly greater" is deliberate: an outgoing call logged in the same millisecond
     * as the missed call cannot be a response to it.
     */
    private fun firstIndexAfter(sorted: List<Long>, value: Long): Int {
        var low = 0
        var high = sorted.size
        while (low < high) {
            // `ushr` is Java's `>>>` (unsigned shift) — avoids overflow on (low + high).
            val mid = (low + high) ushr 1
            if (sorted[mid] <= value) low = mid + 1 else high = mid
        }
        return low
    }

    /**
     * Convenience filter for the "Missed calls not yet returned" screen.
     * Runs the matcher first, so it is safe to hand it raw, unflagged records.
     * Newest first, because that is the order the office wants to work through.
     */
    fun unreturnedCalls(
        records: List<CallRecord>,
        windowMs: Long = MATCH_WINDOW_MS
    ): List<CallRecord> =
        flagReturnedCalls(records, windowMs)
            .filter { it.type.isUnansweredInbound() && !it.returned }
            .sortedByDescending { it.timestamp }

    /**
     * Rolls a record list up into the dashboard counters.
     * Assumes [records] have already been through [flagReturnedCalls]; pass
     * `alreadyFlagged = false` if not and it will do that first.
     */
    fun summarize(records: List<CallRecord>, alreadyFlagged: Boolean = true): CallAuditSummary {
        val flagged = if (alreadyFlagged) records else flagReturnedCalls(records)
        val unanswered = flagged.filter { it.type.isUnansweredInbound() }

        return CallAuditSummary(
            totalCalls = flagged.size,
            incoming = flagged.count { it.type == CallType.INCOMING },
            outgoing = flagged.count { it.type == CallType.OUTGOING },
            unanswered = unanswered.size,
            returned = unanswered.count { it.returned }
        )
    }
}
