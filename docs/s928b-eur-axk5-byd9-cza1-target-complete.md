# SM-S928B European S24 Ultra (e3q) AXK5 / BYD9 / CZA1 Three-Generation Firmware Batch Calibration Report

> Calibration date: 2026-10-24
> Status: **Automated calibration complete; all three payloads compile successfully and await real-device verification** (included since v3.5.2-beta.205, `tested=false`; enable "Untested payloads" in settings to see them)
> Targets: `fusion-s24u` → `src/targets/{e3q-S928BXXU4AXK5, e3q-S928BXXU4BYD9, e3q-S928BXXS4CZA1}/`
> Materials: `/home/nt/Downloads/s24uboot.img` (RAR5 archive containing three generations of boot) → renamed and archived as
>   `devices_ports/eur_oneui6.1_axk5_boot.img`, `eur_oneui7.0_byd9_boot.img`, and `eur_oneui8.0_cza1_boot.img`
>   (all signed by Samsung as `SM-S928B_EUR_XX_QKEY2`)
> Trigger: Community reports that existing S9280/Hong Kong payloads fail on European S928B devices; S928B and S9280 are **different models**,
>   and payloads cannot be shared even when build numbers match. This work covers all three European S24U generations: One UI 6.1 / 7.0 / 8.0.

---

## 1. Kernel Information

| Item | AXK5 | BYD9 | CZA1 (European) |
|---|---|---|---|
| System | One UI 6.1 / Android 14 | One UI 7.0 / Android 15 | One UI 8.0 / Android 16 |
| Kernel version | `6.1.75-android14-11-29543898-abS928BXXU4AXK5` | `6.1.99-android14-11-30958380-abS928BXXU4BYD9` | `6.1.128-android14-11-31999054-abS928BXXS4CZA1` |
| Build number | **29543898** | **30958380** | **31999054** |
| Build date | 2024-11-08 | 2025-04-14 | — |
| boot sha256 | `fa61e531…73bad8` | `67af36ff…9d41cc` | `eec1c9d2…725dd8` |
| raw ARM64 Image | 35,904,000 B | 36,952,576 B | 36,956,672 B |
| Recovered ELF | `vmlinux_axk5.elf` (40,676,597 B, 97,796 symbols) | `vmlinux_byd9.elf` (41,854,579 B, 100,386 symbols) | `vmlinux_cza1_eur.elf` (41,880,408 B, 100,747 symbols) |
| Template | CHC CZA1 (6.1.128) | CHC CZA1 (6.1.128) | TGY CZA1 (6.1.128, same build number) |

**Key point**: European CZA1 and Hong Kong CZA1 have the same build number (31999054), but **`SLIDE_NFULNL_LOGGER_OFF` differs by 8 bytes**
(European `0x0160b70d` vs Hong Kong `0x0160b705`)—they are different models (S928B vs S9280) with different `.rodata` layouts.
**Same build number ≠ same model**; this is the direct reason each target had to be recalibrated.

## 2. Calibration Method (Fully Automated)

This work adds the general-purpose calibrator `fusion-s24u/tools/calibrate_target.py`, automating Stages 1/2 of `ADAPTATION_GUIDE.md`:

1. **Symbol identity migration**: Template `target.h` `*_OFF` → `KIMAGE_TEXT_BASE + value` resolves to the symbol name in the template ELF
   → the new address of that symbol in the target ELF. This avoids reusing offsets across kernel generations; renamed symbols have candidate fallbacks
   (`ashmem_miscs` is actually `ashmem_misc` on AXK5/BYD9).
2. **Image verification** (6 items): `ashmem_misc(s)+0x10` (readback == `ashmem_fops`), `random_table+0x108`
   (readback == `sysctl_bootid`), `worker_thread+0xA0`, unique string `nfnetlink_log\0`,
   tracefs event id = `(__event_sched_blocked_reason - __start_ftrace_events)/8 + 20`.
