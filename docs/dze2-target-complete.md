# Hong Kong DZE2 Adaptation Calibration Completion Report

> Calibration date: 2026-08-22
> Target: `src/targets/e3q-S9280ZHS6DZE2/` (Hong Kong S9280, One UI 8.5, kernel 6.1.145)
> Source image: `devices_ports/tgy_oneui8.5_dze2_boot.img` (TGY Hong Kong CSC)

---

## 1. Kernel Information

| Item | Hong Kong DZE2 | Mainland China DZF2 (reference) | US S928U1 DZF2 |
|---|---|---|---|
| Build number | **33419968** | 3254743 | **33419968** |
| Model identifier | abS9280ZHS6DZE2 | abS9280ZCS6DZF2 | abS928USQS6DZF2 |
| Kernel version | 6.1.145-android14-11 | Same | Same |
| Compiler | clang 17.0.2 | Same | Same |
| KIMAGE_TEXT_BASE | 0xffffffc008000000 | Same | Same |

**Key finding**: Hong Kong DZE2 has build number **33419968, the same as US S928U1** (rather than Mainland China DZF2's 3254743), so its symbol layout is closer to S928U1.

---

## 2. Calibration Results

### 2.1 Symbol Offset Comparison (All 20 nm-Resolvable Symbols Extracted)

| Symbol | DZE2 offset | DZF2 Mainland China | Match |
|---|---|---|---|
| call_usermodehelper_exec_work | 0x000d39cc | 0x000d39cc | = |
| noop_llseek | 0x003a14e4 | 0x003a14e4 | = |
| configfs_read_iter | 0x004712a4 | 0x004712a4 | = |
| configfs_bin_write_iter | 0x004717d4 | 0x004717d4 | = |
| generic_file_splice_read | 0x003ef340 | 0x003ef340 | = |
| ashmem_ioctl | 0x00d3a314 | 0x00d3a314 | = |
| compat_ashmem_ioctl | 0x00d3ac4c | 0x00d3ac4c | = |
| ashmem_mmap | 0x00d3aca4 | 0x00d3aca4 | = |
| ashmem_open | 0x00d3aed0 | 0x00d3aed0 | = |
| ashmem_release | 0x00d3af58 | 0x00d3af58 | = |
| ashmem_show_fdinfo | 0x00d3b078 | 0x00d3b078 | = |
| anon_pipe_buf_ops | 0x01219d90 | 0x01219d90 | = |
| ashmem_fops | 0x013d1140 | 0x013d1140 | = |
| **kmalloc_caches** | **0x0176c6f8** | **0x0176cbb8** | **!=（=S928U1）** |
| system_unbound_wq | 0x0223ae60 | 0x0223ae60 | = |
| nfulnl_logger | 0x02242a20 | 0x02242a20 | = |
| init_task | 0x0224f8c0 | 0x0224f8c0 | = |
| root_task_group | 0x0244cd80 | 0x0244cd80 | = |
| selinux_state | 0x02521588 | 0x02521588 | = |
| sysctl_bootid | 0x026046e8 | 0x026046e8 | = |

**Conclusion: 19/20 match Mainland China DZF2; the only difference is `kmalloc_caches` (0x176c6f8, the US S928U1 value).**

### 2.2 Content-Level Symbol Validation

| Symbol | Value | Validation method | Result |
|---|---|---|---|
| `SLIDE_NFULNL_LOGGER` | 0x016a61e6 | `"nfnetlink_log"` string pointed to by `nfulnl_logger.name` | OK (differs from DZF2's 0x16a61b8 by 0x2e; this is the measured semantic value for DZE2) |
| `SLIDE_RANDOM_BOOT_ID_DATA` | 0x023762f0 | Content == `&sysctl_bootid` | OK |
| `SLIDE_TRACEFS_EVENT_ID` | 106 | Relative position of `__event_sched_blocked_reason` within the section | OK (same as DZF2) |
| `ASHMEM_MISC_FOPS` | 0x023bb5b0 | `ashmem_misc + 0x10` == `ashmem_fops` | OK (retained from DZF2) |

### 2.3 Fingerprint Table

`generate_p0_fingerprint.pl kernel 0x1f0000` generated 32 rows × 8 qwords; script readback validation:

```text
verified 32 rows and 256 source qwords at probe 0x1f0000
```

All 8 qwords in Row0 (slide=0, probe 0x1f0000) match the raw kernel byte-for-byte.

---

## 3. Artifacts

```text
src/targets/e3q-S9280ZHS6DZE2/
├── target.h            # 25 *_OFF macros + configuration macros
└── p0_fingerprint.h    # 32 rows × 8 qword fingerprint table
build/e3q-S9280ZHS6DZE2/
├── cve-2026-43499-app.stable.so  # 104128 B
└── cve-2026-43499-root           # 27072 B
```

Build command:

```bash
ANDROID_NDK_HOME=/home/nt/root_research/06_toolchain/android-ndk-r29 \
  TARGET=e3q-S9280ZHS6DZE2 make stable
```

---

## 4. App Integration

- Payload copied to `app/src/main/assets/cve-2026-43499-dze2`
- Added `DZE2("cve-2026-43499-dze2", "One UI 8.5", "Hong Kong DZE2")` to the `FirmwareVersion` enum
- Correction: the original DZF2 entry range "DZE2 – DZF2" was misleading—**Hong Kong DZE2's kmalloc_caches differs from Mainland China DZF2, so the DZF2 payload cannot be used**; it is now a separate entry

---

## 5. Device Validation Results

| Item | Result |
|---|---|
| Device model | Hong Kong SM-S9280 (S9280ZHS6DZE2) |
| Validation date | 2026-08-22 |
| Result | **Success** (temporary root obtained; KernelSU loaded normally) |

---

## 6. Risks and Follow-Up

| Item | Description |
|---|---|
| Device validation | ✅ Complete; successful on a Hong Kong device |
| Structure differences | Same build number as S928U1; task_struct/pipe_buffer layouts are expected to match S928U1, so risk is low (validated). |
| Probabilistic behavior | The exploit itself is probabilistic; failure/reboot is normal. |
| `SLIDE_NFULNL_LOGGER` | DZF2 copied S928U1's value (0x16a61b8), which was still offset yet successful; DZE2 uses the more precise measured semantic value 0x16a61e6. |

---

> Return to [Documentation Index](README.md) · [Root README](../README.md)
