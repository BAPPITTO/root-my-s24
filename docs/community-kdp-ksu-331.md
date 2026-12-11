# Community Option: KernelSU 3.3.1 KDP for DZJ3 (Experimental)

> Third-party project: <https://github.com/Reallyliked21/dzj3-ksu-331-kdp>
> This page is **an evaluation record only**, not an officially supported path. The official default remains 3.2.5 (`ksud-32525`).

## What Problem Does It Solve?

Our app uses the following for DZJ3 (SM-S9280, China region; kernel `6.1.145-android14-11-3254743-abS9280ZCS6DZJ3`):
`ksud-32525` + `--ephemeral`: **the module stage does not run**, so LSPosed / Zygisk modules are not loaded automatically after late-load.
**The module stage does not run**, so LSPosed / Zygisk modules are not loaded automatically after late-load.
This community build provides KernelSU **v3.3.1 + Samsung KDP/RKP/DEFEX patches** and changes soft reboot to
"rerun the module stage + restart zygote," enabling modules **without a full reboot**.

## Artifacts and Verification (download checked on 2026-11-20)

Release `v3.3.1-dzj3-kdp-0.1`：

| File | Size | SHA-256 (calculated after download; matches the repository README) |
|---|---|---|
| `kernelsu-331-kdp-dzj3.ko` | 430,856 B | `e5228933d940bbc07cfdd3aaf741f3ea2e70cecf801aa52195f3ad22d33d4bf3` |
| `ksud-331-kdp-dzj3` | 5,177,384 B | `6626e4d6da60c984b30e31c6440229831edc052e175e1477494122e9b7635c9e` |
| `ksud-331-kdp-dzj3-modsoft` | 5,164,448 B | `eb96471cbaacc15cb3faa82e1fd9455b3c7f87c22baf0ea1e5ff4c6f1df872cb` |
| `SHA256SUMS.txt` | 375 B | `f7659cd08b4f81974cd0ee9256c050ffcbba9dd038944a08d9247fd1706b0d05` |

> Verification only proves "downloaded file == file claimed by the README"; it **does not prove the binary is safe**.
> If you intend to use it, build it yourself from KernelSU v3.3.1 + patches using the repository workflow instead of using the prebuilt binary.

## Build Method (`.github/workflows/build.yml` in the repository)

1. `git clone --branch v3.3.1 https://github.com/tiann/KernelSU.git`
2. Apply `patches/0001-samsung-kdp.patch` (KDP/RKP/DEFEX compatibility layer, 40 KB; modifies `kernel/Kbuild`, `hook/*`, `userspace/ksud/src/late_load.rs`, etc.)
3. Build the LKM with the DDK image `ghcr.io/ylarod/ddk-min:android14-6.1-20260313` and embed the `.ko` in ksud.
4. Optionally apply `patches/0002-soft-reboot-module-effective.patch` (changes `soft_reboot()` from `stop/start` to "rerun post-fs-data + service + `setprop ctl.restart zygote`").

## Known Limitations (as stated in the community README + our assessment)

- Only one DZJ3 build; a different build number requires setting vermagic again.
- Experimental; long-term stability is unverified. On KDP, the official `stop/start` soft reboot becomes a full reboot, so **do not tap the manager's soft reboot button**.
- ADB Root is unsupported (-38); "Hide SELinux modifications" is ineffective in practice.
- Requires the official **KernelSU v3.3.1** manager (driver 32680); it is not compatible with our 3.2.5 manager.
- Licenses: KernelSU GPL-3.0, BakaSU Samsung patches MIT. If we bundle it, LICENSE/NOTICE must be retained.

## Integrated (Option B, 2026-11-20)

- Patches and build pipeline are now in the repository: `tools/ksu-kdp/patches/` + `.github/workflows/ksu-kdp.yml`
  (builds the LKM with DDK, sets vermagic for the target, adds the `module_layout` CRC `0xea759d7f`, and embeds it in ksud)
- App-side asset: `app/src/main/assets/samtimer/ksud-331-kdp` (one copy, common to KMI `android14-6.1`)
- The device page's "KSU Driver Version" now has a **3.3.1 KDP (Experimental)** option, shown only when the asset exists.
- 3.3.x uses the stock action (which runs the module stage); 3.2.5 still uses `--ephemeral`.
- Companion manager: official **KernelSU v3.3.1** (driver 32680)

> One UI 9 (EZIF/EZJ1/EZJB/EZJD) and DZJ3 both use the `android14-6.1` KMI.
> KernelSU v3.3.1 late-load uses userspace `init_module` to load; if vermagic does not match, it
> reads the target vermagic from the kernel log, rewrites it, and retries, so the same ksud can be used across build numbers.
> **Verified on a real device**: loading succeeded on One UI 9 (EZJ1); see the record below. A zygote restart is still required for modules.

