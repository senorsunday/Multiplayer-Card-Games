# Architecture

This guide is for people changing the code. It explains where things live, how a move travels through the system, and what to touch when you add a game. Terms such as **Hub**, **Seat** and **Deal** are defined in the [glossary](../GLOSSARY.md).

## The big picture

```mermaid
flowchart TB
    subgraph core[":core (Kotlin Multiplatform: JVM and Wasm)"]
        catalog["Catalog<br/>presets, tags, history, translations"]
        families["Families<br/>presets and their rules"]
        engine["Engine<br/>TableMatchController"]
        protocol["Protocol<br/>messages, turn codes"]
        multi["Multiplayer rules<br/>seat connections, move checks"]
    end
    subgraph app[":app (Android)"]
        vm["AppViewModel"]
        aui["Compose screens"]
        transports["Transports<br/>LAN, Nearby, Bluetooth, USB, relay, web host"]
        store["Local storage"]
    end
    subgraph web[":web (browser)"]
        sessions["TableSession"]
        wui["Lobby, Join, Settings"]
        links["Links<br/>relay, WebRTC"]
    end
    families --> catalog
    families --> engine
    engine --> protocol
    engine --> multi
    core --> vm
    core --> sessions
    aui <--> vm
    vm <--> transports
    vm <--> store
    wui <--> sessions
    sessions <--> links
```

| Module | What it is | Main dependencies |
| :--- | :--- | :--- |
| [`core/`](../core) | Everything about the games: rules, AI Players, catalog, translations, scoring, wire formats and signing. No user interface and no network access. | Kotlin standard library only |
| [`app/`](../app) | The Android app (Android 8.0 and newer). | Jetpack Compose, OkHttp, Google Play services Nearby |
| [`web/`](../web) | The browser app, compiled to WebAssembly and published to GitHub Pages. | Compose Multiplatform |
| [`desktop/`](../desktop) | Windows, Mac and Linux apps that package the `:web` build, so they have no game code of their own. [ADR 3](adr/0003-desktop-apps-package-the-web-build.md) explains why. | Electron |
| [`signaling-server/`](../signaling-server) | The relay behind room codes. It never sees rules or cards. | Go standard library only |

### How the web build shares the Android screens

The table, browse, home, glossary and tutorial screens exist once, in `app/`. When `:web` builds, its `syncSharedAppUi` task copies a fixed list of files from `app/` and compiles them with the browser code.

This has two consequences:

- A file in that list can't use Android APIs. The list is `sharedAppUiFiles` in [`web/build.gradle.kts`](../web/build.gradle.kts).
- A change to one of those screens changes both apps, so build both before you merge.

Where a shared screen needs something platform-specific, such as sound or haptics, `web/` has its own file with the same name and package. The web build also copies the catalog text, fonts and license files from where Android keeps them.

## Inside `:core`

All packages are under `com.cardgames.core`.

| Package | Responsibility | Start reading at |
| :--- | :--- | :--- |
| `model` | Seats, rulesets, house rules, QR codes and invite codes | `DomainModels.kt` |
| `deck` | The 22 deck systems, and adding packs for large tables | `DeckSystems.kt` |
| `families` | The ten game families: their presets, rules and house-rule options | `DefaultFamilyRegistry.kt` |
| `games` | The rules of 309 games, one class per game or closely related group | `GameRegistry.kt` |
| `engine` | Running a Match: turns, scoring, AI moves, pause and resume | `TableMatchController.kt` |
| `catalog` | Search and filters, tags, history, glossary, balance charts, translations | `CatalogAndTags.kt` |
| `tutorial` | Walkthroughs and the practice coach | `TutorialWalkthroughCatalog.kt` |
| `multiplayer` | Rules for mixed connections, Seat Views and checks on incoming moves | `SeatConnections.kt` |
| `protocol` | Messages between devices, turn codes and the sound modem | `TwoTierSession.kt` |
| `crypto` | Ed25519 identity, plus shuffling and audit primitives | `IdentityCrypto.kt` |
| `storage` | Shapes of saved matches, replays and statistics, and which Matches count | `MatchRecords.kt` |
| `platform` | The few things that differ between the JVM and Wasm | `Platform.kt` |

### From a catalog entry to a playable game

A **Preset** is one named game. It carries a default **Ruleset**.

```mermaid
flowchart LR
    preset["Preset<br/>(Scopa)"] --> ruleset["Ruleset<br/>deck, house rules, timer"]
    ruleset --> registry{"GameRegistry<br/>has its own rules?"}
    registry -- "309 games" --> own["TableGame<br/>(games package)"]
    registry -- "20 games" --> routing["TableEngineRouting<br/>(poker, Speed, Cribbage…)"]
    own & routing --> controller["TableMatchController"]
```

