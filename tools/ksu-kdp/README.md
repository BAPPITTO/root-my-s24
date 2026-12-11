# ksu-kdp: KernelSU 3.3.1 + Samsung KDP patches (experimental)

KernelSU 3.3.x driver for devices that need module staging or a soft reboot without a real reboot.

## Patch sources

The two patches under `patches/` come from the community project
[Reallyliked21/dzj3-ksu-331-kdp](https://github.com/Reallyliked21/dzj3-ksu-331-kdp)：

| File | Purpose |
|---|---|
| `0001-samsung-kdp.patch` | KDP/RKP/DEFEX compatibility layer (kprobe hook `task_defex_enforce`, `no_patch_text`, late-load staging, etc.) |
| `0002-soft-reboot-module-effective.patch` | Changes `soft_reboot()` to rerun post-fs-data and service, then restart zygote; this avoids a real reboot on KDP |

License: KernelSU is GPL-3.0; the patch upstream states that its Samsung patches derive from BakaSU (MIT). Retain `LICENSE` and this notice when redistributing.

## Build

`.github/workflows/ksu-kdp.yml` (manually dispatched):

1. Check out KernelSU `v3.3.1`.
2. Apply the two patches.
3. Build the LKM in the DDK image `ghcr.io/ylarod/ddk-min:android14-6.1-20260313`,
   setting `kernel.release`/`UTS_RELEASE` for the target and adding the `module_layout` CRC `0xea759d7f` to `__versions`.
4. Embed the LKM in ksud and cross-compile for aarch64 with cargo.
5. Artifacts: `lkm-<target>` / `ksud-<target>`.

## Why only one ksud build is needed

KernelSU v3.3.1 late-load uses `ksuinit::load_module()` (userspace relocation + `init_module`).
If vermagic does not match, it **reads the target vermagic from the kernel log, rewrites the in-memory module, and retries**.
The `module_layout` CRC is set to the Samsung kernel's value at build time.
Therefore, builds with the same KMI (`android14-6.1`; DZJ3 / One UI 9) can share one ksud.

Corresponding App asset: `app/src/main/assets/samtimer/ksud-331-kdp` (the `ksud-331-kdp` option).

## Companion manager

Official **KernelSU v3.3.1** (driver 32680). Not compatible with the 3.2.5 or 3.3.0 manager.

## Risks

- Experimental feature: loads a custom-built kernel module; failure may cause a panic or reboot.
- Do not use as the default driver on versions other than DZJ3 (One UI 9) until verified on a real device.
