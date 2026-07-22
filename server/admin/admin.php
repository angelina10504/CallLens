<?php
/**
 * admin.php — admin accounts.
 *
 * DEPLOY TO: /usr/share/api2/admin/admin.php
 *
 * WHY A FILE AND NOT A TABLE
 * --------------------------
 * The MySQL account available here can INSERT/DELETE but not CREATE TABLE, so there
 * is nowhere to put a calltrack_admins table. For a handful of admins a file is
 * perfectly adequate — and arguably safer, since these credentials then live nowhere
 * near the call data.
 *
 * SETUP — do this before the panel will let anyone in
 * ---------------------------------------------------
 *   1. Open hash_password.php in a browser, type your chosen password, copy the hash.
 *   2. Add it to the array below as 'username' => 'the-hash'.
 *   3. DELETE hash_password.php from the server.
 *
 * The array is deliberately empty: there is no default account and no default
 * password, so this panel cannot be logged into until you deliberately add one.
 * Every login attempt fails until then, which is the correct state for an
 * internet-reachable page.
 *
 * NEVER put a plaintext password in this file — only the hash that
 * hash_password.php gives you. That is what makes the file safe to keep on disk and
 * in git.
 *
 * The .php extension matters: the web server executes this file rather than serving
 * it, so the hashes are never readable over HTTP. Do not rename it to .txt or .inc.
 */

return [
    // 'admin' => '$2y$12$....................................................',
];
