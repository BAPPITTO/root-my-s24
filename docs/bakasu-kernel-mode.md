# BakaSU Kernel Mode (Experimental)

The RootMyS24 Settings card adds a **“BakaSU Kernel (Experimental)”** toggle. When enabled, the root flow replaces KernelSU with
the BakaSU kernel module (adapted for Samsung KDP/RKP/DEFEX):

| Item | KernelSU mode | BakaSU mode |
|---|---|---|
| root daemon | `cve-2026-43499-root` | `cve-2026-43499-root-bakasu` |
| late-load driver | `ksud-selected` etc. | `ksud-bakasu-dzh3` (bundled DZH3 module) |
| Manager | `me.weishu.kernelsu` | `com.resukisu.resukisu` (automatically installed) |
| Kernel | KernelSU LKM | BakaSU LKM (uapi4/35171, Samsung-adapted) |

## Verified environment

- SM-S9280 / `S9280ZCS6DZH3` / kernel `6.1.145-android14-11-3254743-abS9280ZCS6DZH3`
- Manager v4.2.0-rc3 (35171), kernel driver 35171/5; displays “Working / LKM / Jailbreak mode”
- Superuser access and module installation work

## Notes

- The root flow must be run again after each reboot (late-load is not persistent, same as KernelSU mode);
- **Do not tap the Manager's “Install/Flash” page** (it writes to boot and could brick the device); install modules from the “Modules” page;
- The `selinux_hide` feature is unavailable (RKP prohibits live text patching); the log contains
  `Failed to set feature selinux_hide`, which does not affect use;
- See the separate repository for the build, source, and scripts: <https://github.com/NanoTurtle1145/BakaSU-S9280>.

## Resource changes

- `assets/ksud-bakasu-dzh3`: ksud with the Samsung-adapted module bundled (4.37 MB)
- `assets/cve-2026-43499-root-bakasu`: root daemon adapted for the BakaSU package name/environment
- `assets/bakasu-manager.apk`: BakaSU Manager v4.2.0-rc3 (9.3 MB, automatically installed during the root flow)
