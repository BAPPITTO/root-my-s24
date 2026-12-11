<?php
/**
 * RootMyS24 forum — token gate (the only endpoint the client needs to call)
 *
 * ## Why the secret lives here instead of in the App
 *
 * The App is open source. **If a token (or any offline-verifiable equivalent) is in the APK,
 * it is public** — it can be recovered by reverse engineering, static scanning, or traffic capture,
 * and a leak can only be fixed by shipping a new version.
 * Therefore:
 *
 *   Client: show an input field → submit the passphrase here for validation → receive a short-lived ticket → use it to open the forum
 *   Server: store only an HMAC of the passphrase (not plaintext); issue a ticket after validation; changing the passphrase does not require an App release
 *
 * The client performs no offline validation (that would put a crackable verifier in the APK).
 * Tickets are HMAC-signed and expire; the forum page verifies them independently, so the client
 * cannot forge them.
 *
 * ## Deployment
 *
 * 1. Generate forum_secret.php (see the command in the comment at the end of this file) and set token_hash and hmac_key.
 * 2. Put this file and forum.php in rms24_api/.
 * 3. Enter the passphrase in the App under About → Forum.
 *
 * ## API
 *
 *   POST /rms24_api/forum_gate.php
 *     token   passphrase (required)
 *     install installation ID (optional, for rate limiting and auditing)
 *   Success → {"ok":true,"url":"https://…/forum.php?t=<ticket>","expires":<Unix timestamp in seconds>}
 *   Failure → {"ok":false,"error":"bad_token" | "rate_limited" | "no_secret"}
 */
declare(strict_types=1);

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

$secretFile = __DIR__ . '/forum_secret.php';
if (!is_file($secretFile)) {
    http_response_code(503);
    echo json_encode(['ok' => false, 'error' => 'no_secret']);
    exit;
}
$secret = require $secretFile;
$tokenHash = (string)($secret['token_hash'] ?? '');
$hmacKey = (string)($secret['hmac_key'] ?? '');
if ($tokenHash === '' || $hmacKey === '') {
    http_response_code(503);
    echo json_encode(['ok' => false, 'error' => 'no_secret']);
    exit;
}

$ticketTtl = (int)($secret['ticket_ttl'] ?? 1800);   // Ticket lifetime in seconds; defaults to 30 minutes.

/** Rate limit: at most 20 attempts per source and installation ID every 10 minutes (to deter online guessing). */
function forum_rate_limited(string $key): bool {
    $dir = sys_get_temp_dir() . '/rms24_forum_rl';
    if (!is_dir($dir)) {
        @mkdir($dir, 0700, true);
    }
    $file = $dir . '/' . hash('sha256', $key) . '.txt';
    $now = time();
    $window = 600;
    $limit = 20;
    $hits = [];
    if (is_file($file)) {
        $hits = array_filter(
            array_map('intval', explode(',', (string)file_get_contents($file))),
            static fn(int $t): bool => $t > $now - $window
        );
    }
    if (count($hits) >= $limit) {
        return true;
    }
    $hits[] = $now;
    @file_put_contents($file, implode(',', $hits), LOCK_EX);
    return false;
}

/** Ticket = base64(payload) . '.' . HMAC(payload). */
function forum_ticket(string $key, int $ttl, string $install): array {
    $expires = time() + $ttl;
    $payload = json_encode(['exp' => $expires, 'i' => substr(hash('sha256', $install), 0, 12)]);
    $sig = hash_hmac('sha256', $payload, $key);
    return [rtrim(strtr(base64_encode($payload), '+/', '-_'), '=') . '.' . $sig, $expires];
}

$token = trim((string)($_POST['token'] ?? ''));
$install = trim((string)($_POST['install'] ?? ''));
if ($token === '') {
    echo json_encode(['ok' => false, 'error' => 'bad_token']);
    exit;
}

$ip = (string)($_SERVER['REMOTE_ADDR'] ?? '');
if (forum_rate_limited($ip . '|' . $install)) {
    http_response_code(429);
    echo json_encode(['ok' => false, 'error' => 'rate_limited']);
    exit;
}

// Constant-time comparison avoids timing side channels (rate limiting is the main defense against online guessing).
if (!hash_equals($tokenHash, hash_hmac('sha256', $token, $hmacKey))) {
    echo json_encode(['ok' => false, 'error' => 'bad_token']);
    exit;
}

[$ticket, $expires] = forum_ticket($hmacKey, $ticketTtl, $install);
$scheme = (!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off') ? 'https' : 'http';
$host = $_SERVER['HTTP_HOST'] ?? 'blog.nanoturtle.cn';

echo json_encode([
    'ok' => true,
    'url' => $scheme . '://' . $host . '/rms24_api/forum.php?t=' . rawurlencode($ticket),
    'expires' => $expires,
], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);

/*
 * Generate forum_secret.php (run once on the server, replacing the passphrase with your own):
 *
 *   php -r '$t="your passphrase"; $k=bin2hex(random_bytes(32));
 *     file_put_contents("forum_secret.php", "<?php\nreturn [\n  \"token_hash\" => \"".hash_hmac("sha256",$t,$k)."\",\n  \"hmac_key\" => \"$k\",\n  \"ticket_ttl\" => 1800,\n];\n");
 *     echo "ok\n";'
 */
