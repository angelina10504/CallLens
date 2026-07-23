package com.rdxindia.calltrack.calllog

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.CallLog
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.model.CallType
import com.rdxindia.calltrack.util.PhoneNumberNormalizer

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Reads the phone's own call log (the same data the stock Dialer's "Recents" tab shows)
 * and converts each row into a [CallRecord].
 *
 * This is the app's only source of truth about calls. We never invent call data — the
 * whole point of the audit is that the OS recorded it, not us.
 *
 * HOW IT FITS
 * -----------
 *   CallStateMonitor (a call just ended) ─┐
 *   CallSyncWorker  (every ~15 min)     ─┼─> CallRepository ─> CallLogReader ─> Room
 *   Manual refresh from the UI          ─┘
 *
 * PERMISSIONS
 * -----------
 * Requires READ_CALL_LOG, which is a *runtime* permission and one Google restricts on
 * Play Store apps. This build is distributed internally as a signed APK, so that policy
 * does not apply — but the runtime grant is still mandatory. Every public method here
 * returns an empty list rather than crashing if the permission is missing.
 *
 * ANDROID NOTE — ContentResolver
 * ------------------------------
 * The call log lives in another process and is exposed as a ContentProvider. You query
 * it like a database table and get back a [Cursor], which is a mutable pointer into a
 * result set — NOT a collection. It must be closed, and it starts positioned *before*
 * the first row, which is why the loop below is `while (moveToNext())`.
 */
class CallLogReader(private val context: Context) {

    /**
     * The columns we ask for. Requesting a narrow projection instead of `null`
     * (= "everything") keeps the cross-process copy small — these tables get large.
     */
    private val projection = arrayOf(
        CallLog.Calls._ID,
        CallLog.Calls.NUMBER,
        CallLog.Calls.TYPE,
        CallLog.Calls.DATE,
        CallLog.Calls.DURATION,
        CallLog.Calls.NUMBER_PRESENTATION,
        // Which SIM handled the call on a dual-SIM handset. Officially a "phone account"
        // id; in practice most OEMs put the telephony subscription id here, but a few
        // put an ICCID or a vendor-specific string — so we keep it as text.
        CallLog.Calls.PHONE_ACCOUNT_ID,
        // The caller's name the dialer had cached at call time. Populated for saved
        // contacts; usually null for unsaved numbers (see CallRecord.cachedName).
        CallLog.Calls.CACHED_NAME
    )

