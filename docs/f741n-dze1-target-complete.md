# Korean SM-F741N DZE1 (b6q) Adaptation Calibration Report

> Calibration date: 2026-10-18
> Status: **Verified successful** (tested by a Korean user in beta.191, issue #16; released as tested starting in v3.5.1)
> Target: `fusion-s24u` → `src/targets/b6q-F741NKSS4DZE1/`
> Source: `devices_ports/f741n_unpacked/` (Korean SM-F741N Z Flip6, F741NKSS4DZE1, boot.img sha256 `0037d7ebd4f19cf858c471f22507947aa3087ac51d276f87700e87d2f86ce8c0`)
> Trigger: request for help from a Korean user — F741N previously had no matching payload or KernelSU driver

---

## 1. Kernel Information

| Item | Korean F741N DZE1 | US S926U1 DZE2 (comparison) |
|---|---|---|
| Kernel version | `6.1.145-android14-11-33418572-abF741NKSS4DZE1` | `…-33419968-abS926USQS6DZE2` |
| Build number | **33418572** | 33419968 |
| Build time | 2026-05-15 05:58 UTC | 2026-05-18 08:39 UTC |
| Compiler | clang 17.0.2 (r487747c) | Same |
| KIMAGE_TEXT_BASE | `0xffffffc008000000` | Same |
| boot.img | 100,663,296 B | 100,663,296 B |
| raw kernel | 38,005,248 B | Same |
| Recovered ELF | `vmlinux_f741n_dze1.elf` (43,070,883 B, 107,253 symbol records) | — |

**Same kernel branch as US DZE2** (same clang and KIMAGE, build number differs by 1396), compiled 3–4 days earlier than the two DZE2 reference devices.

## 2. Calibration Method

1. `magiskboot unpack` → raw kernel (38,005,248 B)
2. `vmlinux-to-elf` → `vmlinux_f741n_dze1.elf` (107,253 symbol records)
3. Full symbol comparison against US/Hong Kong ELF files: `llvm-nm -n --defined-only` extracted all `(name,type) → addr` entries, aligned by `name+type` (103,520 keys)
4. Non-symbol constants (strings, pointer tables) checked byte-for-byte against the original Image
5. Regenerated the p0 fingerprint from this kernel's original Image (with the script's built-in readback validation) and verified it byte-for-byte against the ELF

## 3. Calibration Findings

### 3.1 Full Symbol Comparison (vs. US DZE2): Only 2 of 103,520 Symbols Differ

| Symbol | F741N | US S926U1 | Difference |
|---|---|---|---|
| `task_index_to_char.state_char` | `0xffffffc009717c0e` | `0xffffffc009717be0` | +0x2e |
| `zero_mask` | `0xffffffc009707c98` | `0xffffffc009707c6a` | +0x2e |

Both are `.rodata` string constants used for printing; **code/data sections and function/variable addresses match 100%**.

Compared with the Hong Kong version: 6 string-label differences (five by 0x2e, one by 0x3c), following the known pattern of an overall `.rodata` string-region shift between US and Hong Kong variants.

### 3.2 Only Offset Requiring Verification: SLIDE_NFULNL_LOGGER_OFF

| Kernel | `"nfnetlink_log"` offset in Image |
|---|---|
| **Korean F741N (this target)** | **`0x016a61b8`** |
| US DZE2 (e2q-S926USQS6DZE2) | `0x016a61b8` (match) |
| Hong Kong DZE2 (e3q-S9280ZHS6DZE2) | `0x016a61e6` |

> Verification: double-checked using the original Image bytes and the first qword pointer in the `nfulnl_logger` structure. F741N matches the US address, so the US template can be reused unchanged; if reusing the Hong Kong template, change it to `0x016a61b8`.

### 3.3 p0 Fingerprint: Regenerated for the F741N Kernel

- 32 rows × 8 qwords; **256/256 match** the Hong Kong fingerprint; differs from the US fingerprint by **1 qword**:
  - Row `slide=0xa0000`, second qword: Hong Kong/F741N `0x9106d0219000b001` → US `0x9105e0219000b001`
- Readback validation passed for 256/256; regenerating from the US kernel through the same pipeline matched the repository's existing `e2q` fingerprint byte-for-byte (pipeline reliability validation)

### 3.4 Key Anchors and CVE Chain Prerequisites (Compared Across All Three Kernels; All Match)

