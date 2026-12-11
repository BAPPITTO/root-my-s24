## Release focus: Korean Z Flip6 (SM-F741N) support + promotion of multi-model / experimental features

Cumulative updates after v3.5.0 are released as **v3.5.1 stable**: official support is added for the Korean Galaxy Z Flip 6 (SM-F741N)
(verified on a real device in beta.191), and features previously available in beta/alpha builds—including W23, DZI1, experimental BakaSU kernel mode, and the DirtyFrag engine—are included in the stable package.

> **Not included**: The independent DZE2 payload for the US S24+ (SM-S926U1 / XAA) has been calibrated (issue #10),
> but there is no real-device test feedback yet, so it is **not included in v3.5.1** (it will be added after testing).

---

## 1. New device models / firmware

- **Korean SM-F741N Galaxy Z Flip 6 (b6q / F741NKSS4DZE1, kernel 6.1.145-android14-11-33418572)**
  - Independently calibrated payload `cve-2026-43499-F741NKSS4DZE1`;
  - Dedicated KernelSU 3.3.0 (32601) driver `ksud-f741n-32601` (vermagic matches byte-for-byte; no 3.2.5 fallback for this model);
  - Verified on a real device by a Korean user in beta.191 (issue #16); marked as tested starting with this release.
- **Mainland China SM-S9210 DZI1 (One UI 8.5)**: added a dedicated payload and entry.
- **SM-W9023N (W23, Fold4 / cape / 5.10.236)**: calibration completed and payload integrated (experimental).
- **DirtyFrag engine (alpha, disabled by default)**: KMI identification and engine-routing framework, native engine implementation,
  ESP loopback self-test; an experimental entry point is available in settings.

## 2. BakaSU experimental kernel mode (new)

- Added a **BakaSU kernel (experimental)** toggle to the settings card (off by default): the root flow uses the Samsung-adapted
  BakaSU LKM (adapted for KDP / RKP / DEFEX) and automatically installs the BakaSU manager.
- Only **SM-S9280 / DZH3** has been verified on a real device (the manager shows "Working / LKM / Jailbreak mode");
  this is temporary per-boot root, does not flash boot, and does not affect Knox.
- See `docs/bakasu-kernel-mode.md`; build/scripts repository:
  <https://github.com/NanoTurtle1145/BakaSU-S9280>。

## 3. Features and fixes

- **Wireless debugging**: fixed false reports of root success and payload transfer failures; fixed pairing crashes and silent hangs (three independent defects).
- **Payload status**: unknown payloads now show an "Unknown" badge (three-state determination); official and fork builds are distinguished
  to prevent mixed statistics and payload conflicts.
- **KernelSU asset delivery**: the app reports versionCode, and the server delivers the corresponding KSU driver asset for that version.
- **UI**: reorganized settings groups and combined/collapsible sections on the About page; standardized beta version naming as
  `<base-version>-<channel>.<versionCode>`.
- **Feedback loop**: feedback credentials + developer replies + online payload downloads.
- **Languages**: added Hong Kong Traditional Chinese (zh-HK); synchronized the four-language README and documentation center.

## 4. Not included (important)

- **US S24+ (SM-S926U1 / XAA) DZE2 payload**: `e2q-S926USQS6DZE2` has been calibrated
  (the US/Hong Kong `.rodata` string regions differ by 0x2e, `nfnetlink_log` is 0x016a61b8, and the p0 fingerprint was regenerated;
  see `docs/dze2-xaa-target-complete.md`), but has not been tested on a real S926U1. **v3.5.1 does not include**
  this firmware entry, and the payload asset is **not packaged in the APK** (staged in `app/unreleased-payloads/` with recovery steps; it will be released after verification). Hong Kong / Taiwan DZE2 entries are unaffected.

## System requirements

- Device models: see "Supported devices" in the root README (S24 series, some S23/S25 models, Z Flip/Fold series, and W23)
- System: Android 12 or later (Samsung One UI; see the support list for specific firmware)
- Authorization: Shizuku or direct Wireless debugging
- Manager: choose KernelSU 3.3.0 (32601, recommended) or 3.2.5 (32525, fallback) according to the device model

## Known issues

- BakaSU mode is experimental: the process must be repeated after each boot, `selinux_hide` is unavailable, and **do not** open the manager's
  "Install/Flash" page (it writes to boot and could brick the device).
- Some third-party ported payloads (S23/S25/S26/foldable series, etc.) are still marked as "untested";
  enable "Show untested payloads" in settings to display them.

## Artifact verification

- APK：`RootMyS24-v3.5.1-release.apk`
- SHA-256：`54292ce5b5dfada2e86fc77aeff6565872054219f1ab03a727b856e6f124d32d`
