# US S926U1 DZE2 (XAA) Adaptation Calibration Report

> Calibration date: 2026-10-17
> Target: `fusion-s24u` → `src/targets/e2q-S926USQS6DZE2/`
> Source image: `devices_ports/xaa_oneui8.5_dze2_boot.img`
> （SM-S926U1, CSC XAA, S926U1UES6DZE2, boot sha256 `1d52c16449fcaeb9b00933b2a8ee1dc172d084a23212092d646ab96423c6c397`）
> Trigger: issue #10 — the Hong Kong payload had zero successes on SM-S926U1 DZE2 (9 cache gate failures + 2 trigger failures)
> Release status: **Not included in v3.5.1** (calibration and static audit complete, but not yet tested on a physical S926U1; restore the firmware entry after validation passes)

---

## 1. Kernel Information

| Item | US S926U1 DZE2 | Hong Kong S9280 DZE2 (comparison) |
|---|---|---|
| Build number | **33419968** | 33419968 |
| Model identifier | abS926USQS6DZE2 | abS9280ZHS6DZE2 |
| Kernel version | 6.1.145-android14-11 | Same |
| Build time | Mon May 18 08:39:17 UTC 2026 | — |
| KIMAGE_TEXT_BASE | 0xffffffc008000000 | Same |
| boot.img | 100,663,296 B | — |
| raw kernel | 38,005,248 B | Same |

**Shares the same build number as Hong Kong DZE2** (33419968); it is from a different batch than Mainland China DZF2 (3254743).

## 2. Calibration Method

1. `magiskboot unpack` → raw kernel (38,005,248 B)
2. `vmlinux-to-elf` → `vmlinux_dze2_xaa.elf` (43,070,883 B, 107,254 kallsyms entries)
3. Full symbol comparison against the Hong Kong ELF: 107,253 nm rows each, with **103,479** common symbols
4. Non-symbol constants (strings, pointer tables) checked byte-for-byte against the original Image
5. Regenerated the p0 fingerprint from this kernel's original Image (with the script's built-in readback validation) and verified it byte-for-byte against the ELF

## 3. Calibration Findings

### 3.1 Full Symbol Comparison: Only 7 of 103,479 Common Symbols Differ

All differences are in the `.rodata` string constant region (a uniform shift related to the length of the model identifier string):

| Symbol | Hong Kong | US | Difference |
|---|---|---|---|
| trunc_msg | 0x01678c08 | 0x01678bda | -0x2e |
| f_midi_shortname | 0x0167e6f7 | 0x0167e6c9 | -0x2e |
| max_tt_usecs | 0x016b6204 | 0x016b61d6 | -0x2e |
| f_midi_longname | 0x016c93dd | 0x016c93af | -0x2e |
| pty_line_name.ptychar | 0x016e4441 | 0x016e4413 | -0x2e |
| zero_mask | 0x01707c98 | 0x01707c6a | -0x2e |
| task_index_to_char.state_char | 0x01717c4a | 0x01717be0 | -0x6a |

Code/data section symbol offsets and struct layouts all match (103,472/103,479 have identical addresses).

### 3.2 Only Offset Requiring Recalibration: SLIDE_NFULNL_LOGGER_OFF

The `"nfnetlink_log"` string is a marker used for KASLR calibration (boot_id path) and logging; it is a string constant not covered by nm, so it was measured from the original Image bytes:

| | Offset |
|---|---|
| Hong Kong DZE2 (tgy) | `0x016a61e6` |
| **US DZE2 (this target)** | **`0x016a61b8`** |
| US DZF2 (e3q-S928USQS6DZF2) | `0x016a61b8` (match) |

> Verification: the US ELF contains `nfnetlink_log\0` at `0x16a61b8` (the same address in the Hong Kong ELF contains an unrelated string; its string is at `0x16a61e6`); the two kernels were cross-verified byte-for-byte.

### 3.3 p0 Fingerprint: Regenerated for the US Kernel

- 32 rows × 8 qwords; differs from the Hong Kong version by only **1 qword**:
  - Row `slide=0xa0000`, page offset `0x200`: Hong Kong `0x9106d0219000b001` → US `0x9105e0219000b001` (at image `0x152200`, one instruction immediate differs)
