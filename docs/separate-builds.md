# Packaging by series (separate builds)

One APK is about 48 MB, of which **58.7 MB is KSU drivers** and 5.7 MB is CVE payloads — yet each device needs only
**one driver + a few payloads**. This plan builds multiple APKs from the same code, grouped by device series and **test status**,
and includes multiple installers in one release.

## 1. Publish three builds

| flavor | Contents | Size | Version name |
|---|---|---|---|
| `all` | All payloads and drivers (= original full package, backward compatible) | 48.3 MB | `3.5.2-beta.224` |
| `s24` | **Real-device-tested** payloads for the S24 series + corresponding drivers | **8.6 MB** | `3.5.2-beta.224-s24` |
| `fold` | **Real-device-tested** foldable payloads + corresponding drivers | **5.9 MB** | `3.5.2-beta.224-fold` |
| `exp` | All payloads + **"Show untested payloads" enabled by default** (for testers only) | 48.3 MB | `3.5.2-beta.224-exp` |

- `versionCode` / `applicationId` are the same across all builds, and they use the same signature → **they can be installed over one another**
  (`all` ↔ `s24` ↔ `exp` can upgrade directly; no uninstall is needed).
- **`s25` / `s23` / `s26` / `w` are not published yet**: these series currently have **no payloads verified on real devices**,
  so their packages would contain no payloads. They will be generated automatically when tested entries are available (server `payloads.json` marks them `tested=true`).

> All three server-side channels are retained (`all` / each series / `exp`) to make switching/rollback possible if issues arise.

## 2. How "tested" status is determined

The status is **snapshotted at build time** using the same logic (`isTested()`) as at runtime:

- `tested = true` in the server's `payloads.json` takes precedence;
- if an entry is missing from the manifest, fall back to the code default in `RootViewModel.FirmwareVersion`.

The snapshot is saved in `app/tested_payloads.json` (committed to the repository). Refresh it with:

```sh
python3 tools/split_assets.py --refresh-tested   # Fetch the latest status from the server and redistribute
```

> Current snapshot: **4 of 61 entries are tested** (`DZF2` / `S9210DZI1` / `S928BEZIF` / `F741NDZE1`),
> so only `s24` and `fold` have official series builds.

## 3. How assets are split

`tools/split_assets.py` derives the assets needed by each flavor from the entries in `RootViewModel.FirmwareVersion`
and distributes them to `app/src/<flavor>/assets/` (hard links, no extra disk usage; script is idempotent):

```
app/src/main/assets/        Shared across all series: root helper, licenses, legacy default payload
app/src/<flavor>/assets/    Payloads + drivers exclusive to that flavor
app/src/exp/assets/         Same as all (everything); differs only in the default toggle and version suffix
```

Special rule (`EXTRA_ALL` in the script): `ksud-czb2/dzf2/dzh3-32601` (dedicated drivers named by the server's `ksu` option),
the three BakaSU assets, and the DirtyFrag 5.10 LKM are included only in `all` and `exp`,
because `KsuOption.asset` is an "asset name in APK assets" and must be bundled.

## 4. Runtime behavior

- **`PACKAGED_ENTRIES`**: `split_assets.py` generates `app/series_entries.json`; Gradle injects comma-separated entry names by flavor; the app uses these to filter the firmware list — **every listed entry has its corresponding payload in the package**.
- `exp` flavor: `BuildConfig.SERIES == "EXP"`, `untestedPayloadsDefault = true`,
  so "Show untested payloads" is enabled by default and testers do not need to turn it on manually in settings.
- If a series-specific build is installed on the wrong series, the firmware-selection page shows a clear message at the top (`firmware_wrong_series_pack`).

## 5. Build and release

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk

# Release set (artifacts in app/build/outputs/apk/<flavor>/release/)
./gradlew :app:assembleAllRelease :app:assembleS24Release \
          :app:assembleFoldRelease :app:assembleExpRelease -Prms24Channel=beta

# One-command release: build → verify version/suffix/signature → multiple assets in one GitHub release
#                      → upload to a server only when explicitly configured
python3 tools/release_flavors.py --channel beta --dry-run   # build + verify + generate manifest only
python3 tools/release_flavors.py --channel beta             # publish to this fork's GitHub release
python3 tools/release_flavors.py --channel beta --publish-server # opt in to your configured server
```

Artifact naming:

```
RootMyS24-v<version>-build<code>.apk          (all; retains the old naming)
RootMyS24-v<version>-build<code>-s24.apk
RootMyS24-v<version>-build<code>-fold.apk
RootMyS24-v<version>-build<code>-exp.apk
```

## 6. Update channels

- Client: `UpdateChecker` requests `update.php?series=<BuildConfig.SERIES in lowercase>`.
- Server `update.php`: the manifest supports a `channels` map; if the requested series is absent → fall back to `all`;
  legacy-format manifests are returned for every series (backward compatibility); the `series` parameter is sanitized with `^[a-z0-9]{1,12}$`;
  `size` is calculated by the server at request time.
- `latest.json` has this form:

```json
{ "versionName": "...", "versionCode": 224,
  "channels": {
    "all":  { "file": "...-build224.apk",      "sha256": "...", "mirror": "..." },
    "s24":  { "file": "...-build224-s24.apk",  "sha256": "...", "mirror": "..." },
    "fold": { "file": "...-build224-fold.apk", "sha256": "...", "mirror": "..." },
    "exp":  { "file": "...-build224-exp.apk",  "sha256": "...", "mirror": "..." }
  } }
```

## 7. Follow-up tasks

1. **CI validation**: add a `split_assets.py --check` step to avoid forgetting to redistribute assets / refresh the tested snapshot after adding payloads.
2. **Server `dl/` storage**: four additional APKs per version (about 110 MB); old versions need regular cleanup.
3. Add the corresponding flavor to `RELEASE_FLAVORS` once there are tested entries for `s25/s23/s26/w`.
