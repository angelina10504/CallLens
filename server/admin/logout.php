<?php
/**
 * logout.php — ends the admin session.
 *
 * DEPLOY TO: /usr/share/api2/admin/logout.php
 */

require_once __DIR__ . '/_auth.php';

admin_logout();

header('Location: login.php');
exit;
