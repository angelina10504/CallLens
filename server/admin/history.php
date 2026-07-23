<?php
/**
 * history.php — full call timeline for one number.
 *
 * DEPLOY TO: /usr/share/api2/admin/history.php
 *
 * The evidence view. When a client says "I rang three times and nobody called back",
 * this page either confirms it or shows the callback that did happen, with times.
 * Deliberately ignores the date filter — a dispute needs the whole record.
 */

require_once __DIR__ . '/_auth.php';
require_admin();
require_once __DIR__ . '/_layout.php';

$number = trim($_GET['number'] ?? '');

$rows = [];
if ($number !== '') {
    $conn = getDbConnection();
    $stmt = $conn->prepare("
        SELECT staff_id, call_log_id, number, normalized_number, cached_name, type,
               call_timestamp, duration_sec, sim_subscription_id, returned
        FROM call_records
        WHERE normalized_number = ?
        ORDER BY call_timestamp DESC
        LIMIT 500
    ");
    $stmt->bind_param("s", $number);
    $stmt->execute();
    $rows = $stmt->get_result()->fetch_all(MYSQLI_ASSOC);
    $stmt->close();
    $conn->close();
}

// Any name the office has ever had for this number, for the page title. Rows are
// newest-first, so scan for the first non-empty one.
$knownName = null;
foreach ($rows as $r) {
    if (!empty($r['cached_name'])) { $knownName = $r['cached_name']; break; }
}
$pageTitle = $number === '' ? 'Number history' : ($knownName ? "$knownName · $number" : $number);

render_header($pageTitle, 'open_calls.php', false);
?>

<form class="filters" method="get">
  <label>Number
    <input type="text" name="number" value="<?= e($number) ?>"
           placeholder="+919876543210" size="20">
  </label>
  <button type="submit">Look up</button>
</form>

<?php if ($number === ''): ?>
  <p class="empty">Enter a number in E.164 form (e.g. +919876543210).</p>
<?php elseif (!$rows): ?>
  <p class="empty">No calls recorded for <?= e($number) ?>.</p>
<?php else: ?>

<p class="count"><strong><?= count($rows) ?></strong> call(s) on record</p>

<table>
  <thead>
    <tr>
      <th>Direction</th>
      <th>Staff</th>
      <th>When</th>
      <th>Duration</th>
      <th>SIM</th>
      <th>Outcome</th>
    </tr>
  </thead>
  <tbody>
  <?php foreach ($rows as $r): ?>
    <?php
      $type     = $r['type'];
      $returned = (bool)$r['returned'];
      $isOpen   = in_array($type, ['MISSED','REJECTED'], true) && !$returned;
    ?>
    <tr>
      <td><?= type_badge($type, $returned) ?></td>
      <td><?= e($r['staff_id']) ?></td>
      <td><?= e(fmt_time((int)$r['call_timestamp'])) ?></td>
      <td><?= e(fmt_duration((int)$r['duration_sec'])) ?></td>
      <td><?= e($r['sim_subscription_id'] ?: '—') ?></td>
      <td>
        <?php if ($isOpen): ?>
          <span class="cell-bad">Not returned</span>
        <?php elseif (in_array($type, ['MISSED','REJECTED'], true)): ?>
          <span class="cell-good">Returned</span>
        <?php elseif ($type === 'OUTGOING' && (int)$r['duration_sec'] === 0): ?>
          <!-- Worth calling out: staff did dial back, but the client did not pick up.
               Without this the row looks like a successful callback. -->
          <span class="muted-text">Dialled, no answer</span>
        <?php else: ?>
          —
        <?php endif; ?>
      </td>
    </tr>
  <?php endforeach; ?>
  </tbody>
</table>

<?php endif; ?>

<?php render_footer(); ?>
