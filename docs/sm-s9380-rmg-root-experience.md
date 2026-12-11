# SM-S9380 + Root-My-Galaxy Temporary Root Experience (CoolAPK Article Archive)

> Archive date: 2026-08-22
> Source: CoolAPK user post (SM-S9380 Mainland China ZCSCCZG1 / One UI 8.5 test log, with a joking "masochistic smile" tone)
> Value: Includes **direct comparative evidence from BYH7 failure logs** (struct page offset error signature), as well as practical findings on boot quiet window timing parameters and Shell/App domain differences.

---

## 0. Conclusion

Success with the vulnerability depends almost entirely on one timing parameter (boot quiet window; see Section 5), not on luck.

## 1. Vulnerability Mechanism (CVE-2026-43499 GhostLock)

The kernel rtmutex use-after-free occurs in `remove_waiter()` in `kernel/locking/rtmutex.c`:

- Normal logic: clear the `waiter->task->pi_blocked_on` back-pointer when removing a waiter
- Erroneous path: mistakenly use `current` (the current task) instead of `waiter->task` (the actual waiter)
- Result: the actual waiter task retains a dangling `pi_blocked_on` pointer to a **freed kernel stack** → kernel stack UAF

Construction: three threads (waiter/owner/consumer) build a PI futex chain; `FUTEX_CMP_REQUEUE_PI` creates a deadlock rollback that triggers the erroneous cleanup path.

## 2. Complete Exploit Chain

```
Deadlock rollback   FUTEX_CMP_REQUEUE_PI creates a PI-chain deadlock → triggers the erroneous remove_waiter path
                    → frees the kernel stack but leaves a dangling pi_blocked_on
    ↓
Stack reuse         pselect6 reuses the recently freed kernel stack
    ↓
Fake waiter         Forge an rt_mutex_waiter structure on the reused stack; the dangling pointer targets controllable data
    ↓
P0 pipe oracle      Use pipe pages as a page-level physical memory read/write primitive
    ↓
Leak KASLR slide    Read physical memory through the P0 oracle to calculate the randomized kernel base
    ↓
CFI table edit      Rewrite function pointers in fops tables such as misc_fops
    ↓
FOPS physical R/W   More stable pipe-based physical read/write
    ↓
KernelSU late-load  Load KernelSU into the kernel for temporary privilege escalation
```

The main challenge is getting a "hit" in steps 4 (P0 oracle), 5 (KASLR), and 7 (FOPS cache gate).

## 3. Firmware Profile Port (SM-S9380 Mainland China ZCSCCZG1)

The official `BuSung-dev/Root-My-Galaxy` repository has only the Korean `pa3q-S938NKSUACZF1` and Hong Kong `pa3q-S9380ZHUBCZF1` profiles, **not Mainland China ZCSCCZG1**. The July security patch changed kernel instructions, so applying the June profile directly fails.

Porting process: unpack `boot.img.lz4` → extract vmlinux/kallsyms → infer structure offsets from BTF → check and correct each value against the old firmware profile.

**Key offsets confirmed for ZG1** (directly affect the slab_cache hit for FOPS physical read/write):

```
STRUCT_PAGE_SIZE              = 0x40
STRUCT_PAGE_COMPOUND_HEAD_OFF = 0x08
STRUCT_SLAB_CACHE_OFF         = 0x08
STRUCT_PAGE_TYPE_OFF          = 0x30
```

> If any of these four values is wrong, the result is a series of `dead000000000100` poison values.

## 4. Pitfall: Working in the Shell Domain ≠ Working in the App Domain

The privilege-escalation logic works in the Shell domain (running the binary directly via adb) but fails when integrated into the App. Reasons:

- Different SELinux contexts
- Different cgroup membership (affects whether kmalloc uses a cgroup cache or the normal cache—relevant to matching FOPS `kmalloc_cgroup_2k_cache`)
- Different seccomp filtering

> During porting, verify the entire exploit in the App domain, especially the cache-membership step.

## 5. Key Parameter: boot quiet window (timing)

- Write-window concept: when pselect returns `ret > 0`, the write window is open; when `ret == 0`, it is closed
  - `slide pselect returned ... ret=8` → physical memory can be written
  - `slide pselect returned ... ret=0` → all subsequent steps are futile
