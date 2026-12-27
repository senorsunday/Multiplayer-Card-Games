# Google Play Data Safety & Permissions Guide — Multiplayer Card Games

Exact, audited answers for the **Google Play Console → App content → Data safety** form, **Foreground service permissions** declaration, and runtime permission justifications for `com.cardgames.app`.

---

## 1. Data Safety Form (Click-by-Click Guide)

### Overview Questions

1. **Does your app collect or share any of the required user data types?**
   - **Recommended answer: `Yes` (Nearby SDK diagnostics, plus an optional display name and persistent profile public key / peer ID for opt-in Public Rooms, LAN discovery, Bluetooth tables, Local Wi-Fi Browser Host, and Direct USB Cable sessions)** — Disabling the opt-in Public Room directory does not remove the Nearby SDK's diagnostics entry below or optional local/USB display-name and peer-ID exchanges, so the answer stays **`Yes`**.
   - **Exact Play Console declaration:**
     - Because hosting an opt-in **Public Room** sends the host's chosen display name (along with game preset, seat count, and room code) to `GET /rooms` so other players can browse open tables — and optional **Same Wi-Fi (LAN) discovery** (`AppViewModel.kt`, `LobbyDiscovery.kt`, `LanSocketTransport.kt`), **Local Wi-Fi Browser Host** (`LocalWebHostServer.kt`), and **Direct USB Cable** (`UsbDirectTransport.kt`) sessions also transmit host/seat display names (and, in Direct USB `PeerHello` and app-to-app multiplayer sessions, the persistent profile Ed25519 `publicKeyHex`) off-device to other players' devices — declare:
       - *Personal info → Name (Display name)* — **Collected: Yes**, **Shared: No**, **Processed ephemerally: No** (Public Room relay listings are RAM-only and auto-expire after ≤60 minutes of inactivity and are never logged or stored in a database, and LAN DNS-SD beacons / Direct USB greetings are transient; however, in **Local Wi-Fi Browser Host** and other hosted local sessions, guest/peer display names are copied into table seats (`AppViewModel.kt`) and can be retained on the host device inside local paused-match records (`mcg_store/`) whenever the host pauses a match, until the paused match is deleted or local app data is erased), **Optional: Yes** (sent *only* when the user explicitly opts into online Public Rooms or local/USB multiplayer), **Purpose: App functionality**.
       - *Personal info → User IDs (Persistent profile public key `publicKeyHex`)* — **Collected: Yes**, **Shared: No**, **Processed ephemerally: No** (the locally generated Ed25519 profile public key is saved to disk in `LocalPersistenceRepository.kt`, sent to other players in plaintext during the initial **LAN TCP handshake** (`AppViewModel.kt`, `LanSocketTransport.kt`) and with your display name in unencrypted **Direct USB Cable** `PeerHello` frames (`UsbDirectTransport.kt`, `AppViewModel.kt`), and stored in seat/paused-match records so players can rebind matches; users can rotate this key anytime in Settings), **Optional: Yes** (sent *only* when the user explicitly opts into multiplayer), **Purpose: App functionality**.
       - *App info and performance → Diagnostics* — **Collected: Yes**, **Shared: Yes** (Google uses it to improve its own API, so the service-provider exemption doesn't apply), **Optional: No** (the device's *Usage & diagnostics* setting controls it, not an in-app toggle), **Purpose: Analytics**. The Google Play services Nearby Connections SDK used for offline tables sends discovery and connection performance metrics with device info (model, country, build and package name) to Google when the device has Usage & diagnostics on. This applies regardless of whether Public Rooms are used. Confirm the current wording against Google's [Nearby Connections overview](https://developers.google.com/nearby/connections/overview), which describes this collection, before each release.
       - *All other categories (Email, Location, Contacts, Photos, Audio, Device/Ad IDs, Crash logs)* — **No**.
     - Under **Security practices**:
       - **Is all user data collected by your app encrypted in transit?** → **`No`**. While opt-in Public Room display names use `wss://` / HTTPS TLS enforced by Android Network Security Config, Nearby SDK diagnostics use Google Play Services TLS, and app-to-app Internet, LAN and Bluetooth game payloads use Ed25519-authenticated ephemeral ECDH P-256 + AES-256-GCM with Trust-On-First-Use key pinning, optional local features transmit user data in plaintext across five paths: **Bluetooth table announcements and handshake** broadcast the room code, the first characters of the host's display name and the phone's Bluetooth name, then exchange `publicKeyHex` in plaintext before key confirmation (`BluetoothBeacon.kt`, `BluetoothBrowserService.kt`, `AuthenticatedStreamPeers.kt`), **LAN NSD/mDNS discovery** publishes the host's display name in the plaintext DNS-SD service name (`AppViewModel.kt`, `LobbyDiscovery.kt`, `LanSocketTransport.kt`), the **LAN TCP handshake** transmits `publicKeyHex` as `localPeerId` in plaintext before key confirmation (`AppViewModel.kt`, `LanSocketTransport.kt`), **Local Wi-Fi Browser Host** transmits host/seat display names over plaintext HTTP on local Wi-Fi (`LocalWebHostServer.kt`), and **Direct USB Cable** play — including its manual local TCP/IP fallback — transmits peer display names and persistent profile public keys (`publicKeyHex`) in unencrypted length+CRC32 frames (`UsbDirectTransport.kt`). Because Google Play defines collection as any user data transmitted off the user's device, answer **`No`** unless all of these unencrypted transmissions (including LAN discovery, the LAN handshake identity, Browser Host, and Direct USB) are removed or encrypted.
       - **Do you provide a way for users to request that their data is deleted?** → **`No` (no user accounts or persistent server storage)**; users can rotate their local key or erase all local data in-app anytime.
   - **Why all other app operations are exempt under Google Play's [Data Safety Policy](https://support.google.com/googleplay/android-developer/answer/10787469):**
     1. **On-device processing** (local player profile, Keystore-encrypted Ed25519 keypair in backup-excluded `mcg_secrets/`, saved rulesets, stats, and local QR/NFC/ultrasonic frame decoding — data that does not leave the user's device).
     2. **End-to-end encrypted data** transmitted through a server or network that cannot read it (app-to-app Internet and LAN P2P game payloads).
     3. **Ephemeral transport/rate-limit processing** (stateless Go relay on Fly.io holds client IPs strictly in RAM for token-bucket rate limiting with zero persistence or logging; online `GET /rooms` refresh is off by default and sends no user ID; Google STUN transiently reflects IP addresses for `MCG2` NAT traversal; Fly.io's edge proxy handles transport-layer IPs during TLS termination under Fly.io's Privacy Policy).
     4. **User-initiated OS backup** (`android:allowBackup="true"` for non-secret `mcg_store/` only; `mcg_secrets/` is explicitly excluded via `data_extraction_rules.xml` & `full_backup_content.xml`).
     5. **User-initiated third-party sharing & clipboard** (invoking Android's share sheet for SMS/messaging turn codes, explicit Copy/Paste buttons, or tapping optional Game History bibliographic links).
   - **Zero Ads / Zero Tracking / Defensive `AD_ID` Removal:** The app has no Ad SDKs, no Firebase, no analytics SDK of its own, no Crashlytics (the only Analytics declaration is the Nearby Connections SDK diagnostics above), and explicitly strips `com.google.android.gms.permission.AD_ID` via `tools:node="remove"` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml).

### Privacy Policy URL
- The [Pages workflow](../.github/workflows/pages.yml) (**Settings → Pages → Source: GitHub Actions**) publishes the browser build, and `web/build.gradle.kts` copies [docs/pages/privacy-policy.html](./pages/privacy-policy.html) to the site root, so the policy is served at `https://senorsunday.github.io/Multiplayer-Card-Games/privacy-policy.html`. Paste that URL in **App content → Privacy policy**, and open it in a browser before submitting.

---

## 2. Foreground Service Permission Declaration (`FOREGROUND_SERVICE_SPECIAL_USE`)

Google Play requires a formal declaration and short video demo for `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`. Two services use it, so declare both.

### Local Wi-Fi Browser Host

- **Declared Service:** `com.cardgames.app.network.LocalWebHostService`
- **Manifest Property (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`):** `Local Wi-Fi multiplayer card game HTTP server`
- **Why no standard foreground service type fits:**
  - `connectedDevice` covers interactions with external devices over Bluetooth, NFC, IR, USB, or network connections, and its prerequisites include `CHANGE_WIFI_STATE` or `CHANGE_WIFI_MULTICAST_STATE` (both declared in the manifest), so the platform would accept it. We do not use it because browser guests are not external devices that the app pairs with or controls: they are other people's general-purpose phones and laptops that open a web page served by the host on the shared Wi-Fi, with no pairing step. Play's `connectedDevice` review also expects a video of in-app pairing with an external device, which this feature does not have. The `specialUse` declaration rests on that decision, not on a claim that `connectedDevice` is limited to Bluetooth or USB.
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

### Turn alerts

- **Declared Service:** `com.cardgames.app.network.SharedTableService`
- **Manifest Property (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`):** `Keeps a live multiplayer card table connected so the player can be alerted to their turn`
- **Why it is needed:** From Android 14, the system freezes an app 10 seconds after it leaves the screen. The player's connection to the table then stops, so their turn can't reach them. A push service would avoid this, but the relay is built not to know whose turn it is, and the app uses no Firebase.
- **Why no standard foreground service type fits:** `remoteMessaging` is for text messages between a person's own devices, `dataSync` is for finite transfers, and `connectedDevice` doesn't cover tables on the internet.
- **Copy-paste justification for Play Console:**
  > Players of a live multiplayer card game wait for each other's turns. If a player has turned on "Turn alerts" and leaves the app during a game with people on other devices, a foreground service (`specialUse`) keeps the connection to the table open, and a notification tells them when it is their turn. An ongoing, user-visible notification ("Your table stays connected") shows while it runs. The service starts only when the player leaves the app during such a game with alerts on. It stops when they return, when the game ends, when they close the app, or after an hour without a move. The feature is off until the player turns it on.
- **Demo video:** join a room from a second device, turn on alerts when the app offers them, press Home, show the ongoing notification, make a move on the second device, and show the "It's your turn" notification bringing the game back.

---

## 3. Complete Manifest Permission Audit

Every `<uses-permission>` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml) is verified below:

