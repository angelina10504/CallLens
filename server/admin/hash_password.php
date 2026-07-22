<?php
/**
 * hash_password.php — ONE-TIME setup helper.
 *
 * DEPLOY TO: /usr/share/api2/admin/hash_password.php
 *
 * ############################################################################
 * # DELETE THIS FILE FROM THE SERVER ONCE YOUR HASH IS IN admin.php.       #
 * # It is reachable without logging in, so while it exists anyone who finds  #
 * # the URL can generate a hash and — if they can also edit admin.php —    #
 * # give themselves access.                                                  #
 * ############################################################################
 *
 * It exists only because password_hash() is a PHP function: you cannot produce a
 * usable bcrypt hash from phpMyAdmin or by hand.
 *
 * The password you type here is hashed in memory and echoed back only as a hash.
 * It is never written to disk, never logged, and never sent anywhere.
 */

// This file deliberately does NOT include config.php — it needs no database, and
// config.php would set a JSON content type on an HTML page.
header('Content-Type: text/html; charset=utf-8');

$hash = '';
$username = '';

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $username = trim($_POST['username'] ?? '');
    $password = $_POST['password'] ?? '';

    if (strlen($password) < 10) {
        // Length beats complexity rules, and this panel is internet-reachable.
        $hash = 'ERROR: use at least 10 characters.';
    } else {
        // PASSWORD_DEFAULT is bcrypt today and tracks PHP's recommendation over time.
        $hash = password_hash($password, PASSWORD_DEFAULT);
    }
}
?>
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Generate admin hash — CallTrack</title>
<link rel="stylesheet" href="styles.css">
</head>
<body class="login-page">
<form class="login-card" method="post" style="width:420px">
  <div class="brand">Generate admin hash</div>

  <label>Username
    <input type="text" name="username" value="<?= htmlspecialchars($username, ENT_QUOTES) ?>" required autofocus>
  </label>

  <label>Password (10+ characters)
    <input type="password" name="password" required>
  </label>

  <button type="submit">Generate</button>

  <?php if ($hash !== ''): ?>
    <p style="font-size:13px;margin:14px 0 4px">
      Paste this line into <strong>admin.php</strong>:
    </p>
    <textarea readonly rows="4" style="width:100%;font-family:monospace;font-size:12px;
              padding:8px;border-radius:6px;border:1px solid #ccc"
    ><?= htmlspecialchars("    '" . $username . "' => '" . $hash . "',", ENT_QUOTES) ?></textarea>
    <p style="font-size:13px;color:#c62828;margin:10px 0 0">
      Then delete hash_password.php from the server.
    </p>
  <?php endif; ?>
</form>
</body>
</html>
