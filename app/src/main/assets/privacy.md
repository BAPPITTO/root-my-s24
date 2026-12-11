# RootMyS24 Fork Privacy Policy

Updated: 2026-12-11

Maintainer: BAPPITTO
Applies to: `cn.nanoturtle.rootmys9280`

This policy describes the BAPPITTO source fork. Builds distributed by other parties may change endpoints or behavior; review the source and build provenance of any APK before installing it.

## Runtime logs

This fork compiles an empty collection endpoint, so runtime logs and in-app feedback are not sent to the upstream collection server by default. A previously saved upstream endpoint is migrated to blank. The app can only submit either if a distributor configures a non-empty endpoint and the selected log-sharing setting permits it. A distributor who configures an endpoint is responsible for publishing the applicable policy for that service.

Root-attempt logs are stored locally by the app. They can contain device and firmware details, selected payload and driver names, process status, and diagnostic output.

## Network requests

- **Announcements:** the app can request announcement content from the original project's host at `blog.nanoturtle.cn`. The host receives ordinary request metadata such as IP address, User-Agent, and request time.
- **Update checks:** when an update check is requested, the app contacts the original project's update service with the build series. The service and any selected download host receive ordinary request metadata. The update service is operated upstream, not by BAPPITTO.
- **Online payload manifest:** non-official builds use bundled metadata and do not request the upstream payload manifest.
- **Forum:** if you choose to use the forum feature, the app stores your token in private app preferences and sends it with a random installation identifier to the original project's forum service to obtain a short-lived access URL. That service is operated upstream.
- **GitHub and module catalogs:** project-activity data and module catalogs may be fetched from GitHub and LSPosed-operated hosts when those screens are used. The associated providers receive ordinary request metadata.
- **DNS-over-HTTPS:** some app requests may use Cloudflare's DNS-over-HTTPS service, which receives the DNS query and ordinary network metadata.
- **External links and downloads:** opening links or downloading a release contacts the destination provider under its own privacy policy.

This fork does not operate the upstream services and cannot verify their retention or deletion practices. Do not submit sensitive information to a third-party service unless you trust its operator.

## Permissions and local data

The app has no advertising or analytics SDK. It uses network access for the features above, notifications and a foreground service for process status, a wake lock during work, and package visibility to detect related apps. App data, including local logs and preferences, is stored in the app's private storage and is removed when the app is uninstalled or its data is cleared.

## Contact

For this fork, use [BAPPITTO/root-my-s24 issues](https://github.com/BAPPITTO/root-my-s24/issues). For requests concerning the original project's hosted services, contact that service's operator through [NanoTurtle1145/root-my-s24](https://github.com/NanoTurtle1145/root-my-s24).
