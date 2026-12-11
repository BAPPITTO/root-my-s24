# One UI 7 (BYH7) S24 Adaptation Feasibility Report

> Analysis date: 2026-08-21
> Material: `devices_ports/chc_oneui7_byh7_boot.img` (Mainland China S24, One UI 7 / Android 15)
> Conclusion first: **Feasible, but requires complete recalibration**. The kernel is also 6.1 GKI, so the vulnerability applies; build numbers differ significantly, so all symbol offsets must be re-extracted.
> **Note: Some kernel symbol extraction, offset comparisons, and feasibility analysis in this report were generated with AI assistance, and are for technical research and reference only.**

---

## 1. Kernel Information

| Item | One UI 7 (BYH7) | Current One UI 8.5 (DZF2) |
|---|---|---|
| Kernel version | **6.1.99**-android14-11-2370239 | 6.1.145-android14-11-3254743 |
| Build number | **2370239** | 3254743 |
| Model identifier | abS9210ZCU4BYH7 | abS9280ZCS6DZF2 |
| Build date | 2025-08-20 | 2026-06-11 |
| Platform | e3q (S24 series) | e3q (S24 series) |
| Compiler | clang 17.0.2 | clang 17.0.2 |
| KIMAGE_TEXT_BASE | 0xffffffc008000000 | 0xffffffc008000000 |

**Conclusion**: Both use 6.1 GKI, the e3q platform, and the same compiler → **the CVE-2026-43499 exploit chain is likely applicable**.

---

## 2. Symbol Offset Comparison (18 extracted)

| Symbol | DZF2 offset | BYH7 offset | Difference |
|---|---|---|---|
| call_usermodehelper_exec_work | 0x000d39cc | 0x000d58f4 | +0x1f28 |
| noop_llseek | 0x003a14e4 | 0x0039e594 | -0x7f50 |
| configfs_read_iter | 0x004712a4 | 0x0046d6e0 | -0x3bc4 |
| configfs_bin_write_iter | 0x004717d4 | 0x0046dc10 | -0x3bc4 |
| ashmem_ioctl | 0x00d3a314 | 0x00cd5a68 | -0x648ac |
| compat_ashmem_ioctl | 0x00d3ac4c | 0x00cd6350 | -0x648fc |
| ashmem_mmap | 0x00d3aca4 | 0x00cd63a8 | -0x648fc |
| ashmem_open | 0x00d3aed0 | 0x00cd65d4 | -0x648fc |
| ashmem_release | 0x00d3af58 | 0x00cd665c | -0x648fc |
| ashmem_show_fdinfo | 0x00d3b078 | 0x00cd677c | -0x648fc |
| anon_pipe_buf_ops | 0x01219d90 | 0x011a4490 | -0x75900 |
| ashmem_fops | 0x013d1140 | 0x0134bc98 | -0x854a8 |
| kmalloc_caches | 0x0176cbb8 | 0x016bad78 | -0xb1e40 |
| system_unbound_wq | 0x0223ae60 | 0x0214ae60 | -0xf0000 |
| nfulnl_logger | 0x016a61b8 | 0x02152a18 | +0x14ac860 |
| init_task | 0x0224f8c0 | 0x0215f040 | -0xf0880 |
| root_task_group | 0x0244cd80 | 0x0234bd80 | -0x100000 |
| sysctl_bootid | 0x026046e8 | 0x024c2628 | -0x1420c0 |

> Note: The difference for `nfulnl_logger` is unusually large (+0x14ac860) and requires review—it may refer to different symbols with the same name (.data section vs .rodata).

**Conclusion**: All offsets differ (from -0x1420c0 to +0x14ac860); **DZF2 target.h cannot be reused, and each symbol must be recalibrated**.

---

## 3. Special Symbols to Locate (requires disassembly pattern matching)

The following symbols are absent from the vmlinux symbol table (not exported/hidden); they were also located in DZF2 using memory patterns and disassembly:

| target.h macro | Description | Location difficulty |
|---|---|---|
| SELINUX_ENFORCING_OFF | `selinux_enforcing` global variable | Medium (search for references to selinux-related strings) |
| COPY_SPLICE_READ_OFF | Anonymous pipe read callback | Medium (near pipe code) |
| SLIDE_NFULNL_LOGGER_OFF | Requires review (extracted, but difference is unusual) | Low |
| SLIDE_LOGGERS_0_1_OFF | nf_loggers array | Medium |
| SLIDE_RANDOM_BOOT_ID_DATA_OFF | random boot id data | Medium |
| SLIDE_TRACEFS_WORKER_CALLER_OFF | tracefs worker call site | High (requires precise location) |
| P0_ORACLE series (probe target image, etc.) | Physical memory oracle | High |

---

## 4. Feasibility Assessment

### Positive factors ✓
1. **Vulnerability applicability**: 6.1 GKI + e3q platform + same compiler; the CVE-2026-43499 chain is intact
2. **18 core symbols extracted**: account for over 70% of target.h offsets
3. **Mature process**: DZF2 has completed the entire process once, and the workflow can be reused
4. **Fingerprint table can be generated**: p0_fingerprint is extracted from the kernel Image, and a script is available

### Risk factors ⚠
1. **Locating special symbols is labor-intensive**: 5–7 symbols, such as selinux_enforcing and copy_splice_read, require disassembly pattern matching and may take hours to days
2. **KASLR fingerprint must be regenerated**: the 32-row × 8-qword fingerprint table must be re-extracted from the BYH7 kernel
3. **Structure layouts may differ**: offsets for task_struct/pipe_buffer and others may have changed between 6.1.99 and 6.1.145
4. **No real-device verification**: the available device is DZF2 (rev 6), and **cannot be downgraded to One UI 7**; testing on a One UI 7 device is required
5. **Risk remains significant**: even after completing calibration, success on a real device is uncertain (the exploit is probabilistic)

---

## 5. Recommended Plan

```
Stage A (complete): Extract kernel → recover vmlinux → extract 18 symbol offsets
Stage B (in progress): Locate 5–7 special symbols through disassembly → generate BYH7 target.h
Stage C: Regenerate the p0_fingerprint table → compile payload
Stage D: Static verification (check offset plausibility)
Stage E (requires a real device): Test on a One UI 7 device → verify logs at each stage
```

**Current blockers**: locating special symbols in Stage B and real-device testing in Stage E (another One UI 7 device is needed, or materials must be provided by a user with One UI 7 firmware).

---

## 6. Materials

```
/home/nt/root_research/devices_ports/
├── chc_oneui7_byh7_boot.img        # One UI 7 boot partition (100MB)
└── unpacked/
    ├── kernel                      # Extracted kernel Image (36.9MB)
    └── vmlinux_byh7.elf            # ELF with recovered symbols (41.8MB) ← core calibration asset
```

**Needed next**:
1. (Optional) A One UI 7 device or additional One UI 7 firmware materials
2. Decide whether to proceed with locating special symbols in Stage B

---

> Return to [Documentation index](README.md) · [Root README](../README.md)
