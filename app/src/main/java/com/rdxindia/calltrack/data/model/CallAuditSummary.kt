package com.rdxindia.calltrack.data.model

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The handful of numbers shown on the dashboard, produced by CallMatcher.summarize().
 * Plain immutable value object — no Android, no Room, no logic.
 *
 * HOW IT FITS
 * -----------
 * CallMatcher.summarize(List<CallRecord>) -> CallAuditSummary -> DashboardScreen.
 */
data class CallAuditSummary(
    val totalCalls: Int = 0,
    val incoming: Int = 0,
    val outgoing: Int = 0,
    /** MISSED + REJECTED: every inbound call nobody spoke on. */
    val unanswered: Int = 0,
    /** Of [unanswered], how many were rung back inside the match window. */
    val returned: Int = 0
) {
    /**
     * The number that actually matters to the business: unanswered calls nobody has
     * called back yet.
     *
     * KOTLIN NOTE: this is a computed property, not a stored field — there is no
     * backing field, the getter runs on each access. Equivalent to a Java getter
     * `int getUnreturned() { return unanswered - returned; }`, but read like a field:
     * `summary.unreturned`.
     */
    val unreturned: Int get() = unanswered - returned

    /** Share of unanswered calls that were returned, 0f..1f. Guards divide-by-zero. */
    val returnRate: Float
        get() = if (unanswered == 0) 1f else returned.toFloat() / unanswered
}
