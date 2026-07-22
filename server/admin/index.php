<?php
/**
 * index.php — admin dashboard: one row per staff member.
 *
 * DEPLOY TO: /usr/share/api2/admin/index.php
 *
 * The column that matters is "Open" — unanswered inbound calls nobody has returned.
 * Everything else is context for it.
 */

require_once __DIR__ . '/_auth.php';
require_admin();
require_once __DIR__ . '/_layout.php';

[$fromMs, $toMs] = date_range_from_query();

$conn = getDbConnection();

/**
 * SUM(condition) works because MySQL evaluates a boolean to 1/0, so this counts
 * each category in a single pass instead of six separate queries.
 */
$stmt = $conn->prepare("
    SELECT staff_id,
           COUNT(*)                                                   AS total,
           SUM(type = 'INCOMING')                                     AS incoming,
           SUM(type = 'OUTGOING')                                     AS outgoing,
           SUM(type IN ('MISSED','REJECTED'))                         AS unanswered,
           SUM(type IN ('MISSED','REJECTED') AND returned = 1)        AS returned_count,
           SUM(type IN ('MISSED','REJECTED') AND returned = 0)        AS open_count,
           MAX(call_timestamp)                                        AS last_call
    FROM call_records
    WHERE call_timestamp BETWEEN ? AND ?
    GROUP BY staff_id
    ORDER BY open_count DESC, staff_id ASC
");
$stmt->bind_param("ii", $fromMs, $toMs);
$stmt->execute();
$rows = $stmt->get_result()->fetch_all(MYSQLI_ASSOC);
$stmt->close();
$conn->close();

// Totals across all staff, for the summary tiles.
$totOpen = $totUnanswered = $totReturned = $totCalls = 0;
foreach ($rows as $r) {
    $totOpen       += (int)$r['open_count'];
    $totUnanswered += (int)$r['unanswered'];
    $totReturned   += (int)$r['returned_count'];
    $totCalls      += (int)$r['total'];
}
$rate = $totUnanswered > 0 ? round($totReturned / $totUnanswered * 100) : 100;

render_header('Dashboard', 'index.php');
?>

<section class="tiles">
  <div class="tile <?= $totOpen > 0 ? 'tile-bad' : 'tile-good' ?>">
    <div class="tile-value"><?= $totOpen ?></div>
    <div class="tile-label">Not returned</div>
  </div>
  <div class="tile">
    <div class="tile-value"><?= $totUnanswered ?></div>
    <div class="tile-label">Unanswered</div>
  </div>
  <div class="tile">
    <div class="tile-value"><?= $rate ?>%</div>
    <div class="tile-label">Return rate</div>
  </div>
  <div class="tile">
    <div class="tile-value"><?= $totCalls ?></div>
    <div class="tile-label">Total calls</div>
  </div>
</section>

<table>
  <thead>
    <tr>
      <th>Staff</th>
      <th class="num">Incoming</th>
      <th class="num">Outgoing</th>
      <th class="num">Unanswered</th>
      <th class="num">Returned</th>
      <th class="num">Open</th>
      <th>Last call</th>
    </tr>
  </thead>
  <tbody>
  <?php if (!$rows): ?>
    <tr><td colspan="7" class="empty">No calls recorded in this period.</td></tr>
  <?php endif; ?>

  <?php foreach ($rows as $r): ?>
    <tr>
      <td><strong><?= e($r['staff_id']) ?></strong></td>
      <td class="num"><?= (int)$r['incoming'] ?></td>
      <td class="num"><?= (int)$r['outgoing'] ?></td>
      <td class="num"><?= (int)$r['unanswered'] ?></td>
      <td class="num"><?= (int)$r['returned_count'] ?></td>
      <td class="num <?= (int)$r['open_count'] > 0 ? 'cell-bad' : '' ?>">
        <?= (int)$r['open_count'] ?>
      </td>
      <td><?= $r['last_call'] ? e(fmt_time((int)$r['last_call'])) : '—' ?></td>
    </tr>
  <?php endforeach; ?>
  </tbody>
</table>

<?php render_footer(); ?>
