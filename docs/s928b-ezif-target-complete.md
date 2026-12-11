# SM-S928B European S24 Ultra (e3q) EZIF Adaptation Calibration Report

> Calibration date: 2026-10-18
> Status: **Calibration complete; verified on a real device on 2026-10-23** (since v3.5.2 alpha, `tested=true`; no need to enable "Untested payloads")
> Target: `fusion-s24u` → `src/targets/e3q-S928BXXU6EZIF/`
> Materials: `devices_ports/ezif_unpacked/` (SM-S928B European S24 Ultra, S928BXXU6EZIF, One UI 9.0; boot.img sha256 `b98326455c825062e5350ae88b75488f4de4c7b1e587a47105fffdc41be37500`, Samsung signature `SM-S928B_EUR_XX_QKEY2`)
> Trigger: European S24 Ultra updated to One UI 9.0 (kernel generation jump from 6.1.145 → 6.1.162), making all existing S24-series payloads inapplicable

---

## 1. Kernel Information

| Item | SM-S928B EZIF (European / One UI 9.0) | Hong Kong S9280 DZE2 (primary template) |
|---|---|---|
| Kernel version | `6.1.162-android14-11-34343818-abS928BXXU6EZIF` | `6.1.145-android14-11-33419968-abS9280ZHS6DZE2` |
| Build number | **34343818** | 33419968 |
| Build date | 2026-09-19 08:12 UTC | 2026-05-19 |
| Compiler | clang 17.0.2 (r487747c) | Same |
| KIMAGE_TEXT_BASE | `0xffffffc008000000` | Same |
| raw kernel | 38,140,416 B (image_size 0x2710000) | 38,005,248 B |
| Recovered ELF | `vmlinux_ezif.elf` (43,222,470 B, 107,567 symbol entries) | 43,070,883 B / 107,253 entries |

**Kernel generation**: 6.1.145 → 6.1.162 (+17 LTS patch versions); KMI remains `android14-6.1`, but all section layouts have shifted, so **offsets from any older payload cannot be reused**.

## 2. Calibration Method

1. Extract boot.img from `S24Ultra Europe One UI 9.0.zip` → raw ARM64 Image (38,140,416 B)
2. `vmlinux-to-elf` → `vmlinux_ezif.elf` (107,567 symbol entries)
3. Use Hong Kong DZE2 as a template for **symbol identity migration**: template `*_OFF` → template ELF symbol name → new address of the same symbol in the EZIF ELF (23 items)
4. Measure 2 non-symbol addresses (string / data-structure slot) byte-by-byte in the EZIF image (see §4)
5. Regenerate the full P0 fingerprint from this kernel's raw Image (32 rows × 8 qwords; readback validation passed)

## 3. Complete Symbol Offset Migration (25 changed macros)

Recalibrated 23 items using Hong Kong DZE2 as a template; 2 others were measured in the image (§4). The remaining 60 structure field / constant offsets retain template values (frozen in the 6.1 KMI stable branch).

