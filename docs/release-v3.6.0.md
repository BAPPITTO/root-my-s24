# v3.6.0

The version number jumps to 3.6.0 because this is more than a collection of fixes: a second privilege-escalation engine has been added.

## 0x00 New: 98260 UAF engine

In addition to the existing GhostLock (CVE-2026-43499), there is now another engine:

**CVE-2026-98260** (`exec: Cleanup POSIX timers right after de_thread()`, posix-cpu-timers UAF).

- Added an "Escalation engine" selector to the model-selection page: `GhostLock 43499` / `98260 UAF`
- **SM-S9280 `S9280ZHU6EZIF` (One UI 9.0 / 6.1.162)** defaults to 98260 UAF; root has been obtained on a real device
- Chain: timer UAF → pipe read/write → forged workqueue → `call_usermodehelper` → uhexec → late-load
- Does not write cred or interfere with KDP/RKP/DEFEX credential protection
- The exploit runs in a persistent Shizuku UserService process, so sending the app to the background does not affect it

The implementation refers to [SamTimer v1.3](https://github.com/RiosWesley/SamTimer), but the assets, driver, and process were repackaged and calibrated for this project (the bundled ksud is a patched 3.2.5 ephemeral build).

## 0x01 Drivers: differences between 3.2.5 and 3.3.0

EZIF defaults to **3.2.5**: late-load uses `--ephemeral`, which loads only the module, does not write to `/data/adb`, and does not run the module stage,
so **it does not automatically open the KSU manager or perform a soft reboot**.

3.3.0 remains as an experimental option: it can obtain root, but its stock ksud does not support ephemeral mode; it runs `am start` to open the manager and performs one soft reboot
(a framework restart, which is harmless). A red warning appears if you select it; do not ignore it.

## 0x02 Other changes

- Moved the "KSU driver version" and "Escalation engine" selectors into the model-page list so they scroll with it (previously they occupied a fixed half-screen)
- Home-page payload labels now reflect the actual engine; EZIF is no longer shown as a 43499 payload
- Following the original SamTimer approach, the SamTimer flow handles `parking without reap`: it pauses when detected and prompts the user to reboot/retry
- Added a privacy-policy page (Settings → Privacy) and built-in Markdown rendering

## 0x03 Known issues

- If the 98260 UAF fails, reboot to reset the state; do not run it repeatedly during one boot
- The 3.3.0 DDK build (with the DZH3 module bundled) panics immediately when loaded on EZIF; do not use it
- The EZIF 3.3.0 driver cannot run ephemerally: its soft reboot kills the parked 98260 exploit process,
  and without this process "holding the page," the device may hard reboot. **Use 3.2.5 with the 98260 engine** (it does not soft-reboot)

NanoTurtle, 2026/11/07
