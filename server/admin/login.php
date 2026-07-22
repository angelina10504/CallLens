<?php
/**
 * login.php — admin sign-in.
 *
 * DEPLOY TO: /usr/share/api2/admin/login.php
 */

require_once __DIR__ . '/_auth.php';

admin_session_start();

if (is_admin_logged_in()) {
    header('Location: index.php');
    exit;
}

$error = '';

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $username = trim($_POST['username'] ?? '');
    $password = $_POST['password'] ?? '';

    if ($username === '' || $password === '') {
        $error = 'Enter a username and password.';
    } elseif (admin_login($username, $password)) {
        header('Location: index.php');
        exit;
    } else {
        // Deliberately vague: saying "no such user" would let anyone enumerate
        // valid admin usernames by trying them one at a time.
        $error = 'Incorrect username or password.';

        // Small delay blunts rapid-fire password guessing.
        sleep(1);
    }
}
?>
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sign in — CallTrack Admin</title>
<link rel="stylesheet" href="styles.css">
</head>
<body class="login-page">
<form class="login-card" method="post">
  <div class="brand">CallTrack <span>admin</span></div>

  <?php if ($error !== ''): ?>
    <div class="error"><?= e($error) ?></div>
  <?php endif; ?>

  <?php if (!admin_accounts()): ?>
    <div class="error">
      No admin accounts exist yet. Run hash_password.php, add the hash to
      admin.php, then delete hash_password.php.
    </div>
  <?php endif; ?>

  <label>Username
    <input type="text" name="username" autocomplete="username" autofocus required>
  </label>

  <label>Password
    <input type="password" name="password" autocomplete="current-password" required>
  </label>

  <button type="submit">Sign in</button>
</form>
</body>
</html>
