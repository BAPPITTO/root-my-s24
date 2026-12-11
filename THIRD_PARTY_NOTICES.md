# Third-party notices

RootMyS24 is a GPL-3.0 fork of [NanoTurtle1145/root-my-s24](https://github.com/NanoTurtle1145/root-my-s24). The original project and contributor credits remain in place. The repository-level GPL-3.0 license does not replace the licenses of independently licensed components or assets.

## Identified source and bundled components

| Component | Use / location | License and source |
|---|---|---|
| Shizuku | Pairing compatibility code and bundled `libadb.so` | Apache-2.0; [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku). A copy of the license is included at `app/src/main/assets/licenses/SHIZUKU-APACHE-2.0.txt`. |
| SamTimer | Reference implementation and related 98260 assets | The original RootMyS24 `CONTRIBUTING.md` identifies SamTimer as MIT-licensed. The [SamTimer repository](https://github.com/RiosWesley/SamTimer) currently has no root license file or GitHub license metadata, so its copyright notice and grant have not been independently verified. Confirm the applicable terms for each redistributed asset before publishing binaries. |
| Root-My-Galaxy-Payloads | Referenced payload source and related adaptations | Apache-2.0; [BuSung-dev/Root-My-Galaxy-Payloads](https://github.com/BuSung-dev/Root-My-Galaxy-Payloads). The upstream license is available in that repository. |
| KernelSU | Bundled `ksud` / driver assets | The upstream v3.2.5, v3.3.0, and v3.3.1 tags use GPL-3.0. See [tiann/KernelSU](https://github.com/tiann/KernelSU) and the bundled license text at `app/src/main/assets/gpl-3.0.txt`. The repository also includes a GPL-2.0 text file; verify which asset it covers before release. Provide corresponding source as required for each distributed binary. |
| Vector | UI components and GitHub project-activity implementation | GPL-3.0; [JingMatrix/Vector](https://github.com/JingMatrix/Vector). Its license text is retained in `app/src/main/assets/gpl-3.0.txt`; the upstream project is also credited in `docs/README.md`. |

## Dependency licenses

Direct Gradle dependencies are declared in `gradle/libs.versions.toml` and module build files. Their upstream licenses and notices remain applicable; consult each artifact's Maven metadata and source repository when redistributing a built APK. This notice is not a substitute for preserving required notices or providing corresponding source where a license requires it.

## Provenance caveat

Not every binary payload in this repository has an embedded source, revision, or license marker. Before redistributing a payload whose provenance or license cannot be established from its port report and upstream source, obtain confirmation from its author or exclude that asset from the release. Do not treat this notice as a blanket relicensing of third-party works.
