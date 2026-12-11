# RootMyS24 v3.7.0-alpha.1

> **Alpha channel**: experimental engine/framework build; it may be unstable. Wait for beta/stable before regular use.
> Highlights: **new KernelSU 3.3.1 KDP driver (including One UI 9)**, **redesigned model/settings/about pages**,
> revamped run-log page, and improved environment hiding.

## Additions

### KernelSU 3.3.1 KDP driver (experimental)
- Added the **3.3.1 KDP** option to the model page's "KernelSU driver version" selector
- Official KernelSU v3.3.1 with Samsung KDP/RKP/DEFEX compatibility patches, built reproducibly by this repository's CI
  - LKM compiled for android14-6.1 KMI, loaded in userspace by `ksuinit`, with vermagic replaced at runtime
  - The same ksud can be used across build numbers: DZJ3 (6.1.145-3254743) and One UI 9 (6.1.162-34343818)
- Companion manager: official **KernelSU v3.3.1 (32680)**
- **Tested**: loading succeeded on SM-S9280 / S9280ZHS6EZJ1 (One UI 9); `ksud 3.3.1 (uapi: 5)` and `su` work

### Environment hiding
- Settings → Advanced & Diagnostics → **Hide su compatibility mode**: turn off `su_compat` after root completes,
  so apps cannot see `/system/bin/su` (tradeoff: `su` in adb/Termux will not work until reboot)
- Also removed a leaked `/system/bin/logcat` mount left over from older versions

### Model page redesign
- Added a **Current device (auto-detected)** card at the top: model · build number · kernel string · recommended driver/engine/test status
- 98260 coverage is now determined by **kernel build number**: EZIF / EZJ1 / EZJB / EZJD are covered automatically
- Entries using the same payload are combined into target rows (grouped by engine + payload) and expanded on demand
- **Selection no longer returns to the home page automatically** (stay on the page to compare or change drivers)

### Run-log page
- **Log history** is now a toolbar-level button that opens a separate page (list + full-log viewer)
- **Log IDs are generated as soon as a run starts**, so they can be copied for feedback even if a run stops midway
- Fixed duplicate IDs: instead of the first 8 characters of RUN-ID (identical for every run of one installation), use the last 8 millisecond digits
- When KSU is loaded with a 3.3.x driver, a **Soft reboot (load modules)** button appears at the bottom (uses patched `ksud soft-reboot`)

### Other
- Split settings into "General" and "Advanced & Diagnostics" pages
- FAQ is collapsed by default on the About page
- Added the nightly channel and `.github/workflows/nightly.yml` (daily automated builds + rolling pre-release)
- Added `docs/UI-GUIDELINES.md` (corner radius/dimension/spacing guidelines; read before changing the interface)

## Known limitations

- 3.3.1 KDP is experimental: a load failure may cause a panic/reboot; modules take effect after a zygote restart
- 98260 can be run only once per boot; if it fails, perform a full reboot before trying again
- The manager's soft-reboot button uses the official stop/start (framework restart, not kernel reboot); the in-app button uses the patched path
- The 3.3.0 driver is still not recommended on 6.1.162 (stock modules occasionally cause a system_server crash loop)

## Verification

Artifact naming: `RootMyS24-v3.7.0-alpha.<commit>-build<code>[-flavor].apk`;
`SHA256SUMS.txt` is included with the Release.
