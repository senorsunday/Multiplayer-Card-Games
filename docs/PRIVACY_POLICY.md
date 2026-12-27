# Privacy Policy — Multiplayer Card Games

**Effective Date:** December 2026  
**Developer:** Alex Palson  
**App Package:** `com.cardgames.app`  
**Contact Email:** [multiplayercardgames+github@gmail.com](mailto:multiplayercardgames%2Bgithub@gmail.com)  
**Source Repository:** https://github.com/senorsunday/Multiplayer-Card-Games

Multiplayer Card Games is a free, open-source (MIT-licensed), offline-first card game app. We have **no intent to collect, sell, rent, or monetize user data**. The app contains **no advertisements, no in-app purchases, no real-money gambling, no behavioral analytics or crash-reporting trackers, and no user accounts**.

---

## 1. Data Stored Locally on Your Device

All app data is stored locally in your Android device's private application storage:
- **Player Profile:** Your chosen display name, avatar badge color, and a locally generated Ed25519 cryptographic keypair used to sign multiplayer actions and authenticate peer encryption keys without central accounts. Your Ed25519 private key and any optional TURN password are encrypted at rest with **Android Keystore (AES-256-GCM)** inside a dedicated `mcg_secrets/` directory excluded from cloud backups.
- **Gameplay & Preferences:** Saved custom Rulesets, favorite games, custom game names, paused Matches, Deal replay history, local win/loss statistics, accessibility/theme/language/screen-privacy preferences, and optional custom relay/STUN/TURN server URLs.

We do not have access to this data. You can rotate your local Ed25519 identity key or erase all local data at any time in **Profile & Settings → Privacy, Security & Discovery**, or by clearing app storage / uninstalling the app in Android Settings.

### In the Browser and Desktop Versions
The website and the Windows, Mac and Linux apps keep the same kinds of data in the browser's or app's own storage for the site, on that device only: your Player Profile and its key, favorite and recent games, games you built, unfinished Matches, win/loss statistics, Deal replays, and settings. None of it is sent to us. **Settings → Clear statistics and replays** erases those records; clearing the site's data in your browser erases everything.

If you turn on turn alerts, your browser asks whether the site may show notifications. The game makes them on your device, without a push service.

### Optional Android Auto Backup
The app permits standard Android OS Auto Backup (`android:allowBackup="true"`) for non-secret gameplay files (`mcg_store/`) so your display name, saved rulesets, stats, and paused matches can persist across reinstalls if you have Android Backup enabled in system settings. Device-bound secrets (`mcg_secrets/`, containing your Keystore-encrypted Ed25519 private key and optional TURN password) are **explicitly excluded** from cloud backup and device-to-device transfer via `data_extraction_rules.xml` and `full_backup_content.xml`. You can disable Android Backup anytime in Android system settings.

---

## 2. Optional Multiplayer & Network Connections

Solo AI, Pass-and-Play, Split-Table, and browsing the **Lobbies** tab make **zero network or radio requests by default**. Network or wireless connections occur only when you explicitly initiate them or opt in:

- **Lobbies Public Room Directory (`GET /rooms` — Off by Default):**
  - Automatic online room refresh is **off by default**. Only when you tap **Refresh** or explicitly enable **Auto-refresh online public rooms** in Settings does the app send a read-only HTTPS `GET /rooms` request to the configured relay server (`https://multiplayer-card-games-signaling.fly.dev/rooms` by default) to list open public rooms. This request contains no user ID, display name, or personal profile data.
