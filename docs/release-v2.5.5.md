# RootMyS24 v2.5.5 Release Notes

> Root without unlocking or flashing — use a single app to bypass Samsung KNOX protection in software and gain privileges through a physical-memory vulnerability.

## Version highlights (v2.5.5), build 78

- Added support for Hong Kong DZG1 (One UI 8.5) and CZA1 (One UI 8.0, untested)
- Wireless debugging is hidden by default because issues remain

## Download

- **APK**: `RootMyS24-v2.5.5-release.apk` (v2.5.5, versionCode 78, signed CN=S9280Root)
- **SHA256**: `f7db73d0c377c377bf490fae49a052cef5237c48861d50c8ccb5891d64e3d429`
- **Package name**: `cn.nanoturtle.rootmys9280`
- **System requirements**: Android 11+ (Wireless debugging authorization) / Android 8+ (Shizuku authorization)
- **Supported**: SM-S24 series (S9210 / S9260 / S9280)

> Version numbers have used a three-part format since v2.5.1.

### Known issues

- **BYH7 (One UI 7)**: calibrated but awaiting real-device verification; if the process does not reach the root stage on a real device, the struct page offset may have drifted. See [run-log-analysis.md](run-log-analysis.md) for log interpretation
- **Wireless debugging (experimental, hidden by default)**: the port changes each time Wireless debugging is toggled; controls appear on the home page only after enabling it in settings
- **Probabilistic exploit**: retry after a failure/reboot; turning off the screen during a run is recommended to reduce the chance of kernel race conditions
- **Temporary root**: run "Start Root" again after each reboot

---

## v2.5.5 Highlights

### 1. Wireless debugging is now an experimental setting (hidden by default)

Wireless debugging has been unstable, so this release treats it as an **experimental feature**:

- Added a **"Wireless debugging authorization" toggle** to the "Run" settings group; it is **off (hidden) by default**
- When off, the home page shows only Shizuku authorization and hides all Wireless debugging controls (pairing/connection/notification pairing)
- Wireless debugging options and pairing controls appear on the home page only when enabled
- If the toggle is turned off while Wireless debugging is the current authorization method, the app automatically switches back to Shizuku and disconnects

### 2. Notification pairing is handled by a background Service (no longer interrupts System Settings)

