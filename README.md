# Multiplayer Card Games

An MIT-licensed multiplayer card game platform for Android (Kotlin + Jetpack Compose) with a **pure-Kotlin `:core` engine** and **stateless 32-peer Go WebRTC signaling server**, supporting classic 52-card and global non-52-card decks across local, offline P2P, and internet P2P play.

## Architecture & Domain Docs

- [GLOSSARY.md](./GLOSSARY.md) — Canonical domain vocabulary
- [docs/catalog-and-house-rules.md](./docs/catalog-and-house-rules.md) — 10 seeded Game Families, 300 Presets, 14 extensible Catalog Tag facets (including Estimated Game Time, Difficulty & Suggested Minimum Age), 22 Deck Systems, and per-Family House-Rule matrices
- [docs/game-histories-and-sources.md](./docs/game-histories-and-sources.md) — Historical origins, fun facts, and verified bibliographic citations for all 300 games (also browsable in-app)
- [docs/game-tutorials.md](./docs/game-tutorials.md) — Tailored 5-step interactive tutorial walkthroughs, common mistakes, and recommended Learner Overlays for all 300 games (synced with in-app Guided Practice Mode)

## Privacy & Google Play Documentation

- [docs/PRIVACY_POLICY.md](./docs/PRIVACY_POLICY.md) & [docs/pages/privacy-policy.html](./docs/pages/privacy-policy.html) — Privacy Policy (Markdown + standalone responsive HTML ready for GitHub Pages; also viewable in-app under **Profile & Settings → About & Legal**)
- [docs/PLAY_STORE_LISTING.md](./docs/PLAY_STORE_LISTING.md) — Google Play Store listing copy, release notes, and graphic asset specs
- [docs/DATA_SAFETY_AND_PERMISSIONS.md](./docs/DATA_SAFETY_AND_PERMISSIONS.md) — Data Safety form guide, `FOREGROUND_SERVICE_SPECIAL_USE` declaration + demo script, and full manifest permission audit
- [docs/PLAY_CONSOLE_CHECKLIST.md](./docs/PLAY_CONSOLE_CHECKLIST.md) — Step-by-step Play Console pre-upload and policy submission checklist

## Modules

- **`:core`** — Pure-Kotlin, zero-dependency engine containing:
  - Canonical domain models, jargon-free `FairPlayResolver`, `RulesetCodec` (`MCG1:...` portable share codes), unified `TableMatchController`, and `LocalCardStore` / `DealReplayRecorder` (concurrent paused Matches, folded-hand redaction, per-Family/Preset/head-to-head stats)
  - 22 `DeckSystem` packs (French 52/54, Five-Suit 65, West African Five-Symbol 54, Stripped 24/32/36, Swiss 36, Latin 40/48, Japanese Kabufuda 40, Doubled 48, Double-Deck Pinochle 80, Hanafuda 48, Central European Tarock 54, 4-Color 57-Card Crown, Tarot 78, 4-Color Action 108, Special Climbing 56, Mahjong-Card 136, Micro-Decks 15/16) + `DeckScaler` auto-multi-deck scaling
  - Open `FamilyRegistry` SPI, extensible 14-facet `CatalogBrowser` (with Lobby Seat-count, Region, Estimated Game Time, Difficulty, and Suggested Minimum Age auto-filtering & live counts), `GameHistoryCatalog` (origin stories, fun facts, and verified citations for every Preset), and `GameTutorialCatalog` / `TutorialSessionController` (5-step walkthroughs + live Guided Practice Coach Hints for all 300 games)
  - Pure-Kotlin RFC 8032 Ed25519 identity, Private Shuffling (joint shuffle, draw, public reveal, private card passing, folded-hand secrecy, signed Commit-Reveal), Host-Dealt Star-Arbiter commitment/race arbitration/post-Deal audit, `CardTableSession` Two-Tier protocol coordinator, universal multi-channel `JoinInviteCodec` (`MCGJ2:`), Ed25519-signed async `MessageTurnCodec` (`MCGT2:`, Base45 `MCGT2Q:` for QR), high-capacity `QrCodeEncoder` (Versions 1–40, byte and alphanumeric modes), pure-Kotlin DEFLATE with preset dictionaries, and 4-FSK `UltrasonicAcousticModem` (Silent Ultrasonic, Audible, and Narrowband Phone-Call Voice bands)
  - **All 10 Seeded Game Families (300 Curated Presets) + 1–10 Tier AI Players**: Trick-Taking, Poker & Vying, Shedding & Climbing, Rummy & Melding, Fishing & Capturing, Real-Time & Reflex, Bluffing/Deduction & Social, Memory/Grid & Exchange, Layout/Connecting & Adding, and Compendium / Multi-Contract
