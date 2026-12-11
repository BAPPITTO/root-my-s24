## Release focus: full support for the European SM-S928B S24 Ultra lineup

The cumulative updates after v3.5.1 are released as **v3.5.2**. The main change is that the **SM-S928B (European S24 Ultra, e3q)**
now has an **independent adaptation**, rather than relying on the Hong Kong S9280 payload:

- **One UI 9.0 (EZIF) is officially supported after real-device verification** (no need to enable "Show untested payloads");
- Added European payloads for **One UI 6.1 / 7.0 / 8.0** (`tested = false`, pending real-device verification).

> **Release channel notes**: this release was first published as two incremental pre-releases, then combined in a third pre-release:
> - `v3.5.2-beta.205`: includes three new European payloads; EZIF is not yet promoted to stable support
> - `v3.5.2-alpha.206`: promotes EZIF to stable support, but does not include the three new payloads
> - `v3.5.2-beta.208`: **combines both**
> - `v3.5.2-beta.211`: fixes real-device failures with the three European payloads (`MM_STRUCT_SZ`)
> - `v3.5.2-beta.219`: **currently recommended**; adds Hong Kong SM-S9210 CZD2 support on top of 211 (issue #20)
>
> Earlier pre-releases are retained for comparison; a future stable release will include everything at once.

---

## 1. European SM-S928B One UI 9.0 (EZIF) marked as tested

- Payload `cve-2026-43499-S928BXXU6EZIF` (One UI 9.0 / kernel `6.1.162-android14-11-34343818-abS928BXXU6EZIF`, build number 34343818)
- Dedicated KernelSU 3.3.0 (32601) driver `ksud-ezif-32601`
- **Successfully tested on a European device on 2026-10-23** → entry set to `tested = true`:
  no longer requires enabling "Show untested payloads" in settings and no longer displays a risk warning

## 2. Three new European payloads (AXK5 / BYD9 / CZA1, pending real-device verification)

| Payload asset | System | Kernel version | Build number |
|---|---|---|---|
| `cve-2026-43499-S928BXXU4AXK5` | One UI 6.1 / Android 14 | `6.1.75-android14-11-29543898` | 29543898 |
| `cve-2026-43499-S928BXXU4BYD9` | One UI 7.0 / Android 15 | `6.1.99-android14-11-30958380` | 30958380 |
| `cve-2026-43499-S928BXXS4CZA1` | One UI 8.0 / Android 16 | `6.1.128-android14-11-31999054` | 31999054 |

- All three are for the `e3q` platform, use `EUR` CSC, and have Samsung signature `SM-S928B_EUR_XX_QKEY2`
- They use the general 6.1-series `ksud-selected` driver (vermagic is replaced automatically at runtime; no dedicated driver was built)
- **All are `tested = false`**: enable "Show untested payloads" in settings to display them; the page will show a risk warning
- ⚠ **Same build number ≠ same device model**: European and Hong Kong CZA1 have the same build number, `31999054`, but
  `SLIDE_NFULNL_LOGGER_OFF` differs by 8 bytes (European `0x0160b70d` vs. Hong Kong `0x0160b705`),
  and their `.rodata` layouts differ, so **the payloads are not interchangeable**

See [`docs/s928b-eur-axk5-byd9-cza1-target-complete.md`](s928b-eur-axk5-byd9-cza1-target-complete.md) for the calibration process:
fully automated symbol-identity migration + image testing + BTF verification; all three targets had **0 unresolved items** and passed P0 fingerprint validation.

## 3. Root-flow improvements

- **KernelSU modules can be disabled before late-load**: added a "Disable KSU modules first" step to the flow and clarified
  that this action **is not automatically reversed**; modules must be re-enabled manually
- **Fixed how the root helper is invoked**
- Corrected step numbering

## 4. Not included / pending verification (important)

- The **three European payloads above have not yet been verified on real devices**, so they are not marked as tested. After successful verification they will be set to
  `tested = true`; if they fail, please include `getprop ro.build.fingerprint` and the run log in your report.
- The **US S24+ (SM-S926U1 / XAA) DZE2 payload** is still not included (as in v3.5.1; it will be added after real-device verification).

## 5. Fix based on real-device feedback (`v3.5.2-beta.211`)

European users found that **A14 (AXK5) and A15 (BYD9) failed**; A16 (CZA1) was not tested. Logs showed that the KASLR slide was normal
(`slide-kaslr-ok source=tracefs slide=0xc0000`), but the physrw stage failed 100% of the time:

```
[-] KernelSnitch mm_struct leak failed
[-] prepare_kernel_page did not find usable nonzero source pointers
[!] pipe KernelSnitch sk_buff page leak failed
```

**Root cause**: `MM_STRUCT_SZ` is not the BTF `sizeof(mm_struct)` (which is `0x3c0` across the 6.1 series); it is the KernelSnitch
brute-force **stride** (`mm_struct_candidate += MM_STRUCT_SZ`) and the divisor for the number of slab objects
(`objs_per_slab = ORDER3_SIZE / MM_STRUCT_SZ`). A stride of `0x3c0` skips over the actual mm_struct,
so the leak is guaranteed to fail. The three payloads used the value from an unverified template (CZA1), while the **tested EZIF for the same model** and all other
verified 6.1 payloads use `0x400`.

**Fix**: rebuilt all three payloads with `MM_STRUCT_SZ → 0x400` (each 104,128 B); effective starting with this release.
All three remain `tested = false` pending confirmation on real devices.
See §8 of [`s928b-eur-axk5-byd9-cza1-target-complete.md`](s928b-eur-axk5-byd9-cza1-target-complete.md).

## System requirements

- Device models: see "Supported devices" in the root README (S24 series, some S23/S25 models, Z Flip/Fold series, and W23)
- System: Android 12 or later (Samsung One UI; see the support list for specific firmware)
- Authorization: Shizuku or direct Wireless debugging
- Manager: choose KernelSU 3.3.0 (32601, recommended) or 3.2.5 (32525, fallback) according to the device model

## Known issues

- The three new European payloads are **untested**; real-device results are still being collected. A kernel panic is within the expected risk range; back up your data before trying them
- BakaSU mode is experimental: the process must be repeated after each boot, `selinux_hide` is unavailable, and **do not** open the manager's
  "Install/Flash" page (it writes to boot and could brick the device)
- Some third-party ported payloads (S23/S25/S26/foldable series, etc.) are still marked as "untested";
  enable "Show untested payloads" in settings to display them

## 6. Added Hong Kong SM-S9210 CZD2 (`v3.5.2-beta.219`, issue #20)

Independently calibrated after a user provided the stock boot image:

- Payload `cve-2026-43499-S9210ZHS5CZD2` (104,128 B)
- Kernel `6.1.128-android14-11-31999054-abS9210ZHS5CZD2` (build number 31999054)
- Entry `S9210CZD2`: One UI 8.0 / Hong Kong Galaxy S24 / Hong Kong & Taiwan group, `tested = false`

**Same build number ≠ same platform**: its kernel build number is identical to e3q CZA1, but **e1q uses Exynos 2400,
while e3q uses Snapdragon 8 Gen 3**. Of 90 identically named offsets, 25 differ (a constant Δ+0x800 in the text section, Δ+0xa54 in the ashmem function section), so **the payloads are not interchangeable**. The calibration template was therefore taken from the same platform, `e1q-S9210ZCU4BYH7`.

Calibration summary: migrated 19 / derived from image 6 / reused 114 (47 verified with BTF) / P0 fingerprint ok;
also manually corrected `SELINUX_ENFORCING_OFF` (BTF measured the `selinux_state.enforcing` offset as 0;
the unverified +1 in the template was incorrect).
See research repository file `devices_ports/s9210_czd2_analysis.md`.

## Artifact verification

| Version | APK | Size | SHA-256 |
|---|---|---|---|
| `v3.5.2-beta.219` | `RootMyS24-v3.5.2-beta.219.apk` | 50,691,463 B | `4da607f513152dbd7fc5605425ea9e6b9c16cf98a2e1861d8fb9adca30d48ecb` |
| `v3.5.2-beta.211` | `RootMyS24-v3.5.2-beta.211.apk` | 51,155,942 B | `235723d7c9a2247b74a3212981181821141b68f7da4629a4a3117b76fe9455c8` |
| `v3.5.2-beta.208` | `RootMyS24-v3.5.2-beta.208.apk` | 51,153,078 B | `3d5214c95a0e201a37ab95326253065cb4c9e4290d611421ce70879a3e477c73` |
| `v3.5.2-beta.205` | `RootMyS24-v3.5.2-beta.205.apk` | 51,222,070 B | `77d227dbbd7a7b6c9fd205ab42b50084ddb16140dbf2ad7884d664c1b0e6aa54` |
| `v3.5.2-alpha.206` | `RootMyS24-v3.5.2-alpha.206.apk` | 51,116,963 B | `1ab98cad3470dbb3ce332ce6f27e66e768132c816a7fec0d5c5f0493f402123b` |

- Download: <https://github.com/NanoTurtle1145/root-my-s24/releases>
- Both APKs are signed with the official keystore (certificate SHA-256
  `12daafaaa2beea11c6ec6c6353d4899331b0fbe15e17c20c887e0a4510ade9af`)