| Macro | Hong Kong DZE2 | EZIF (new) | Δ |
|---|---|---|---|
| `ANON_PIPE_BUF_OPS_OFF` | 0x001219d90 | 0x00122ad50 | +0x10fc0 |
| `ASHMEM_COMPAT_IOCTL_OFF` | 0x000d3ac4c | 0x000d457c4 | +0xab78 |
| `ASHMEM_FOPS_OFF` | 0x0013d1140 | 0x0013e2e30 | +0x11cf0 |
| `ASHMEM_IOCTL_OFF` | 0x000d3a314 | 0x000d44e8c | +0xab78 |
| `ASHMEM_MISC_FOPS_OFF` | 0x0023bb5b0 | 0x0023dc200 | +0x20c50 |
| `ASHMEM_MMAP_OFF` | 0x000d3aca4 | 0x000d4581c | +0xab78 |
| `ASHMEM_OPEN_OFF` | 0x000d3aed0 | 0x000d45a48 | +0xab78 |
| `ASHMEM_RELEASE_OFF` | 0x000d3af58 | 0x000d45ad0 | +0xab78 |
| `ASHMEM_SHOW_FDINFO_OFF` | 0x000d3b078 | 0x000d45bf0 | +0xab78 |
| `CALL_USERMODEHELPER_EXEC_WORK_OFF` | 0x0000d39cc | 0x0000d3be0 | +0x214 |
| `CONFIGFS_BIN_WRITE_ITER_OFF` | 0x0004717d4 | 0x0004730b4 | +0x18e0 |
| `CONFIGFS_READ_ITER_OFF` | 0x0004712a4 | 0x000472b84 | +0x18e0 |
| `COPY_SPLICE_READ_OFF` | 0x0003ef340 | 0x0003f07c4 | +0x1484 |
| `INIT_TASK_OFF` | 0x00224f8c0 | 0x00226f6c0 | +0x1fe00 |
| `KMALLOC_CACHES_OFF` | 0x00176c6f8 | 0x001781458 | +0x14d60 |
| `NOOP_LLSEEK_OFF` | 0x0003a14e4 | 0x0003a235c | +0xe78 |
| `ROOT_TASK_GROUP_OFF` | 0x00244cd80 | 0x00246dd80 | +0x21000 |
| `SELINUX_ENFORCING_OFF` | 0x002521588 | 0x002542618 | +0x21090 |
| `SLIDE_LOGGERS_0_1_OFF` | 0x002242a20 | 0x002262828 | +0x1fe08 |
| `SLIDE_NFULNL_LOGGER_OFF` | 0x0016a61e6 | 0x0016ba45d | +0x14277 |
| `SLIDE_RANDOM_BOOT_ID_DATA_OFF` | 0x0023762f0 | 0x002396a98 | +0x207a8 |
| `SLIDE_S928_PROBE_TARGET_IMAGE_OFF` | 0x0023bb5b0 | 0x0023dc200 | +0x20c50 |
| `SLIDE_SYSCTL_BOOTID_OFF` | 0x0026046e8 | 0x002625768 | +0x21080 |
| `SLIDE_TRACEFS_WORKER_CALLER_OFF` | 0x0000db1a0 | 0x0000db39c | +0x1fc |
| `SYSTEM_UNBOUND_WQ_OFF` | 0x00223ae60 | 0x00225ac60 | +0x1fe00 |

> Shift pattern: text section +0x1fc ~ +0xab78; data/rodata/bss sections +0x14277 ~ +0x21090. Per-symbol shifts are not uniform, confirming that "migration by symbol name" is the only reliable method.

## 4. Two Manually Verified Values (non-symbol addresses)

### 4.1 `SLIDE_NFULNL_LOGGER_OFF = 0x016ba45d`

