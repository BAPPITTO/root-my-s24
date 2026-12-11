# Run-log success-rate summary (2026-11-16)

> Data source: the collection service's `run_logs` table; **most recent 45 days**; filter `source <> 'manual'` (exclude manually uploaded diagnostic logs),
> `origin <> 'third_party'` (exclude packages not signed by the official key).
> The unit of analysis is **build number + engine**. "Repeated retries on one device" are distinguished from "multiple devices": the primary metric is
> the **number of independent installs with at least one success** (`ok_installs`), not the number of runs—both 98260's "one run per boot"
> and GhostLock's "24–30 attempts per round" distort run counts.

## Classification rules

A "build number + engine" combination is classified as **tested** only if it meets all of these conditions:

1. **At least 3 independent installs** succeeded in the past 45 days (to avoid inflating the rate with one device);
2. Overall round success rate ≥ 40% (GhostLock) / ≥ 50% (98260);
3. Success uses a payload actually present in the app and selectable for that build (no manually modified package);
4. There is a specific device entry or shared entry for it (otherwise, add an entry first).

Counterexample: `S9260ZHU6EZIF` had 5 successful installs, but an overall success rate of only 3.7% (134 runs)—a typical
"occasional hit"; it is not classified as tested.

## 98260 engine (posix-cpu-timers)

| Build number | Independent installs | Successful installs | Runs | Successes | Overall round success rate | Conclusion |
|---|---|---|---|---|---|---|
| S928BXXS6EZJ1 | 24 | **22** | 97 | 53 | 54.6% | Tested (EZJ1, 98360 engine) |
| S9280ZHU6EZIF | 5 | **5** | 18 | 13 | 72.2% | Tested (EZIF) |
| S9210ZHS6EZJ1 | 6 | **6** | 12 | 9 | 75.0% | Same kernel 34343818; covered by the EZJ1 entry |
| S9280ZHS6EZJ1 | 5 | **4** | 24 | 12 | 50.0% | Tested (EZJ1) |
| S928BXXU6EZIF | 8 | **7** | 18 | 12 | 66.7% | Tested (European EZIF) |
| S921EXXU3DZIF | 2 | 2 | 20 | 11 | 55.0% | Tested (S921E DZIF; small sample) |
| S928WVLU6EZIF | 3+ | 3+ | 14 | 12 | 85.7% | US S928W: sufficient sample, but no entry; not adding one yet |
| S928U1UEU6EZJD | 2 | 2 | 16 | 7 | 43.8% | Below the install threshold |
| S921BXXSIEZJ1 / S921BXXUHEZIF | 3 / 4 | **0 / 0** | 15 / 12 | 0 | 0% | Exynos: 98260 is also incompatible with this platform |

## 43499 engine (rtmutex)

| Build number | Independent installs | Successful installs | Runs | Successes | Overall round success rate | Conclusion |
|---|---|---|---|---|---|---|
| S928BXXU6EZIF | 100 | **48** | 301 | 119 | 39.5% | Tested (S928B EZIF baseline) |
| S9280ZCS6DZH3 | 56 | **33** | 153 | 64 | 41.8% | Tested (DZF2 covers DZE2–DZH3) |
| S9280ZCS6DZI1 | 136 | **48** | 423 | 96 | 22.7% | No DZI1 entry; needs a separate payload (r37); not promoted |
| S9280ZHU6EZIF | 41 | **20** | 122 | 51 | 41.8% | Covered by DZF2 |
| S9280ZCS6DZG1 | 26 | **13** | 115 | 33 | 28.7% | Covered by DZF2 |
| **F9560ZCS4DZH5** | 15 | **10** | 143 | 60 | 42.0% | **Entry added in this update** (Hong Kong Fold6, shares DZF2 payload) |
| **S928U1UEU6EZIF** | 13 | **7** | 34 | 18 | 52.9% | US S928U1: succeeded with S928B EZIF payload; entry under evaluation (US has no Region) |
| **F956NKSU4EZIH** | 9 | **6** | 33 | 21 | 63.6% | **Entry added in this update** (Korean Fold6, shares S928B EZIF payload) |
| S9210ZCS6DZI1 | 25 | 11 | 135 | 15 | 11.1% | Tested (S9210 DZI1 entry) |
| S9210ZCS6DZH3 | 5 | **5** | 24 | 17 | 70.8% | Covered by DZF2 (DZH3 is in range) |
| S9280ZCS6DZF2 | 7 | 4 | 11 | 7 | 63.6% | DZF2 baseline |
| **W9025ZCS4DZH5** | 3 | **3** | 39 | 29 | 74.4% | **Entry added in this update** (W25 DZH5) |
| **W9025ZCS4DZG3** | 4 | **4** | 4 | 4 | 100% | **Entry promoted to tested in this update** |
| S9280ZCS6DZE2 / S9280ZHS6DZG1 | — | ≤1 | — | — | Low | Not promoted |
| CZB2 (S9210/S9280ZCS5CZB2) | 3 | 2 | 7 | 2 | 28.6% | Remains untested |
| S9260ZHU6EZIF | 9 | 5 | 134 | 5 | 3.7% | Counterexample: occasional hit; not promoted |
| S928BXXS6EZJ1 | 42 | 2 | 110 | 4 | 3.6% | 43499 is fixed on EZJ1 and should no longer be used (hence the new 98260 entry) |

## Changes made in this update

| Change | Evidence |
|---|---|
| Added `S928BEZJ1` (98260 + 3.2.5) | 22 independent installs succeeded; prevents EZJ1 users from mistakenly using the 43499 EZIF entry (3.6%) |
| Added `S9280EZJ1` (98260 + 3.2.5) | 4 independent installs succeeded |
| Added `F9560DZH5` (43499, shares DZF2 payload) | 10 independent installs succeeded + two manual successes in issue #36 |
| Added `F956NEZIH` (43499, shares S928B EZIF payload) | 6 independent installs succeeded |
| Added `W9025DZH5` (43499, shares DZF2 payload) | 3 independent installs succeeded |
| Promoted `W9025DZG3` to `tested = true` | All 4 independent installs succeeded |
| Not promoted: `S9280DZJ3` | Only verified through manual staging; no in-app run logs yet |

## Notes and limitations

- The `build_tag` in logs comes from the device fingerprint; malformed build strings from some third-party ROMs / non-Samsung devices were filtered using Samsung build formats.
- A success on a build may come from a user manually selecting a different profile. This table still counts it as "usable on this build,"
  because it proves the payload can run on that kernel; however, the corresponding entry should still provide the option to avoid users selecting a GHOSTLOCK entry by mistake.
- Overall round success rates are naturally low (multiple attempts per GhostLock round; 98260 parked failures require a reboot),
  so thresholds vary by engine instead of using a uniform 60% cutoff.
