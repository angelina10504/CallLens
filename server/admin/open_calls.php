<?php
/**
 * open_calls.php — every unanswered inbound call nobody has rung back.
 *
 * DEPLOY TO: /usr/share/api2/admin/open_calls.php
 *
 * This is the working list: the calls a supervisor chases. `returned` is computed on
 * the handset by CallMatcher (an outgoing call to the same normalized number within
 * 24h) and synced up, so this page only has to filter on it.
 */

require_once __DIR__ . '/_auth.php';
require_admin();
require_once __DIR__ . '/_layout.php';

[$fromMs, $toMs] = date_range_from_query();
$staffFilter = trim($_GET['staff'] ?? '');

$conn = getDbConnection();

// The staff filter is optional, so the SQL and the bind types are built to match.
// Note the filter is still a bound parameter — never concatenated into the query.
$sql = "
    SELECT staff_id, call_log_id, number, normalized_number, cached_name,
           type, call_timestamp, sim_subscription_id
    FROM call_records
    WHERE type IN ('MISSED','REJECTED')
      AND returned = 0
      AND call_timestamp BETWEEN ? AND ?
";
$types  = "ii";
$params = [$fromMs, $toMs];

if ($staffFilter !== '') {
    $sql     .= " AND staff_id = ? ";
    $types   .= "s";
    $params[] = $staffFilter;
}

$sql .= " ORDER BY call_timestamp DESC LIMIT 500";

$stmt = $conn->prepare($sql);
// Splat operator: expands the array into individual bind_param arguments.
$stmt->bind_param($types, ...$params);
$stmt->execute();
$rows = $stmt->get_result()->fetch_all(MYSQLI_ASSOC);
$stmt->close();

// Staff list for the filter dropdown.
$staffIds = [];
$res = $conn->query("SELECT DISTINCT staff_id FROM call_records ORDER BY staff_id");
while ($row = $res->fetch_assoc()) {
    $staffIds[] = $row['staff_id'];
}
$conn->close();

render_header('Open calls', 'open_calls.php');
?>

<form class="filters" method="get">
  <input type="hidden" name="from" value="<?= e($_GET['from'] ?? '') ?>">
  <input type="hidden" name="to"   value="<?= e($_GET['to']   ?? '') ?>">
  <label>Staff
    <select name="staff" onchange="this.form.submit()">
      <option value="">All staff</option>
      <?php foreach ($staffIds as $sid): ?>
        <option value="<?= e($sid) ?>" <?= $sid === $staffFilter ? 'selected' : '' ?>>
          <?= e($sid) ?>
        </option>
      <?php endforeach; ?>
    </select>
  </label>
</form>

<p class="count"><strong><?= count($rows) ?></strong> open call(s)<?= count($rows) === 500 ? ' (showing first 500)' : '' ?></p>

<table>
  <thead>
    <tr>
      <th>Caller</th>
      <th>Staff</th>
      <th>Type</th>
      <th>When</th>
      <th>Waiting</th>
      <th></th>
    </tr>
  </thead>
  <tbody>
  <?php if (!$rows): ?>
    <tr><td colspan="6" class="empty">
      Nothing outstanding — every missed call in this period was returned.
    </td></tr>
  <?php endif; ?>

  <?php foreach ($rows as $r): ?>
    <?php
      // A withheld caller has no number at all. Say so rather than showing a blank
      // cell — these are the ones the office has to chase by other means.
      $number = $r['normalized_number'] ?: ($r['number'] ?: 'Private / withheld');
      // Prefer the saved contact name; the number then becomes the secondary line.
      $name   = $r['cached_name'] ?: null;
    ?>
    <tr>
      <td>
        <?php if ($name): ?>
          <strong><?= e($name) ?></strong><br>
          <span class="muted-text" style="font-size:12px"><?= e($number) ?></span>
        <?php else: ?>
          <strong><?= e($number) ?></strong>
        <?php endif; ?>
      </td>
      <td><?= e($r['staff_id']) ?></td>
      <td><?= type_badge($r['type'], false) ?></td>
      <td><?= e(fmt_time((int)$r['call_timestamp'])) ?></td>
      <td class="cell-bad"><?= e(fmt_elapsed((int)$r['call_timestamp'])) ?></td>
      <td>
        <?php if ($r['normalized_number']): ?>
          <a href="history.php?number=<?= urlencode($r['normalized_number']) ?>">History</a>
        <?php endif; ?>
      </td>
    </tr>
  <?php endforeach; ?>
  </tbody>
</table>

<?php render_footer(); ?>