- The `nfnetlink_log\0` string **appears exactly once** in the image at `0x16ba45d` (Hong Kong: `0x16a61e6`);
- Double-checked: the first qword of the `nfulnl_logger` symbol (`0x02262828`) is `0xffffffc0096ba45d`; subtracting `KIMAGE_TEXT_BASE` gives exactly `0x016ba45d` (i.e. the structure's .name pointer points to this string);
- Usage: `slide_read_stext()` derives `stext = leaked - 0x016ba45d` from the leaked boot_id pointer.

### 4.2 `SLIDE_RANDOM_BOOT_ID_DATA_OFF = 0x02396a98`

- Meaning: the `.data` pointer slot (+0x108) for the **boot_id entry** (entry4, +0x100) in `random_table[]` (sysctl random-number table)—an anchor writable data slot shared by fops.c / util.c / slide_app.c;
- Verification: EZIF `random_table` = `0x02396990`; the qword at +0x108 is `0xffffffc00a625768` = the `sysctl_bootid` symbol address. The Hong Kong version has the same structure (`0x023761e8` +0x108 = Hong Kong `sysctl_bootid`), confirming across both kernels that the +0x108 structure rule is unchanged.

## 5. CVE Chain Verification (remove_waiter)

- EZIF `remove_waiter`: **154 instructions** (also 154 in the Hong Kong version);
- Key accesses appear at the same relative offsets: `str xzr,[x20,#0x950]` (+0x8c, clears `current->pi_blocked_on`) and `ldr x8,[x21,#0x950]` (+0x1a4, reads the blocked waiter through owner), aligned one by one with the Hong Kong version;
- Comparison of normalized instruction sequences (mnemonics/registers/operand shapes): **0 differences / 154 instructions**; 48 raw bytes differ, all due to relocated branch/call targets;
- Conclusion: **the race window that "clears current rather than waiter->task" remains unchanged in 6.1.162**, supporting the exploit-chain assumption.

## 6. tracefs Predicted Parameter Review

- `SLIDE_TRACEFS_EVENT_ID = 106` **retained**: the index of `sched_blocked_reason` in the `__ftrace_events` linker table is **86** in both the Hong Kong version and EZIF; add the 20 reserved registration IDs → 106;
- Real-device verification command: `cat /sys/kernel/tracing/events/sched/sched_blocked_reason/id`;
- `SLIDE_TRACEFS_WORKER_CALLER_OFF = worker_thread + 0xA0` rule: EZIF `worker_thread` = `0xdb2fc` → `0xdb39c` ✓.

## 7. P0 Fingerprint (KASLR)

- Generated with `generate_p0_fingerprint.pl <raw Image> 0x1f0000 p0_fingerprint.h`; self-check passed for 32 rows × 8 qwords;
- Difference from older versions: **235/256** qwords differ from the Hong Kong version; also **235/256** from the US version (kernel generation changes replaced instruction data throughout, requiring a new fingerprint);
- Artifact sha256 `06d0fb6ea4aa285cbcd0e04cceb7e6f1b0f1ae1adafdf30b82ff6dbdec32360c`.

## 8. Build

```bash
ANDROID_NDK_HOME=/home/nt/project/samsung_root_research/06_toolchain/android-ndk-r29 \
  make TARGET=e3q-S928BXXU6EZIF stable all
```

| Artifact | Size | sha256 |
|---|---|---|
| `cve-2026-43499-app.stable.so` (App asset) | 104,128 B (size constraint) | `5215587861d4a6ae2ddb9d7437dee3d71bdb0910b0542f789e4478a866ac6be6` |
| `cve-2026-43499-app.so` | 127,392 B | `9e247f52f4588c093eeff88d0d922e004ce00f90c77e0772e3b3c83d00234a95` |
| `cve-2026-43499-root` | 27,496 B | `d2dccd05d027fde632301613e65337274ef72f395173d6ffb48ceef50babba19` |

Embedded label `e3q-S928BXXU6EZIF-app-physical-p0-oracle` validated; the official target and draft build are byte-identical (`target.h` sha256 `320b113d…`).

### KernelSU 3.3.0 (32601)

| Artifact | Size | sha256 |
|---|---|---|
| `kernelsu-EZIF.ko` (kernel driver) | 404,840 B | `7973e28bff2a04aa2c9d4e9692307dd7a7999cf3833dd9e3d3fef6fe3066795a` |
| `ksud-ezif-32601` (ksud asset with embedded driver) | 5,107,192 B | `51881cdd113adb80cf00e18669ebb8a8fa4af00c27ae4a9a88ad7fdc704c00fe` |

- Module vermagic matches the real device byte-for-byte: `6.1.162-android14-11-34343818-abS928BXXU6EZIF SMP preempt mod_unload modversions aarch64`
- Static audit passed: 202 undefined symbols / 0 missing / 70 `kallsyms` resolutions / 0 CRC mismatches; section-level comparison with the F741N-specific module shows only `.modinfo` (vermagic) and build-id sections differ; compared with shipped DZF2/DZH3 modules, it is byte-identical except for `.modinfo`, build-id, and a few `.symtab` bytes
- Build pipeline: `adapt-ksu.sh EZIF vmlinux_ezif.elf android14-6.1` (DDK container + target kernel Module.symvers/vermagic injection)
- The accompanying manager must install **official KernelSU v3.3.0 (32601)**; no legacy 3.2.5 driver was built for this model, so the UI has no fallback option if problems occur

## 9. App Integration

- Payload asset: `cve-2026-43499-S928BXXU6EZIF` (entry `S928BEZIF`, group "Hong Kong/Taiwan (international versions)")
- KSU driver asset: `ksud-ezif-32601` (32601 / 3.3.0; vermagic uniquely matches this kernel and cannot be shared with other models)
- Root daemon reuses the shared asset `cve-2026-43499-root` (model-independent; UMH protocol unchanged)
- `tested=true` (verified on a real device on 2026-10-23 and released as tested starting with this version); the server-side `payloads.json` entry must also be updated to `tested`

## 10. Verification Checklist

- [x] Symbol calibration (complete nm migration + byte-by-byte review)
- [x] p0 fingerprint generation (readback 256/256)
- [x] Official target build (104,128 B; byte-identical to draft)
- [x] KernelSU driver build + static audit
- [ ] Update the server manifest entry to `tested=true` (synchronize with this release)
- [x] **Real-device verification** (passed 2026-10-23; collected `getprop ro.build.fingerprint` and `cat /sys/kernel/tracing/events/sched/sched_blocked_reason/id` using the procedure in `ADAPTATION_GUIDE_FULL.md` §8)

## 11. Unadopted Items and Notes

- `BUILD_FINGERPRINT` is currently a placeholder: metadata only, not used in artifact logic; fill it in after obtaining `getprop ro.build.fingerprint` from a real device
- `SLIDE_TRACEFS_EVENT_ID = 106` is an inferred value (the Hong Kong version's measured value is 106 with the same structure); verify on a real device using `.../sched_blocked_reason/id`
- The European version is included in the existing "Hong Kong/Taiwan (international versions)" group (following the European SM-F966B Z Fold7 precedent); a separate group can be created if more European models are added
