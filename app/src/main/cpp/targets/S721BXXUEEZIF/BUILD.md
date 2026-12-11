# S721BXXUEEZIF target build (SM-S721B / S24 FE / r12s, **unverified**)

Target: `S721BXXUEEZIF` (Galaxy S24 FE, Exynos 2400e, One UI 9.0, kernel `6.1.162-android14-11`).

## Sources

- Kernel image: user-provided `boot.img` (AP firmware `S721BXXUEEZIF`, built 2026-09-19)
- Payload: `app/src/main/cpp/timer_samtimer.c` (EZIF/EZJ1 version), with 16 per-build constants replaced
- Calibration table: see `offsets.h` in this directory; method is documented in its header and **replay-tested on EZIF**
- Struct layout: field-by-field diff against EZIF (6.1.162/e3q), **identical** (BTF)

## Build (NDK r29, same as the shared payload)

```sh
NDK=/path/to/android-ndk-r29
$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android34-clang \
  -O2 -g -static -pthread -o libtimer timer_r12s.c
```

Artifact: `app/src/main/assets/samtimer/targets/S721BXXUEEZIF/libtimer`
(static ELF aarch64, NDK r29, API 34, with debug_info)

## Runtime

`SamTimerUserService.openAsset()` reads `samtimer/targets/<build ID>/libtimer` first,
so devices with build ID `S721BXXUEEZIF` automatically use this payload; uhexec / ksud still use the shared assets.

## Status

- ⚠️ **Not verified on a real device**: constants come from static analysis (vmlinux kallsyms + BTF + disassembly).
- Risk: if a constant does not match, the exploit may fail during the plant stage. On failure, the payload
  protects itself with `parking without reap` (do not force-kill it); a real reboot is required.
- After successful verification, update `docs/port-98260-S721BXXUEEZIF.md` and the README device table with the verified status.
