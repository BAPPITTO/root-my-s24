# v3.6.3

This release focuses on closing the feedback loop and finishing the 98260 path.

## 0x00 Run logs: local archives + log IDs

Previously, logs existed only in memory and disappeared when the app was killed or the device rebooted. Users also had nothing they could cite when reporting an issue (the server link was visible only to us).

Now, after each run:
- The run log is written to the device at `filesDir/runlogs/<timestamp>_<id>.log`; the most recent 30 are retained
- A short ID is assigned (at the time, the first 8 characters of RUN-ID, e.g. `3fa9c1d2`; **the ID format has changed** in v3.6.4+: it now uses the last 8 millisecond digits to ensure a unique ID for each run)
- The log includes an additional line: `◆ Local log ID: xxxxxxxx`

The Run Logs page now includes:
- A **"Copy ID"** button
- A **"Local log history (N)"** card: expand it to see the 10 most recent logs (ID / time / result), open a full log, or copy its ID

For future feedback, users can simply include the ID; there is no need to request a server link.

## 0x01 "Disable KSU modules" now works on the 98260 path

Issue #35: The setting had been implemented only on the GhostLock (43499) path and was not read by the 98260 path, so it had no effect there.

The new implementation:
- Adds `setDisableModules(boolean)` to AIDL; UserService writes a marker file
- **Before** `ksud late-load`, the action script (in the UMH root context) renames `/data/adb/modules` and `modules_update` to `*.rms24bak`, then restores them after late-load
- No files are lost; modules are simply not loaded for this session

## 0x02 Final confirmation of the 3.2.5 path

Verified on a real device (SM-S9280 EZIF):
- 3.2.5 + ephemeral: root works normally
- Soft reboot no longer causes a hard reboot
- Vector / Zygisk load normally after a soft reboot

3.3.0 remains experimental: stock modules can occasionally cause a system_server crash loop on 6.1.162 → RescueParty → full-device reboot; it is not recommended for the 98260 engine.

## 0x03 Other

- Reorganized README (engine-first layout, latest-version section, BakaSU moved lower, driver notes corrected)
- New banner (Swiss 21:9, 2100×900)
- GitHub issue templates: bug reports now require a log ID, and success-report fields match the model table
- EZJ1 (`S9280ZHS6EZJ1` / `S928BXXS6EZJ1`) shares kernel build `34343818` with EZIF and works with 98260 + 3.2.5

NanoTurtle, 2026/11/10
