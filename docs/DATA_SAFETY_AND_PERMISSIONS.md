# Google Play Data Safety & Permissions Guide — Multiplayer Card Games

Exact, audited answers for the **Google Play Console → App content → Data safety** form, **Foreground service permissions** declaration, and runtime permission justifications for `com.cardgames.app`.

---

## 1. Data Safety Form (Click-by-Click Guide)

### Overview Questions

1. **Does your app collect or share any of the required user data types?**
   - **Recommended answer: `No`** (see rationale below).
   - **Why `No` is accurate under Google Play's Data Safety policy:**
     - Google Play's [Data Safety Policy](https://support.google.com/googleplay/android-developer/answer/10787469) explicitly exempts:
       1. **On-device processing** (local player profile, Keystore-encrypted Ed25519 keypair in backup-excluded `mcg_secrets/`, saved rulesets, stats, local LAN/Bluetooth/USB/QR/NFC/audio exchanges).
       2. **End-to-end encrypted data** transmitted through a server that cannot read it (our Internet P2P game payloads use Ed25519-authenticated ephemeral ECDH P-256 + AES-256-GCM).
       3. **Ephemeral processing** — data processed strictly in memory for only the time necessary to service the request and never stored or logged (our stateless Go relay on Fly.io holds rooms in RAM only for ≤60 minutes and holds client IPs strictly in RAM for token-bucket rate limiting with zero persistence or logging; online `GET /rooms` refresh is off by default and sends no user ID when triggered; Google STUN transiently reflects IP addresses for `MCG2` NAT traversal; Fly.io's edge proxy handles transport-layer IPs during TLS termination/routing under Fly.io's Privacy Policy).
       4. **User-initiated OS backup** (`android:allowBackup="true"` for non-secret `mcg_store/` only; `mcg_secrets/` is explicitly excluded via `data_extraction_rules.xml` & `full_backup_content.xml`).
       5. **User-initiated third-party sharing & clipboard** (invoking Android's share sheet for SMS/messaging turn codes, explicit Copy/Paste buttons, or tapping optional Game History bibliographic links).
   - **Conservative alternative (if a reviewer asks about Public Room listings or Google Play Services Nearby):**
     - If you ever choose to declare `Yes` conservatively, mark **only**:
       - *Personal info → Name (Display name)* — **Collected: Yes**, **Shared: No**, **Processed ephemerally: Yes**, **Optional: Yes**, **Purpose: App functionality** (only when user explicitly toggles *Public Room* online).
       - *Device or other IDs* / *Diagnostics* — **No** (no analytics, no Ad ID, no crash reporters).
     - And under Security practices:
       - **Is all of the user data collected by your app encrypted in transit?** → **`Yes`** (WSS/TLS + E2EE AES-256-GCM).
       - **Do you provide a way for users to request that their data is deleted?** → **`No` (no user accounts)** or link to local data clearing instructions in Privacy Policy.
   - **Zero Ads / Zero Tracking / Defensive `AD_ID` Removal:** The app has no Ad SDKs, no Firebase, no Analytics, no Crashlytics, and explicitly strips `com.google.android.gms.permission.AD_ID` via `tools:node="remove"` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml).

### Privacy Policy URL
- Host [docs/pages/privacy-policy.html](./pages/privacy-policy.html) via GitHub Pages (e.g., `https://senorsunday.github.io/Multiplayer-Card-Games/privacy-policy.html`) and paste that URL in **App content → Privacy policy**.

---

## 2. Foreground Service Permission Declaration (`FOREGROUND_SERVICE_SPECIAL_USE`)

Google Play requires a formal declaration and short video demo for `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`.

