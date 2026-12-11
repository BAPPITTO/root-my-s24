# v3.5.5

## Release highlight: success-rate fix

The previous release (build 232/233) mistakenly changed `EXPLOIT_ATTEMPTS` to 1, causing the success rate to drop from around 70% to 0–20%.
The server data clearly shows this:

| Version | Internal attempts | EZIF success rate |
|---|---|---|
| v3.5.2-beta.227 (and earlier) | 1/30 | 76–100% |
| v3.5.3 / v3.5.4（232/233） | 1/1 | 0–20% |

This release restores 30 internal attempts. The 43499 exploit relies on retries within the payload; most successful cases occur on
attempts 3–7, so allowing just one attempt is essentially a lottery.

## 0x01 Payload updates

- Updated the SM-S9280 (mainland China / Hong Kong EZIF) payload to a build verified on 2026-11-04
  (sha256 `62d50ee4…`; 43499 obtained root on attempt 3/5 in that run)
- Updated the shared payload for all flavors as well

## 0x02 Privacy policy

- Added an in-app "Privacy Policy" page (Settings → Privacy / next to About → Must-read guide)
- Its content matches `docs/PRIVACY.md` in the repository and explains the three log-sharing modes, install ID, and use of IP addresses
- Includes a lightweight Markdown renderer, with no third-party dependencies

## 0x03 Other

- Added a GitHub Actions release workflow (signed build + Release)
- The SELinux toggle in settings now uses `su` within the app process (left over from the previous release)

## Known issues

- The server has blocked log uploads from builds 232/233; historical logs from those versions have also been cleared (backups retained)
- Refer to the README model table for device adaptation status
