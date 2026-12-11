# DZJ3 target build

Target: `S9280ZCS6DZJ3` (SM-S9280 CHC / e3q / 6.1.145).

Payload source:
- Based on the SamTimer 98260 chain; source and full build instructions:
  https://github.com/Reallyliked21/galaxy-s24u-dzj3-temp-root
- `offsets.h` in this directory contains the DZJ3 calibration constants; the payload is built using this header.

Build (NDK r29):

```bash
export ANDROID_NDK_HOME=/path/to/android-ndk-r29
$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/\
aarch64-linux-android34-clang \
  -O2 -fPIC -shared -s -Wl,--build-id=none \
  -o libtimer timer-dzj3-apk.c
```

Build flags:
- NDK r29
- ABI arm64-v8a / API 34
- `-O2 -fPIC -shared -s -Wl,--build-id=none`

- Runtime compatibility (RootMyS24 `SamTimerUserService`):
- The asset is staged to `/data/local/tmp/w/libtimer`.
- Started with `libtimer umhpipe`.
- The payload creates `/data/local/tmp/samtimer` and copies ksud from the shared asset path
  `/data/local/tmp/.ksud-stage`.
- UMH uses `/system/bin/sh` and the action script embedded in the payload; it does not depend on the shared
  `uhexec`/`umh_action.sh`；
- Therefore, the target directory only needs `libtimer`; no extra `uhexec`/`ksud` is required.

- Payload:
- Name: `libtimer`
- Size: 2,228,648 B
- SHA-256：`8989511991779fa0eefa68bcde0373ff36737b228a617e9e2c0851edf5386539`


## Verified

- After manually staging to `/data/local/tmp/w` as SamTimerUserService does, `libtimer umhpipe` returns `KSU_LOADED`, `kernelsu` is live, and `su` has uid 0.