- **Declared Service:** `com.cardgames.app.network.LocalWebHostService`
- **Manifest Property (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`):** `Local Wi-Fi multiplayer card game HTTP server`
- **Why no standard foreground service type fits:**
  - `connectedDevice` requires active Bluetooth/USB/external device profiles (not an embedded local HTTP web server for LAN browsers).
  - `dataSync` is subject to a 6-hour system timeout and is reserved for finite background data transfers, not interactive local multiplayer hosting.
  - `mediaProjection`, `mediaPlayback`, `location`, `camera`, `microphone`, `phoneCall`, and `remoteMessaging` do not apply.
- **Copy-paste justification for Play Console:**
  > Multiplayer Card Games includes an optional, user-initiated "Local Wi-Fi Browser Host" multiplayer mode that runs an embedded HTTP/1.1 + long-poll web server directly on the host device so nearby players on Android, iOS, or laptops on the same Wi-Fi network can scan a QR code and join a tabletop card game in their browser without installing an app. Because tabletop card games last 15–60 minutes and players frequently lock or dim their screens between turns, a foreground service (`specialUse`) with an ongoing, user-visible notification (`Multiplayer Card Games — Web Host`, including a one-tap **Stop Host** button) is required to keep the local HTTP server socket alive without disconnecting guests. The service only starts when the user explicitly starts Local Wi-Fi Browser Host and stops immediately when the user ends the session or taps **Stop Host** in the notification.

### Required Review Demo Video (15–30 seconds)
Record a clean screen capture (and optionally a second device/browser window) showing:
1. Open **Multiplayer Card Games** → pick a game (e.g., Hearts or Crazy Eights) → choose **Local Wi-Fi Browser Host** → tap Start/Host.
2. Grant `POST_NOTIFICATIONS` (if prompted on Android 13+) and pull down the notification shade to clearly show the persistent notification (`Multiplayer Card Games — Web Host` with the **Stop Host** action).
3. Show the local LAN URL / QR code on screen and a browser joining a seat and making a move.
4. Tap **Stop Host** (in-app or in the notification) and show the foreground service notification dismissing cleanly.

---

## 3. Complete Manifest Permission Audit

Every `<uses-permission>` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml) is verified below:

| Permission | API Scope | Runtime? | Trigger & Purpose |
| :--- | :--- | :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | All | No (normal) | Lobbies read-only `GET /rooms` directory, optional Internet P2P relay, LAN NSD/mDNS discovery, and Local Wi-Fi Browser Host. Never used in Solo/Pass-and-Play/Split-Table. |
| `BLUETOOTH`, `BLUETOOTH_ADMIN` | `maxSdkVersion="30"` | No (legacy normal) | Google Nearby Connections peer discovery on Android 8–11. |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | `maxSdkVersion="32"` | Yes (Android 12L / API 32 and below only) | Required by Android ≤ 12L OS APIs to run Bluetooth / Wi-Fi Direct discovery. **Never** used to read, store, or transmit GPS coordinates; never requested on Android 13+. |
| `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (`neverForLocation`) | Android 12+ | Yes | Requested **only** when the user taps Scan, enables the default-off Auto-Scan setting, or starts Offline Nearby multiplayer. |
| `NEARBY_WIFI_DEVICES` (`neverForLocation`) | Android 13+ | Yes | Requested **only** when the user taps Scan, enables Auto-Scan, or starts LAN / Offline Nearby multiplayer. |
| `CAMERA` | All | Yes | Requested **only** when the user opens the in-app QR scanner for join invites, rulesets, or turn codes. Frames are decoded in memory only. |
| `RECORD_AUDIO` | All | Yes | Requested **only** when the user taps **Listen** in Audio/UHF Join or Turn Sync. Audio is demodulated in memory and never recorded or uploaded. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | All / Android 14+ | No (declared in Play Console) | Keeps `LocalWebHostService` alive while hosting a Local Wi-Fi Browser table. |
| `POST_NOTIFICATIONS` | Android 13+ | Yes | Requested **only** when starting Local Wi-Fi Browser Host so Android displays the ongoing service notification with a **Stop Host** button. Zero background notification workers exist. |
| `NFC` | All | No (normal) | Enables NFC HCE phone-to-phone tap and NDEF tag reads when the user activates NFC Join / Turn Sync. |
| `com.google.android.gms.permission.AD_ID` | Removed (`tools:node="remove"`) | N/A | Explicitly stripped so no transitive Play Services library can declare Advertising ID permission. |

### Optional Hardware Features
All `<uses-feature>` entries (`camera`, `bluetooth`, `location`, `wifi`, `nfc`, `nfc.hce`, `microphone`, `usb.accessory`, `usb.host`) are marked `android:required="false"` so tablets, Chromebooks, and devices without NFC/cameras remain eligible on Google Play.

### Default-Off Scanning Safeguard
- `NetworkSettings.autoScanWifiAndBluetooth` defaults to **`false`**.
- Entering the Lobbies tab does **not** trigger Wi-Fi/Bluetooth scanning or OS permission prompts until the user taps **Scan** or explicitly opts into Auto-Scan in Settings.
