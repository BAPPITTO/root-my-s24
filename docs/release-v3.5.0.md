## Release focus: KernelSU 3.3.0 adaptation complete

Official support for **KernelSU 3.3.0 (versionCode 32601)** is added for the mainland China S24 Ultra (DZH3 line),
and the signing-hash issue that caused the manager to show "Not installed" has been fixed.

Verified on a real device (SM-S9280 / S9280ZCS6DZH3 / Android 16):

```
LKM
Working [Jailbreak mode]
Version: 32601-2
Manager version v3.3.0 (32601-2)
SELinux status Enforcing        ← selinux_hide active
/proc/modules: kernelsu 221184 1 - Live
```

---

## 1. KernelSU 3.3.0 (32601) adaptation

- **Added 3.3.0 driver support**: the kernel module is compiled for the DZH3 kernel (`6.1.145-android14-11-3254743-abS9280ZCS6DZH3`),
  with byte-for-byte vermagic alignment, no missing imported symbols, and no CRC mismatches.
- **Critical fix: module Manager signing hash**: when compiling the module, `KSU_EXPECTED_HASH` /
  `KSU_EXPECTED_SIZE` were mistakenly overridden with the self-signed certificate (`12daafaa…` / `0x318`), so the kernel recognized only a self-signed manager;
  the installed app was the official KernelSU manager (`c371061b…`), causing `Natives.is_manager` to always be `false`,
  and the manager home page to show "Not installed + Jailbreak."
  The override has been removed and the Kbuild defaults restored (which already contain the official manager certificate hash, `c371061b19d8c7d7…` / `0x33b`).
- **`selinux_hide` works**: the manager's "SELinux status" shows **Enforcing**.
  This capability is unique to 3.3.0 (unavailable in 3.2.5) and was the main motivation for this adaptation.
- Companion manager: use the **official v3.3.0** (versionCode 32601).

## 2. KernelSU driver-version selection

- Added a separate **"KernelSU driver version" selector** to the model page (previously mixed into the chip filter and repeated on every card,
  making it confusing); it currently offers `3.2.5` and `3.3.0`.
- The version list is **delivered online by the server**, with the first entry as the default (DZH3 now defaults to 3.3.0).
- Versions apply by device model / firmware (server `devices` field); unsupported firmware automatically falls back to its own default driver, with a note shown
  under the selector.

## 3. Online model-page information

- **"Tested" status is now fetched online** (new `PayloadStatus.kt`) instead of hardcoded in the app;
  it is delivered by server `payloads.php`, with a cached schema version, 6-hour TTL, and asset-name allowlist validation.
  The server can mark a device model as tested at any time.
- All available driver versions are visible under the "All" filter.

## 4. Faster startup

- **Splash time reduced from about 3.3 seconds to about 0.4 seconds**. Previously it waited serially for binder (up to 2500ms), followed by a fixed
  `delay(800)`; it now uses parallel coroutines and windowed waits (400ms window for a standalone process / 1200ms for a parasitic process).

## 5. Diagnostic features (new)

- **"Upload full raw logs" setting**: `late-load` output is no longer truncated by `takeLast(300)` —
  the key distinction between `loaded successfully` and `already loaded, skip` was previously cut off, making it impossible to tell from the
  log whether loading succeeded.
- **Automatically capture the relevant kernel dmesg section after late-load**, to help identify whether `finit_module` was blocked by
  vermagic, the signature, or KDP.
- Manager status is now **dynamic**: reports the actually installed manager version instead of hardcoding "v3.2.5 / 32525".

## 6. Server

- `payloads.json` + `payloads.php`: a **remote control plane** for payloads, driver versions, and tested status,
  and aggregates run-log success-rate statistics (only runs that were actually attempted are counted).
- `forum.php` + `forum_db.php`: discussion forum and user system (including admin-side user management).

## 7. Documentation

- `docs/forum-and-admin.md` (forum and admin documentation)
- `docs/release-v3.4.0.md` (previous release notes)
- Pitfall report (research repository): <code>KSU&#x6A21;&#x5757;Manager&#x7B7E;&#x540D;&#x54C8;&#x5E0C;-&#x4E0D;&#x8981;&#x6539;.md</code> — a full record of this incident's root cause,
  evidence comparison table, verification method, and **troubleshooting order** (check `is_manager` first, then whether the module actually loaded).

---

## System requirements

- Device model: mainland China Samsung Galaxy S24 Ultra (SM-S9280 / e3q)
- Firmware: S9280ZCS6DZH3 (Android 16)
- Authorization: Shizuku or direct Wireless debugging
- Manager: official KernelSU v3.3.0 (32601)

## Artifact verification

- First 16 characters of `assets/ksud-dzh3-32601` sha256: `c437635dd218a6b5`
- Embedded kernel module is 404840 B and has the official hash `c371061b…` (no self-signed hash matches)