- The wait after boot determines the write window and is controlled by `APP_MIN_BOOT_UPTIME_SEC` in `preload.c`
  - Start 60 seconds after boot: boot allocator is active and the write window cannot open (ret=0, write status=256 ok=0), **guaranteed failure**
  - Start 120 seconds after boot: quiet window, write window opens reliably (ret=8, write status=0 ok=1), usually succeeds in one attempt
- Observed: after reducing 120→60, repeated reboots failed for 5 hours; restoring 120 led to success on the next reboot

> **Our `fusion-s24u` `src/preload.c` already uses `APP_MIN_BOOT_UPTIME_SEC = 120`, in line with the article's findings; no changes are needed.**

## 6. The Two "Gates"

### P0 oracle gate
Scan pipe pages for two markers: write marker `RMG-P0-PIPE` and validation marker `RMG-P0-ORACLE-GATE` (payload offset `P0_ORACLE_GATE_PAGE_OFF 0xe80`). Ideal hit: `gate_hits==1 && changed_pages==0` → read the KASLR slide (log: `slide-kaslr-ok source=physical slide=...`). Hit rate varies, but is generally stable after ensuring the 120-second window.

### FOPS cache gate
Find the target cache matching slab_cache among reclaimed pipe pages: read the slab_cache pointer at struct page offset `STRUCT_SLAB_CACHE_OFF` and compare it with `kmalloc_pipe_cache`. The target cache on this device is `0xffffff8001cf4c00` (2k cgroup/kmalloc cache); hit log: `cache08=ffffff8001cf4c00 match=1`.

**Two typical failures**:

| cache08 value | Meaning | Action |
|---|---|---|
| `dead000000000100` | SLUB poison value; page is poisoned | Reclamation state is wrong (timing-window issue) |
| `fffffffe24997a08` | A vmemmap address was read | **struct page offset is incorrect** (profile porting issue) |

> **BYH7 comparison**: `cache08=fffffffe208aac08` and `cache10=fffffffe2919de08` in `BYH7_e1q_fail.txt` both start with `fffffffe` = **vmemmap address signature → incorrect struct page offsets**. Compared with the successful S9280 log, `cache08=0000000000000000` + `cache18=ffffff8001cf6800` (normal kernel address), this confirms that BYH7 (6.1.99) has a different struct page layout from DZF2 (6.1.145); check each of the four offsets in Section 3.

## 7. Stable Parameter Baseline (preload.c / environment variables)

```
APP_MIN_BOOT_UPTIME_SEC      = 120   Wait 120 seconds after boot before privilege escalation (baseline; do not lower)
EXPLOIT_ATTEMPTS             = 24    Total attempts
P0_ATTEMPT_TIMEOUT_SEC       = 45    Per-attempt timeout for the P0 stage
EXPLOIT_ATTEMPT_TIMEOUT_SEC  = 120   Per-attempt exploit timeout
PSELECT_DELAY_USEC           = 20000 Base delay
```

- There is no need to increase the retry budget (192/90/240 were tried without benefit); 24/45/120 is sufficient, while increasing it only masks timing issues.
- The right way to improve hit rate is to ensure the 120-second window and a clean boot environment (disable battery optimization, enable airplane mode, reduce background activity), not to change kernel delay constants.

---

## Relevance to Our Project

1. **BYH7 root-cause correction**: In `RUN_LOG_ANALYSIS.md`, the BYH7 failure was narrowed down from "pipe_buffer layout difference" to **incorrect `struct page` field offsets** (vmemmap address signature with `fffffffe` prefix); check the four values, including `STRUCT_PAGE_SIZE=0x40`, against 6.1.99.
2. **App-domain verification**: BYH7 testing runs in the App (Shizuku shell domain); the article notes that cgroup membership affects cache matching. The match between BYH7's `selected=0xffffff8001cf7100` (cgroup2k) and the target cache may also be affected by the App domain, so check the runtime environment as well as offsets.
3. **Timing parameters**: `fusion-s24u` already uses `APP_MIN_BOOT_UPTIME_SEC=120`, as recommended in the article; the App-side `EXPLOIT_ATTEMPTS=30` is slightly above the article's 24 and should be fine.
4. **New CVE-2026-64560**: The article's author is experimenting with it (triggering kernel crashes); no stable conclusions are available yet, so continue monitoring.

---

## Acknowledgments (as in the original)

- BuSung-dev / Root-My-Galaxy — original exploit author and payload repository
- NebuSec / CyberMeowfia — CVE-2026-43499 discoverers

---

> Return to [Documentation index](README.md) · [Root README](../README.md)
