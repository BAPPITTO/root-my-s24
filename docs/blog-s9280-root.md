---
title: "S24 Ultra China-Region Bootloader-Unlocked-Free Root in Practice: A Temporary Privilege Escalation Method Based on CVE-2026-43499"
date: 2026-08-17
categories: [Android, Security Research]
tags: [S9280, CVE-2026-43499, KernelSU, bootloader-unlocked-free-root]
---

# S24 Ultra China-Region Bootloader-Unlocked-Free Root in Practice

> This article documents the complete process of obtaining temporary root on a Samsung Galaxy S24 Ultra (SM-S9280, China region) **without unlocking the bootloader or blowing the KNOX fuse**: from choosing an approach and understanding the vulnerability chain to pitfalls encountered while adapting kernel constants, and the final result as a one-tap Android app.

---

## 1. Background: Why Bootloader-Unlocked-Free Root Is Needed

Unlocking the bootloader on China-region Samsung devices comes at a very high cost: unlocking blows the KNOX e-fuse irreversibly, permanently disabling some features (Secure Folder, Samsung Health, Samsung Pay, and others). Samsung's rev bit (SW REV) mechanism also makes downgrading or using custom kernels extremely difficult—once new official firmware burns the rev bit to a higher value, no older bootloader can be flashed again.

My device went through a series of "experiments": starting with rev-4 One UI 8.0, I flashed 8.5 and the rev bit was burned to 6. The official bootloader relocked, and all custom kernels were blocked by AUTH checks. At that point, **the only remaining route was a kernel vulnerability**—escalating privileges at runtime without touching the bootloader.

## 2. Approach Selection: CVE-2026-43499

After research, I selected **CVE-2026-43499**: a kernel RCE achieved through a browser/app-domain race condition, with a reference implementation verified on the Galaxy S24 series (e3q platform). The core chain:

1. **Recover the KASLR slide**: recover the kernel base through a tracefs side channel and locate symbols
2. **Prepare pipe memory**: use pipe-page rearrangement and an mm-structure leak to obtain controllable kernel memory
3. **CFI/physical-memory oracle**: obtain arbitrary kernel read/write through fops routing and pipe pages
4. **Root privilege escalation**: forge `call_usermodehelper` work and inject it into the system workqueue to execute a payload as root
5. **KernelSU late-load**: load kernelsu.ko as root; KernelSU Manager then handles root management and the module ecosystem

![App Home Screen](01-home.png)
*Figure 1. RootMyS9280 app home screen*

## 3. Pitfalls Encountered During Adaptation

The vulnerability chain itself is publicly documented; the real engineering effort lies in **adapting it to specific firmware**. Here are some of the most memorable pitfalls:

### 1. `kmalloc_caches` Offset: Builds on the Same Platform Can Differ Drastically

Although the S928U1 (US) and S9280 (China-region) on the e3q platform both use a 6.1.145 GKI kernel, their **build numbers differ** (33419968 vs 3254743), and the `kmalloc_caches` offsets are completely different (0x176c6f8 vs 0x176cbb8). Many "universal tools" in circulation simply reuse the US offset, causing all 16/16 attempts on the China-region model to fail during memory preparation. This was the first issue that needed correction.

### 2. F_SETPIPE_SZ EPERM: Not a Kernel Restriction, but Quota Exhaustion by a Leftover Process

The exploit needs to expand pipes to 32 slots during preparation, but the device repeatedly returned `F_SETPIPE_SZ: Operation not permitted`. I initially suspected a Samsung kernel restriction; disassembling `pipe_fcntl` confirmed that **the kernel logic was completely standard** (the 1 MB pipe-max-size and 16384-page soft limit were both normal). The cause was a `cve43499-hold` process left behind by a previous failed exploit attempt, holding 480 expanded pipes and exhausting the `pipe_bufs` quota for uid 2000. After `kill`ing the leftover process, the stress test recovered from failing after 261 pipes to passing all 400/400.

![Run Log](02-log.png)
*Figure 2. App run log (summary progress only in coarse mode)*

### 3. worklist Race: A "Time Bomb" When Injecting into the workqueue

During the root stage, when forged work is injected into the `system_unbound` pool's worklist, if **the display driver queues real work at exactly the same time**, the exploit's overwrite of the list head can turn the real work into an "orphan"—it remains PENDING after the list is disconnected, and the next `cancel_work_sync` (for example, during a screen refresh) triggers a `__list_del_entry_valid` BUG and an immediate panic. This was the cause of several "root succeeded, then the device rebooted minutes later" incidents.

Fix: **recheck immediately before injection that the worklist is still empty**; if real work was queued in the meantime, roll back the counter and abandon the current attempt. Keeping the screen off during execution (so the display driver remains quiet) largely eliminates this source of crashes.

### 4. KDP and Module Selection

Samsung kernels have KDP/RKP/DEFEX defenses. The standard GKI `kernelsu.ko` can load and respond on the China-region model (version 32525), while the official reference (S928U1) uses a variant patched for Samsung KDP. The standard module currently works normally on the China-region model, with the KDP variant as an alternative.

## 4. Usage

1. Install and start Shizuku (wireless or wired ADB authorization).
2. Open the app and tap "Start Root" (running with the screen off is recommended).
3. Wait for the log to show `Temporary root obtained`.
4. Install KernelSU Manager (v3.2.5), force-stop it, then reopen it; it should show "Working \<LKM\> [Jailbreak Mode]".
5. Install modules as needed: Zygisk-Next → LSPosed → KnoxPatch (to restore KNOX features such as Secure Folder).

![KernelSU Manager Status](05-ksu-manager.png)
*Figure 3. KernelSU Manager showing the driver loaded (Jailbreak Mode)*

![KernelSU Module List](06-ksu-modules.png)
*Figure 4. Module list: Zygisk-Next / LSPosed / KnoxPatch, etc.*

![About Page](03-about-top.png)
*Figure 5. About page: version information and dynamic KNOX status detection*

![Source Code and License Notices](04-about-license.png)
*Figure 6. Source code and license notices: tap an entry to open the repository or view the full license*

## 5. Notes

- **Stay on DZF2; do not upgrade**: new firmware will fix CVE-2026-43499.
- The exploit is probabilistic: retry several times after a failure, and restart the phone if necessary (the cumulative success rate increases with retries).
- Keeping the screen off during execution is recommended; freezes or reboots during execution are normal kernel-exploit behavior.
- **Run the app again after every phone reboot** (the bootloader remains locked, so the kernel module cannot persist).
- This method does not blow the KNOX fuse: the e-fuse remains unchanged (`ro.boot.warranty_bit` can be checked live in the app's settings).

## 6. Acknowledgments

- Public CVE-2026-43499 security research by [IonStack / NebuSec]
- The bootloader-unlocked-free root reference project [Root-My-Galaxy](https://github.com/BuSung-dev/Root-My-Galaxy)
- [KernelSU](https://github.com/tiann/KernelSU) and the Zygisk-Next / LSPosed / KnoxPatch ecosystem

## 7. Source Code

The project is open source (GPL-3.0): [github.com/nanoturtle1145/root-my-s9280](https://github.com/nanoturtle1145/root-my-s9280)

> Disclaimer: This article and project are for security research and maintenance of your own devices only. Using kernel vulnerabilities carries risks of system crashes and data loss. Do not use for illegal purposes.

---

> Back to [Documentation Home](README.md) · [Root README](../README.md)