3. **BTF validation**: Slice the kernel's built-in `__start_BTF` and measure 48 structure field offsets and structure sizes individually,
   turning the practice of "reusing template structure constants" into a verified result.
4. Generate `target.h` + `p0_fingerprint.h`, and output an audit TSV + Markdown report; exit nonzero on errors.

**Result: All three targets have 20 symbol migrations / 6 image-derived values / 112 reused values (including 48 verified by BTF) / 0 unresolved.**

## 3. Key Offsets

| Macro | AXK5 | BYD9 | CZA1 (European) |
|---|---|---|---|
| `KMALLOC_CACHES_OFF` | 0x00160e158 | 0x0016ba938 | 0x0016c08f8 |
| `INIT_TASK_OFF` | 0x00206efc0 | 0x00215f040 | 0x00215f8c0 |
| `SYSTEM_UNBOUND_WQ_OFF` | 0x00205ae68 | 0x00214ae60 | 0x00214ae60 |
| `SLIDE_NFULNL_LOGGER_OFF` | 0x01560aa4 | 0x01605b1e | **0x0160b70d** |
| `SLIDE_TRACEFS_EVENT_ID` | 106 | 106 | 106 |
| `MM_STRUCT_SZ` | 0x3c0 | 0x3c0 | 0x3c0 |

`SLIDE_TRACEFS_EVENT_ID` independently computes to 106 for all three generations (index 86 + 20), matching the Hong Kong version.
`MM_STRUCT_SZ` reuses template value `0x3c0`: BTF measurements show `sizeof(mm_struct)` is `0x3c0` across six 6.1 kernels (including 6.1.75/99/128/145/162); DZE2/EZIF payloads use `0x400` due to a historical tuning difference (both have succeeded on a real CZA1 device).

## 4. Build Verification

```bash
cd 02_exploit-project/fusion-s24u
ANDROID_NDK_HOME=/home/nt/project/samsung_root_research/06_toolchain/android-ndk-r29 \
  make TARGET=e3q-S928BXXU4AXK5 stable all   # Repeat similarly for the other two
```

| Payload | Size | sha256 |
|---|---|---|
| `cve-2026-43499-S928BXXU4AXK5` | 104,128 B | `b346f8378b1b9fd6…` |
| `cve-2026-43499-S928BXXU4BYD9` | 104,128 B | `f03dd8f25fb75592…` |
| `cve-2026-43499-S928BXXS4CZA1` | 104,128 B | `0a81f47e138df4af…` |

- All three meet the 104,128 B size constraint; **rebuilds are byte-for-byte reproducible** (sha256 unchanged)
- All 30 independently sampled offsets (target ELF `llvm-nm` address − `KIMAGE_TEXT_BASE` vs `target.h`) match
- The root daemon reuses the shared asset `cve-2026-43499-root` (27,496 B, sha256 `d2dccd05…`, byte-identical to EZIF)

## 5. App Integration

| Entry | Payload asset | System | Driver |
|---|---|---|---|
| `S928BCZA1` | `cve-2026-43499-S928BXXS4CZA1` | One UI 8.0 | `ksud-selected` |
| `S928BBYD9` | `cve-2026-43499-S928BXXU4BYD9` | One UI 7.0 | `ksud-selected` |
| `S928BAXK5` | `cve-2026-43499-S928BXXU4AXK5` | One UI 6.1 | `ksud-selected` |

- All three entries have `tested=false` (enable "Untested payloads" in settings to see them)
- The grouping follows the European-version precedent "Hong Kong/Taiwan (international versions)" (also used for EZIF and European SM-F966B Z Fold7)
- **No separate driver was built**: all three use e3q / 6.1 KMI and reuse the generic `ksud-selected`;
  At runtime, ksud replaces the module vermagic with the kernel vermagic (log: `Replaced module vermagic with kernel-required value`),
  so a generation-specific driver is not required. If the driver fails to load on a real device, build a dedicated driver with the EZIF approach using DDK.
