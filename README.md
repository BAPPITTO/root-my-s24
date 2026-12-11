# RootMyS24 — BAPPITTO fork

This repository is a modified fork of [NanoTurtle1145/root-my-s24](https://github.com/NanoTurtle1145/root-my-s24), maintained by **BAPPITTO**. Upstream authorship and attribution remain with the original project and its contributors. This fork is independent and is not an official upstream release or endorsed by Samsung.

## Fork-specific notes

- Runtime log uploads, in-app feedback submissions, and the online payload manifest are disabled by default in this fork. The app uses bundled payload metadata unless it is an official build. Read the [privacy policy](docs/PRIVACY.md) before using or distributing a build.
- Update manifests and announcements still use the original project's hosted service; the forum is also hosted upstream and is contacted only when that feature is used. These are not services operated by BAPPITTO.
- Release builds must use a keystore controlled by the fork maintainer. Never reuse or imitate the upstream signing key. Because this fork retains the upstream application ID, Android will not install a differently signed fork over an existing upstream app; uninstalling the old app removes its local data.
- Verify device and firmware support before use. This project contains low-level Android components and can crash or damage a device if used on an unsupported configuration.

## License and credits

The project is distributed under **GNU GPL-3.0**, as stated in [`LICENSE`](LICENSE). Third-party code and bundled assets may have separate terms; see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md). Fork modifications do not remove or replace upstream copyright notices.

The upstream documentation and technical background are in [`docs/README.md`](docs/README.md). Contributions and fork build guidance are in [`CONTRIBUTING.md`](CONTRIBUTING.md) and [`docs/ci-release.md`](docs/ci-release.md).

Issues for this fork: [github.com/BAPPITTO/root-my-s24/issues](https://github.com/BAPPITTO/root-my-s24/issues).
