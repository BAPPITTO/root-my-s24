# DirtyFrag Engine Integration Plan (alpha Track)

> Status: **Disproved on real devices — unavailable across the entire S9280 series (2026-09-27)**.
> See the conclusion and complete evidence chain in
> `~/project/samsung_root_research/02_exploit-engineering/dirtyfrag-s9280/FEASIBILITY_VERDICT.md`.
> Target channel: `alphaN` (engine experiments), distinct from `betaN` (device adaptation).
> Related reference: `~/project/samsung_root_research/03_reference-research/dirtyfrag/` (**read-only reference**)

## 0x00-1 Measured Conclusion (Read This First)

**DirtyFrag's xfrm-ESP page-cache write primitive is structurally unreachable on S9280; this is not a tuning issue.**

- Criterion 1 (ESP side is fully correct): the kernel trailer rule `padlen + 2 + alen >= elen` implies
  that any block with "`desired[14] >= 14` will report ProtoError"; the predicted count was **31**, and the measured
  increase in `XfrmInStateProtoError` was exactly **31**. The prediction for silent pass was 62, and the measured value was 62. ⇒ HMAC/key/IV/layout/authsize=16 are all correct:
  the packet was indeed decrypted, and the decrypted content is our plaintext — but the page-cache md5 is unchanged.
- Criterion 2 (send path): all six sending forms after removing IPsec (splice 16B / splice a full page /
  sendfile / vmsplice / MSG_ZEROCOPY ×2) **perform copies**.
- Criterion 3 (device-kernel disassembly): `udp_sendpage` uses `iov_iter_bvec` + `udp_sendmsg` (not
  `ip_append_page`); `__ip_append_data` **has no MSG_SPLICE_PAGES(BIT27) check and
  never calls `skb_append_pagefrags`**; it only uses `sk_alloc_send_pskb` + `sk_page_frag_refill`
  to allocate its own frag page and copy the data. ⇒ A page-cache page can never enter the skb.
- Criterion 4 (all alternative paths are closed): the device kernel's reported configuration (`zcat /proc/config.gz`, full 7694-line config)
  ```
  # CONFIG_AF_RXRPC is not set                    ← no path for CVE-2026-43500
  # CONFIG_CRYPTO_USER is not set
  # CONFIG_CRYPTO_USER_API_AEAD is not set        ← no path for Copy Fail(AF_ALG)
  ```
  `nm vmlinux_dzh3.elf | grep -iE 'af_alg|algif|rxrpc'` = 0；
  `/vendor/lib/modules` has no `af_alg.ko`/`algif_aead.ko`;
  on a real device, `socket(AF_ALG, SOCK_SEQPACKET, 0)` → `EACCES` (SELinux blocks it before family lookup).
  CZB2 (6.1.128) is identical in every respect.

**⇒ All three doors are closed** (ESP page sharing ❌ / RxRPC ❌ / AF_ALG ❌) — "encrypt in place to write page cache."
This entire class of vulnerabilities is doubly blocked on this device by "kernel configuration + partial 6.1 backport"; changing the implementation cannot get around it.

Root cause: **`MSG_SPLICE_PAGES` semantics only exist from Linux 6.5 onward**; the 6.1 UDP send path only copies data.
The reference implementation's self-check string is `SM-S938B / 6.6.98-android15-8-…` (**6.6**), which is consistent with this conclusion.
The kernel developers' skepticism about the 6.1 PoC on LKML ("6.1 doesn't have MSG_SPLICE_PAGES; are you sure it isn't using
the RxRPC path?") refers to exactly this issue.

⇒ The original plan in 0x01–0x08 below is retained as a **design record**; for S9280, the implementation approach is changed to
**"runtime probe + explicit refusal to execute"** (see 0x07).

## 0x00 Why Add Another Engine

The existing GhostLock chain (CVE-2026-43499) is **race-based**: `triggered=0` is the norm, and Shizuku/ADB pairing is required to run the
payload in the shell domain. Root is per-boot only, and the device is left in a fragile state afterward (unlocking may freeze).