- Entry range strings include build codes (e.g. `"CZA1 (European)"`) so `coversBuild()` can parse the 4-character build code for range validation

## 6. Verification Checklist

- [x] Symbol calibration (nm identity migration + item-by-item review)
- [x] p0 fingerprint generation (readback 256/256)
- [x] Official target builds (all 104,128 B, reproducible on rebuild)
- [x] BTF structure validation (48 items)
- [x] App entries + payload assets integrated; `compileDebugKotlin` passes
- [ ] **Real-device verification** (recommended: collect `getprop ro.build.fingerprint`,
  `cat /sys/kernel/tracing/events/sched/sched_blocked_reason/id` using the procedure in `ADAPTATION_GUIDE_FULL.md` §8)
- [ ] KernelSU-specific driver (if needed, following the EZIF `adapt-ksu.sh` approach)

## 7. Notes

- `BUILD_FINGERPRINT` remains a placeholder (`samsung/e3qoxm/e3q:<n>/CP2A.XXXXXXXX.XXX/<PDA>:user/release-keys`):
  metadata only; does not affect artifact logic. Fill it in after obtaining `getprop ro.build.fingerprint` from a real device.
- AXK5 (6.1.75) is the oldest 6.1 generation supported by this App, predating several GKI patches;
  if real-device testing fails, first suspect upstream behavior changes (pipe / `call_usermodehelper`), not offsets.
- See `devices_ports/s928b_{axk5,byd9,cza1_eur}_analysis.md` in the research repository for analysis details.

## 8. Real-Device Feedback and Fix (2026-10-25)

**Feedback**: A European user reported that **both A14 (AXK5) and A15 (BYD9) fail**; A16 (CZA1) was not tested.
Logs show that the KASLR slide is normal (`slide-kaslr-ok source=tracefs base=ffffffc0080c0000 slide=0xc0000`),
but the physrw stage always fails:

```
[-] KernelSnitch mm_struct leak failed
[-] prepare_kernel_page did not find usable nonzero source pointers
[!] pipe KernelSnitch sk_buff page leak failed   ← all 29 subsequent attempts failed
```

**Root cause: incorrect value for `MM_STRUCT_SZ`.**

It is not the BTF `sizeof(mm_struct)` (which is `0x3c0` for all 6.1 kernels), but the KernelSnitch bruteforce
**step size** (`mm_struct_candidate += MM_STRUCT_SZ`) and the divisor for the number of slab objects
(`objs_per_slab = ORDER3_SIZE / MM_STRUCT_SZ`). A step size of `0x3c0` **skips over the real mm_struct**,
making the leak fail every time; the `pipe` path uses the same step size and therefore fails as well.

All three targets inherited `0x3c0` from the CZA1 template's `APP_S928_STABLE_RACE` branch (the template comment says
both 0x3c0 and 0x400 had succeeded; 0x3c0 was "merged back" at the user's request to align with a historical built-in payload on the App mainline);
however, **EZIF, which has been verified on the same SM-S928B model,** uses **`0x400`** in that branch, as do all verified
6.1 targets (DZF2 / DZE2 / DZH3 / F741N…).

**Fix**: Changed `MM_STRUCT_SZ 0x3c0 → 0x400` in the stable branch of all three targets; all rebuilds are 104,128 B:

| target | sha256 prefix |
|---|---|
| AXK5 | `af781e89…` |
| BYD9 | `8fc8b56a…` |
| CZA1 (European) | `c1f07506…` |

> **Lesson**: The automated calibrator handles symbol migration and BTF validation, but **cannot evaluate this kind of "tuning constant."**
> When generating a new target from another template, separately verify whether `MM_STRUCT_SZ` / `SLIDE_WAITER_CORE` / `P0_KERNEL_PHYS_LOAD`
> in the `APP_S928_STABLE_RACE` conditional block match a **verified target for the same model** (here, EZIF is the closest reference).