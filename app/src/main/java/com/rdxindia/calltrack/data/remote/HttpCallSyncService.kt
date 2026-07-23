package com.rdxindia.calltrack.data.remote

import android.util.Log
import com.rdxindia.calltrack.data.local.SettingsStore
import com.rdxindia.calltrack.data.model.CallRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Uploads call records to sync_calls.php, which upserts them into the MySQL
 * `call_records` table. This is the app's only outbound network code.
 *
 * PIPELINE
 * --------
 *   this class ──HTTP POST (JSON)──> sync_calls.php ──mysqli──> MySQL call_records
 *
 * IDENTITY
 * --------
 * Sends the handset's own mobile number once per batch; the server uses it as staff_id
 * for every record. It is NOT sent per record — it is the same for the whole batch.
 *
 * ⚠️ There is no authentication yet. See the TODO at the top of sync_calls.php.
 *
 * NO NEW DEPENDENCIES
 * -------------------
 * Uses HttpURLConnection and org.json, both in the Android framework. One endpoint and
 * one payload shape does not justify pulling in Retrofit/OkHttp/Moshi. If the API grows
 * to several endpoints, that is the point to reconsider.
 */
class HttpCallSyncService(
    private val settingsStore: SettingsStore,
    private val baseUrl: String = DEFAULT_BASE_URL
) : CallSyncService {

    /**
     * We are "configured" once the handset knows its own mobile number. Without it the
     * server cannot authenticate us, so there is no point attempting an upload.
     */
    override fun isConfigured(): Boolean = !settingsStore.staffId.value.isNullOrBlank()

    override suspend fun upload(records: List<CallRecord>): SyncResult =
        // KOTLIN NOTE — `withContext(Dispatchers.IO)` moves this block onto a background
        // thread pool meant for blocking I/O, and suspends the caller until it finishes.
        // Network on the main thread throws NetworkOnMainThreadException on Android.
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext SyncResult.StaffIdMissing
            if (records.isEmpty()) return@withContext SyncResult.Success(emptyList())

            val mobileNo = settingsStore.staffId.value.orEmpty()

            // KOTLIN NOTE — `mutableListOf<Long>()` is a growable list, the equivalent of
            // Java's `new ArrayList<Long>()`. Most lists in this codebase are read-only
            // `List`; this one accumulates across batches, so it needs to be mutable.
            val accepted = mutableListOf<Long>()

            // Upload in chunks so one enormous first sync (a phone with years of history)
            // does not become a single multi-megabyte request that times out and retries
            // forever. Each chunk is acknowledged independently.
            for (chunk in records.chunked(BATCH_SIZE)) {
                when (val result = postChunk(mobileNo, chunk)) {
                    is SyncResult.Success -> accepted += result.acceptedIds

                    // Stop on the first failure and report what did land. The remaining
                    // records keep syncedAt = NULL and go up on the next run.
                    is SyncResult.Failure ->
                        return@withContext if (accepted.isEmpty()) {
                            result
                        } else {
                            SyncResult.Success(accepted)
                        }

                    else -> return@withContext result
                }
            }

            SyncResult.Success(accepted)
        }

    /** POSTs one batch and returns the ids the server confirmed. */
    private fun postChunk(
        mobileNo: String,
        records: List<CallRecord>
    ): SyncResult {
        val payload = JSONObject().apply {
            put("mobileNo", mobileNo)
            put("calls", JSONArray().apply { records.forEach { put(it.toJson()) } })
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(baseUrl + ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }

            // `use { }` is try-with-resources — closes the stream even on exception.
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }

            val status = connection.responseCode

            // 401 means the device-binding check failed. Retrying will never help until
            // someone fixes the binding, so this is reported distinctly.
            if (status == HttpURLConnection.HTTP_UNAUTHORIZED) {
                val body = connection.errorStream?.readTextAndClose().orEmpty()
                Log.w(TAG, "Device rejected by server: $body")
                return SyncResult.Failure("Unauthorised device — check activation")
            }

            if (status !in 200..299) {
                return SyncResult.Failure("HTTP $status")
            }

            parseResponse(connection.inputStream.readTextAndClose())
        } catch (e: Exception) {
            // Offline, DNS failure, timeout, TLS problem. All transient by assumption —
            // the worker retries with backoff and the records stay queued locally.
            Log.w(TAG, "Upload failed", e)
            SyncResult.Failure(e.message ?: "Network error", e)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Reads `syncedCallLogIds` out of the response.
     *
     * This is the contract-critical part: we mark ONLY the ids the server confirmed.
     * Over-reporting here would silently lose records — they would be marked synced
     * locally while never actually existing on the server.
     */
    private fun parseResponse(body: String): SyncResult {
        val json = JSONObject(body)

        if (!json.optBoolean("success", false)) {
            // Partial success is normal: some rows may have been rejected for bad data
            // while the rest were stored. Take whatever the server did accept.
            val partial = json.optJSONArray("syncedCallLogIds")
            if (partial != null && partial.length() > 0) {
                return SyncResult.Success(partial.toLongList())
            }
            return SyncResult.Failure(json.optString("message", "Server reported failure"))
        }

        val ids = json.optJSONArray("syncedCallLogIds") ?: return SyncResult.Success(emptyList())
        return SyncResult.Success(ids.toLongList())
    }

    companion object {
        private const val TAG = "HttpCallSync"

        // TODO: Move this to a build config field so debug builds can point at staging:
        //  buildConfigField("String", "API_BASE_URL", "\"https://...\"")
        const val DEFAULT_BASE_URL = "https://droneaeromatix.com/api2/"
        private const val ENDPOINT = "sync_calls.php"

        private const val BATCH_SIZE = 200
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}

/**
 * Shapes one record for the endpoint. Field names here are a wire contract — they must
 * match what sync_calls.php reads, so renaming one breaks the sync silently.
 *
 * Note there is no staffId: the server derives it from the authenticated binding.
 */
private fun CallRecord.toJson(): JSONObject = JSONObject().apply {
    put("callLogId", id)
    // JSONObject treats a Kotlin null as "remove this key", which is what we want —
    // an absent key becomes NULL server-side, and the PHP already handles that.
    put("number", number ?: JSONObject.NULL)
    put("normalizedNumber", normalizedNumber ?: JSONObject.NULL)
    put("cachedName", cachedName ?: JSONObject.NULL)
    put("type", type.name)
    put("timestamp", timestamp)
    put("durationSec", durationSec)
    put("simSubscriptionId", simSubscriptionId ?: JSONObject.NULL)
    put("returned", returned)
}

/** Reads a stream fully as UTF-8 text and closes it. */
private fun java.io.InputStream.readTextAndClose(): String =
    bufferedReader().use(BufferedReader::readText)

/** JSON array of numbers -> Kotlin List<Long>. */
private fun JSONArray.toLongList(): List<Long> =
    // KOTLIN NOTE — `(0 until length())` is a range, like Java's `for (int i = 0; ...)`.
    // `map` turns it into a list in one expression.
    (0 until length()).map { getLong(it) }
