<?php
/**
 * _auth.php — session handling shared by every admin page.
 *
 * DEPLOY TO: /usr/share/api2/admin/_auth.php
 *
 * Include this at the very top of every page that must be protected:
 *     require_once __DIR__ . '/_auth.php';
 *     require_admin();
 *
 * The leading underscore is a naming hint that this is an include, not a page.
 */

require_once __DIR__ . '/../config.php';   // getDbConnection(), sanitizeInput()

/**
 * Undo config.php's JSON content type.
 *
 * config.php serves the api2 folder, where every other file is a JSON API, so it sets
 * `Content-Type: application/json` globally. These admin pages are HTML. The server
 * also sends `X-Content-Type-Options: nosniff`, which tells the browser NOT to guess —
 * so without this line the browser displays the page as raw text instead of rendering
 * it. Must run before any output is sent.
 */
header('Content-Type: text/html; charset=utf-8');

/**
 * Starts the session with hardened cookie flags.
 *
 * httponly  — JavaScript cannot read the cookie, which blunts XSS session theft
 * secure    — cookie is only ever sent over HTTPS (the site is https-only)
 * samesite  — blocks the cookie on cross-site requests, i.e. basic CSRF defence
 */
function admin_session_start(): void
{
    if (session_status() === PHP_SESSION_ACTIVE) {
        return;
    }

    session_set_cookie_params([
        'httponly' => true,
        'secure'   => true,
        'samesite' => 'Lax',
        'path'     => '/',
    ]);
    session_start();
}

/** True when someone is logged in. */
function is_admin_logged_in(): bool
{
    admin_session_start();
    return !empty($_SESSION['admin_username']);
}

/**
 * Gate for protected pages. Redirects to the login form and stops execution.
 *
 * `exit` after header() is essential — without it PHP carries on and renders the
 * page body, so the data would still be sent to an unauthenticated client.
 */
function require_admin(): void
{
    if (!is_admin_logged_in()) {
        header('Location: login.php');
        exit;
    }
}

/**
 * Loads the username => password-hash map from admin.php.
 *
 * Returns an empty list if the file is missing, rather than letting `require` raise a
 * fatal error and hand the browser a bare HTTP 500 with no explanation. A missing
 * accounts file means "nobody can log in", which is exactly what an empty list does —
 * and the login page can then say so plainly.
 */
function admin_accounts(): array
{
    $path = __DIR__ . '/admin.php';

    if (!is_readable($path)) {
        return [];
    }

    // `require` on a file that returns an array is the standard PHP config-file idiom.
    $accounts = require $path;
    return is_array($accounts) ? $accounts : [];
}

/**
 * Verifies a username/password against admin.php.
 *
 * password_verify() does a constant-time comparison against the stored bcrypt hash,
 * so it leaks no timing information about how much of the password was correct.
 * Plain `==` on a hash would.
 */
function admin_login(string $username, string $password): bool
{
    $accounts = admin_accounts();
    $hash     = $accounts[$username] ?? null;

    if ($hash === null || !password_verify($password, $hash)) {
        return false;
    }

    admin_session_start();

    // Defeats session fixation: any session id an attacker managed to plant before
    // login is discarded and replaced the moment privileges are granted.
    session_regenerate_id(true);

    $_SESSION['admin_username'] = $username;

    return true;
}

function admin_logout(): void
{
    admin_session_start();
    $_SESSION = [];
    session_destroy();
}

/**
 * Escapes a value for safe output in HTML.
 *
 * EVERY piece of data echoed into a page goes through this. The rows here contain
 * phone numbers and staff ids that originate from a handset — treat all of it as
 * untrusted, or a crafted value becomes stored XSS in the admin's browser.
 */
function e(?string $value): string
{
    return htmlspecialchars($value ?? '', ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

/** call_timestamp is epoch MILLIseconds; PHP's date() wants seconds. */
function fmt_time(int $millis): string
{
    return date('d M Y, H:i', (int)($millis / 1000));
}

/** "3 hr ago" for how long a missed call has gone unreturned. */
function fmt_elapsed(int $millis): string
{
    $mins = (int)((time() * 1000 - $millis) / 60000);
    if ($mins < 1)    return 'just now';
    if ($mins < 60)   return $mins . ' min ago';
    if ($mins < 1440) return intdiv($mins, 60) . ' hr ago';
    return intdiv($mins, 1440) . ' d ago';
}

function fmt_duration(int $seconds): string
{
    if ($seconds <= 0)  return '—';
    if ($seconds < 60)  return $seconds . 's';
    return intdiv($seconds, 60) . 'm ' . ($seconds % 60) . 's';
}

/**
 * Reads the ?from= / ?to= date filter, defaulting to the last 7 days.
 * Returns [fromMillis, toMillis, fromDateString, toDateString].
 */
function date_range_from_query(): array
{
    $from = $_GET['from'] ?? date('Y-m-d', strtotime('-7 days'));
    $to   = $_GET['to']   ?? date('Y-m-d');

    // Rebuild from a parsed timestamp so only a real date can reach the query.
    $fromTs = strtotime($from . ' 00:00:00') ?: strtotime('-7 days');
    $toTs   = strtotime($to   . ' 23:59:59') ?: time();

    return [$fromTs * 1000, $toTs * 1000, date('Y-m-d', $fromTs), date('Y-m-d', $toTs)];
}
