# RootMyS24 Technical Principles

> Technical background for users and developers: why this app can obtain root without unlocking the bootloader, what each step does, and what the risks are.
> See the research repository for complete research notes (vulnerability cause, exploit-chain source comparison, and protection-bypass details):
> [VULNERABILITY_ANALYSIS.md](https://github.com/NanoTurtle1145/samsung-root-research/blob/main/VULNERABILITY_ANALYSIS.md)。

## The Principle in One Sentence

Exploit the kernel vulnerability **CVE-2026-43499** (a kernel-stack use-after-free in rtmutex) to obtain arbitrary physical memory read/write, then bypass KASLR, downgrade SELinux, execute a helper as root, and finally load the KernelSU driver for temporary root. The bootloader is never touched, and the KNOX e-fuse is not blown.

## What Is the Vulnerability?

`remove_waiter()` in `kernel/locking/rtmutex.c` has an incorrect cleanup path: instead of clearing the `pi_blocked_on` back-pointer of the actual waiter, it mistakenly clears that of the current task. As a result, the waiter's `task_struct` retains a dangling pointer to a **freed kernel stack**—a kernel-stack UAF.

Trigger: three threads use `FUTEX_CMP_REQUEUE_PI` to construct a deadlock rollback in a priority-inheritance chain, forcing the kernel down the incorrect path.

## What Happens After Tapping "Start Root" in the App?

```
[1] Stage payloads      Write the exploit/helper/ksud trio to /data/local/tmp
[2] Trigger vulnerability  Inject LD_PRELOAD into /system/bin/sh; three threads construct a PI-chain deadlock rollback
[3] Reuse stack          pselect6 reuses the freed kernel stack and forges rt_mutex_waiter on the stack
[4] Recover KASLR        tracefs events leak kernel addresses (or fall back to physical fingerprint scanning)
[5] CFI table rewrite    Rewrite ashmem's fops function pointer → obtain a stable kernel read/write primitive
[6] SELinux downgrade    Physically write zero to selinux_state.enforcing
[7] Execute as root      Inject into workqueue via call_usermodehelper → run helper as root
[8] Load KernelSU        ksud late-load loads the KernelSU driver into the kernel
```

## Why Bootloader Unlocking Is Not Required

Unlocking the BL requires flashing the device and changing the root-of-trust state. This project uses **runtime exploitation** instead: the kernel is the same on every boot, and the vulnerability window is open only for a limited time after boot (the boot quiet window). Once the window closes, simply reboot. The bootloader therefore remains locked, the KNOX e-fuse remains 0, and `verifiedbootstate` remains green.

## Why Root Is Temporary

The exploit does not modify any persistent partition—the bytes in the kernel, system, and vendor partitions remain unchanged. The KernelSU driver is injected at runtime (late-load) and disappears after reboot. This is also the purpose of the security research: run the app again after each reboot to reload it, and the device can always return to its "unrooted" state.

## Risk Notice

- **Probabilistic success**: the vulnerability window is race-based, so multiple attempts may be needed (the app automatically retries 30 times by default).
- **Crash risk**: a kernel-level race may trigger a panic reboot (logs are written to disk in real time and automatically recovered after reboot).
- **Do not upgrade the system**: new firmware will fix the vulnerability, rendering this tool ineffective.
- For learning, research, and maintenance of your own devices only; do not use for illegal purposes.

## Source Code for Each Stage

| Stage | Source (`02_exploit-engineering/fusion-s24u/src/` in the research repository) |
|---|---|
| Payload supervision and retry | `preload.c` |
| Physical read/write primitive / cache gate | `pipe.c` |
| pselect stack reuse / CFI table rewrite | `fops.c` |
| KASLR slide recovery | `slide.c` |
| SELinux downgrade / workqueue injection / root execution | `root.c` |
| Root daemon | `su_daemon.c` |
| Firmware-specific symbol offsets | `targets/<target>/target.h` |

## Further Reading

- Research repository: [samsung-root-research](https://github.com/NanoTurtle1145/samsung-root-research)
  - [VULNERABILITY_ANALYSIS.md](https://github.com/NanoTurtle1145/samsung-root-research/blob/main/VULNERABILITY_ANALYSIS.md) (vulnerability analysis)
  - [RUN_LOG_ANALYSIS.md](https://github.com/NanoTurtle1145/samsung-root-research/blob/main/RUN_LOG_ANALYSIS.md) (interpreting success/failure logs)
- Vulnerability research source: [CVE-2026-43499](https://github.com/IonStack/CVE-2026-43499) (IonStack / NebuSec)

---

> Back to [Documentation Home](README.md) · [Root README](../README.md)
