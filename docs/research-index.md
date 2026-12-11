# S9280 Bootloader-Unlock-Free Root Research Index

> Compiled: 2026-08-17. Organized by "research stage" for easy reference.

## 1. Firmware and kernel (Stage 1)

| File | Description |
|---|---|
| `s9280_port/boot_dzf2.img.lz4` | Raw boot partition image extracted from AP firmware (22MB) |
| `s9280_port/boot_dzf2.img` | Decompressed boot image (100MB; can be unpacked with magiskboot unpack) |
| `s9280_port/kernel_dzf2_raw` | Decompressed kernel image (38MB, raw zImage bytes) |
| `s9280_port/vmlinux_dzf2.elf` | **Core asset**: ELF restored with vmlinux-to-elf, containing all symbols (43MB) |
| `s9280_port/p0_fingerprint_dzf2.h` | KASLR slide fingerprint (32 lines × 8 qwords; device-verified 32/32) |

Firmware version: S9280ZCS6DZF2 (One UI 8.5, 2026-06), kernel `6.1.145-android14-11-3254743-abS9280ZCS6DZF2`.

## 2. Exploit project (Stage 3)

| Path | Description |
|---|---|
| `s9280_port/fusion-s24u/` | Exploit source project (S24 adaptation of the IonStack reference implementation) |
| `.../src/targets/e3q-S9280ZCS6DZF2/target.h` | **S9280 adaptation configuration** (corrected offsets/constants) |
| `.../build/e3q-S9280ZCS6DZF2/cve-2026-43499-app.stable.so` | Final payload (104128B, bundled in the app) |
| `.../build/e3q-S9280ZCS6DZF2/cve-2026-43499-root` | Root helper (27072B, su_daemon) |
| `s9280_port/fusion_s24u.tar.gz` | Packaged project backup |

## 3. On-device diagnostic tools (Stage 4 troubleshooting)

| File | Description |
|---|---|
| `s9280_port/pipe_test.c` + binary | F_SETPIPE_SZ behavior diagnostics (quota/limit determination) |
| `s9280_port/ksu_test.c` + binary | KernelSU driver detection (reboot-magic syscall + ioctl) |
| `s9280_port/pipe_android61.c` | Android 6.1 kernel pipe.c source (for comparison with disassembly) |
| `s9280_port/last_kmsg_panic.log` | **Key crash log**: list_del BUG (evidence of a worklist race) |

## 4. Reference research (Stage 0)

| Path | Description |
|---|---|
| `~/rootmygalaxy/Root-My-Galaxy/` | S25U bootloader-unlock-free root reference project (app side) |
| `~/rootmygalaxy/Root-My-Galaxy-Payloads/` | Payload repository: PORTING.md, S928U1.md, and device-specific kdp modules |
| `.../kernelsu/` | KernelSU v3.2.5 device variants (e3q-S928U1-kdp, etc.) |
| `~/rootmygalaxy/CyberMeowfia/` | IonStack source (exploit principles) |
| `~/rootmygalaxy/coolapk-s9280-solution/` | Coolapk tool (the community has success reports; its 16/16 failures at preparing-memory are more likely environmental—leftover processes contaminate the pipe_bufs quota—than offset errors) |
| `~/root_research/*.md / *.json` | fusion_s24u.md, od4_* (odin4 analysis), rmgp_* (RMG issues) |

## 5. Toolchain (Stages 1/3)

| Path | Description |
|---|---|
| `~/sam85/tools/` | samloader (firmware download), odin4 (Thor protocol flashing, with 4 local fixes), magiskboot, adb |
| `~/sam85/scripts/` | flash.sh / repack_kernel.sh / make_abl_only.sh, etc. |
| `s9280_port/android-ndk-r29/` | NDK r29 (build payloads / diagnostic tools) |
| `s9280_port/android-14/` | build-tools (apksigner) |
| `s9280_port/*.keystore` | Local signing material; never store the key or its passwords in this repository |

## 6. Release artifacts

| Path | Description |
|---|---|
| `~/AndroidStudioProjects/RootMyS9280/` | App project (v1.6, open source) |
| `s9280_port/modules/` | Zygisk-Next / LSPosed / KnoxPatch modules |
| `s9280_port/blog_images/` + `blog_s9280_root.md` | Blog and images |
| `s9280_port/KernelSU_v3.2.5_32525-release.apk` | KernelSU Manager (official) |

## 6.5. Run-log analysis and external findings (added 2026-08-22)

| File | Description |
|---|---|
| `run-log-analysis.md` | **Line-by-line comparison of S9280 DZF2 success vs OneUI7 BYH7 failure** (including correction of the struct page offset root-cause analysis) |
| `sm-s9380-rmg-root-experience.md` | **Field experience with temporary Root on mainland China SM-S9380 ZCSCCZG1** (archived Coolapk article): CVE-2026-43499 principles, complete exploit chain, firmware profile porting offsets (STRUCT_PAGE_*), 120s boot quiet-window timing, Shell/App domain differences, failure criteria for the P0/FOPS gates, and stable parameter baseline |

> Current BYH7 failure root cause (corrected 2026-08-22): incorrect `struct page` field offsets (the `cache08=fffffffe...` vmemmap address signature); verify the four values, including `STRUCT_PAGE_SIZE=0x40` and `STRUCT_SLAB_CACHE_OFF=0x08`, against 6.1.99 BTF. The out-of-range `object_index=28` is an occasional, non-fatal difference.

## 7. Key findings

1. **S9280 and S928U1 kernel symbols match at 16/17**; the only difference is `kmalloc_caches`: 0x176cbb8 (mainland China) vs 0x176c6f8 (US)
2. **F_SETPIPE_SZ EPERM is not a kernel restriction**: a leftover `cve43499-hold` process contaminates the pipe_bufs quota for uid 2000 (this also explains the Coolapk tool's 16/16 failures at preparing-memory as an environmental issue, not an offset error; community success reports support this)
3. **Worklist race**: concurrent driver queueing while injecting a workqueue → orphaned work → `__list_del_entry_valid` BUG during cancel_work_sync → panic (fixed by "rechecking before injection")
4. **Evidence that KNOX remains intact**: `ro.boot.warranty_bit=0` + `verifiedbootstate=green` (flashing official firmware does not trip the fuse)
5. Standard GKI kernelsu.ko can be loaded on mainland China firmware (version 32525); the kdp variant is an alternative

---

> Back to [Documentation Center](README.md) · [Root README](../README.md)
