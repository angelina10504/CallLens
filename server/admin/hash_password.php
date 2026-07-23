<?php
/**
 * hash_password.php — ONE-TIME setup helper.
 *
 * DEPLOY TO: /usr/share/api2/admin/hash_password.php
 *
 * ############################################################################
 * # DELETE THIS FILE FROM THE SERVER ONCE YOUR HASH IS IN admin.php.         #
 * # It is reachable WITHOUT logging in, so while it exists anyone who finds  #
 * # the URL can generate a valid hash. Paired with any way to edit           #
 * # admin.php, that is a route straight to full access.                      #
 * ############################################################################
 *
 * It exists only because password_hash() is a PHP function: you cannot produce a
 * usable bcrypt hash from phpMyAdmin or by hand.
 *
 * The password you type is hashed in memory and echoed back only as a hash. It is
 * never written to disk, never logged, and never sent anywhere else.
 *
 * TO ADD A SECOND ADMIN
 *   1. Upload this file.
 *   2. Open it, enter the new username + password, press Generate.
 *   3. Add the printed line to admin.php ALONGSIDE the existing one — do not
 *      replace it, or you will lock out the first account.
 *   4. Delete this file from the server again.
 */

// This file deliberately does NOT include config.php — it needs no database, and
// config.php would set a JSON content type on what is an HTML page.
header('Content-Type: text/html; charset=utf-8');

$hash = '';
$username = '';
$error = '';

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $username = trim($_POST['username'] ?? '');
    $password = $_POST['password'] ?? '';

    if ($username === '') {
        $error = 'Enter a username.';
    } elseif (strlen($password) < 10) {
        // Length beats complexity rules, and this panel is reachable from the internet.
        $error = 'Password must be at least 10 characters.';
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
<form class="login-card" method="post" style="max-width:460px">
  <div class="brand">Generate admin hash</div>

  <?php if ($error !== ''): ?>
    <div class="error"><?= htmlspecialchars($error, ENT_QUOTES) ?></div>
  <?php endif; ?>

  <label>Username
    <input type="text" name="username"
           value="<?= htmlspecialchars($username, ENT_QUOTES) ?>"
           autocomplete="off" required autofocus>
  </label>

  <label>Password (10+ characters)
    <input type="password" name="password" autocomplete="new-password" required>
  </label>

  <button type="submit">Generate</button>

  <?php if ($hash !== ''): ?>
    <p style="font-size:13px;margin:16px 0 6px">
      Add this line to <strong>admin.php</strong>, inside the brackets:
    </p>
    <textarea readonly rows="4" onclick="this.select()"
      style="width:100%;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;
             font-size:12px;line-height:1.5;padding:10px;border-radius:7px;
             border:1px solid var(--line);background:var(--surface);color:var(--ink);
             resize:vertical"
    ><?= htmlspecialchars("    '" . $username . "' => '" . $hash . "',", ENT_QUOTES) ?></textarea>

    <div class="error" style="margin-top:12px">
      Keep any existing lines in admin.php — adding this one should not replace them.
      Then delete hash_password.php from the server.
    </div>
  <?php endif; ?>
</form>
</body>
</html>
