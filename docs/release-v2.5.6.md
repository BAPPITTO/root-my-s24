# RootMyS24 v2.5.6 Release Notes

> Root without unlocking or flashing — use a single app to bypass Samsung KNOX protection in software and gain privileges through a physical-memory vulnerability.

## Version highlights (v2.5.6), build 89

- Firmware versions grouped by region: **Mainland China / Hong Kong / Taiwan (reserved)**
- **Removed the separate DZG1 option**: the DZG1 payload silently crashed early on real devices, and has the same build number as DZF2, so DZG1 now uses the DZF2 payload
- BYH7 pipe gate v6 (slide=0 defense + 5 retries on CFI trigger)

## Download

- **APK**: `RootMyS24-v2.5.6-release.apk` (v2.5.6, versionCode 89, signed CN=S9280Root)
- **SHA256**: `371e9a0c2baa5515623f0d17186f4819016bad042f545627e488b5d4da96a162`
- **Package name**: `cn.nanoturtle.rootmys9280`
- **System requirements**: Android 11+ (Wireless debugging authorization) / Android 8+ (Shizuku authorization)
- **Supported**: SM-S24 series (S9210 / S9260 / S9280)

> Version numbers have used a three-part format since v2.5.1.

### Known issues

- **BYH7 (One UI 7)**: pipe gate v6 is updated; still awaiting real-device confirmation of the root stage
- **Taiwan**: reserved (adaptation pending), disabled in the selection page
- **Probabilistic exploit**: retry after a failure/reboot; turning off the screen during a run is recommended to reduce the chance of kernel race conditions
- **Temporary root**: run "Start Root" again after each reboot

---

## v2.5.6 Highlights

### 1. Firmware versions grouped by region (Mainland China / Hong Kong / Taiwan reserved)

The version-selection page groups entries by region to avoid confusion:

| Region | Version | Payload | Range |
|---|---|---|---|
| **Mainland China** | DZF2 | `cve-2026-43499` | DZE2–DZG1 |
| **Mainland China** | BYH7 | `cve-2026-43499-byh7` | BYH7 |
| **Hong Kong** | DZE2 | `cve-2026-43499-dze2` (separate payload) | DZE2–DZG1 |
| **Hong Kong** | CZA1 | `cve-2026-43499-cza1` | CZA1 |
| **Taiwan** | Reserved | — | Adaptation pending |

- Hong Kong DZE2 has the same range as mainland China (DZE2–DZG1), but its payload **remains separate**: Hong Kong DZE2 uses `kmalloc_caches=0x176c6f8`, unlike mainland China's `0x176cbb8`, so it cannot use the DZF2 payload
- Version cards on the main screen show a "Region · Version" prefix to identify the current selection
- Taiwan is a reserved placeholder (disabled); future adaptation only requires restoring the enum and payload

### 2. Removed the separate DZG1 option

- The DZG1 payload silently crashed early during startup on real devices (the app showed "Failure: null"; after slide-kaslr-ok, the exploit disappeared without stderr; on the second run it crashed earlier, suggesting residual contamination)
- DZG1 and DZF2 share build number 3254743 and have matching function symbols, so DZG1 devices now use the DZF2 payload
- Existing users with DZG1 saved as their selection automatically fall back to DZF2

### 3. BYH7 pipe gate v6 payload

- slide=0 defense: avoid false positives when the KASLR slide is 0
- Retry 5 times on CFI trigger: improve hit rate on One UI 7 targets

---

## How to use

1. Install the app and choose an authorization method:
   - **Shizuku** (default): start the Shizuku app and authorize within the app
   - **Wireless debugging** (experimental): enable "Wireless debugging authorization" in settings, then choose on the home page:
     - Notification pairing: enable Wireless debugging → tap "Notification pairing" → enter the 6-digit code in the notification
     - Pairing code: select "Pair device with pairing code" in the system → enter the IP + 37xxx port + 6-digit code in the app
     - Direct connection: enter the IP:port shown by the system in the app (on the first connection, tap to allow the RSA fingerprint on the device)
2. Select your **firmware version** (list grouped by region)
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
- Taiwan is reserved pending adaptation; for DZG1 devices, select "Mainland China DZF2"
- This tool is for learning and research only; do not use it for illegal purposes

---

## Changelog

```
v2.5.6 (2026-08-23, versionCode 89)
  + Grouped firmware versions by region (Mainland China / Hong Kong / Taiwan reserved)
  + Removed separate DZG1 option (DZG1 uses DZF2 payload; same build number 3254743)
  + BYH7 pipe gate v6 (slide=0 defense + 5 retries on CFI trigger)
v2.5.5 (2026-08-22, versionCode 78)
  + Moved Wireless debugging to an experimental settings toggle (hidden by default; controls appear on the home page when enabled)
  + Moved notification pairing to background handling by PairingReplyService (does not interrupt the pairing-code page in System Settings)
  + AdbMdns port-validity check (skips stale mDNS cache) + IPv6 loopback connection attempt
  + Fixed StackOverflow crash caused by recursive method calls in AdbMdns inner class
  + mDNS resolved.host null fallback + visible notification on discovery failure
  + BYH7 pipe gate v4 (cache_match accepts any nonzero slab_cache)
  + Added support for Hong Kong DZG1 (One UI 8.5) and CZA1 (One UI 8.0, kernel 6.1.128, untested)
  + KernelSU late-load unshare EPERM fallback (new root helper, md5 1a79f8b4)
  + Fixed ADB channel close handshake and queue NPE (bidirectional CLSE; EOF determined by exitCode)
v2.5.4 (2026-08-22)
  + Fixed overly strict mDNS filtering that prevented the second notification (enter pairing code) from appearing
  + Removed strict isLocal / isPortBusy filtering (the _adb-tls-pairing service type is sufficiently unique)
  + Automatically retries failed resolve (up to 5 times, 800ms apart); log level V→I
v2.5.3 (2026-08-22)
  + Fixed missing notifications (check/request notification permission on Android 13+; direct users who deny it to System Settings)
  + Log all notification exceptions with Log.w instead of silently swallowing them
v2.5.2 (2026-08-22)
  + Added Wireless debugging notification pairing (NsdManager auto-discovery + enter pairing code in RemoteInput notification)
  + Added "Notification pairing" button to AuthCard (Android 11+; older versions fall back to manual entry)
v2.5.1 (2026-08-22)
  + Added Wireless debugging pairing-code authorization (TLS + SPAKE2 + libadb.so, no popup)
  + Added BYH7 pipe gate v2 payload (per-slot kmalloc_caches + scan 64 pages × 16 slabs)
```

---

> Back to [Documentation Center](README.md) · [Root README](../README.md)