| Permission | API Scope | Runtime? | Trigger & Purpose |
| :--- | :--- | :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | All | No (normal) | Lobbies read-only `GET /rooms` directory, optional Internet P2P relay, LAN NSD/mDNS discovery, and Local Wi-Fi Browser Host. Also the optional, off-by-default **Keep the full web version on this phone** download, which fetches the published browser version's static files from GitHub Pages (`senorsunday.github.io`). It sends no profile or game data; like any HTTPS request, GitHub Pages sees the phone's IP address. Never used in Solo/Pass-and-Play/Split-Table. |
| `BLUETOOTH`, `BLUETOOTH_ADMIN` | `maxSdkVersion="30"` | No (legacy normal) | Google Nearby Connections peer discovery on Android 8–11, and Bluetooth tables on Android 10–11. |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | `maxSdkVersion="32"` | Yes (Android 12L / API 32 and below only) | Required by Android ≤ 12L OS APIs to run Bluetooth / Wi-Fi Direct discovery. **Never** used to read, store, or transmit GPS coordinates; never requested on Android 13+. |
| `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (`neverForLocation`) | Android 12+ | Yes | Requested **only** when the user taps Scan, enables the default-off Auto-Scan setting, or starts Bluetooth or Offline Nearby multiplayer. |
| `NEARBY_WIFI_DEVICES` (`neverForLocation`) | Android 13+ | Yes | Requested **only** when the user taps Scan, enables Auto-Scan, or starts LAN / Offline Nearby multiplayer. |
| `CAMERA` | All | Yes | Requested **only** when the user opens the in-app QR scanner for join invites, rulesets, or turn codes. Frames are decoded in memory only. |
| `RECORD_AUDIO` | All | Yes | Requested **only** when the user taps **Listen** in Audio/Ultrasonic Join or Turn Sync. Audio is demodulated in memory and never recorded or uploaded. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | All / Android 14+ | No (declared in Play Console) | Keeps `LocalWebHostService` alive while hosting a Local Wi-Fi Browser table, and `SharedTableService` while a player with turn alerts on leaves the app during a game with others. |
| `POST_NOTIFICATIONS` | Android 13+ | Yes | Requested **only** when the user starts Local Wi-Fi Browser Host, so Android displays the ongoing service notification with a **Stop Host** button, or turns on turn alerts, which are off by default. No push service and no background notification workers exist. |
| `NFC` | All | No (normal) | Enables NFC HCE phone-to-phone tap and NDEF tag reads when the user activates NFC Join / Turn Sync. |
| `com.google.android.gms.permission.AD_ID` | Removed (`tools:node="remove"`) | N/A | Explicitly stripped so no transitive Play Services library can declare Advertising ID permission. |

### Optional Hardware Features
All `<uses-feature>` entries (`camera`, `bluetooth`, `location`, `wifi`, `nfc`, `nfc.hce`, `microphone`, `usb.accessory`, `usb.host`) are marked `android:required="false"` so tablets, Chromebooks, and devices without NFC/cameras remain eligible on Google Play.

### Default-Off Scanning Safeguard
- `NetworkSettings.autoScanWifiAndBluetooth` defaults to **`false`**.
- Entering the Lobbies tab does **not** trigger Wi-Fi/Bluetooth scanning or OS permission prompts until the user taps **Scan** or explicitly opts into Auto-Scan in Settings.
