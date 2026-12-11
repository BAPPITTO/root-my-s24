# v3.4.0 Release Notes (2026-09-27)

- **Version**: `versionName=3.4.0` / `versionCode=154` (`versionCode` = commit count on `origin/main`; `versionName` = tag)
- **Channel**: `stable` (no `-beta` suffix for `-Prms24Channel=stable`)
- **Artifact**: `RootMyS24-v3.4.0-build154.apk` (24,929,332 bytes)
- **sha256**: `8ae77d7b1af808b0b89b536ae73de03ae345c43d98d5f2206c253c15fc806742`
- **Backup tag**: `v3.4.0`

## New features

- **Announcements (announcer)**: persistently displayed on the home page; tap a card to view its full details; close individual items with the X in the upper-right;
  restore everything at once using "Restore all" on the details page. Content is delivered by the server through `announcements.json`,
  so copy changes and enabling/disabling announcements **do not require a release**. The dismissed list is stored locally, so "dismissing everything does not remove the entry point."
- **Discussion forum entry** (About → Community): web-based discussion forum. The **server** validates the passphrase (stores only HMAC,
  rate-limits by IP + installation ID, and issues short-lived signed tickets); the client contains no secrets, and the passphrase can be rotated on the server at any time.
  Server: `forum_gate.php` (ticket exchange) + `forum.php` (self-validates signatures; currently a stub that can be replaced with a forum engine).

## Fixes

| Issue | Fix |
|---|---|
| Tapping update download once did nothing; tapping again also did nothing | Use a unique target filename (fixed names could collide with `ERROR_FILE_ALREADY_EXISTS`); report queueing failures accurately |
| No installation prompt after download completed | Completion broadcasts were previously tied to the settings page lifecycle; now persist download ID/sha256 and check the actual status to finish |
| Download was not verified | Verify the manifest `sha256` before installation and reject mismatches |
| Update checks always failed | `rememberCoroutineScope` uses the main-thread dispatcher and blocking OkHttp caused `NetworkOnMainThreadException`; changed to `withContext(IO)` |
| App remained stuck at `[2/5]` after one successful root | Payloads in `/data/local/tmp` became root-owned, preventing shell from overwriting or deleting them; now use a separate staging directory for each run and recover automatically |
| Shizuku was disrupted during a run | Hold a partial wakelock during runtime (the display can still turn off, but the device does not enter Doze) and wake the screen immediately after the race-sensitive stage; if Shizuku disconnects, automatically continue over the already-connected Wireless debugging channel |
| Logs accumulated on the home page | Moved the log area off the home page; automatically open the log page when a run starts |

## Server status

- `update.php` → `3.4.0 / 154`; `size`/`sha256` match the artifact (the client verifies them)
- `announce.php` → returns the announcement list (add, edit, delete, reorder, and set active periods in `admin.php → Announcement Management`)
- `forum_gate.php` / `forum.php` → deployed; generate a passphrase hash in `forum_secret.php` to enable it

## Verification

- Build: `./gradlew :app:assembleRelease -Prms24Channel=stable` → `versionCode=154, versionName=3.4.0`
- Server APK: `content-length: 24929332`; `sha256` matches the local artifact character for character
- Real device: after installation, `versionName=3.4.0 / versionCode=154`; app launches normally; announcements remain visible on the home page,
  tapping a card opens details, the X dismisses it, and all can be restored from the details page (reproduced and fixed the blank page issue with `fetched=4 dismissed=4`)
- Admin: `php -l admin.php` reports no syntax errors; authenticated rendering returns HTTP 200 with no PHP errors; unauthenticated access still returns 401;
  tested the announcement write path with a no-op round trip (302 + file rewritten + endpoint remains functional)
