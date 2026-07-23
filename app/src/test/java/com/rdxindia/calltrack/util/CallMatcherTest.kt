package com.rdxindia.calltrack.util

import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.model.CallType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Tests the matching rule that the whole product rests on: a missed call is "returned"
 * only if someone rang that number back, later, within 24 hours.
 *
 * These are the cases that decide whether a staff member gets wrongly blamed, so each
 * one is a business rule rather than a code detail. Read them as the specification.
 *
 * Pure JVM tests — no emulator, no Robolectric — because CallMatcher takes plain data
 * in and gives plain data out. That is the payoff for keeping it framework-free.
 */
class CallMatcherTest {

    /** Fixed base time so the tests never depend on the real clock. */
    private val baseTime = 1_700_000_000_000L
    private val clientNumber = "+919876543210"
    private val otherNumber = "+919999999999"

    private fun hours(n: Long) = TimeUnit.HOURS.toMillis(n)

    /**
     * Test data builder. Default arguments keep each test to just the fields it cares
     * about — the alternative is a wall of near-identical constructor calls.
     */
    private fun record(
        id: Long,
        type: CallType,
        atMillis: Long,
        number: String? = clientNumber,
        durationSec: Long = 0
    ) = CallRecord(
        id = id,
        number = number,
        normalizedNumber = number,
        cachedName = null,
        type = type,
        timestamp = atMillis,
        durationSec = durationSec,
        simSubscriptionId = null,
        staffId = "reception-01"
    )

    // ------------------------------------------------------------- the core rule

