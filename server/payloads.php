<?php
/**
 * RootMyS24 payload status API (in the same rms24_api/ directory as the forum)
 *
 * Used by the App's device selection page to provide two things:
 *
 *   1. **"Verified" status is no longer fixed in the APK.** Edit `payloads.json` once and all installed Apps immediately see the new result.
 *   2. **Provide the KSU driver versions available for this firmware.** Kernel vermagic must match;
 *      only the server knows which firmware each version was built for. The App lists them for selection.
 *
 * Data comes from two sources:
 *   - `payloads.json`: manually maintained results (tested / note / KSU list / corresponding build IDs)
 *   - `run_logs`: aggregate success/failure counts and most recent success time from real run logs (configurable window)
 *
 * **Return configuration as usual if the database is unavailable** (without statistics); a database outage should not leave the device page empty.
 * For entries absent from payloads.json, the App uses its bundled value (tested=null means "no server verdict").
 */
declare(strict_types=1);

header('Content-Type: application/json; charset=utf-8');

$file = __DIR__ . '/payloads.json';
if (!is_file($file)) {
    http_response_code(503);
    echo json_encode(['ok' => false, 'error' => 'no_config']);
    exit;
}
$doc = json_decode((string)file_get_contents($file), true);
if (!is_array($doc)) {
    http_response_code(500);
    echo json_encode(['ok' => false, 'error' => 'bad_config']);
    exit;
}

$entries = (array)($doc['entries'] ?? []);
$windowDays = max(1, min(365, (int)($doc['window_days'] ?? 60)));

/** Aggregate real run results for an entry's build ID; return empty statistics if the database is unavailable. */
$stats = [];
try {
    require_once __DIR__ . '/forum_db.php';
    $pdo = rms24_db();
    foreach ($entries as $key => $entry) {
        $ok = 0;
        $fail = 0;
        $lastOk = '';
        foreach ((array)($entry['builds'] ?? []) as $pattern) {
            $pattern = trim((string)$pattern);
            if ($pattern === '') {
                continue;
            }
            $suffix = str_replace('*', '', $pattern);
            $where = str_contains($pattern, '*') ? 'build_tag LIKE ?' : 'build_tag = ?';
            $arg = str_contains($pattern, '*') ? '%' . $suffix : $pattern;
            // Match the admin dashboard: **only runs that reached the exploit (tried=1) count as failures**.
            // Runs that never started (Shizuku not ready, push failure, etc.) are not exploit failures;
            // including them would make the success rate meaningless (DZH3: only 89 of 151 succeeded=0 runs had tried=1).
            $st = $pdo->prepare(
                'SELECT SUM(CASE WHEN succeeded = 1 THEN 1 ELSE 0 END) AS ok,
                        SUM(CASE WHEN succeeded = 0 AND tried = 1 THEN 1 ELSE 0 END) AS fail,
                        MAX(CASE WHEN succeeded = 1 THEN received_at END) AS last_ok
                 FROM run_logs
                 WHERE received_at > NOW() - INTERVAL ' . $windowDays . ' DAY AND ' . $where
            );
            $st->execute([$arg]);
            $row = $st->fetch() ?: [];
            $ok += (int)($row['ok'] ?? 0);
            $fail += (int)($row['fail'] ?? 0);
            $when = (string)($row['last_ok'] ?? '');
            if ($when !== '' && $when > $lastOk) {
                $lastOk = $when;
            }
        }
        $stats[(string)$key] = ['ok' => $ok, 'fail' => $fail, 'lastOk' => substr($lastOk, 0, 10)];
    }
} catch (Throwable $e) {
    // No database or table: return configuration only; the App will simply omit the statistics row.
    $stats = [];
}

$out = ['ok' => true, 'updated' => (string)($doc['updated'] ?? date('c')), 'windowDays' => $windowDays, 'entries' => []];
foreach ($entries as $key => $entry) {
    $key = (string)$key;
    if ($key === '' || !is_array($entry)) {
        continue;
    }
    $item = [];
    if (array_key_exists('tested', $entry)) {
        $item['tested'] = (bool)$entry['tested'];
    }
    $note = trim((string)($entry['note'] ?? ''));
    if ($note !== '') {
        $item['note'] = $note;
    }
    $ksu = [];
    foreach ((array)($entry['ksu'] ?? []) as $option) {
        if (!is_array($option)) {
            continue;
        }
        $asset = trim((string)($option['asset'] ?? ''));
        // Validate the asset-name format; the App checks it again, but reject obvious mismatches here.
        if (!preg_match('/^ksud-[A-Za-z0-9._-]{1,60}$/', $asset)) {
            continue;
        }
        $item = [
            'asset' => $asset,
            'label' => trim((string)($option['label'] ?? '')) ?: $asset,
            'state' => trim((string)($option['state'] ?? '')) ?: 'candidate',
        ];
        // The App uses the version number for version selection; supported devices determine whether it appears as an option.
        $version = trim((string)($option['version'] ?? ''));
        if ($version !== '') {
            $item['version'] = $version;
        }
        $devices = [];
        foreach ((array)($option['devices'] ?? []) as $dev) {
            $dev = trim((string)$dev);
            if ($dev !== '') {
                $devices[] = $dev;
            }
        }
        if ($devices) {
            $item['devices'] = $devices;
        }
        $ksu[] = $item;
    }
    if ($ksu) {
        $item['ksu'] = $ksu;
    }
    $stat = $stats[$key] ?? ['ok' => 0, 'fail' => 0, 'lastOk' => ''];
    $item['ok'] = (int)$stat['ok'];
    $item['fail'] = (int)$stat['fail'];
    $item['lastOk'] = (string)$stat['lastOk'];
    $out['entries'][$key] = $item;
}

$json = json_encode($out, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
$etag = '"' . substr(hash('sha256', $json), 0, 16) . '"';
header('Cache-Control: public, max-age=300');
header('ETag: ' . $etag);
if (($_SERVER['HTTP_IF_NONE_MATCH'] ?? '') === $etag) {
    http_response_code(304);
    exit;
}
echo $json;