- Anchor symbols (relative to KIMAGE_TEXT_BASE): `call_usermodehelper_exec_work` `0xd39cc`, `anon_pipe_buf_ops` `0x1219d90`, `ashmem_fops` `0x13d1140`, `kmalloc_caches` `0x176c6f8`, `system_unbound_wq` `0x223ae60`, `nfulnl_logger` `0x2242a20`, `init_task` `0x224f8c0`, `root_task_group` `0x244cd80`, `selinux_state` `0x2521588`, `sysctl_bootid` `0x26046e8`
- The `remove_waiter` disassembly (offset `0x0111fcb8`, 0x268 bytes) is byte-for-byte identical; the race window that clears `current->pi_blocked_on` rather than `waiter->task->pi_blocked_on` is also present on F741N (full-path verification is in section 5 of the research repository analysis report)

## 4. Build

```bash
ANDROID_NDK_HOME=/home/nt/project/samsung_root_research/06_toolchain/android-ndk-r29 \
  make TARGET=b6q-F741NKSS4DZE1 app stable
```

| Artifact | Size | sha256 |
|---|---|---|
| `cve-2026-43499-app.stable.so` (App asset) | 104,128 B (size constraint) | `cf0de020ee3bb1b3b9c16ced1ac5cc7193654087b199c9535d9e7a9cdd63e3ac` |
| `cve-2026-43499-app.so` | 127,392 B | `9cd2b36f8195816a41c3c6a181750a613e46eb5176403cc5173ffb230fad9513` |
| `cve-2026-43499-root` | 27,496 B | `d2dccd05d027fde632301613e65337274ef72f395173d6ffb48ceef50babba19` |

Embedded label `b6q-F741NKSS4DZE1-app-physical-p0-oracle` validation passed; it is byte-for-byte identical to the draft build.

### KernelSU 3.3.0 (32601)

| Artifact | Size | sha256 |
|---|---|---|
| `kernelsu-F741N.ko` (kernel driver) | 404,840 B | `e201114262160262e09134e6f972ee25601c5a819f428a5579eea75d18f05d3c` |
| `ksud-f741n-32601` (ksud asset with embedded driver) | 5,107,192 B | `f8648635d401a72aa8687bd5d6db0b8e84c2fe01e5c251c228b2e4e6c3852a23` |

- Module vermagic matches the physical device byte-for-byte: `6.1.145-android14-11-33418572-abF741NKSS4DZE1 SMP preempt mod_unload modversions aarch64`
- Static audit passed: 202 undefined symbols / 0 missing / 70 `kallsyms` resolved / 0 CRC mismatches; section-level comparison with the shipped DZF2 module is byte-for-byte identical except for a few bytes in `.modinfo` (vermagic), build-id, and `.symtab`
- Install the **official KernelSU v3.3.0 (32601)** manager; no legacy 3.2.5 driver was built for F741N, so the interface has no fallback option if problems occur

## 5. App Integration

- Payload asset: `cve-2026-43499-F741NKSS4DZE1` (entry `F741NDZE1`, "Korean" group)
- KSU driver asset: `ksud-f741n-32601` (32601 / 3.3.0; vermagic uniquely matches this kernel and must not be shared with other models)
- Root daemon uses the shared `cve-2026-43499-root` asset (device-independent; UMH protocol unchanged)
- `tested=true` (starting in v3.5.1, physical-device validation passed in beta.191, issue #16); the `F741NDZE1` entry in server-side `payloads.json` was also updated to `tested=true`

## 6. Validation Checklist

- [x] Symbol calibration (nm 103,520 + byte-for-byte verification)
- [x] p0 fingerprint generated (readback 256/256)
- [x] Production target built (104,128 B; byte-for-byte identical to the draft)
- [x] KernelSU driver built + static audit
- [x] Server manifest entry configured (`tested=false`, minVc=186; `builds` narrowed to the three carrier builds for this model to avoid adjacent models appearing in statistics)
- [x] **Physical-device validation** (passed according to Korean user feedback in beta.191, issue #16)

## 7. Deferred Items and Notes

- Keep `PIPE_DRAIN_SLABS` / `PIPE_RECLAIM_SLABS` at 10 (convention for all targets)
- `BUILD_FINGERPRINT` is currently a placeholder (`BP4A.XXXXXXXX.XXX`): metadata only, does not affect artifact logic; fill it in after obtaining `getprop ro.build.fingerprint` from the physical device
- This target directly reuses the US template (all `*_OFF` values unchanged); overall raw Image differences (F741N vs. US: 451,363 B / 15,911 ranges) do not affect the symbol address table—the portions used for exploit calibration match exactly, with remaining risk centered on on-device race success rate