- **Internet P2P (6-Character Room Codes & Direct Peer Links):**
  - By default, Internet rooms connect over TLS (`wss://`, enforced by Android Network Security Config) to our stateless, open-source Go WebSocket relay hosted on **Fly.io** (`wss://multiplayer-card-games-signaling.fly.dev/ws`), or any self-hosted server URL you enter in Settings.
  - Game messages are end-to-end encrypted between peers using **Ed25519-authenticated ephemeral ECDH P-256 + AES-256-GCM**. First contact uses Trust-On-First-Use (TOFU) key pinning: keys seen on first contact are trusted without an out-of-band check. The app shows a 6-digit safety code that a host and a player can compare out loud. Codes that differ can reveal a relay substituting keys on first contact; codes that match make that unlikely but do not rule it out. Once keys are pinned, the relay cannot read or alter game messages (and direct LAN/USB links do not pass through the relay at all).
  - Rooms exist **in RAM only** and expire automatically after 60 minutes of inactivity. Our Go relay maintains no database and does not log IP addresses, room codes, display names, or game moves; client IPs are held transiently in RAM strictly for in-memory token-bucket rate limiting and pruned after 60 minutes. At the hosting layer, **Fly.io's edge proxy infrastructure** still processes your IP address during TLS termination and network routing under Fly.io's Privacy Policy.
  - If you explicitly toggle **Public Room** when hosting online, your chosen display name, game preset, seat count, and room code are listed transiently in RAM on `GET /rooms` until the room closes or expires.
  - For direct peer-to-peer NAT traversal (`MCG2` zero-server peer links), the app queries Google's public STUN servers (`stun:stun.l.google.com:19302` / `stun:stun1.l.google.com:19302`, or any custom STUN/TURN URLs you configure), which transiently observe your IP address and port to report your network endpoint back to your device under Google's Privacy Policy.
- **Same Wi-Fi (LAN), Bluetooth & Offline Nearby (Bluetooth / Wi-Fi Direct):**
  - **Automatic scanning is OFF by default.** The app never scans Wi-Fi or Bluetooth without your explicit action (tapping Scan or enabling Auto-Scan in Settings) and granting Android runtime permissions.
  - Game traffic stays strictly between devices on your local network or radio range. App-to-app LAN game sessions require every peer to authenticate its ephemeral ECDH P-256 key with its Ed25519 identity key (**AES-256-GCM** encryption with Trust-On-First-Use key pinning across reconnects; LAN DNS-SD discovery broadcasts your display name and lobby info on the local network before the encrypted channel opens, and first contact without an out-of-band key check cannot detect an active on-path attacker substituting peer identities on first contact). Bluetooth tables use Android's own Bluetooth without Google Play services and protect the game the same way as LAN; while you host one, your phone announces the room code, the first characters of your display name, a code for the game and the phone's own Bluetooth name over Bluetooth to anyone in range. The browser version and the desktop apps can join such a table; they look for phones only when you press the button for it, and connect only to the one you choose. Nearby Connections uses **Google Play Services Nearby** under Google's Privacy Policy. When your device's *Usage & diagnostics* setting is on, the Nearby Connections SDK sends Google discovery and connection performance metrics with device info (such as model, country, build and package name); Google uses them to improve its own service. The app itself sends Google nothing.
- **Local Wi-Fi Browser Host (Zero-Install Web Server):**
  - Runs a temporary local-network HTTP/1.1 + long-poll server directly on your phone (bound to your local Wi-Fi/LAN interface and refusing non-local client IPs) protected by a random **4-digit table PIN** (auto-embedded in the QR code), same-origin policy, and strict Content-Security-Policy headers so nearby players on Android, iOS, or laptops can join via browser without installing a custom certificate or app. Because browsers cannot trust self-signed HTTPS certificates on dynamic private IP addresses without manual CA installation, browser-host traffic is unencrypted HTTP on your local Wi-Fi — use Browser Host only on **trusted private Wi-Fi** (or use app-to-app E2E-encrypted LAN or Internet modes on untrusted networks). Traffic never leaves your local Wi-Fi network.
- **Direct USB Cable Multiplayer:**
  - Exchanges unencrypted length-prefixed, CRC32-checked game messages over a USB-C cable (USB Accessory / USB tethering) or an optional manual local TCP/IP fallback. Because USB Direct traffic is not end-to-end encrypted, use any manual TCP/IP fallback only on **trusted private local networks** (use app-to-app E2E-encrypted LAN or Internet modes on untrusted networks). No data is sent to the internet.
- **Offline Turn-by-Turn Sync (QR Code, NFC, Audio/Ultrasonic Modem, SMS/Messaging Apps) & Clipboard:**
  - **QR Codes & NFC Tap:** Encodes compressed join invites or turn packets directly between devices with zero internet traffic. Active NFC HCE payloads automatically expire after **2 minutes** (or when closing the NFC sheet).
  - **Audio / Ultrasonic / Phone-Call Modem:** Modulates/demodulates compressed packets using your device's speaker and microphone in RAM only. Audio is never recorded, saved, or uploaded.
  - **SMS / Messaging Apps & Clipboard:** Sharing opens Android's standard share sheet so *you* choose which messaging app and recipient to send a turn code to; the app never reads your SMS inbox or contacts. Clipboard access happens strictly when you tap an explicit Copy or Paste button for invite/turn codes and never uploads clipboard contents.
