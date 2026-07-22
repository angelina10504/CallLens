package com.rdxindia.calltrack.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Holds the small pieces of device-local configuration: which staff member this handset
 * belongs to, and when the last successful sync happened.
 *
 * HOW IT FITS
 * -----------
 * SettingsScreen writes the staff id. CallLogReader stamps it onto every record, and
 * FirestoreCallSyncService uses it to decide where in the backend the records go.
 *
 * WHY SharedPreferences AND NOT ROOM/DataStore
 * --------------------------------------------
 * Two scalar values. Room is overkill. DataStore would be the modern choice, but it
 * pulls in another dependency and its API is all-suspend, which is awkward inside the
 * synchronous WorkManager setup path. SharedPreferences is fine at this size.
 *
 * TODO: If you ever store anything sensitive here (an API key, a device token), switch
 *  to EncryptedSharedPreferences — this file is plain XML inside the app sandbox.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * KOTLIN NOTE — StateFlow
     * -----------------------
     * A StateFlow is an observable value holder: it always has a current value, and it
     * notifies collectors on every change. Compose can subscribe to it so the UI redraws
     * by itself when the staff id changes.
     *
     * The private `_staffId` is mutable, the public `staffId` is a read-only view of the
     * same object. That is the standard Kotlin pattern for "anyone can read, only I can
     * write" — the underscore prefix is convention, not syntax.
     */
    private val _staffId = MutableStateFlow(prefs.getString(KEY_STAFF_ID, null))
    val staffId: StateFlow<String?> = _staffId.asStateFlow()

    /**
     * Persists the staff id. Blank input is stored as null so that "not configured"
     * has exactly one representation instead of two ("" and null).
     */
    fun setStaffId(value: String?) {
        val cleaned = value?.trim()?.takeIf { it.isNotEmpty() }
        // KOTLIN NOTE — `apply { }` is a scope function: it runs the block with the
        // object as `this` and returns the object. Handy for the builder-ish
        // SharedPreferences.Editor. (`edit().putString(...).apply()` in Java.)
        prefs.edit().apply {
            putString(KEY_STAFF_ID, cleaned)
            apply() // async write; use commit() only if you need the result synchronously
        }
        _staffId.value = cleaned
    }

    /**
     * Epoch millis before which call-log entries are ignored entirely.
     *
     * Set once, on first launch, to "now". Everything already in the phone's call log at
     * that moment is history that predates the tool, and hoovering up months of a staff
     * member's personal calls is both unwanted and a privacy problem — the audit should
     * only cover the period the office is actually monitoring.
     *
     * CallRepository floors its incremental-read watermark at this value, so no earlier
     * call can ever enter the database, let alone the server.
     */
    var captureFromTimestamp: Long
        get() = prefs.getLong(KEY_CAPTURE_FROM, 0L)
        set(value) {
            prefs.edit().putLong(KEY_CAPTURE_FROM, value).apply()
        }

    /**
     * Stamps the capture start on first launch and never touches it again.
     *
     * Idempotent, so CallTrackApplication can call it on every process start. Clearing
     * the app's data resets it — which is the supported way to "start fresh".
     */
    fun initialiseCaptureStartIfUnset(now: Long = System.currentTimeMillis()) {
        if (prefs.getLong(KEY_CAPTURE_FROM, 0L) == 0L) {
            captureFromTimestamp = now
        }
    }

    /** Epoch millis of the last sync that reached the backend, 0 if it never has. */
    var lastSyncAt: Long
        get() = prefs.getLong(KEY_LAST_SYNC_AT, 0L)
        // KOTLIN NOTE — a property with a custom getter AND setter. Callers write
        // `store.lastSyncAt = now` and this block runs. Java would need two methods.
        set(value) {
            prefs.edit().putLong(KEY_LAST_SYNC_AT, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "calltrack_settings"
        private const val KEY_STAFF_ID = "staff_id"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_CAPTURE_FROM = "capture_from_timestamp"
    }
}
