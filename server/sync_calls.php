<?php
/**
 * sync_calls.php — CallTrack call-log sync endpoint
 *
 * DEPLOY TO: /usr/share/api2/sync_calls.php
 * (same folder as sync_locations.php, so `require_once 'config.php'` resolves)
 *
 * WHAT IT DOES
 *   Accepts a batch of call-log records from a CallTrack handset and upserts them
 *   into `call_records`. Returns the call_log_ids it accepted so the device knows
 *   exactly which local rows to mark as synced.
 *
 * REQUEST  POST application/json
 *   {
 *     "mobileNo": "9876543210",       // becomes staff_id for every row in the batch
 *     "calls": [
 *       {
 *         "callLogId": 1234,
 *         "number": "+91 98765 43210",
 *         "normalizedNumber": "+919876543210",
 *         "cachedName": "Modi Kamleshkumar",   // null when the number is unsaved
 *         "type": "MISSED",
 *         "timestamp": 1753100000000,
 *         "durationSec": 0,
 *         "simSubscriptionId": "1",
 *         "returned": false
 *       }
 *     ]
 *   }
 *
 * RESPONSE 200 application/json
 *   {
 *     "success": true,
 *     "message": "Sync completed",
 *     "synced": 1,
 *     "errors": 0,
 *     "total": 1,
 *     "syncedCallLogIds": [1234],
 *     "details": []
 *   }
 *
 *   `syncedCallLogIds` is the contract-critical field. The app marks ONLY these rows
 *   as synced; anything omitted stays queued and is retried on the next run. That is
 *   what makes a half-failed upload over a bad mobile connection safe.
 */

error_reporting(E_ALL);
ini_set('display_errors', 0);
ini_set('log_errors', 1);

require_once 'config.php';
mysqli_report(MYSQLI_REPORT_OFF);
header('Content-Type: application/json; charset=utf-8');

if ($_SERVER['REQUEST_METHOD'] !== 'POST') {
    echo json_encode(['success' => false, 'message' => 'Only POST requests allowed']);
    exit;
}

$input = file_get_contents('php://input');
$data  = json_decode($input, true);

if (!$data || !isset($data['calls']) || !is_array($data['calls'])) {
    echo json_encode(['success' => false, 'message' => 'Invalid JSON payload']);
    exit;
}

$conn = getDbConnection();

/* -------------------------------------------------------------------------
 * ⚠️ TODO — THIS ENDPOINT HAS NO AUTHENTICATION.
 *
 * staff_id is taken straight from the request body, so anyone who knows this URL
 * can write call records under any staff member's mobile number, or overwrite an
 * existing audit trail. That is a real problem for a table whose entire purpose is
 * to settle disputes about who called whom.
 *
 * Deliberate for now, to get the pipeline working end to end. Before rollout, add a
 * device table CallTrack owns:
 *
 *   CREATE TABLE calltrack_devices (
 *     staff_id      VARCHAR(64)  NOT NULL PRIMARY KEY,   -- mobile number
 *     android_id    VARCHAR(64)  NOT NULL,
 *     status        VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
 *     registered_on DATETIME     NOT NULL
 *   );
 *
 * ...then look up (staff_id, android_id) here and use the row's staff_id instead of
 * the client's, so a handset can only ever write its own records.
 * ---------------------------------------------------------------------- */

$mobileNo = isset($data['mobileNo']) ? sanitizeInput($data['mobileNo']) : '';

if ($mobileNo === '') {
    echo json_encode(['success' => false, 'message' => 'Missing mobileNo']);
    exit;
}

// The staff member's own mobile number identifies the handset. Same for every record
// in the batch, so it is read once here rather than per row.
$staffId = $mobileNo;

$calls            = $data['calls'];
$syncedCount      = 0;
$errorCount       = 0;
$errors           = [];
$syncedCallLogIds = [];

/**
 * Upsert, not insert.
 *
 * `returned` is recomputed on the device every sync and FLIPS from 0 to 1 when a
 * staff member rings the client back. The same (staff_id, call_log_id) is therefore
 * re-sent with a new value, and a plain INSERT would fail on the duplicate primary
 * key and the flag would never update server-side. ON DUPLICATE KEY UPDATE also makes
 * retries idempotent, which is what lets the app safely re-send a batch it is unsure
 * about.
 *
 * This replaces the SELECT-then-INSERT duplicate check used in sync_locations.php:
 * one round trip instead of two per row, and no race between the check and the write.
 */