- **External Historical Reference Links:**
  - Game History dialogs include optional bibliographic citations (e.g., Pagat.com, Britannica). External links open in your device's system browser only if you explicitly tap them.

---

## 3. Device Permissions & Why They Are Requested

Every sensitive permission is optional and requested **only when you invoke the matching feature**:

| Permission | When Requested | Purpose |
| :--- | :--- | :--- |
| **Nearby Wi-Fi Devices / Bluetooth** (`NEARBY_WIFI_DEVICES`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, plus legacy `BLUETOOTH` / `BLUETOOTH_ADMIN` on Android 11 and below) | When you tap Scan, enable Auto-Scan, or host/join LAN, Bluetooth or Nearby multiplayer | Discover and connect to nearby players over local Wi-Fi or Bluetooth. Flagged `neverForLocation` on Android 12+. |
| **Location** (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, Android 12L / API 32 and below only) | Only on Android 12L and below when scanning or hosting local Wi-Fi / Bluetooth / Nearby multiplayer | Required by older Android versions for Bluetooth/Wi-Fi Direct peer discovery. The app **never** reads, stores, or transmits your GPS coordinates and never requests location on Android 13+. |
| **Camera** (`CAMERA`) | Only when you open the in-app QR scanner | Decode room invite, house-rule, or turn-sync QR codes locally on-device. Frames are processed in memory and never saved or uploaded. |
| **Microphone** (`RECORD_AUDIO`) | Only when you tap **Listen** in Audio/Ultrasonic Join or Turn Sync | Demodulate acoustic FSK turn/invite tones in memory. Audio is never recorded, saved, or transmitted to any server. |
| **Notifications** (`POST_NOTIFICATIONS`, Android 13+) | Only when you start Local Wi-Fi Browser Host or turn on turn alerts | Display the ongoing status notification that Android requires while the app keeps a table running in the background (`Multiplayer Card Games — Web Host`, with a one-tap **Stop Host** button, or `Your table stays connected`), and tell you when it's your turn. Turn alerts are made on your device: no push service is used and nothing is sent to us. |
| **NFC** (`NFC`) & **USB Accessory** | Only when using NFC Tap or plugging in a USB peer cable | Exchange local invite or turn payloads directly with a tapped device/tag or cabled device. |

---

## 4. Virtual Play-Chips & No Real-Money Gambling

Poker, Blackjack, Baccarat, and similar card games use strictly virtual **Play-Chips** with **zero monetary value**. The app contains no real-money wagering, no in-app purchases, no cash-out mechanisms, and no prizes of real-world value.

---

## 5. Children's Privacy

Multiplayer Card Games is intended for a general **18+** audience (due to simulated casino card games using virtual Play-Chips) and is **not directed to children under 13** (or the applicable age of digital consent in your jurisdiction). We do not knowingly collect personal information from children.

---

## 6. Data Retention & Deletion

Because we do not operate user accounts or persistent cloud databases:
- **On-device data:** Delete anytime in-app via **Profile & Settings → Privacy, Security & Discovery → Erase All Local Data**, via Android Settings → Apps → Multiplayer Card Games → Storage → Clear Data, or by uninstalling the app. You can also rotate your Ed25519 identity key anytime in-app.
- **Ephemeral Relay rooms:** Unlisted from the public room list as soon as all peers leave, then wiped from RAM once a 2-minute reconnect window passes (a periodic sweep removes them); any room is also wiped after 60 minutes of inactivity.

---

## 7. Changes to This Policy

We may update this Privacy Policy if app features or legal requirements change. Updates will be published at this URL and in the repository with a revised Effective Date.

---

## 8. Contact Us

For privacy questions or support requests, please contact:
- **Developer:** Alex Palson
- **Email:** [multiplayercardgames+github@gmail.com](mailto:multiplayercardgames%2Bgithub@gmail.com)
- **GitHub Issues:** https://github.com/senorsunday/Multiplayer-Card-Games/issues