## Other Options (Original Assessment)

| Option | Approach | Cost / Risk |
|---|---|---|
| A. Documentation only | Record it as on this page, without bundling it | Users must find and flash it themselves; zero risk |
| B. Bundle in the DZJ3 target | Put ksud in `assets/samtimer/targets/S9280ZCS6DZJ3/` and add a "3.3.1 KDP" driver option to the DZJ3 entry | +5 MB to the full APK; requires real-device testing on DZJ3; third-party binary compliance and trust concerns |
| C. Server delivery | Upload it to the server's `dl/`, add a ksud option with sha256 to `payloads.json`, and let the app download it on demand | No increase in APK size; still applies only to official builds; requires real-device testing |

Whichever option is chosen, **it must first be verified on a real DZJ3 device** (we have an EZJ1, which cannot run this build).

## Real-Device Verification Record (2026-11-20, SM-S9280 / S9280ZHS6EZJ1 / One UI 9)

Ran `v3.6.4-beta.317-s24`, with **3.3.1 KDP** selected as the KSU driver:

| Item | Result |
|---|---|
| exploit | Succeeded (`KERNELSU_LIVE`; 98260 chain normal) |
| Kernel module | `kernelsu 233472 0 - Live` loaded |
| ksud | `ksud 3.3.1 (uapi: 5)`; `/system/bin/su` available (`u:r:ksu:s0`) |
| KDP compatibility | dmesg `Samsung KDP task-scoped credential install` normal |
| Version replacement | LKM built for EZJ1's `-abS9280ZHS6EZJ1`; cross-build loading path worked |
| **Module stage** | **Ineffective**: zygote had already started at boot, and the late-loaded stage does not restart zygote; `zygisk_vector`/`lspd` were absent from the QQ/system_server maps |
| Manager | Still **v3.3.0 (32601)** on the device, incompatible with the 3.3.1 driver (32680); must switch to the official **v3.3.1** |

> To complete module loading, perform a "module-effective soft reboot" (`ksud soft-reboot`: rerun the stage + `ctl.restart zygote`).
> Parked 98260 processes will be killed by this framework restart, posing a full-reboot risk (the v3.6.2 safe teardown reduces, but does not eliminate, the risk).

### 2026-11-20 On-Site Recheck: It Was a Framework Restart, Not a Kernel Reboot

It was initially recorded as a "full reboot"; a later recheck overturned that conclusion:

| Evidence | Value |
|---|---|
| Kernel uptime | **891 s continuous** (booted at 21:34; event occurred after 21:37) |
| `zygote64` / `system_server` ETIME | **11:15 / 11:14** → only these two restarted |
| `/proc/modules` | `kernelsu` still present (the LKM resides in kernel memory and is not unloaded by a framework restart) |
| QQ's `/proc/pid/maps` | `zygisk_vector` / `zygisksu` found in **6 places** → modules were indeed injected |
| dmesg | No panic / Oops (parked 98260 processes were killed without incident; v3.6.2 safe teardown worked) |

Conclusion:
- The manager's "soft reboot" actually ran the **module-effective path** (rerun the stage + `ctl.restart zygote`),
  not the kernel's official `stop`/`start`—otherwise KDP would trigger a full reboot.
- The screen behavior that looked like a "reboot" (black screen, desktop recreation, ADB disconnection) was a **framework restart**; the kernel never rebooted.
- **This is exactly the desired outcome**: root remained active, modules loaded, and no full reboot occurred.
- The only cost: Shizuku-side UserService / parked processes were killed, and `state.rooted` became false in the app,
  but the KSU driver and manager continued to work until the next actual reboot.

### Soft-Reboot Entry Point in the App (v3.6.4-beta.318+)

The manager button is unavailable, but the app now provides a proper entry point:

**Run Log page → after the run completes, a "Soft Reboot (Load Modules)" button slides up from the bottom**

- Appears only when `state.rooted` and the current driver is 3.3.x (ksud 3.2.5 does not have this patch).
- Tap → confirm a second time (explaining that parked processes will be killed and there is a full-reboot risk) → execute through UserService:
  `su -c '/data/adb/ksud soft-reboot'`
- Execution output is appended to the log page in real time to help determine success or failure.

> The button's show/hide animation uses `AnimatedVisibility` (slideInVertically + fadeIn),
> following the corner-radius and spacing rules in `docs/UI-GUIDELINES.md`.

## What Does KernelSU's Official "Soft Reboot" Actually Do?