    /**
     * Reads call log rows newer than [sinceTimestamp].
     *
     * @param sinceTimestamp epoch millis, exclusive. Pass 0 for a full history read;
     *        pass the newest timestamp already in Room for a cheap incremental read.
     *        Incremental is the normal path — a full read on a phone with years of
     *        history is slow and pointless to repeat every 15 minutes.
     * @param staffId stamped onto every record so the backend can attribute the calls.
     *        Null until the user has filled it in on the Settings screen.
     * @param limit optional cap on rows returned, newest first.
     *
     * @return newest-first list; empty if the permission is missing or the query fails.
     *         Never throws — background sync must not crash the worker.
     *
     * KOTLIN NOTE — `@RequiresPermission` is lint-only. It makes Android Studio warn at
     * call sites that forget the check; it does not enforce anything at runtime. The
     * real check is `hasPermission()` below.
     */
    @RequiresPermission(Manifest.permission.READ_CALL_LOG)
    fun readCalls(
        sinceTimestamp: Long = 0L,
        staffId: String? = null,
        limit: Int? = null
    ): List<CallRecord> {
        if (!hasPermission()) {
            Log.w(TAG, "READ_CALL_LOG not granted; returning no records.")
            return emptyList()
        }

        // Only rows strictly newer than what we already have.
        val selection = "${CallLog.Calls.DATE} > ?"
        val selectionArgs = arrayOf(sinceTimestamp.toString())

        // The call log provider is SQLite-backed, so appending LIMIT to the sort order
        // works. It is not part of the ContentResolver contract though, so treat it as
        // an optimisation and never rely on it for correctness.
        val sortOrder = buildString {
            append("${CallLog.Calls.DATE} DESC")
            // KOTLIN NOTE — `?.let { }` runs the block only when the value is non-null.
            // It is the idiomatic replacement for `if (limit != null) { ... }`.
            limit?.let { append(" LIMIT $it") }
        }

        return try {
            // KOTLIN NOTE — `use { }` is try-with-resources: the Cursor is closed when
            // the block exits, normally or by exception. Leaking a Cursor here would
            // leak memory in the *system* process, so this matters.
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                readAllRows(cursor, staffId)
            } ?: emptyList() // query() returns null if the provider is unavailable.
        } catch (e: SecurityException) {
            // Permission revoked between our check and the query (user pulled it in
            // Settings, or an MDM policy changed).
            Log.w(TAG, "Call log query denied.", e)
            emptyList()
        } catch (e: Exception) {
            // OEM call log providers are a reliable source of surprises. A failed read
            // must degrade to "no new data", never take down the sync worker.
            Log.e(TAG, "Failed to read call log.", e)
            emptyList()
        }
    }

    /** Walks the cursor once, converting each row. Rows that fail to parse are skipped. */
    private fun readAllRows(cursor: Cursor, staffId: String?): List<CallRecord> {
        // Resolve column indices ONCE, outside the loop. getColumnIndex() is a string
        // comparison over the column list; doing it per row is a classic Android
        // performance mistake on tables with thousands of entries.
        val idxId = cursor.getColumnIndex(CallLog.Calls._ID)
        val idxNumber = cursor.getColumnIndex(CallLog.Calls.NUMBER)
        val idxType = cursor.getColumnIndex(CallLog.Calls.TYPE)
        val idxDate = cursor.getColumnIndex(CallLog.Calls.DATE)
        val idxDuration = cursor.getColumnIndex(CallLog.Calls.DURATION)
        val idxPresentation = cursor.getColumnIndex(CallLog.Calls.NUMBER_PRESENTATION)
        val idxAccount = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
        val idxCachedName = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)

        // KOTLIN NOTE — `buildList { }` creates a list you can `add()` to inside the
        // block, and hands back a read-only List afterwards. Saves declaring a
        // `val out = mutableListOf<CallRecord>()` and returning it separately.
        return buildList {
            while (cursor.moveToNext()) {
                val record = readRow(
                    cursor, staffId,
                    idxId, idxNumber, idxType, idxDate, idxDuration, idxPresentation,
                    idxAccount, idxCachedName
                )
                if (record != null) add(record)
            }
        }
    }

    /** Converts the cursor's current row. Returns null if the row is unusable. */
    private fun readRow(
        cursor: Cursor,
        staffId: String?,
        idxId: Int,
        idxNumber: Int,
        idxType: Int,
        idxDate: Int,
        idxDuration: Int,
        idxPresentation: Int,
        idxAccount: Int,
        idxCachedName: Int
    ): CallRecord? {
        // Without an id and a timestamp we cannot de-duplicate or order the record,
        // so it is worthless to us.
        if (idxId < 0 || idxDate < 0) return null

        val id = cursor.getLong(idxId)
        val timestamp = cursor.getLong(idxDate)

        // Presentation tells us the number was deliberately withheld. When it is
        // anything other than ALLOWED, whatever sits in the NUMBER column is a
        // placeholder ("-1", "Private") and must not be treated as a real number.
        val presentationAllowed = idxPresentation < 0 ||
            cursor.getInt(idxPresentation) == CallLog.Calls.PRESENTATION_ALLOWED

        // getString() genuinely returns null here — for withheld callers, and on some
        // OEM builds for perfectly ordinary rows. Kotlin forces us to acknowledge that
        // by typing it String?, which is exactly the bug class we want caught.
        val rawNumber = if (presentationAllowed && idxNumber >= 0) {
            cursor.getString(idxNumber)?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        return CallRecord(
            id = id,
            number = rawNumber,
            // Single place where normalization happens. Returns null for withheld and
            // unparseable numbers — CallMatcher treats null as "cannot be matched".
            normalizedNumber = PhoneNumberNormalizer.normalize(rawNumber),
            // A missing TYPE column would otherwise read as 0, which is not a valid
            // call type, so map it explicitly to UNKNOWN.
            type = if (idxType >= 0) CallType.fromCallLogType(cursor.getInt(idxType)) else CallType.UNKNOWN,
            timestamp = timestamp,
            durationSec = if (idxDuration >= 0) cursor.getLong(idxDuration) else 0L,
            simSubscriptionId = if (idxAccount >= 0) {
                cursor.getString(idxAccount)?.takeIf { it.isNotBlank() }
            } else {
                null
            },
            // The dialer's cached name. Present for saved contacts; usually null
            // otherwise. Withheld callers never have one, so only read it when the
            // number itself was allowed — a stray label on a private caller would be
            // misleading in the audit.
            cachedName = if (idxCachedName >= 0 && rawNumber != null) {
                cursor.getString(idxCachedName)?.takeIf { it.isNotBlank() }
            } else {
                null
            },
            staffId = staffId,
            // CallLogReader never decides this — CallMatcher owns the `returned` flag,
            // because it needs the whole list to answer the question.
            returned = false
        )
    }

    /** True when READ_CALL_LOG has actually been granted to this process. */
    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        private const val TAG = "CallLogReader"
    }
}