- Added `PairingReplyService`: the notification RemoteInput PendingIntent now targets a Service rather than an Activity, preventing the app from opening when the pairing code is confirmed and causing the pairing-code page in System Settings to lose focus/close and the pairing service to stop (equivalent to Shizuku's `AdbPairingService`)
- `AdbPairingFlow` always connects to the loopback address for pairing; it automatically restarts mDNS discovery if the port is invalid (`ConnectException`)
- `AdbMdns` restores port-validity checking: failure to bind 127.0.0.1 means adbd is listening; success means the mDNS cache is stale, so it is skipped without showing an input prompt
- `AdbPairingClient` tries `127.0.0.1` / `::1` / mDNS host in sequence (Samsung adbd may listen only on the IPv6 wildcard `[::]`)

### 3. Fixed StackOverflow crashes caused by recursion inside AdbMdns

`onServiceFound/onServiceLost` had the same names as constructor parameters in the inner class `AdbDiscoveryListener`; Kotlin resolved internal calls to the methods themselves, causing infinite recursion. Fixed by renaming constructor parameters to `onServiceDiscovered`, etc., to remove the name collisions.

### 4. Fixed the mDNS resolution failure chain

- Fall back to `127.0.0.1` when `resolved.host` is null
- Discovery failures now produce a **visible notification** instead of failing silently
- Both the first notification (searching) and the second notification (enter pairing code) now appear correctly during notification pairing

### 5. BYH7 pipe gate v4 payload

`cache_match` is relaxed to accept any nonzero slab_cache, increasing the cache hit rate on One UI 7 targets.

### 6. Hong Kong DZG1 (One UI 8.5) and CZA1 (One UI 8.0, untested) support

- **Hong Kong DZG1**: added target support (same-generation firmware as kernel 6.1.145)
- **Hong Kong CZA1**: added target support (One UI 8.0, kernel 6.1.128, build 33419968 series), with an independent payload; **awaiting real-device verification**

### 7. Wireless debugging notification pairing (introduced in v2.5.2, retained)

- `AdbMdns`: NsdManager automatically discovers `_adb-tls-pairing` / `_adb-tls-connect`
- `AdbPairingFlow`: enter the 6-digit pairing code directly in the notification RemoteInput → pair → connect automatically
- Proactively request notification permission on Android 13+ (v2.5.3)

### 8. Wireless debugging pairing-code authorization (introduced in v2.5.1, retained)

TLS + SPAKE2 + PeerInfo public-key exchange, with bundled `libadb.so` (Shizuku 13.6.0, Apache-2.0).

### 9. BYH7 pipe gate v2 payload (introduced in v2.5.1, retained)

Read `kmalloc_caches` slot by slot + scan 64 pages × 16 slabs; corrected the `log_payload` offset description from `0x176cbb8 → 0x16bad78`.

---

## How to use

1. Install the app and choose an authorization method:
   - **Shizuku** (default): start the Shizuku app and authorize within the app
   - **Wireless debugging** (experimental): enable "Wireless debugging authorization" in settings, then choose on the home page:
     - Notification pairing: enable Wireless debugging → tap "Notification pairing" → enter the 6-digit code in the notification
     - Pairing code: select "Pair device with pairing code" in the system → enter the IP + 37xxx port + 6-digit code in the app
     - Direct connection: enter the IP:port shown by the system in the app (on the first connection, tap to allow the RSA fingerprint on the device)
2. Select your **firmware version** (list view)
3. Tap "Start Root" — the app pushes the payload → LD_PRELOAD triggers CVE-2026-43499 → physical memory read/write → KASLR bypass → SELinux downgrade → root UMH → KernelSU late-load
4. The process is complete when "Root successful" appears; repeat after reboot (root is not persistent)

---

## Technology stack (brief)

- **Vulnerability**: CVE-2026-43499 (pipe physrw physical memory read/write)
- **Chain**: pipe primitive → KASLR slide detection (tracefs / boot_id dual paths) → SELinux downgrade → privilege escalation via `call_usermodehelper_exec` → KernelSU loading
- **Kernel**: 6.1.99 (BYH7) / 6.1.128 (CZA1) / 6.1.145 (DZE2–DZG1)
- **Platforms**: e1q (S9210) / e3q (S9280)
- **Authorization**: Shizuku binder / Wireless debugging ADB protocol (experimental, controlled by a settings toggle)

---

## Notes

- Root must be run again after each reboot (system updates also remove it)
- Wireless debugging is experimental and hidden by default; its port changes each time it is toggled
- Hong Kong DZG1 / CZA1 are new targets; CZA1 awaits real-device verification. If it fails, extract that model's boot image for calibration
- This tool is for learning and research only; do not use it for illegal purposes

---

## Changelog

```
v2.5.5 (2026-08-22, versionCode 78)
  + Wireless debugging moved to an experimental settings toggle (hidden by default; controls appear on home page when enabled)
  + Notification pairing handled by PairingReplyService in the background (does not interrupt the pairing-code page in System Settings)
  + AdbMdns port-validity check (skip stale mDNS cache) + IPv6 loopback connection attempt
  + Fixed StackOverflow crash caused by recursive method calls in AdbMdns inner class
  + mDNS resolved.host null fallback + visible notification on discovery failure
  + BYH7 pipe gate v4 (cache_match accepts any nonzero slab_cache)
  + Added support for Hong Kong DZG1 (One UI 8.5) and CZA1 (One UI 8.0, kernel 6.1.128, untested)
  + KernelSU late-load unshare EPERM fallback (new root helper, md5 1a79f8b4)
  + Fixed ADB channel close handshake and queue NPE (bidirectional CLSE; EOF determined by exitCode)
v2.5.4 (2026-08-22)
  + Fixed strict mDNS filtering that prevented the second notification (enter pairing code) from appearing
  + Removed strict isLocal / isPortBusy filtering (service type _adb-tls-pairing is sufficiently unique)
  + Automatically retry failed resolve (up to 5 times, 800ms apart); log level V→I
v2.5.3 (2026-08-22)
  + Fixed missing notifications (check/request notification permission on Android 13+; direct users who deny it to System Settings)
  + Log all notification exceptions with Log.w instead of silently swallowing them
v2.5.2 (2026-08-22)
  + Wireless debugging notification pairing (NsdManager auto-discovery + enter pairing code in RemoteInput notification)
  + Added "Notification pairing" button to AuthCard (Android 11+; older versions fall back to manual entry)
v2.5.1 (2026-08-22)
  + Wireless debugging pairing-code authorization (TLS + SPAKE2 + libadb.so, no popup)
  + BYH7 pipe gate v2 payload (per-slot kmalloc_caches + scan 64 pages × 16 slabs)
  + Corrected log_payload offset description 0x176cbb8 → 0x16bad78
  + Changed version number to three-part format
v2.5 (2026-08-22)
  + Wireless debugging AUTH authorization (built-in ADB protocol client, replacing Shizuku)
  + Device model report in log header (complete device/firmware/KNOX information)
  + Name exported logs by device model (rootmys9280-<model>.txt)
  + Make log restoration visible (restoration notice + write-failure diagnostics + export fallback)
  + Added "Auto-save logs" debugging option to settings
v2.2 (2026-08-22)
  + List view for version selection (RadioButton)
  + Dedicated DZG1 payload (corrected nfulnl_logger offset 0x16a6547)
  + Fixed BYH7 SELINUX enforcing offset (0x02420440 → 0x02420441)
  + Fixed missing donation QR codes in release builds (changed R8 shrinking to static references + keep.xml)
  + RootFlow page automatically requests Shizuku permission (idempotent)
  + Added donation QR codes (WeChat + Alipay) to the About page
```

---

> Back to [Documentation Center](README.md) · [Root README](../README.md)