DirtyFrag (CVE-2026-43284, xfrm-ESP page-cache write) is a **deterministic** logic vulnerability, and:

| Dimension | GhostLock (existing) | DirtyFrag (new) |
| --- | --- | --- |
| Trigger | Race condition, probabilistic | Deterministic; failure does not panic |
| Prerequisite permissions | Requires Shizuku/ADB pairing | **App-level API (`IpSecManager`); no special permissions required** |
| Persistence | Per-boot; must be rerun manually | Can **restore automatically at boot** (`LOCKED_BOOT_COMPLETED`) |
| Side effects | Temporary fragile kernel state | **Page-cache contamination** (requires drop_caches / reboot) + loads a permissive LKM |

Their applicability conditions are **independent** (their kernel patch states differ), so they are **complementary**, not alternatives: try DirtyFrag first,
then fall back to GhostLock if unavailable.

## 0x01 License Boundary (Important)

The reference repositories and their upstreams (`2253845067/DFRoot`, `V4bel/dirtyfrag`, `lsposed/lspromise`,
`polygraphene/DFReroot`, `combeng6th/DirtyInit`) **all have no LICENSE**:

- ❌ Do not put any of their code/artifacts in this repository.
- ❌ Do not distribute their APK/ko files as release artifacts.
- ✅ Refer only to their **design ideas and interface shapes**; write all implementation code independently.
- ✅ Their artifacts may be used for a one-time local feasibility check, but must not be checked in or released.

## 0x02 Architecture: Engine Abstraction

```
rootmy/
  RootViewModel.kt            ← existing flow orchestration (keep Shizuku, firmware selection, ksud, and telemetry in this layer)
  engine/
    RootEngine.kt             ← interface: probe(): EngineAvailability / run(callbacks): EngineResult
    GhostLockEngine.kt        ← existing payload path, wrapped as an Engine (behavior unchanged)
    DirtyFragEngine.kt        ← new engine (alpha, disabled by default)
  dirtyfrag/
    DfDeviceCheck.kt          ← startup checks: device/KMI/6 paths/SELinux labels/hook symbols
    DfIpsec.kt                ← create UdpEncapsulationSocket + ESP transform with IpSecManager
    DfPatch.kt                ← page-cache block rewriting (IV calculation, splice, target lib location)
    DfNative.kt               ← JNI entry point
  boot/
    DfBootReceiver.kt         ← automatic restore on LOCKED_BOOT_COMPLETED / BOOT_COMPLETED
```

Orchestration strategy (`RootViewModel`):

1. `DirtyFragEngine.probe()` → use it if all checks pass **and** the toggle is enabled.
2. Otherwise / on failure → fall back to `GhostLockEngine` (existing logic remains unchanged).
3. UI displays the engine in use, the check report, and the reason for failure.

## 0x03 Required Assets (`app/src/main/assets/`)

| Asset | Source | Description |
| --- | --- | --- |
| `dirtyfrag-android14-6.1.ko` | **Build with our own DDK** (`ghcr.io/ylarod/ddk-min:android14-6.1`); audit symbols in `vmlinux_dzh3.elf` | Write into `/vendor/lib64/libstagefrighthw.so`, then load with vendor_modprobe; for permissive use |
| Hook shellcode (two copies: libc / libc++) | **Write independently** (assembly, following the reference interface shape: patch `__libc_init` / ostream sentry) | Resolve symbol offsets from ELF at runtime; do not hardcode |
| `splicehelper` | Write independently | crash_dump64 trampoline; rewrite using the CBC primitive, then read vendor library pages |
| ksud | Use our own 3.3.0(32601) | **Requires 3 additional arguments**: `--stage-from` / `--soft-reboot` / `--ro-partitions` (the reference implementation always passes these three, otherwise argument parsing fails) |

