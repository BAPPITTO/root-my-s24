# v3.6.4-beta.1 (Pre-release)

This is a **pre-release of v3.6.4** for users willing to help test; it is not a stable release.

## 0x00 Two items to verify

1. **Issue #35: Does "Disable KSU modules" work on the 98260 path?**
   Use the eSIM module that causes a panic (or a self-made test module whose service.sh writes a file):
   - Enable "Disable KSU modules" → run once with 98260 + 3.2.5
   - The log should contain `module disabled: /data/adb/modules/<id>`
   - The module's service.sh **should not** run
   - After testing, manually re-enable the module in the KSU manager (the disable marker persists)

2. **DZJ3 target (PR #44 / issue #40)**
   Mainland China SM-S9280 `S9280ZCS6DZJ3` (6.1.145):
   - The model page should show the DZJ3 entry (`tested=false`; enable "Show untested payloads" in settings)
   - Run once and post the run-log ID in issue #40
   - If successful, `tested` will be changed to `true`

## 0x01 Changes in this release

- **98260 per-target payload support**: `samtimer/targets/<TAG>/libtimer` takes precedence over the shared payload (AIDL `setTargetTag`)
- **First per-target target: S9280ZCS6DZJ3** (calibrated by community member Reallyliked21; manual staging verified on a real device, pending in-app verification)
- **#35 fix**: disabling KSU modules now writes a persistent `disable` marker to the module directory (no longer moves/restores it); logs distinguish driver versions (3.3.0 is no longer incorrectly described as ephemeral)
- EZJ1 verified on a real device: `S928BXXS6EZJ1` works with 98260 + 3.2.5 (added to the model table)
- Added the 98260 per-target adaptation process to CONTRIBUTING; issue templates now request the log ID

## 0x02 Notes

- `versionName` includes `-beta.<versionCode>`; stable releases continue to use the plain version number
- 98260 remains limited to one run per boot; the 3.3.0 driver is unstable on 6.1.162, so do not use it
- If you encounter a problem, include the run-log ID (Run Logs page → "Copy ID")

NanoTurtle, 2026/11/14
