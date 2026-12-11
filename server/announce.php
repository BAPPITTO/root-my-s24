<?php
/**
 * RootMyS24 announcements (announcer) — public endpoint, no token required
 *
 * Data source: announcements.json in this directory (edited manually, or later through admin.php).
 * The App renders fetched announcements as cards and allows only two actions:
 *   - link   : must be an http/https URL, opened by the client's system browser
 *   - action : an in-app action from the allowlist (check_update / open_settings / copy_text / dismiss)
 *
 * The server cannot dispatch arbitrary Intents/commands. If announcements could be injected,
 * that would provide an attacker with a foothold, so this endpoint only outputs data; the client
 * allowlist remains the sole authority for interpreting it.
 *
 * Field reference (each item in items):
 *   id        required, stable and unique (the client tracks "read/dismissed" IDs; changing one shows it again)
 *   level     info | warn | critical | update (determines card color)
 *   title     required, title
 *   body      body text (plain text; supports \n line breaks)
 *   link      optional, http/https URL
 *   linkText  optional, link button label
 *   action    optional, allowlisted action name
 *   actionText optional, action button label
 *   from      optional, YYYY-MM-DD; not shown before this date
 *   until     optional, YYYY-MM-DD; not shown after this date (blank = no expiry)
 */
declare(strict_types=1);

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

$file = __DIR__ . '/announcements.json';
if (!is_file($file)) {
    // A missing announcements file is not an error: return an empty list for the client to hide.
    echo json_encode(['ok' => true, 'items' => []], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}

$data = json_decode((string)file_get_contents($file), true);
if (!is_array($data)) {
    http_response_code(500);
    echo json_encode(['ok' => false, 'error' => 'bad_announcements']);
    exit;
}

$raw = $data['items'] ?? $data;          // Accept either a direct array or {"items": [...]}.
if (!is_array($raw)) {
    $raw = [];
}

$today = date('Y-m-d');
$items = [];
foreach ($raw as $item) {
    if (!is_array($item)) {
        continue;
    }
    $id = trim((string)($item['id'] ?? ''));
    $title = trim((string)($item['title'] ?? ''));
    if ($id === '' || $title === '') {
        continue;                          // Ignore entries without an ID or title; do not send incomplete items.
    }

    // Active date range: on or after from, and on or before until.
    $from = trim((string)($item['from'] ?? ''));
    $until = trim((string)($item['until'] ?? ''));
    if ($from !== '' && $today < $from) {
        continue;
    }
    if ($until !== '' && $today > $until) {
        continue;
    }

    $items[] = [
        'id' => $id,
        'level' => (string)($item['level'] ?? 'info'),
        'title' => $title,
        'body' => (string)($item['body'] ?? ''),
        'link' => (string)($item['link'] ?? ''),
        'linkText' => (string)($item['linkText'] ?? ''),
        'action' => (string)($item['action'] ?? ''),
        'actionText' => (string)($item['actionText'] ?? ''),
    ];
}

// Array order is display order; entries earlier in the data file take priority.
echo json_encode(
    ['ok' => true, 'count' => count($items), 'items' => $items],
    JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES
);
