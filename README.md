# Multiplayer Card Games

**329 card games from around the world, for one player or a whole room, on Android and in the browser.** Play against AI Players, pass one device around, or mix people in the same room with people far away at the same table. It is free and open source (MIT), with no ads, no accounts and no real money.

### [▶ Play in your browser](https://senorsunday.github.io/Multiplayer-Card-Games/)

Needs a browser with WebAssembly GC: current Chrome, Edge or Firefox, or Safari 18.2 or newer. Released Windows, Mac and Linux apps are on the [download page](https://senorsunday.github.io/Multiplayer-Card-Games/download/).

![A Hearts table: two clubs have been played, and the player's legal cards are highlighted](docs/assets/screenshots/hearts-table.png)

## What you can do

- **Find a game.** Browse ten families, from Trick-Taking to Fishing, and filter by player count, duration, difficulty, age and how much luck or strategy is involved.
- **Learn it.** Every game has a five-step walkthrough, a rules sheet and a short history. Practice tables have a coach that suggests moves.
- **Build your own game.** The Game Builder puts a new game together from rules the catalog games already play. AI Players can test it and play it with you.
- **Make it yours.** Change house rules, turn timers and decks, and in the Android app share the ruleset as a code or QR code. The lobby warns you when rules don't work together.
- **Play with anyone.** Each human Player picks their own connection, so one table can mix a shared screen, the same Wi-Fi and the internet.
- **Put the table on a TV.** Open the [TV page](https://senorsunday.github.io/Multiplayer-Card-Games/tv/) or the app on Android TV, and players join by scanning its QR code. The first to join picks the games, and hands stay on the phones.
- **Read the cards your way.** Choose regional suits, four-color or high-contrast cards, 14 languages and light or dark themes.

| Browse and filter 329 games | Regional decks, here in Scopa |
| :---: | :---: |
| ![The Browse screen, with filters on the left and game cards on the right](docs/assets/screenshots/browse.png) | ![A Scopa table played with Italian coins, cups, swords and batons](docs/assets/screenshots/scopa-table.png) |

Every game plays by its own rules. Where players disagree about a rule, the common variants are house rules you can switch on in the lobby.

## Ways to play together

One device, the **Hub**, runs the table. Everyone else connects to it in whichever way suits them.

| Where the Player is | Ways to connect |
| :--- | :--- |
| **Local**, on the Hub's screen | Pass-and-Play, Split Table |
| **Same-room**, on their own device | Same Wi-Fi, a browser page served by the host's phone, Nearby (Bluetooth and Wi-Fi Direct), Bluetooth, USB cable, NFC tap, QR scan, sound |
| **Remote**, anywhere else | Room code, direct invite with no game server, turn codes sent through any messaging app |

Android and the browser don't support the same set. The [multiplayer guide](docs/multiplayer.md) says which works where, what each one encrypts, and what happens when someone drops out.

## Play without internet

The Android app and the desktop apps start without internet. On an iPhone, iPad or any other device, add the website to the home screen:

- **iPhone and iPad:** open [the game](https://senorsunday.github.io/Multiplayer-Card-Games/) in Safari, open the Share menu and choose **Add to Home Screen**.
- **Android, Chrome and Edge:** choose **Install** in the browser's menu, or in the game under **Settings**.

Then open it from there once while online, until it says that it's saved. AI Players, shared-screen games and turn codes work offline. Room codes and direct invites need internet.

## Build it yourself

You need JDK 21. The Android app also needs the Android SDK, and the relay server needs Go 1.24 or newer.

```bash
git clone https://github.com/senorsunday/Multiplayer-Card-Games.git
cd Multiplayer-Card-Games

./gradlew :web:wasmJsBrowserDevelopmentRun   # run the browser version locally
./gradlew :app:assembleDebug                 # build the Android app
./gradlew :core:jvmTest                      # test the game engine
```

The [development guide](docs/development.md) covers setup, tests, releases and common problems.

## How it fits together

```mermaid
flowchart LR
    core["<b>:core</b><br/>rules, AI, catalog, wire formats<br/>(Kotlin Multiplatform)"]
    app["<b>:app</b><br/>Android app"]
    web["<b>:web</b><br/>browser app<br/>(Kotlin/Wasm)"]
    desktop["<b>desktop</b><br/>Windows, Mac and Linux<br/>(Electron)"]
    relay["<b>signaling-server</b><br/>room-code relay (Go)"]
    core --> app
    core --> web
    web -- "packaged as" --> desktop
    app -. "shares Compose screens" .-> web
    app <-. "encrypted moves" .-> relay
    web <-. "encrypted moves" .-> relay
```

The rules live in one place, so a game behaves the same on a phone and in a browser. The relay only passes encrypted messages between devices and never runs a game.

## Documentation

| If you want to… | Read |
| :--- | :--- |
| Set up a table, or understand connections and privacy | [Multiplayer guide](docs/multiplayer.md) |
| Find your way around the code, or add a game | [Architecture](docs/architecture.md) |
| Build, test or release | [Development guide](docs/development.md) |
| Build or publish the Windows, Mac and Linux apps | [Desktop apps](desktop/README.md) |
| Run your own relay | [Relay server](signaling-server/README.md) |
| Look up a term such as Seat, Deal or Hub | [Glossary](GLOSSARY.md) |
| Know why something was built this way | [ADR 1: per-seat connections](docs/adr/0001-per-seat-connections-through-a-hub.md), [ADR 2: shared core and web build](docs/adr/0002-kotlin-multiplatform-core-and-web-build.md), [ADR 3: desktop apps](docs/adr/0003-desktop-apps-package-the-web-build.md), [ADR 4: TV party mode](docs/adr/0004-tv-party-mode-is-a-meeting-room-and-a-spectator.md), [ADR 5: a copy for the home screen](docs/adr/0005-a-home-screen-game-keeps-its-own-copy.md) |
| Learn a game | [Game guides](docs/games/README.md): rules, tips, house rules and history of all 329 games |
| Find the right game, or change its rules | [Catalog and house rules](docs/catalog-and-house-rules.md) |
| Publish to Google Play | [Checklist](docs/PLAY_CONSOLE_CHECKLIST.md), [store listing](docs/PLAY_STORE_LISTING.md), [data safety and permissions](docs/DATA_SAFETY_AND_PERMISSIONS.md), [privacy policy](docs/PRIVACY_POLICY.md) |

## License and trademarks

The source code and original artwork are under the [MIT License](LICENSE). Bundled fonts and libraries keep their own licenses, listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) and [NOTICE](NOTICE), and in the app under **Profile & Settings → About & Legal** (**Settings** in the browser version).

This is an independent project, not affiliated with or endorsed by any game publisher, playing-card maker or platform vendor. QR Code® is a registered trademark of DENSO WAVE INCORPORATED. Bluetooth® is a registered trademark of Bluetooth SIG, Inc. Wi-Fi® and Wi-Fi Direct® are registered trademarks of Wi-Fi Alliance®. Android™ and Google Play™ are trademarks of Google LLC.