Most presets play a [`TableGame`](../core/src/commonMain/kotlin/com/cardgames/core/games/TableGame.kt): a class that knows one game's deal, legal moves, scoring and AI. Related games share a base class, such as `TrickGame` for anything played in tricks, and override whatever they do differently. [`GameRegistry`](../core/src/commonMain/kotlin/com/cardgames/core/games/GameRegistry.kt) maps each preset to its class, deck and house rules.

The Game Builder adds no engine of its own. A built game is a Ruleset on one of four Presets that [`GameBuilder`](../core/src/commonMain/kotlin/com/cardgames/core/catalog/GameBuilder.kt) keeps out of the catalog, and the rules a Player combines are the House Rules of that Preset. [`BuiltGames.kt`](../core/src/commonMain/kotlin/com/cardgames/core/games/BuiltGames.kt) reads them on top of the same base classes as the catalog games. That is why share codes, Seat Views, AI Players, paused Matches and replays need nothing extra. `BuiltGamesTest` lets AI Players play every pair of settings.

House rules about the Match as a whole, such as a Deal limit, live in [`MatchRules`](../core/src/commonMain/kotlin/com/cardgames/core/games/MatchRules.kt), which lists the presets that offer each one. `TableMatchController` applies them after a Deal is scored, so the games themselves never see them.

The other 20 presets (eleven poker games, Cribbage for two and three, Ninety-Nine, Go Fish, Cheat, Snap, Slapjack, Speed and Egyptian Ratscrew) run on the engines in `engine`, chosen by [`TableEngineRouting`](../core/src/commonMain/kotlin/com/cardgames/core/engine/TableEngineRouting.kt).

### `TableMatchController`

This class runs one Match. The user interface and the network code both use it, and neither works out rules for itself.

- **`snapshot()`** returns everything a screen needs to draw the table for one Seat: the hand, legal cards, action buttons, scores and log.
- **`playSelectedCardsWithResult()`** and **`triggerAction()`** make a move. A refused card play comes back with a reason the screen can show.
- **`stepAiTurnIfNeeded()`** plays one turn for an AI Player.

A Deal is fully described by its shuffle seed and the ordered list of moves. That is how pause and resume work: the app saves the seed and moves, then replays them. **Engines must therefore be deterministic.** The same seed and moves must always give the same table, so never read the clock or an unseeded random source in rules code.

## The life of a move

Here a guest on another device plays a card.

```mermaid
sequenceDiagram
    participant G as Guest's device
    participant H as Hub
    participant O as Other guests
    G->>G: Player taps a card
    G->>H: PLAY:2:17, with the table position it was made from
    H->>H: RemoteMoveGate: right Seat? right position?
    alt Move is accepted
        H->>H: TableMatchController applies it
        H-->>G: New Seat View
        H-->>O: Each gets a view of their own Seat
    else Guest was behind
        H-->>G: Current Seat View
    end
```

1. Moves are short strings. `PLAY:2:17` means Seat index 2 plays the card with ID 17, and `ACT:2:…` is any other action. Seat indexes start at 0.
2. Each move carries its position in the Match, calculated as `deal number × 1,000,000 + moves so far`. The Hub can then recognise a move made from an out-of-date table. It answers such a move with the current table instead of playing it, except where everybody plays at once (`TableGame.playsAtOnce`): there the move still counts if that Seat hasn't moved since and the rules allow it.
3. The Hub alone holds the deal. It answers with a **Seat View**: one Player's hand, the face-up cards and the public state. Guests never receive the shuffle seed, the move history or anyone else's hand.

Local moves and AI moves skip the network but go through the same controller. The [multiplayer guide](multiplayer.md) covers connections, dropouts and encryption.

## What gets saved

Nothing is stored on a server.

| Where | What |
| :--- | :--- |
| Android, `mcg_store/` | Profile name and color, saved rulesets, favorites, paused matches, replays, statistics and settings. Android may include it in the user's own device backup. |
| Android, `mcg_secrets/` | The private signing key and any TURN password, encrypted with Android Keystore and left out of backups. |
| Browser, `localStorage` (records) | Statistics and Deal replays. |
| Browser, `localStorage` | Profile, favorites, recent games, unfinished matches, games from the Game Builder, relay address, language and display settings. |
| Browser, Cache Storage | Only when the game was added to a home screen: its files, so that it opens without internet. [ADR 5](adr/0005-a-home-screen-game-keeps-its-own-copy.md) |

