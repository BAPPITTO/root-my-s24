# Hong Kong CZA1 Adaptation Calibration Completion Report (One UI 8.0)

> Calibration date: 2026-08-22
> Target: `src/targets/e3q-S9280ZHS4CZA1/` (Hong Kong S9280, One UI 8.0, kernel 6.1.128)
> Source image: `devices_ports/tgy_oneui8.0_cza1_boot.img` (TGY Hong Kong CSC)

---

## 1. Kernel Information

| Item | Hong Kong CZA1 | Hong Kong DZE2 | Mainland China DZF2 |
|---|---|---|---|
| Build number | **31999054** | 33419968 | 3254743 |
| Model identifier | abS9280ZHS4CZA1 | abS9280ZHS6DZE2 | abS9280ZCS6DZF2 |
| Kernel version | **6.1.128**-android14-11 | 6.1.145-android14-11 | 6.1.145-android14-11 |
| One UI | **8.0** | 8.5 | 8.5 |
| Android | 16 | 14 (kernel string) | 14 (kernel string) |
| Compiler | clang 17.0.2 | Same | Same |
| KIMAGE_TEXT_BASE | 0xffffffc008000000 | Same | Same |

**Key difference: CZA1 uses kernel version 6.1.128, unlike 6.1.145 on DZF2/DZE2; all function symbol offsets differ and require fresh calibration.**

---

## 2. Symbol Calibration Results

### 2.1 Function/Data Symbols (20; all passed nm extraction and cross-check)

| Symbol | CZA1 (6.1.128) | DZF2 (6.1.145) | Difference |
|---|---|---|---|
| call_usermodehelper_exec_work | 0x000d308c | 0x000d39cc | Δ0x940 |
| worker_thread | 0x000da7a8 | 0x000db100 | Δ0x958 |
| noop_llseek | 0x0039e518 | 0x003a14e4 | Δ0x2fcc |
| generic_file_splice_read | 0x003ec2c8 | 0x003ef340 | Δ0x3078 |
| configfs_read_iter | 0x0046dcc0 | 0x004712a4 | Δ0x35e4 |
| configfs_bin_write_iter | 0x0046e1f0 | 0x004717d4 | Δ0x35e4 |
| ashmem_ioctl | 0x00cd98c4 | 0x00d3a314 | Δ0x60a50 |
| compat_ashmem_ioctl | 0x00cda1fc | 0x00d3ac4c | Δ0x60a50 |
| ashmem_mmap | 0x00cda254 | 0x00d3aca4 | Δ0x60a50 |
| ashmem_open | 0x00cda480 | 0x00d3aed0 | Δ0x60a50 |
| ashmem_release | 0x00cda508 | 0x00d3af58 | Δ0x60a50 |
| ashmem_show_fdinfo | 0x00cda628 | 0x00d3b078 | Δ0x60a50 |
| anon_pipe_buf_ops | 0x011a6bd0 | 0x01219d90 | Δ0x731c0 |
| ashmem_fops | 0x0134e7b0 | 0x013d1140 | Δ0x82990 |
| kmalloc_caches | 0x016c08f8 | 0x0176cbb8 | Δ0xac2c0 |
| system_unbound_wq | 0x0214ae60 | 0x0223ae60 | Δ0xf0000 |
| nfulnl_logger | 0x02152a20 | 0x02242a20 | Δ0xf0000 |
| init_task | 0x0215f8c0 | 0x0224f8c0 | Δ0xf0000 |
| root_task_group | 0x0234cd80 | 0x0244cd80 | Δ0x100000 |
| selinux_state | 0x02421460 | 0x02521588 | Δ0x100128 |
| sysctl_bootid | 0x024c35a8 | 0x026046e8 | Δ0x141140 |

### 2.2 Content-Level Symbol Validation (Cross-Checked by ELF Memory Reads)

