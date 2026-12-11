# RootMyS24 Privacy Policy

Updated: 2026-11-07 · Author: NanoTurtle · Applies to: `cn.nanoturtle.rootmys9280`

---

## 0x00 First, to be clear

RootMyS24 is a temporary root tool, not an app for collecting your data.

I am a student myself and have no interest in building user profiles. I wrote this mainly because the app sends run logs to a server I operate, and that server records IP addresses. I want to explain that clearly.

---

## 0x01 What I receive

The app sends the following only **with your permission**:

- **Run log**: the complete process of one root attempt, including firmware, kernel, payload used, and the status and errors at each step
- **Device information**: model, device codename, Android version, SDK, app version, package name, and APK signing certificate hash
- **Install identifier**: a randomly generated UUID created on first launch and stored locally. It is not an IMEI, serial number, or Android ID, and is not shared across apps
- **Network metadata**: IP address, User-Agent, and request time. These are recorded automatically by the server

**Data the app does not access**: contacts, SMS, call history, photos or files, location, IMEI, serial number, advertising ID, or accounts. The app contains no advertising or analytics SDK.

---

## 0x02 Log sharing

You are asked once on first launch. You can change this anytime under **Settings → Privacy → Log sharing**:

- **Always**: upload automatically after every run
- **Manual** (default): ask you after every run
- **Never**: keep logs on this device only; do not connect to the network

The default is Manual. Nothing is uploaded without your knowledge.

---

## 0x03 How the data is used

1. Determine where a root attempt failed, and on which device model and kernel
2. Adapt the app for new device models and firmware
3. Calculate success rates and assess whether payloads or the process need changes
4. Apply server-side rate limits to prevent abuse

That is all. The data is not sold, used for advertising, or used to build profiles.

---

## 0x04 What I will not do

- I will not use this data for advertising
- I will not sell it to third parties
- I will not publish raw logs, IP addresses, cities, or install identifiers

Public statistics show aggregate data only, such as counts, device-model distribution, and success rates.

---

## 0x05 IP addresses

The server records request IP addresses, as websites generally do. They are used for only two purposes: rate limiting (to prevent API abuse) and aggregate regional statistics (for example, the number of users in each country).

IP addresses are not made public or used for anything else.

---

## 0x06 Storage and deletion

Logs are stored on a server I operate (`blog.nanoturtle.cn`). **There is currently no automatic cleanup mechanism**; logs are retained for troubleshooting and statistics.

To request deletion of your logs:

- Open Settings → Privacy to find your install identifier
- Contact me through [GitHub Issues](https://github.com/NanoTurtle1145/root-my-s24/issues) and send me the identifier
- I will manually delete the matching records

Clearing app data resets the install identifier, so earlier logs can no longer be linked to your phone.

---

## 0x07 Why the app requests permissions

| Permission | Purpose |
|---|---|
| `INTERNET` / `ACCESS_NETWORK_STATE` | Check for updates and upload logs when you allow it |
| `POST_NOTIFICATIONS` | Show root-process progress |
| `WAKE_LOCK` | Keep the device awake during a run |
| `REQUEST_INSTALL_PACKAGES` | Install the KernelSU manager and updates |
| `QUERY_ALL_PACKAGES` | Detect whether components such as KernelSU and Shizuku are installed |
| `FOREGROUND_SERVICE` | Run the root process in a foreground service |

---

## 0x08 Third parties

- **GitHub**: check for updates and download Releases, subject to GitHub's privacy policy
- **Shizuku**: authorize shell execution locally; no data is uploaded
- No data is shared with other third parties, except as required by law

---

## 0x09 Your rights

- Turn off log uploads and clear local logs
- Clear app data to reset the install identifier
- Ask me to delete server-side logs

---

## 0x0A Changes and contact

Policy changes will be posted on GitHub and the blog, and announced in the app. Continuing to use the app means you accept the updated policy.

- GitHub: <https://github.com/NanoTurtle1145/root-my-s24/issues>
- Blog: <https://blog.nanoturtle.cn>

---

## English

### 0x00 First of all

RootMyS24 is a temporary root tool. It is not here to collect your data.

I am a student, not a company. I wrote this because the app uploads run logs to my own server, and the server sees your IP. So I should explain it clearly.

### 0x01 What I get

Only **if you allow it**:

- **Run log**: the whole process of one root attempt — firmware, kernel, payload, each step, errors
- **Device info**: model, device codename, Android version, SDK, app version, package name, APK signing certificate hash
- **Install ID**: a random UUID made on first launch and stored on your phone. Not IMEI, not serial number, not Android ID. It cannot follow you to other apps
- **Network metadata**: IP address, User-Agent, request time. The server records these automatically

**What I never touch**: contacts, SMS, call logs, photos/files, location, IMEI, serial number, advertising ID, accounts. There is no ad or analytics SDK in the app.

### 0x02 Log sharing

You are asked once on first launch. Change it anytime in **Settings → Privacy → Log sharing**:

- **Always**: upload after every run
- **Manual** (default): ask you after every run
- **Never**: keep it on your phone, no network

The default is manual. Nothing is uploaded silently.

### 0x03 What I use it for

1. See where your root failed, on which device and kernel
2. Support new devices and firmware
3. Measure success rate and improve payloads
4. Rate limiting on the server, to stop abuse

That is all. No selling, no ads, no profiling.

### 0x04 What I never do

- No ads with this data
- No selling to third parties
- No raw logs, IPs, cities or install IDs on public pages

Public charts show aggregate numbers only: counts, device distribution, success rate.

### 0x05 IP address

The server records the request IP, like any website does. It is used for two things only: rate limiting and aggregate region stats (for example, how many users per country).

The IP is not public and not used for anything else.

### 0x06 Storage and deletion

Logs live on my own server (`blog.nanoturtle.cn`). **There is no automatic cleanup right now** — they stay for diagnostics and statistics.

If you want your logs deleted:

- Open Settings → Privacy to see your install ID
- Open a [GitHub Issue](https://github.com/NanoTurtle1145/root-my-s24/issues) and send me the ID
- I will delete the matching records by hand

Clearing app data resets the install ID, so old logs can no longer be linked to your phone.

### 0x07 Permissions

`INTERNET` / `ACCESS_NETWORK_STATE` (update checks, log upload when allowed), `POST_NOTIFICATIONS` (progress), `WAKE_LOCK` (stay awake during a run), `REQUEST_INSTALL_PACKAGES` (install KernelSU manager and updates), `QUERY_ALL_PACKAGES` (detect installed KernelSU/Shizuku components), `FOREGROUND_SERVICE` (run the root flow).

### 0x08 Third parties

- **GitHub**: update checks and Release downloads, under GitHub's own privacy policy
- **Shizuku**: local authorization for shell commands, nothing uploaded
- Apart from these and legal requirements, nothing goes anywhere

### 0x09 Your rights

- Turn off log upload and clear local logs
- Clear app data to reset the install ID
- Ask me to delete server-side logs

### 0x0A Changes and contact

Updates go to GitHub and the blog, with an in-app notice. Continued use means you accept the new version.

- GitHub: <https://github.com/NanoTurtle1145/root-my-s24/issues>
- Blog: <https://blog.nanoturtle.cn>

---

NanoTurtle,2026/11/07