    @Test
    fun `missed call is returned when rung back within the window`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.OUTGOING, baseTime + hours(2))
        )

        val flagged = CallMatcher.flagReturnedCalls(calls)

        assertTrue("Callback 2h later must count", flagged.first { it.id == 1L }.returned)
    }

    @Test
    fun `missed call is not returned when the callback is too late`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            // 25 hours — one hour past the window.
            record(2, CallType.OUTGOING, baseTime + hours(25))
        )

        val flagged = CallMatcher.flagReturnedCalls(calls)

        assertFalse(flagged.first { it.id == 1L }.returned)
    }

    @Test
    fun `callback exactly at the window boundary still counts`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.OUTGOING, baseTime + CallMatcher.MATCH_WINDOW_MS)
        )

        // The rule is "within 24 hours", inclusive. Documenting the boundary here so a
        // future refactor cannot quietly flip it.
        assertTrue(CallMatcher.flagReturnedCalls(calls).first { it.id == 1L }.returned)
    }

    @Test
    fun `an outgoing call before the missed call does not count`() {
        val calls = listOf(
            // We rang them first, THEN they rang and we missed it. That earlier call is
            // not a response to anything — this is the ordering bug a naive
            // "same number within 24h" check would introduce.
            record(1, CallType.OUTGOING, baseTime),
            record(2, CallType.MISSED, baseTime + hours(1))
        )

        val flagged = CallMatcher.flagReturnedCalls(calls)

        assertFalse(flagged.first { it.id == 2L }.returned)
    }

    @Test
    fun `a callback to a different number does not count`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.OUTGOING, baseTime + hours(1), number = otherNumber)
        )

        assertFalse(CallMatcher.flagReturnedCalls(calls).first { it.id == 1L }.returned)
    }

    // -------------------------------------------------------------- withheld numbers

    @Test
    fun `withheld caller can never be marked returned`() {
        val calls = listOf(
            // Two different private callers. Both have a null normalized number, and
            // must NOT be treated as the same person — nor as returnable, since there
            // is nothing to dial.
            record(1, CallType.MISSED, baseTime, number = null),
            record(2, CallType.MISSED, baseTime + hours(1), number = null),
            record(3, CallType.OUTGOING, baseTime + hours(2), number = null)
        )

        val flagged = CallMatcher.flagReturnedCalls(calls)

        assertFalse(flagged.first { it.id == 1L }.returned)
        assertFalse(flagged.first { it.id == 2L }.returned)
    }

    // ------------------------------------------------------------------ call types

    @Test
    fun `rejected calls are audited like missed calls`() {
        val calls = listOf(
            record(1, CallType.REJECTED, baseTime),
            record(2, CallType.OUTGOING, baseTime + hours(1))
        )

        assertTrue(CallMatcher.flagReturnedCalls(calls).first { it.id == 1L }.returned)
    }

    @Test
    fun `incoming and outgoing calls are never flagged returned`() {
        val calls = listOf(
            record(1, CallType.INCOMING, baseTime, durationSec = 60),
            record(2, CallType.OUTGOING, baseTime + hours(1), durationSec = 30)
        )

        // The question simply does not apply to answered or outbound calls.
        assertTrue(CallMatcher.flagReturnedCalls(calls).none { it.returned })
    }

    // ------------------------------------------------------------ multiple attempts

    @Test
    fun `one callback closes several missed calls from the same number`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.MISSED, baseTime + hours(1)),
            record(3, CallType.MISSED, baseTime + hours(2)),
            record(4, CallType.OUTGOING, baseTime + hours(3))
        )

        val flagged = CallMatcher.flagReturnedCalls(calls)

        // Ringing the client back once genuinely resolves all three attempts.
        assertEquals(3, flagged.count { it.type == CallType.MISSED && it.returned })
    }

    @Test
    fun `only the missed calls before the callback are closed`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.OUTGOING, baseTime + hours(1)),
            // Rang again after we called back, and this one went unanswered.
            record(3, CallType.MISSED, baseTime + hours(2))
        )

        val flagged = CallMatcher.flagReturnedCalls(calls)

        assertTrue(flagged.first { it.id == 1L }.returned)
        assertFalse("Missed call after the callback is still open", flagged.first { it.id == 3L }.returned)
    }

    // ------------------------------------------------------------------- variations

    @Test
    fun `unanswered callback can be required to connect`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            // We dialled back but they did not pick up (duration 0).
            record(2, CallType.OUTGOING, baseTime + hours(1), durationSec = 0)
        )

        // Default: the attempt counts — staff did their part.
        assertTrue(CallMatcher.flagReturnedCalls(calls).first { it.id == 1L }.returned)

        // Stricter policy: only a connected call closes it.
        val strict = CallMatcher.flagReturnedCalls(calls, requireAnsweredCallback = true)
        assertFalse(strict.first { it.id == 1L }.returned)
    }

    @Test
    fun `input order does not affect the result`() {
        val calls = listOf(
            record(2, CallType.OUTGOING, baseTime + hours(2)),
            record(1, CallType.MISSED, baseTime)
        )

        // The call log arrives newest-first, so this is the realistic ordering.
        assertTrue(CallMatcher.flagReturnedCalls(calls).first { it.id == 1L }.returned)
    }

    // -------------------------------------------------------------------- reporting

    @Test
    fun `unreturnedCalls lists only open items newest first`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.OUTGOING, baseTime + hours(1)),
            record(3, CallType.MISSED, baseTime + hours(5), number = otherNumber),
            record(4, CallType.INCOMING, baseTime + hours(6), durationSec = 90)
        )

        val open = CallMatcher.unreturnedCalls(calls)

        assertEquals(1, open.size)
        assertEquals(3L, open.first().id)
    }

    @Test
    fun `summarize counts each category`() {
        val calls = listOf(
            record(1, CallType.MISSED, baseTime),
            record(2, CallType.OUTGOING, baseTime + hours(1)),
            record(3, CallType.MISSED, baseTime + hours(5), number = otherNumber),
            record(4, CallType.INCOMING, baseTime + hours(6), durationSec = 90)
        )

        val summary = CallMatcher.summarize(
            CallMatcher.flagReturnedCalls(calls)
        )

        assertEquals(4, summary.totalCalls)
        assertEquals(1, summary.incoming)
        assertEquals(1, summary.outgoing)
        assertEquals(2, summary.unanswered)
        assertEquals(1, summary.returned)
        assertEquals(1, summary.unreturned)
    }
}