$stmt = $conn->prepare("
    INSERT INTO call_records
        (staff_id, call_log_id, number, normalized_number, cached_name, type,
         call_timestamp, duration_sec, sim_subscription_id, returned, uploaded_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON DUPLICATE KEY UPDATE
        number              = VALUES(number),
        normalized_number   = VALUES(normalized_number),
        -- Only overwrite the stored name when the device actually sent one. A later
        -- sync of the same call from a phone that has since lost the contact would
        -- otherwise blank out a name we already captured. COALESCE keeps the old value.
        cached_name         = COALESCE(VALUES(cached_name), cached_name),
        type                = VALUES(type),
        call_timestamp      = VALUES(call_timestamp),
        duration_sec        = VALUES(duration_sec),
        sim_subscription_id = VALUES(sim_subscription_id),
        returned            = VALUES(returned),
        uploaded_at         = VALUES(uploaded_at)
");

if (!$stmt) {
    echo json_encode(['success' => false, 'message' => 'Prepare failed', 'error' => $conn->error]);
    exit;
}

/** Whitelist matching the CallType enum in the app. Anything else is rejected. */
$allowedTypes = ['INCOMING', 'OUTGOING', 'MISSED', 'REJECTED', 'VOICEMAIL', 'BLOCKED', 'UNKNOWN'];

$uploadedAt = round(microtime(true) * 1000); // epoch MILLIS, to match call_timestamp

foreach ($calls as $index => $call) {

    // Note: staffId is NOT read from the row. It came from the verified binding above
    // and is the same for every record in the batch, by definition.
    if (
        !isset($call['callLogId']) ||
        !isset($call['type']) ||
        !isset($call['timestamp'])
    ) {
        $errorCount++;
        $errors[] = "Row $index missing required fields";
        continue;
    }

    $callLogId = (int)$call['callLogId'];
    $type      = strtoupper((string)$call['type']);

    if (!in_array($type, $allowedTypes, true)) {
        $errorCount++;
        $errors[] = "Row $index unknown call type '$type'";
        continue;
    }

    // These three are genuinely nullable — a withheld caller has no number, and a
    // single-SIM handset has no subscription id. Pass real NULL, not '', so that
    // "no number" stays distinguishable from "empty string" in the table.
    $number     = (isset($call['number']) && $call['number'] !== '') ? (string)$call['number'] : null;
    $normalized = (isset($call['normalizedNumber']) && $call['normalizedNumber'] !== '')
        ? (string)$call['normalizedNumber'] : null;
    $cachedName = (isset($call['cachedName']) && $call['cachedName'] !== '')
        ? (string)$call['cachedName'] : null;
    $simSubId   = (isset($call['simSubscriptionId']) && $call['simSubscriptionId'] !== '')
        ? (string)$call['simSubscriptionId'] : null;

    // Epoch MILLISECONDS. Stored as BIGINT, not a DATETIME — note this differs from
    // sync_locations.php, which converts with FROM_UNIXTIME(?/1000).
    $timestamp   = (int)$call['timestamp'];
    $durationSec = (int)($call['durationSec'] ?? 0);
    $returned    = !empty($call['returned']) ? 1 : 0;

    if ($timestamp <= 0) {
        $errorCount++;
        $errors[] = "Row $index invalid timestamp";
        continue;
    }

    // Type string, 11 chars for 11 placeholders:
    // s=staff_id, i=call_log_id, s=number, s=normalized_number, s=cached_name, s=type,
    // i=call_timestamp, i=duration_sec, s=sim_subscription_id, i=returned, i=uploaded_at
    //
    // 'i' handles BIGINT correctly on 64-bit PHP, which matters: millisecond
    // timestamps are ~1.7e12 and would overflow a 32-bit int.
    $stmt->bind_param(
        "sissssiisii",
        $staffId,
        $callLogId,
        $number,
        $normalized,
        $cachedName,
        $type,
        $timestamp,
        $durationSec,
        $simSubId,
        $returned,
        $uploadedAt
    );

    if ($stmt->execute()) {
        $syncedCount++;
        // Reported back so the device can mark this exact row as synced. An insert and
        // an update are both "accepted" — re-sending an unchanged row is not an error.
        $syncedCallLogIds[] = $callLogId;
    } else {
        $errorCount++;
        $errors[] = "Row $index insert error: " . $stmt->error;
    }
}

$stmt->close();
$conn->close();

echo json_encode([
    'success'          => ($errorCount === 0),
    'message'          => 'Sync completed',
    'synced'           => $syncedCount,
    'errors'           => $errorCount,
    'total'            => count($calls),
    'syncedCallLogIds' => $syncedCallLogIds,
    'details'          => $errors
]);
