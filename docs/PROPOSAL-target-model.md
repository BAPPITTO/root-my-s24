# Proposal: Replace Device-Model Cards with Kernel Lines + Auto-Detection

> Status: **Proposal, not implemented**. The goal is to consolidate the current 72 `FirmwareVersion` entries into ~10 kernel-line targets,
> and change the Settings and About pages from "everything on one screen" to "3 entry points + subpages".

## 1. Why the current model is bloated

One `FirmwareVersion` entry = one model + one build + one engine + one ksud + tested flag.
But only three things actually determine "whether it can run and which payload to use":

1. **Kernel build number** (e.g. `34343818`) — determines whether the 98260 payload applies
2. **Engine** (98260 / 43499) — determines which chain to use
3. **ksud driver** (3.2.5 / 3.3.0) — determines which driver to use for late-load

Model name, region, and series are just **aliases**. Every new userspace update (EZJB/EZJD) or
same-kernel device (S928U1/S921W) currently requires another entry, so the count grows linearly:

| Current state | Count |
|---|---|
| `FirmwareVersion` entries | **72** |
| 98260 entries | 6 |
| 43499 entries | 66 (many repeat the same payload: S9280DZF2/S9260DZF2/S9210DZF2…) |
| Settings page groups / entries | 7 groups / ~20 items |
| About page groups | Device info + 8 FAQs + license + forum |

## 2. Target data model

```kotlin
data class Target(
    val kernelLine: String,          // "6.1.162-34343818"
    val kernelBuild: String?,        // "34343818"; null = calibrate per payload build (43499)
    val payloads: Map<Engine, Payload>,   // 98260: generic libtimer; 43499: cve-2026-43499-<build>
    val ksud: Map<KsuDriver, String>,
    val devices: List<DeviceAlias>,  // display/search only
    val tested: Boolean,
    val note: String,
)

data class DeviceAlias(val model: String, val region: Region, val builds: List<String>)
```

Estimated consolidation: **~10 targets**

| kernelLine | Coverage |
|---|---|
| 6.1.162-34343818 | EZIF/EZJ1/EZJB/EZJD… for S9280/S928B/S9210/S921E/S921W/S9260/S928U1 |
| 6.1.145-3254743 | DZE2–DZH3 for S9280/S9210/S9260/S928B |
| 6.1.145-33419968 | US S926U1 DZE2 (independent p0) |
| 6.1.128-31999054 | CZA1 / CZB2 / CZD2 / CZC1 |
| 6.1.99-30958380 | BYD9 / BYH7 |
| 6.1.75-29543898 | AXK5 / AYB3 |
| 6.6.98 | S25 CZG1 |
| 6.12.x | S26 AZG1 |
| 5.15 / 5.10 | S23 / W23 (unverified port) |

## 3. UI proposal

### 3.1 Device page: auto-detection card + collapsible "Change device"

```
┌─────────────────────────────────────────────┐
│  Current device (auto-detected)              │
│  SM-S9280 · S9280ZHU6EZJB                    │
│  kernel 6.1.162-34343818                     │
│  Recommended: 98260 UAF · driver 3.2.5 · tested │
│  Payload: samtimer/libtimer (kernel 34343818) │
│                                             │
│              [ Start Root ]                  │
│  ▸ Advanced (change engine/driver)           │
└─────────────────────────────────────────────┘

▸ Change device / manual selection
  Group by kernel line (not by series):
  6.1.162 · 34343818   98260   tested
    └ S9280 / S928B / S921E / S921W / S928U1 …
  6.1.145 · 3254743    43499   tested
    └ S9280 / S9210 / S9260 / S928B …
  6.1.128 · 31999054   43499   unverified
  6.6.98               43499   unverified
  ▸ Other kernel lines (unverified ports; enable "Untested payloads")
```

- Continue determining coverage by **kernel build number** (already implemented; see `coversBuild`)
- Build strings appear only in device aliases and no longer increase entry count
- Search box accepts build numbers directly (`EZJD` / `34343818`)

### 3.2 Settings page: 3 entry points, home page ≤ 6 items

| Page | Contents |
|---|---|
| **Common** | Authorization method (Shizuku/Wireless debugging) · Auto screen-off · Share runtime logs · Check for updates |
| **Advanced** (subpage) | Default engine · Default driver · Disable KSU modules · SELinux policy · Raw log · Enable untested payloads |
| **Diagnostics & About** (subpage) | Version/build · Export logs · Installation ID · Privacy policy · Open-source licenses · Debug mode (tap version 7 times) |

Rule: Move all one-off/troubleshooting switches under "Advanced"; the Settings home page should no longer stack SectionLabels.

### 3.3 About page: one-screen cards + expandable sections

```
[Icon] RootMyS24   v3.6.4-beta.1 (build 293)
       Dual-engine temporary root

[Check for updates]  [Privacy policy]  [Open-source licenses]

▸ Device and environment (model/OS/kernel/KNOX/manager version)
▸ FAQs (8 items → subpage)
▸ Acknowledgements and contributors (SamTimer / IonStack / Root-My-Galaxy / KernelSU…)
▸ Community (forum entry; place the token dialog here)
```

Move the full license text from the current page to a subpage (retain asynchronous loading + retry on failure).

## 4. Migration

1. Keep `FirmwareVersion` as an "alias layer": map old entry names to new Targets (old preferences, logs, and server manifests remain valid)
2. Keep the new and old UIs side by side for one release; label the old list "Classic view" for fallback
3. Keep the server `payloads.json` structure unchanged (assets are still delivered as before); local Targets simply reference it

## 5. Implementation order

| Phase | Contents | Risk |
|---|---|---|
| 1 | Target model + auto-detection card (top of device page) | Low (additive; does not touch old list) |
| 2 | Group device selection by kernel line + search | Medium (UI rearrangement) |
| 3 | Three Settings entry points + Advanced subpage | Low (navigation only) |
| 4 | Consolidate About page + FAQ subpage | Low |
| 5 | Remove old flat list (retain Classic view switch) | Low |

Recommend starting with **1 + 2** (payload selection continues to grow); 3/4 can be included in the same release.