| Symbol | CZA1 value | Validation method | Result |
|---|---|---|---|
| `ASHMEM_MISC_FOPS` | 0x022bfbf0 | `ashmem_miscs.fops` pointer slot, content == `ashmem_fops` | OK |
| `SLIDE_S928_PROBE_TARGET_IMAGE` | 0x022bfbf0 | = ASHMEM_MISC_FOPS (same structure as DZF2) | OK |
| `SLIDE_NFULNL_LOGGER` | 0x0160b705 | `nfulnl_logger.name` points to `"nfnetlink_log"` | OK |
| `SLIDE_RANDOM_BOOT_ID_DATA` | 0x0227ab38 | Content == `&sysctl_bootid` | OK |
| `SLIDE_TRACEFS_WORKER_CALLER` | 0x000da848 | `worker_thread + 0xa0` (disassembly confirms same structure as DZF2) | OK |
| `SLIDE_TRACEFS_EVENT_ID` | 106 | Same as DZF2/DZE2/BYH7 (uniform across the S series) | Retained |

### 2.3 Structure Layouts (BTF Validation; All Match DZF2)

| Structure | CZA1 BTF | DZF2 target.h | Match |
|---|---|---|---|
| struct page size | 0x40 | 0x40 | = |
| struct slab.slab_cache | **0x18** | 0x18 | = |
| struct page.compound_head | 0x08 | 0x08 | = |
| struct page.type | 0x30 | 0x30 | = |
| task_struct pi_lock/pi_waiters/pi_top_task/pi_blocked_on | 0x924/0x938/0x948/0x950 | Same | = |
| rt_mutex_waiter (size 0x58) | tree@0x00 pi_tree@0x18 task@0x30 lock@0x38 | Same | = |
| pipe_buffer (size 0x28) | page@0x00 offset@0x08 len@0x0c ops@0x10 flags@0x18 | Same | = |
| file_operations | owner@0x00 … ioctl@0x50 … splice_read@0xc8 | Same | = |
| mm_struct | **0x3c0** | 0x400 (DZF2 comment value) | **Corrected to 0x3c0** |
| workqueue_struct dfl_pwq | 0xb0 | 0xb0 | = |
| worker_pool worklist/nr_idle | 0x28/0x3c | Same | = |

**Important correction: `MM_STRUCT_SZ` is changed from DZF2's 0x400 to the measured 0x3c0** (measured from BTF; DZG1 6.1.145 is also 0x3c0. DZF2's 0x400 may be outdated, so the measured value is more reliable).

---

## 3. Fingerprint Table

`generate_p0_fingerprint.pl kernel 0x1f0000` generated 32 rows × 8 qwords; readback validation passed:

```text
verified 32 rows and 256 source qwords at probe 0x1f0000
```

Row0 (slide=0) matches the raw kernel byte-for-byte.

---

## 4. Artifacts

```text
src/targets/e3q-S9280ZHS4CZA1/
├── target.h
└── p0_fingerprint.h
build/e3q-S9280ZHS4CZA1/
├── cve-2026-43499-app.stable.so  # 104128 B
└── cve-2026-43499-root           # 27072 B
```

Build:

```bash
ANDROID_NDK_HOME=/home/nt/root_research/06_toolchain/android-ndk-r29 \
  TARGET=e3q-S9280ZHS4CZA1 make stable
```

---

## 5. Validation Matrix

| Check | Result |
|---|---|
| Cross-check of 20/20 nm symbols against target.h | ✅ All match |
| Fingerprint table readback + byte-for-byte Row0 comparison | ✅ |
| ashmem_misc.fops pointer slot content validation | ✅ |
| nfulnl_logger.name → "nfnetlink_log" | ✅ |
| boot_id pointer slot → &sysctl_bootid | ✅ |
| worker_thread disassembly structure consistency | ✅ |
| BTF layout comparison for all structures | ✅ Match (MM_STRUCT_SZ corrected to 0x3c0) |

---

## 6. Risks and Follow-Up

| Item | Description |
|---|---|
| Device validation | Requires a Hong Kong One UI 8.0 device (S9280ZHS4CZA1). |
| `SLIDE_TRACEFS_EVENT_ID=106` | Uniform across the S series, but a change in tracefs event registration order in 6.1.128 could cause failure; recheck if the slide-KASLR tracefs source fails. |
| Structure differences | BTF measurements match DZF2; risk is low. |
| One UI 8.0 differences | App-domain cgroup/cache ownership may differ (see SM-S9380 experience); perform full App validation on-device. |
| Probabilistic behavior | The exploit itself is probabilistic; failure/reboot is normal. |

---

> Return to [Documentation Index](README.md) · [Root README](../README.md)