The browser version saves a match it hosts after every move, and offers it under **Continue Playing**. It keeps the latest 20. For a table with Players on other devices it also saves whose Seat is whose and the token that takes the relay room back, so that a reload or a crashed tab doesn't end the game. See [what a reload does](multiplayer.md#when-the-browser-host-reloads).

Both apps ask [`LocalMatchOutcome`](../core/src/commonMain/kotlin/com/cardgames/core/storage/MatchRecords.kt) whether a Match counts in the Player's statistics and who won. Players level at the top of a finished Match share the win, unless the game settles that itself, as California Jack does by counting High, Low, Jack and Game in order. A Match that is left and resumed counts once, with its latest result. Android records it when the Player leaves the table. The browser also records it after every Deal, because a tab can be closed at any time. Replays are kept on the device that ran the table, so Guests have statistics but no replays. In the browser the oldest replays make room when its storage is full.

## Messages and codes

Devices exchange Protocol Buffers messages, described in [`mcg_wire.proto`](../core/src/commonMain/proto/mcg_wire.proto). The Kotlin code is written by hand and not generated from that file, so when you change a message, update both the codec and the `.proto`.

People can also pass information along as text, a QR code, an NFC tap or a link. The prefix says what kind it is:

| Prefix | Carries | Used by |
| :--- | :--- | :--- |
| `MCG1:` | A ruleset | Android |
| `MCGJ2:` | An invitation to join a table | Android |
| `MCGT3:` | One turn: the Hub's, or a Guest's reply, signed by its sender | Android and browser |
| `MCGT3Q:` | The same, packed more tightly for QR codes | Android and browser |
| `MCG2:` | A direct connection offer or reply | Android |
| `MCGW1O:`, `MCGW1A:` | A browser-to-browser offer and its answer | Browser |

### Text in a Seat View

A Seat View carries no sentences. The log, banner, popup, buttons and Deal summary are sent as message numbers with their arguments, such as a Seat or a card, and each Guest's device writes them out in its own language. This also keeps turn codes small enough for an easy QR code.

- [`CodedText`](../core/src/commonMain/kotlin/com/cardgames/core/catalog/CodedText.kt) is table text before it has a language. The Hub gets it by taking a snapshot with `CodedText.LOCALE` as the language.
- [`TextCodes`](../core/src/commonMain/kotlin/com/cardgames/core/catalog/TextCodes.kt) lists every message's number. Only add to its end, because other devices rely on the numbers.
- Use a message from the bundles for anything the table shows. Text written directly in Kotlin still arrives, but in English and at full length.

## Adding a game to an existing family

1. Add the preset to its family in `core/src/commonMain/kotlin/com/cardgames/core/families/`. Give it player counts, tags, a rules summary and a default ruleset.
2. Write its rules as a `TableGame` in `core/src/commonMain/kotlin/com/cardgames/core/games/`, extending the closest base class, and register it in that file's map, which `GameRegistry` collects. If its Deals add up to a total, add it to the fitting set in `MatchRules`. A preset that isn't registered falls back to its family's default engine, which won't play your game's rules. If its `match` accepts selections that `options` doesn't list, override `pickSizes` too, or the table won't let players pick them. If its hands score as poker hands, melds or marriages, add it to `TableControls` so the Hands button shows.
3. Add every new message and house rule to the bundles in `catalog/i18n/gameplay/` and `catalog/i18n/houserules/`, in all 14 languages. Then add the new messages to the end of `TextCodes`; `TextCodesTest` prints the lines to add.
4. Add its details: difficulty and age in `PresetClassificationCatalog`, a history with sources in one of the `GameHistory…` files, and a walkthrough in one of the `TutorialBlueprints…` files. Tests fail if any of these is missing.
5. Add its text to `core/src/commonMain/resources/catalog/i18n/en.json`. `CatalogJsonExporterMain` can regenerate that file from the Kotlin catalog. Then add the translations in the same folder, and those of its walkthrough in `lessons/`.
6. Update the catalog totals that tests check, such as `assertEquals(329, …)`.
7. Run `./gradlew :core:allTests`. `AllGamesPlaythroughAndRulesTest` plays every game to the end, pauses and resumes it, and tries its house rules.

A new **family** implements `GameFamilyEngine` and is registered in `DefaultFamilyRegistry`. It also needs an engine, a route and support in `TableMatchController`.

## Decisions on record

- [ADR 1: Per-seat connections through a Hub](adr/0001-per-seat-connections-through-a-hub.md)
- [ADR 2: Kotlin Multiplatform core and a WebAssembly build](adr/0002-kotlin-multiplatform-core-and-web-build.md)
- [ADR 5: A game on the home screen keeps its own copy](adr/0005-a-home-screen-game-keeps-its-own-copy.md)