## 0x04 Device Prerequisite Checks (Implement Independently Following the Reference DeviceCheck Idea)

All checks must pass before startup/execution; if any check fails, **refuse to proceed** (to avoid failure halfway through patching):

```
Device/KMI   : SM-S9280 / 6.1.145-android14-11-3254743-abS9280ZCS6DZH3 → android14-6.1
Required paths: /vendor/lib64/libstagefrighthw.so   (vendor_file label)
                /apex/com.android.runtime/bin/crash_dump64 (crash_dump_exec label)
                /system/lib64/libc.so → apex .../bionic/libc.so   (actual file is in APEX)
                /system/lib64/libc++.so   (real file, not a symlink)
               /vendor/bin/modprobe → toolbox (applet)
               /system/bin/logcat
Hook symbols : libc: __libc_init ✔   libc++: _ZNSt3__113basic_ostreamIcNS_11char_traitsIcEEE6sentryC1ERS3_ ✔
SELinux      : expected Enforcing (clean baseline)
```

> Tested on SM-S9280/DZH3 on 2026-09-13: all of the above were satisfied ✔

## 0x05 Settings (Disabled by Default)

- **DirtyFrag engine (alpha)** — toggle, off by default
- **Automatically restore root at boot** — toggle (supported only by the DirtyFrag engine)
- **Automatically run drop_caches after execution** — on by default (clears page-cache contamination)
- Self-check report entry (About/Settings page), showing the individual results from 0x04

## 0x06 Risks and Safety Constraints

1. **Page-cache contamination**: after execution, run `echo 3 > /proc/sys/vm/drop_caches` or reboot; otherwise system behavior may be abnormal.
2. **Permissive LKM**: sets SELinux to Permissive, which is cleared on reboot; the UI must clearly inform the user.
3. **Read-only partition protection**: do not write to `/system` (EROFS); use bind mounts (as in the reference implementation).
4. **Do not grant adb shell privilege escalation by default**: do not pass `--allow-shell` (consistent with the reference implementation; prioritize security).

## 0x07 Milestones (alpha Track, Revised Based on Measured Results)

| Version | Content | Acceptance criteria |
| --- | --- | --- |
| `alpha1` | Device self-check page + engine toggle (no actual injection) | ✅ Completed (commit `54591be`) |
| `alpha2` | **Runtime feasibility probe** + explicit refusal to execute when unsupported | Probe determines "unreachable" on 6.1 devices and refuses to run the chain; does not contaminate page caches in `/apex`, `/vendor`, or `/system` |
| `alpha3` | Offer the engine only when the probe determines it is reachable (devices with ≥6.5 kernel semantics); fall back to GhostLock on failure | Run the chain only when the probe permits it; otherwise always use GhostLock |

**Design detail (alpha2 probe)**: independently develop `page_share_probe.c`
(`~/project/samsung_root_research/02_exploit-engineering/dirtyfrag-s9280/tools/`),
using ordinary UDP to determine within a few hundred milliseconds "whether a page-cache page can enter an skb."
Add a self-calibration step: after writing to a controllable test file, **read it back with pread and compare** to distinguish "packet sent successfully" from
"data actually written" (these two checks were what pinpointed the root cause in this investigation).

## 0x08 Resolved / Pending

1. ~~Final determination of kernel patch status~~ → **Settled**: the device kernel is indeed unpatched
   (`esp_input` has no shared-frag check, and `ip_append_page` does not set `SKBFL_SHARED_FRAG`),
   but **this is irrelevant**—the send path does not generate shared frags, so the primitive is unreachable.
2. For the three new ksud arguments (`--stage-from` / `--soft-reboot` / `--ro-partitions`), implementation in-house was preferred
   (license concerns). **This work is frozen by the current conclusion**: the DirtyFrag engine will not target S9280;
   the related ksud patches and LKM are retained for research only.
3. GhostLock remains the **only engine** for S9280 (its former "fallback" role is upgraded to "primary engine").