`soft_reboot()` in `userspace/ksud/src/soft_reboot.rs` (v3.3.1):

1. `ensure_uapi_version_matched()` — **skip immediately** if the manager's bundled ksud does not match the kernel uapi.
2. `daemonize_with(true, switch_mnt_ns(1))` — switch to init's mount namespace.
3. `reset_boot_completed()` — set `sys.boot_completed` to 0.
4. `run_stage("emulated-soft-reboot")` — run the module's simulated soft-reboot script.
5. Start the bundled `waitsys` helper process to observe service status.
6. **`stop`** → `on_post_fs_data()` → **`start`** → `on_services()` → wait for `sys.boot_completed` → `on_boot_completed()`.
7. `_exit(0)`。

Key points:

- `stop`/`start` are **init framework stop/start operations**; **the kernel does not reboot**.
- KernelSU's LKM resides in kernel memory, and a framework restart **does not unload it** → "KSU remains after a soft reboot" is **by design**, not a KDP exception.
- The official code has **no KDP-specific branch**; KDP adaptation comes from community patch `0002`, which replaces step 6 with
  "rerun post-fs-data/service + `setprop ctl.restart zygote`" to prevent `stop`/`start` from causing a full reboot on certain Samsung builds.

## The Two Entry Points Do Not Run the Same ksud

| Entry point | What actually runs | Includes patch 0002? |
|---|---|---|
| KSU Manager "Soft Reboot" button | Manager APK's bundled `libksud.so soft-reboot` (`KsuCli.getKsuDaemonPath()`) | ❌ Official version |
| This app's Run Log "Soft Reboot (Load Modules)" button | `/data/adb/ksud soft-reboot` (installed by our ksud-331-kdp) | ✅ Includes patch |

Therefore, **the manager button always uses the official stop/start** (even after upgrading the manager to 3.3.1).
For reliable module-effective behavior, use the button in the app (or the command line `/data/adb/ksud soft-reboot`).

Distinguish the two paths in logcat:

- Official: `emulating soft_reboot!` → `stop` → `start`
- Patched: `module-effective soft reboot: post-fs-data / service / restart zygote`

### Addendum: Behavior After Upgrading the Manager to v3.3.1 (2026-11-20 On-Site, Timeline Corrected)

Manager v3.3.1 (also bundling ksud 3.3.1, uapi 5) and driver 3.3.1 (uapi 5) **match**,
so `ensure_uapi_version_matched()` passed → the manager button actually executed the official `soft_reboot()`:

- The screen first goes black, then shows the boot animation → from the user's perspective, it "looks like a full reboot."
- But kernel **uptime remains continuous** (measured at 891 s and continued increasing), and the LKM remains in the `kernelsu` list.
- `zygote64` / `system_server` restarted (framework restart).
- `zygisk_vector` / `zygisksu` appear in QQ's maps → **modules were injected during this zygote restart**.
- No panic / Oops in dmesg (parked 98260 processes were killed, but safe teardown worked).

Conclusion: **do not judge "soft reboot" vs. "full reboot" by whether the boot animation appears; check whether kernel uptime reset to zero**.
The official `soft_reboot()`'s `stop`/`start` makes init replay the boot animation, but neither the kernel nor the LKM is restarted.

(The user later performed an actual reboot: uptime reset to zero, kernelsu disappeared from `/proc/modules`, and the exploit had to be run again, as expected for temporary root.)

#### Timeline (Corrected Using Actual Device Timestamps)

| Time | Event | Manager version |
|---|---|---|
| 21:34 | Actual reboot (uptime start) | v3.3.0 |
| 21:35:55 | Ran root (3.3.1 KDP driver), log `◆ late-load driver: 3.3.1` | v3.3.0 (not yet upgraded) |
| **21:36:58** | Installed the official KernelSU **v3.3.1 (32680)** manager | → **v3.3.1** |
| ~21:37–38 | Tapped the manager's "Soft Reboot" | v3.3.1 (uapi 5, matches the driver) |
| 21:38 | `zygote64` / `system_server` restarted; kernel uptime continued; KSU remained; modules injected | — |
| ~21:53 | Performed another **actual reboot**; root disappeared afterward (`/proc/modules` had no kernelsu) | v3.3.1 |

> Correction: the earlier note saying "manager 3.3.0 + driver 3.3.1 → uapi mismatch → skip soft reboot" was **wrong**.
> Device evidence `lastUpdateTime=2026-11-20 21:36:58` shows the manager had already been upgraded to 3.3.1 **before** the soft-reboot button was tapped,
> so `ensure_uapi_version_matched()` passed and the official `soft_reboot()` actually ran.
