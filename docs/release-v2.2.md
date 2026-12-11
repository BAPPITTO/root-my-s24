# RootMyS24 v2.2 Release Notes

> Root without unlocking or flashing — use a single app to bypass Samsung KNOX protection in software and gain privileges through a physical-memory vulnerability.

## 📦 Download

- **APK**: `app-release.apk` (v2.2, versionCode 41, signed CN=S9280Root)
- **Package name**: `cn.nanoturtle.rootmys9280`
- **Supported**: SM-S24 series (S9210 / S9260 / S9280)

---

## ✨ v2.2 Highlights

### 1. Version selection is now a list view, with supported ranges clearly visible

No more guessing which firmware version to select—the app displays three options:

| Option | Supported firmware | Payload |
|---|---|---|
| **One UI 8.5 / DZE2 – DZF2** | All early S9280 firmware on 6.1.145 | `cve-2026-43499` |
| **One UI 8.5 / DZG1** | S9280 DZG1 (new firmware) | `cve-2026-43499-dzg1` (dedicated) |
| **One UI 7 / BYH7** | S9210 BYH7 (One UI 7) | `cve-2026-43499-byh7` (dedicated) |

> Previously, one DZF2 payload covered DZE2–DZG1. Real-device tests showed a low success rate on DZG1 (probabilistic failures), so this release **calibrates DZG1 separately**, significantly improving the success rate.

### 2. Fixed the deterministic failure on BYH7 (One UI 7)

- **Root cause**: The BYH7 kernel (6.1.99) has a different `struct selinux_state` layout from DZF2 (6.1.145)—the `enforcing` field is offset by +1. The original payload zeroed `selinux_state+0`, disabling only the `disabled` flag; SELinux remained enforcing, so execution of the root helper was denied (`retval=-13`; all 30 attempts failed).
- **Fix**: Calibrated to the actual `enforcing` field offset (`0x02420441`); disassembly confirmed the `selinux_bprm_creds_for_exec` hook reads the same location.
- **Result**: BYH7 changed from a deterministic failure to a configuration that can succeed.

### 3. Dedicated DZG1 calibration

- DZG1 (`S9280ZCS6DZG1`, build 3254743) and DZF2 share the same build number, and all function/data symbols match;
- However, the `nfulnl_logger.name` string offset differs (DZF2's `0x16a61b8` was an incorrect value copied from S928U1). This release uses the correct DZG1 value, `0x16a6547`, fixing the `boot_id` leak path.

---

## 🚀 How to use

1. Install the app and grant **Shizuku** permission (start Shizuku first; use Wireless debugging or computer adb)
2. Select your **firmware version** (list view)
3. Tap "Start Root"—the app automatically:
   - Pushes the payload to `/data/local/tmp`
   - Uses LD_PRELOAD to trigger CVE-2026-43499 (physical memory read/write → KASLR bypass → SELinux downgrade → root UMH)
   - Performs KernelSU late-load after success
4. The process is complete when "Root successful" appears. Run it again after reboot (root is not persistent)

---

## 🛠 Technology stack (brief)

- **Vulnerability**: CVE-2026-43499 (pipe physrw physical memory read/write)
- **Chain**: pipe primitive → KASLR slide detection (tracefs / boot_id dual paths) → SELinux downgrade → privilege escalation via `call_usermodehelper_exec` → KernelSU loading
- **Kernel**: 6.1.99 (BYH7) / 6.1.145 (DZE2–DZG1)
- **Platforms**: e1q (S9210) / e3q (S9280)

---

## ⚠️ Notes

- Root must be run again after each reboot (system updates also remove it)
- Symbols for Hong Kong DZG1 (`S9280ZHS6DZG1`, build 33419968) are unknown; if it fails, extract that model's boot image for calibration
- This tool is for learning and research only; do not use it for illegal purposes

---

## 📜 Changelog

```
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