- **`:app`** — Android 8.0+ (API 26+) Jetpack Compose + Material 3 app featuring Procedural MIT Card Canvas Renderer (`RegionalSuitSkin` + `LearnerOverlay`), Main Menu Family Hubs + 14-Facet Browser (Region, Estimated Game Time, Difficulty, Minimum Age & live counts) + Jargon-Free Fair-Play badges, Interactive 5-Step Tutorial Walkthroughs with live Guided Practice AI Coach, House-Rule Editor, Adaptive Table UI (7+ Seat strip, Smart Hand Fan, Quick Rules sheet, callouts), full multi-channel multiplayer & turn sync (Google Nearby Connections, LAN NSD+TCP with direct IP:port, Encrypted Internet P2P Relay + STUN/TCP/UDP, Direct USB Cable Accessory/Tethered TCP, zero-install Local Wi-Fi Browser Host with embedded HTTP/long-poll server, NFC HCE phone-to-phone tap & NDEF tags, Ultrasonic/Audible/Phone-Call Acoustic Modem, SMS/MMS/RCS + QR turn-by-turn exchange, and live mid-match sync-method switching), and atomic local persistence.
- **`:web`** — The same game in the browser (Kotlin/Wasm + Compose Multiplatform), published to GitHub Pages at <https://senorsunday.github.io/multiplayer-card-games/>. It compiles `:core` and the platform-free Compose screens from `:app` (home, browse, glossary, tutorials, the table) and adds a browser lobby where every human Seat picks its own connection, grouped into **Local** (Pass-and-Play, Split Table), **Same-room** (QR scan, Web NFC tap) and **Remote** (relay room code, browser-to-browser WebRTC invite, messenger turn codes). See [GLOSSARY.md](./GLOSSARY.md) and [docs/adr/0001](./docs/adr/0001-per-seat-connections-through-a-hub.md).
- **`desktop/`** — Unsigned Windows, Mac and Linux apps (Electron) that package the `:web` build, with downloads at <https://senorsunday.github.io/multiplayer-card-games/download/>. See [desktop/README.md](./desktop/README.md) and [docs/adr/0003](./docs/adr/0003-desktop-apps-package-the-web-build.md).
- **TV party mode** — Open the site's `/tv/` page on a TV, or install `:app` on Android TV, and the TV shows a QR code. Players join on their phones, the first one to join picks the games, and the TV shows the table while hands stay on the phones. See [docs/adr/0004](./docs/adr/0004-tv-party-mode-is-a-meeting-room-and-a-spectator.md).
- **`signaling-server/`** — Zero-dependency stateless Go WebSocket relay supporting 6-character Room Codes up to **32 peers** in both **Mesh** and **Star** signaling topologies, with distroless `Dockerfile`, `fly.toml`, and GitHub Actions CI.

## Running Tests

### Pure-Kotlin Core Engine
```bash
# With Gradle:
gradle :core:allTests   # JVM + WebAssembly (Node.js)

# Offline targeted core seam subset (6 JUnit 4 seam test classes, no Gradle required):
./scripts/run-core-tests-offline.sh
```

### Web Build
```bash
gradle :web:wasmJsBrowserDistribution   # static site in web/build/dist/wasmJs/productionExecutable
gradle :web:wasmJsBrowserDevelopmentRun # local dev server
```
The Android app's Local Wi-Fi Browser Host also offers the full browser version at `http://<phone>:<port>/play/`. By default that address redirects guests to the GitHub Pages site. With **Keep the full web version on this phone** turned on in the Browser Host card, the app downloads the site once, checks every file against the `offline-manifest.json` that the `:web` build writes, and serves the copy itself, so guests can load it with no internet. Served this way over plain HTTP, the page is not a secure context, so browsers block camera QR scanning and Web NFC there, and the relay refuses room codes from it because its origin is the phone's address, not the Pages site. Local play and turn codes don't depend on either.

The site needs a browser with WebAssembly GC (current Chrome, Edge, Firefox, or Safari 18.2+). Room codes use the relay at `wss://multiplayer-card-games-signaling.fly.dev/ws` by default; change it under **About** in the web app. The relay accepts browsers only from the origins in its `ALLOWED_ORIGINS` setting (default `https://senorsunday.github.io`).

### Go WebRTC Signaling Server
```bash
cd signaling-server
go test -race -v ./...
```

### Android Debug APK & App Unit Tests
```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```

## Licenses, Attributions & Trademarks

- **Source Code & Original Artwork:** Licensed under the [MIT License](./LICENSE).
- **Third-Party Software & Bundled Fonts:** See [THIRD_PARTY_LICENSES.md](./THIRD_PARTY_LICENSES.md) and [NOTICE](./NOTICE) for complete attributions and license texts, including:
  - **Fraunces** & **Plus Jakarta Sans** fonts under the **SIL Open Font License 1.1 (OFL-1.1)**
  - **AndroidX / Jetpack**, **Kotlin / Kotlinx**, **OkHttp / Okio**, and **Guava ListenableFuture** under the **Apache License 2.0**
  - **Google Play Services Nearby** under the **Google APIs Terms of Service**
  - Web build only: **Compose Multiplatform**, **Skiko** and **kotlinx-datetime** under the **Apache License 2.0**; **Skia** and **js-joda** under the **BSD 3-Clause License**. The web app lists them under **About** and ships every license text in `/licenses/`.
  - All notices and verbatim OFL-1.1 / Apache-2.0 texts are also viewable in-app under **Profile & Settings → About & Legal**.
- **Trademarks & Non-Affiliation:** Multiplayer Card Games is an independent open-source project and is not affiliated with or endorsed by any commercial game publisher, playing-card manufacturer, or platform vendor. QR Code® is a registered trademark of DENSO WAVE INCORPORATED. Bluetooth® is a registered trademark of Bluetooth SIG, Inc. Wi-Fi® and Wi-Fi Direct® are registered trademarks of Wi-Fi Alliance®. Android™ and Google Play™ are trademarks of Google LLC.

