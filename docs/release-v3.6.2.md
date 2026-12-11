# v3.6.2

This release focuses on stabilizing the 98260 engine: it fixes the issue where a soft reboot caused a hard reboot and enforces the rule of one attempt per boot.

## 0x00 Safe unlink

After a successful 98260 run, the process is parked while holding the victim's stale `timerqueue_node`. Previously, if a soft reboot occurred
(the system killed the parked process), init reaped the zombie, and `cleanup_posix_cputimers()` accessed a node on an already freed page,
causing a kernel panic → the "hard reboot" users saw.

Before parking, the process now:
1. Records each held victim's `k_itimer`
2. Uses the exploit's own physrw to read `it_signal` and zeroes the **three CPU-clock timerqueue tree roots** (rb_root + rb_leftmost) in the victim's `signal_struct`
3. This leaves an empty tree to traverse if the parked process later dies and the zombie is reaped, preventing a second unlink

Offsets were calibrated from the EZIF 6.1.162 kernel BTF; they are not guesses:

| Field | Offset |
|---|---|
| `k_itimer.it_signal` | 0x60 |
| `signal_struct.posix_cputimers` | 0x120 |
| `posix_cputimer_base` stride / `tqhead` | 0x18 / +0x8 |
| Three tree roots | sig + 0x128 / 0x140 / 0x158 |

Bounds are checked before reading; if an offset is invalid, the code skips it and writes no memory.

## 0x01 One run per boot (enforced)

Observed issue: running 98260 multiple times during one boot can leave the kernel state dirty, causing the exploit to panic partway through plant
(the log stops at plant1, before parking). The app now records the attempt result for the current boot:
- If an attempt has already failed during this boot → block another attempt and prompt "Please reboot first"
- If an attempt succeeded, allow it without showing the prompt again

## 0x02 3.2.5 path confirmed working

Verified on a real device (SM-S9280 EZIF):
- 3.2.5 + ephemeral: root works normally
- Soft reboot no longer causes a hard reboot
- Vector / Zygisk modules load normally after a soft reboot

EZIF continues to default to 3.2.5.

## 0x03 3.3.0

3.3.0 now does only one thing: uses a fake `am` to block ksud from "automatically opening the manager."
**It no longer moves `/data/adb/modules`** — doing so in the previous release skipped KSU's module stage,
so Vector/Zygisk would never load during that boot (the reason the 3.2.5 path worked while 3.3.0 did not).

Tradeoff: 3.3.0 late-load now runs the stage normally, and Vector/Zygisk restart system_server (one framework restart).
3.3.0 remains experimental: its stock multi-KMI module can occasionally cause a system_server crash loop on EZIF → RescueParty → full-device reboot.

## 0x04 Other

- The engine is now consistently called "98260 UAF" in logs and on the home page (SamTimer is an implementation reference, not the vulnerability name)
- Added SM-S921E DZIF to the model table (issue #33: tested with 98260 + 3.2.5)

NanoTurtle, 2026/11/08
