# DZG1 Adaptation Calibration Completion Report

> Calibration date: 2026-08-21
> Target: `src/targets/e3q-S9280ZCS6DZG1/` (Mainland China S9280, One UI 8.5, kernel 6.1.145-android14-11-3254743-abS9280ZCS6DZG1)
> Source: `devices_ports/chc_oneui8.5_dzg1_boot.img` (originally misnamed tgy_; actually Mainland China CSC)

## 1. Background

- The tester's physical device was the **Hong Kong variant** `S9280ZHS6DZG1` (build 33419968), but the boot image sent to us was actually **Mainland China** `S9280ZCS6DZG1` (build 3254743)
- Mainland China DZG1 build number **3254743 matches DZF2**, and function symbols are identical
- However, the data region has minor content shifts (3.43% byte difference), so content-based symbols need separate validation

## 2. Validation Findings: Comparison with DZF2

| Category | Symbol/macro | DZF2 | DZG1 | Match |
|---|---|---|---|---|
| Function | call_usermodehelper_exec_work | 0x0d39cc | 0x0d39cc | ✅ |
| Function | ashmem_ioctl/mmap/open/release/show_fdinfo | 0xd3a314 etc. | Same | ✅ |
| Function | configfs_read_iter / bin_write_iter | 0x4712a4 / 0x4717d4 | Same | ✅ |
| Function | generic_file_splice_read / noop_llseek | 0x3ef340 / 0x3a14e4 | Same | ✅ |
| Data | anon_pipe_buf_ops | 0x1219d90 | 0x1219d90 | ✅ |
| Data | ashmem_fops | 0x13d1140 | 0x13d1140 | ✅ |
| Data | kmalloc_caches | 0x176cbb8 | 0x176cbb8 | ✅ |
| Data | nfulnl_logger (object) | 0x2242a20 | 0x2242a20 | ✅ |
| Data | random_table / boot_id slot | 0x23761e8 / +0x108 | Same | ✅ |
| Data | sysctl_bootid | 0x26046e8 | 0x26046e8 | ✅ |
| Data | init_task / root_task_group | 0x224f8c0 / 0x244cd80 | Same | ✅ |
| Data | selinux_state (enforcing@0) | 0x2521588 | 0x2521588 | ✅ |
| Configuration | TRACEFS_EVENT_ID | 106 | 106 | ✅ |
| Configuration | worker_thread caller | 0xdb1a0 | 0xdb1a0 | ✅ |
| **Content** | **nfulnl_logger.name string** | **0x16a65c5** | **0x16a6547** | ❌ **-0x7e** |

## 3. Key Correction

**DZF2 target.h's `SLIDE_NFULNL_LOGGER_OFF=0x16a61b8` is a misaligned value copied from S928U1**
(DZF2's actual name is at 0x16a65c5; previously, the tracefs fallback masked failure of the boot_id path.)

DZG1's nfulnl_logger.name is actually at **`0x16a6547`**, and this DZG1-specific value has been written to target.h.

## 4. Artifacts

```text
src/targets/e3q-S9280ZCS6DZG1/
├── target.h            # DZF2 baseline + DZG1 corrections (label/fingerprint/logger offset)
└── p0_fingerprint.h    # 32 rows × 8 qword fingerprint (DZG1 kernel @ 0x1f0000, script self-validation passed)
build/e3q-S9280ZCS6DZG1/cve-2026-43499-app.stable.so  # 104128 B
```

Fingerprint generation:
```bash
perl generate_p0_fingerprint.pl devices_ports/dzg1_unpacked/kernel 0x1f0000 \
  src/targets/e3q-S9280ZCS6DZG1/p0_fingerprint.h   # verified 32 rows and 256 source qwords
```

## 5. Device Validation (Pending)

- Target: Mainland China S9280ZCS6DZG1 device
- Expected: higher success rate than the DZF2 payload after correcting the boot_id leak path (the DZF2 payload had previously failed probabilistically on DZG1)
- Note: Symbols for Hong Kong S9280ZHS6DZG1 (build 33419968) are unknown; extract and calibrate its kernel separately

---

> Return to [Documentation Index](README.md) · [Root README](../README.md)
