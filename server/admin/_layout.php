<?php
/**
 * _layout.php — shared page chrome (header, nav, date filter, footer).
 *
 * DEPLOY TO: /usr/share/api2/admin/_layout.php
 *
 * Usage:
 *     render_header('Open calls', 'open_calls.php');
 *     ... page body ...
 *     render_footer();
 */

function render_header(string $title, string $activePage, bool $showDateFilter = true): void
{
    [, , $fromDate, $toDate] = date_range_from_query();
    $user = $_SESSION['admin_username'] ?? '';
    ?>
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title><?= e($title) ?> — CallTrack Admin</title>
<link rel="stylesheet" href="styles.css">
</head>
<body>
<header class="topbar">
  <div class="brand">CallTrack <span>admin</span></div>
  <nav>
    <a href="index.php"      class="<?= $activePage === 'index.php'      ? 'active' : '' ?>">Dashboard</a>
    <a href="open_calls.php" class="<?= $activePage === 'open_calls.php' ? 'active' : '' ?>">Open calls</a>
  </nav>
  <div class="user"><?= e($user) ?> · <a href="logout.php">Log out</a></div>
</header>

<main>
  <h1><?= e($title) ?></h1>

<?php if ($showDateFilter): ?>
  <form class="filters" method="get">
    <label>From <input type="date" name="from" value="<?= e($fromDate) ?>"></label>
    <label>To <input type="date" name="to" value="<?= e($toDate) ?>"></label>
    <?php if (isset($_GET['number'])): ?>
      <input type="hidden" name="number" value="<?= e($_GET['number']) ?>">
    <?php endif; ?>
    <button type="submit">Apply</button>
  </form>
<?php endif; ?>
<?php
}

function render_footer(): void
{
    ?>
</main>
<footer class="foot">
  Call data is captured on staff handsets and synced to this server.
  Times shown in server local time.
</footer>
</body>
</html>
<?php
}

/** Renders a call type as a coloured pill. */
function type_badge(string $type, bool $returned): string
{
    $isOpen = in_array($type, ['MISSED', 'REJECTED'], true) && !$returned;
    $class  = $isOpen ? 'bad' : (in_array($type, ['MISSED', 'REJECTED'], true) ? 'good' : 'muted');
    return '<span class="pill ' . $class . '">' . e($type) . '</span>';
}
