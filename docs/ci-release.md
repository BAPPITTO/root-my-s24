# GitHub Actions Release Workflow

`.github/workflows/release.yml` builds signed APKs by series and can optionally create a GitHub Release.

## CI

`.github/workflows/ci.yml` runs on pull requests, pushes to `main`, and manual dispatch. It checks Gradle
tasks without uploading build artifacts, PHP syntax, Python tool syntax, and workflow YAML syntax.

## Triggers

| Trigger | Behavior |
|---|---|
| Push tag `v*` | Build automatically + create a Release; tag containing `-` (e.g. `v3.5.5-beta.240`) → pre-release; plain version tag (`v3.5.5`) → stable |
| Manual `workflow_dispatch` | Specify `channel` / `flavors` / whether to publish / release tag |

## Repository signing secrets

Location: repository Settings → Secrets and variables → Actions → Repository secrets.
All four secrets are required for tag-triggered builds and any run that publishes a GitHub Release.
Manual builds with publishing disabled may omit all four secrets; those builds use debug signing and
are for self-testing only. Do not distribute those APKs. If any signing secret is set, all four must
be configured.

| Secret | Contents |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded keystore owned by this repository's maintainer |
| `ANDROID_STORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Key password |

> **Fork requirement:** use your own signing key; never copy or reuse the upstream project's keystore. Generate and store it outside the repository. For local builds, these values go in `~/.gradle/gradle.properties`; in CI, the workflow appends them to the project's `gradle.properties`.
> They are removed when the runner is destroyed after the build and are never added to the repository.

## Build parameters

- JDK 21, Android SDK `platforms;android-37.0` + `build-tools;37.0.0` + NDK `29.0.14206865`
- CMake is provided by `pip install cmake ninja` (project requires ≥ 3.29.8)
- `versionCode` = `git rev-list --count origin/main`; `versionName` = latest stable tag + (channel suffix)
  → CI requires `fetch-depth: 0`; the workflow already handles this
- Default release set: `all,s24,fold,exp` (matches `tools/release_flavors.py`)

## Artifacts

`dist/RootMyS24-v<ver>-build<code>[-<flavor>].apk` + `dist/SHA256SUMS.txt`，
Retained for 14 days as an Actions Artifact; also uploaded to GitHub Release when published.

## Interactive script

```sh
python3 tools/ci_release.py            # Menu: build / build+publish / create tag / refresh status / download artifacts
python3 tools/ci_release.py --status   # View recent runs
python3 tools/ci_release.py --build --channel beta --flavors s24
python3 tools/ci_release.py --tag v3.5.5          # Create and push a tag (publishes automatically)
python3 tools/ci_release.py --download latest      # Download artifacts from the latest run to dist/
```

The token is read from `~/.config/dsh/github.token` and is not written to logs. Artifact downloads automatically handle
GitHub's signed 302 redirect (the redirected blob URL cannot carry Authorization).

## Relationship to the local release script

`tools/release_flavors.py` publishes to this fork's GitHub Release by default. Server publishing is opt-in and requires `ROOTMYS24_SSH_TOOL` and `ROOTMYS24_REMOTE_DL` to be set for a server you control. GitHub Actions does not upload to a server.

## Nightly (daily build)

`.github/workflows/nightly.yml` automatically builds an **unpublished** artifact from `main` every day to detect breakage early:

| Item | Value |
|---|---|
| Trigger | Every day at **19:30 UTC** (= 03:30 Asia/Shanghai the next day) + manual `workflow_dispatch`<br>Avoids the hour: GitHub schedules are busiest at the top of the hour and can be delayed by hours in practice |
| Channel | Fixed at **`nightly`** (`versionName` like `3.6.4-nightly.307`; dispatch can change it to alpha/beta) |
| Build | Defaults to two release flavors: `s24,all` |
| Signing | Repository secrets present → the repository maintainer's keystore; otherwise → **debug signing** with a warning (self-test only; do not distribute) |
| Artifacts | `dist/RootMyS24-nightly-<YYYYMMDD>-<sha8>-v<ver>-build<code>[-flavor].apk` + `SHA256SUMS.txt` |
| Release | **Rolling pre-release**: tag/release name is `nightly`; each run replaces the previous one (prerelease + APK); the `v*` prefix does not trigger `release.yml` |
| Retention | Actions Artifact for 7 days; `nightly` release overwritten daily (does not use stable release history) |

Equivalent local smoke-test command:

```sh
./gradlew :app:assembleS24Release -Prms24Channel=nightly
# versionName example: 3.6.4-nightly.307-s24

# Channel allowlist (validated by build.gradle.kts; an invalid value fails the build):
#   stable / alpha / beta / nightly
```

> The nightly `versionName` includes `-alpha.<commit-count>` to distinguish it from stable/pre-release versions. If the alpha number looks wrong, first check
> whether the latest tag was pushed (the base version comes from the tag).