- Readback validation passed for 256/256; byte-for-byte ELF verification also passed for 256/256
- Embedded binary validation: the new payload contains only the US fingerprint value, not the Hong Kong value (the shipped Hong Kong payload is the reverse)

### 3.4 Other Key Values Rechecked (All Match)

Rechecked key values (all match): kmalloc_caches `0x176c6f8`, anon_pipe_buf_ops `0x1219d90`, all ashmem values (ioctl/mmap/open/release/show_fdinfo/fops/misc_fops), configfs read_iter/bin_write_iter, copy_splice_read `0x3ef340`, noop_llseek, call_usermodehelper_exec_work, system_unbound_wq, init_task, root_task_group, selinux_state, sysctl_bootid, nfulnl_logger(loggers) `0x2242a20`, boot_id pointer table `0x23762f0` (content=&sysctl_bootid ✓), ashmem misc entry `0x23bb5b0` (content=&ashmem_fops ✓), tracefs caller `0xdb1a0` (byte-for-byte identical).

## 4. Build

```bash
ANDROID_NDK_HOME=/home/nt/samsung_root_research/06_toolchain/android-ndk-r29 \
  TARGET=e2q-S926USQS6DZE2 make stable
# → build/e2q-S926USQS6DZE2/cve-2026-43499-app.stable.so
#   104,128 B (size constraint)
#   sha256 549bd287a93cc4322e35678d7907a39cad82f6251ad8015ff6047bd7b139a2ba
```

App integration: asset `cve-2026-43499-dze2-xaa`, entry `S926U1DZE2` (international variant group, `tested=false` by default).

## 5. Relation to the Issue #10 Symptoms

The shipped Hong Kong DZE2 payload was added on 2026-08-22 at 11:20 (App commit cbc2a34), **before** that day's 20:09 fixes, including pipe gate v2:

| Fix | Commit | Significance for S926U1 |
|---|---|---|
| Cache gate 8 pages → 64 pages + per-slot reads + find_pipe_buffer inside gate | 3c3d09b (8/22 20:09) | All 9 gate failures in the logs scanned only 8 pages; slab_cache=0 on every page |
| Relaxed cache_match (any nonzero kmem_cache + strict validation) | 292cf7b (8/22 23:42) | In successful cases, pipe_buffer often resides in normal2k rather than cgroup2k |
| KernelSnitch futex_hashsize roundup alignment | a7038eb (8/23) | Correctness of the leak when online CPU counts differ |
| CFI trigger timeout/retry, tracefs slide=0 defense, etc. | 7c8d3ea / ea0552c (8/23) | 2 instances of triggered=0 in logs |
| root umh child process exit timing (black-screen reboot fix) | b02e77e (8/24) | Payload-side root-stage stability |

Key findings from the S926U1 log (465 lines; 11 complete attempts + 2 interrupted; 0 successes):

- KASLR resolution is **correct**: tracefs source, slide=0xe0000; CFI readback misc_fops = `0xffffffc0094b1140`, matching `KIMAGE+slide+ASHMEM_FOPS_OFF` exactly
- Write primitive works normally (both CFI write/read return ret=35)
- Failure point: no kmalloc-2k slab page in the 8-page window (slab_cache all zero); the same signature occurs on Hong Kong devices about one-third of the time—addressed by the 64-page scan and relaxed matching

## 6. Validation Checklist

- [x] Symbol/offset calibration (nm 103,479 + byte-for-byte verification)
- [x] p0 fingerprint generated (readback 256/256)
- [x] Build (104,128 B / sha256 recorded)
- [x] Embedded fingerprint binary validation
- [ ] **Device validation** (issue #10 / SM-S926U1, pending)

## 7. Deferred Items and Notes

- Keep `PIPE_DRAIN_SLABS` / `PIPE_RECLAIM_SLABS` at 10 (convention for all targets; 16 triggers the pipe-user-pages-soft limit)
- Keep the current App version of the root helper (`cve-2026-43499-root`; md5 `1a79f8b4…`, the intentionally restored version from b399aa5); the payload's UMH protocol is unchanged, so no replacement is needed
- If US S928U1 (e3q) upgrades to the DZE2 batch, its string-region layout should match this kernel and this payload should theoretically work as well—but its boot image was not obtained, so it is not included in the coverage; broaden the entry description if a real-world test becomes available
