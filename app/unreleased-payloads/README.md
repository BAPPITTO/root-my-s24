# unreleased-payloads

Payloads that have been calibrated but **not yet verified on a real device** are staged here and are not included in the Release APK's `assets/`.

## Current contents

| File | Description | Status |
|---|---|---|
| `cve-2026-43499-dze2-xaa` | Standalone DZE2 payload for the US S926U1 (e2q / XAA), 104,128 B; see `docs/dze2-xaa-target-complete.md` (issue #10) for calibration | Pending real-device testing on S926U1 |

## Restoration steps (after successful real-device verification)

1. `git mv app/unreleased-payloads/<payload-file> app/src/main/assets/cve-2026-43499-dze2-xaa`
2. Uncomment the `S926U1DZE2(...)` entry in `RootViewModel.kt` (see the note above that entry),
   and set `tested` to `true` if appropriate;
3. (Optional) sync the entry in `server/payloads.json`;
4. Build a release version and verify that `assets/cve-2026-43499-dze2-xaa` exists in the APK.
