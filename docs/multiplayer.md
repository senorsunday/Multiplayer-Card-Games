# Multiplayer guide

Every human Player at a table chooses how they connect. Two people can share the host's screen, a third can join over the same Wi-Fi, and a fourth can play from another country, all in one Match. This guide explains the choices, what each one protects, and what happens when a connection fails.

## Quick start: a room code in the browser

1. Open [the browser version](https://senorsunday.github.io/Multiplayer-Card-Games/) and choose a game.
2. In the lobby, change the second Seat from **Bot** to **Human**. Open its **Connection** menu and choose **Remote: Relay room code**.
3. Press **Start Table**. The Connections window shows a six-character code, a QR code and a link.
4. The other Player opens the link, scans the QR code, or enters the code on the **Join** screen.

| Choose a connection for each Seat | Then share the room code |
| :---: | :---: |
| ![The lobby's connection menu, grouped into Local, Same-room and Remote](assets/screenshots/connection-picker.png) | ![The Connections window, with a room code, QR code and link](assets/screenshots/room-code.png) |

## One Hub, many connections

```mermaid
flowchart TB
    hub(["Hub: the host's device<br/>holds the deal and checks every move"])
    subgraph local["Local"]
        a["Player on the Hub's screen"]
    end
    subgraph room["Same-room"]
        b["Phone on the same Wi-Fi"]
        c["Laptop browser"]
    end
    subgraph remote["Remote"]
        d["Player with a room code"]
        e["Player swapping turn codes"]
    end
    a --- hub
    b <--> hub
    c <--> hub
    d <-->|"through the relay"| hub
    e <-.->|"one turn at a time"| hub
```

The Hub keeps the deck. Each guest receives only a view of their own Seat: their hand, the face-up cards and the public state. Guests don't need to reach one another, which is why different connections can mix at one table.

## Choosing a connection

**Live** connections carry moves as they happen. **Turn-by-turn** connections carry one turn at a time as a code, so they work in turn-based games only. Pass-and-Play is also limited to turn-based games.

| Connection | Pace | Host from Android | Host from a browser | Good for |
| :--- | :--- | :---: | :---: | :--- |
| **Local** | | | | |
| Pass-and-Play | Take turns on one screen | ✓ | ✓ | One device. A handoff screen hides each hand. |
| Split Table | Live, one screen | ✓ | ✓ | Fast games, with up to four people around one device |
| **Same-room** | | | | |
| Same Wi-Fi | Live | ✓ | | Everyone has the Android app |
| Wi-Fi Browser Host | Live | ✓ | | Guests with any phone or laptop, and nothing to install |
| Nearby | Live | ✓ | | No Wi-Fi network. Uses Bluetooth and Wi-Fi Direct. Needs Google Play services. |
| Bluetooth | Live | ✓ | | No Wi-Fi network and no Google Play services. Needs Android 10 or newer to host. Guests can use the Android app, or a [browser or desktop app](#bluetooth-from-a-browser-or-desktop-app). |
| USB cable | Live | ✓ | | Two Android devices and a cable |
| NFC tap | Turn-by-turn | ✓ | ✓ (if the browser has Web NFC) | Phones close together |
| QR scan | Turn-by-turn | ✓ | ✓ | Any two devices with a screen and camera |
| Sound | Turn-by-turn | ✓ | | Devices in earshot, or even on a phone call |
| **Remote** | | | | |
| Room code | Live | ✓ | ✓ | Most games with people elsewhere |
| Direct invite | Live | ✓ (whole table only) | ✓ | Playing without a relay |
| Messenger turn codes | Turn-by-turn | ✓ | ✓ | Slow games over any messaging app |

Some details matter when you choose:

- **Android and browser direct invites don't mix.** Android uses its own direct link and browsers use WebRTC. Use a room code between the two.
- **On Android, a direct invite applies to the whole table.** It isn't offered for individual Seats yet.
- **Local Seats share one mode.** Everyone on the Hub's screen uses Pass-and-Play, or everyone uses Split Table.
- **On a Split Table, hands lie face down.** Press **Peek** or your cards to see yours, and **Hide** when you're done. Only two people in a real-time game such as Speed keep their cards open.
- **Fast games over the internet favor whoever has less delay.** The browser lobby marks these connections as latency-sensitive in reflex games.

### Wi-Fi Browser Host

The host's Android phone serves a small web page to others on the same Wi-Fi. Guests scan a QR code that includes a four-digit PIN, and play in their browser.

The host can also offer the full browser version at `/play/` on the same address. That normally redirects to the published website. If the host turns on **Keep the full web version on this phone**, the phone downloads the site once, checks every file, and serves its own copy without internet.

A page served this way uses plain HTTP, which has two effects: browsers block camera and NFC access on it, and the relay refuses room codes from it. Local play and turn codes still work.

### Bluetooth from a browser or desktop app

A laptop can join a Bluetooth table that an Android phone hosts:

1. On the phone, host the table over **Bluetooth**.
2. On the laptop, open **Join** and press **Find the host's phone**.
3. Pick the phone from the list. It appears under its Bluetooth name, and there is no code to type.

| Join over Bluetooth from | |
| :--- | :--- |
| Chrome and Edge on Windows and Mac, Chrome on Android and ChromeOS | ✓ |
| The desktop app on Windows and Mac | ✓ |
| Linux | Only in Chrome with its experimental web platform features turned on |
| iPhone, iPad, Safari, Firefox | No. Use the Wi-Fi Browser Host instead. |

The **Join** screen leaves the option out where the browser can't do it. Browsers also refuse Bluetooth on pages served over plain HTTP, such as the host's own `/play/` page. The desktop app starts without internet, and so does the browser version once it is [on a home screen](../README.md#play-without-internet). In a browser tab it has to be open already.

If the connection drops, the browser tries the same phone a few more times. After that, pick the phone again on the **Join** screen.

Browsers can only connect to Bluetooth devices, not be one, so they can't host a Bluetooth table. Some phones can't make the extra announcement that browsers look for; those tables take only guests with the Android app.

## Changing connection during a Match

A Player can switch, for example from Wi-Fi to a room code when they leave the house. The switch waits for a **Safe Point**:

- in a turn-based game, any time it isn't that Seat's turn
- in a real-time or simultaneous game, between Deals

```mermaid
stateDiagram-v2
    state "Seat is playing" as Playing
    state "Switch is waiting" as Waiting
    state "Seat is held" as Held
    state "AI plays for the Seat" as AI
    [*] --> Playing
    Playing --> Waiting: asks to switch
    Waiting --> Held: Safe Point (live)
    Waiting --> Playing: Safe Point (not live)
    Playing --> Held: connection drops
    Held --> Playing: Player connects
    Held --> AI: 60 seconds pass
    AI --> Playing: Hub gives the Seat back
```

While a Seat is held, its turn timer stops and no AI moves for it. Every change is written to the table's connection log.

### When someone disconnects

| Who drops out | What happens |
| :--- | :--- |
| A guest with a live connection | Their Seat is held for 60 seconds. After that an AI plays for them until the Seat is given back. |
| Every human Player | The Match pauses. It never carries on with AI Players alone. |
| The Hub, during a Match | The Match waits for the Hub to return. Only the Hub has the deal, so no guest can take over. |
| The host, before a Match | In a room for a turn-based game with up to 10 Seats, another Player in the Android app becomes host. The first host gets the lobby back on returning, unless a Match has started. In every other lobby, everyone waits for the host. |

### When the browser host reloads

A match hosted in a browser survives a reload, a crashed tab or a closed one. The host opens the site again in the same browser and presses **Resume** under **Continue Playing**. Every hand and score is as it was, and each Seat still belongs to the same Player:

| Seat | After the host resumes |
| :--- | :--- |
| Room code | The room opens again under its old code, and guests who are still in it are back within seconds. If the relay has closed the room meanwhile, the host gets a new code to share, and it seats each guest who had joined in their own Seat. |
| Direct invite | The connection can't be reopened. The host makes a new invite for the Seat, and the game goes on where it was. |
| Turn codes | Nothing changes. Turn codes never needed the page to stay open. |

The 60 seconds that a Seat is held start when the host resumes. The match is stored only in the host's browser, so clearing its site data ends the game. Leaving the table on purpose keeps the match too, until the host removes it from **Continue Playing**.

In a TV party, the host joins the party again before resuming, so that the TV and the other phones find the table.

### Alerts when it's your turn

At a table with people on other devices, the game can tell you that it's your turn while you look at something else. It asks once, at your first such table, and **Settings → Turn alerts** changes your answer. Games where everyone acts at once have no turns to announce.

| Where you play | What you get | Until when |
| :--- | :--- | :--- |
| Android app | A notification. Android also shows that your table stays connected. | An hour without a move, or until you close the app |
| Windows, Mac and Linux apps | A notification, and the app's icon asks for attention | You close the window |
| Browser on a computer | A notification, and "It's your turn" in the tab's title | You close the tab. Browsers may put tabs to sleep that you haven't opened for a long time. |
| Browser on an Android phone | A notification, if you added the game to your home screen | Often only a few minutes, because Android pauses it. The Android app doesn't have this limit. |
| iPhone and iPad | Nothing: they pause the game as soon as you leave it | |
| Page served by a Wi-Fi Browser Host | "Your turn" in the tab's title. Browsers allow notifications only over HTTPS. | The browser pauses the page |

Even without alerts turned on, the tab's title says when it's your turn, and a tab you can't see plays the turn chime if sounds are on. The Mac app isn't signed with a paid certificate, so macOS may refuse its notifications. The icon in the dock still bounces.

**The alerts are made on your own device.** There is no push service behind them, because the relay can't know whose turn it is. So a game that is closed, or that the system has stopped, can't alert you.

The host's device keeps moving the AI Players while its game is in the background, so nobody has to wait for the host to come back.

### Changing the host

A host who is still connected can pass the table to another Player. This works between Android apps in a room-code room. Browser Players can follow the table to its new host, but can't become host themselves.

| When | How | What happens |
| :--- | :--- | :--- |
| Before a Match | Press **Change host** in the lobby | The chosen Player becomes host and you stay as a guest. Leaving the lobby also passes it on. |
| During a Match | Open **Sync & Join Methods** and press **Change host** | The chosen Player's device takes over the Match and you keep your Seat. Leaving doesn't pass a Match on. |

**Passing on a Match gives the new host's device everyone's cards.** The app warns you before it does this.

You won't see the button when the table can't move:

- The table uses Wi-Fi, Nearby, Bluetooth or USB, or mixes several connections.
- During a Match, someone at the table has an app too old to follow the change.
- The game is real-time or has more than 10 Seats, and you use your own relay that hasn't been updated to support changing hosts. The public relay supports it.

## Quick callouts

The buttons under the table, such as "Nice Play!" and "Good Game!", speak to everyone at it. Each callout shows over the table for a few seconds, with the name of whoever made it.

| At this table by | Callouts |
| :--- | :--- |
| Same Wi-Fi, Wi-Fi Browser Host, Nearby, Bluetooth, USB cable, room code or direct invite | Make and see them |
| Sharing the Hub's screen | See them there. The buttons speak for the Player whose hand is showing. |
| Watching, or a TV | See them |
| Turn codes, by any method | None. A turn code carries a turn and nothing else. |

- **They are never typed text.** Devices send each other the number of a callout from a fixed list, so nobody can write a message, even with a modified app.
- **The Hub passes them on**, under the Seat of whoever sent them, and leaves out one that follows the same Player's last by less than about two seconds.
- **Everyone needs a version that has them.** An older app or page ignores callouts, and an older Hub doesn't pass them on. The game itself isn't affected.

## Privacy and fair play

| Connection | Protection between devices |
| :--- | :--- |
| Same Wi-Fi | Encrypted, and each device proves its identity key |
| Room code | Encrypted end to end. The relay sees who is in a room, but not the cards or moves. |
| Direct invite | Encrypted end to end on Android; encrypted by WebRTC between browsers |
| Nearby | Encrypted by Google's Nearby Connections, with an identity check |
| Bluetooth | The same as Same Wi-Fi. The room code, the host's name, the game and the phone's Bluetooth name are announced unencrypted so that others can find the table |
| Wi-Fi Browser Host | **Not encrypted.** Use it only on Wi-Fi you trust. |
| USB cable | **Not encrypted**, including its manual TCP/IP option |
| Turn codes, by any method | **Signed but not encrypted.** Anyone who gets the code can read that Player's hand. |

**Encryption can't confirm who someone is the first time you meet.** In principle, a dishonest relay could put itself in the middle of a first connection. So the host and each Player who joins by room code can compare a six-digit safety code out loud. On Android, the code also covers Same Wi-Fi.

- **If the codes differ,** someone may be in between, so leave the room.
- **If they match,** that's a good sign but not proof. A relay built to fool this check could find keys that give both of you the same six digits.

| Where to find your code | Host | Guest |
| :--- | :--- | :--- |
| Android, before a Match | The lobby, one code for each person | The lobby |
| Android, during a Match | The connection button at the top of the table | The same button |
| Browser | The connection button at the top of the table | The Join page while you wait, then the connection button |

**You are trusting the host.** The Hub shuffles and holds every hand, so a host with a modified app could look. The code includes building blocks for shuffling without a trusted dealer (`PrivateShuffling`) and for checking a deal afterwards (`HostDealtAudit`), but live tables don't use them yet. This is true of both labels you may see, **Peer Table** and **Host-Dealt**. The first is for turn-based games with up to 10 Seats, and the second is for real-time games and larger tables.

The [privacy policy](PRIVACY_POLICY.md) covers what data leaves your device.

## The relay

A room code connects devices through a small server that keeps rooms in memory and stores nothing. A room holds up to 32 devices and ends after an hour without activity, or two minutes after the last device leaves.

You can use your own relay. Change its address in **Settings** (under **Connection** in the browser version), and see the [relay server guide](../signaling-server/README.md) for how to run one. Everyone at the table must use the same relay.

## In the code

| Topic | File |
| :--- | :--- |
| The list of connections and which are allowed together | [`SeatConnections.kt`](../core/src/commonMain/kotlin/com/cardgames/core/multiplayer/SeatConnections.kt) |
| Safe Points, holds and pauses | [`ConnectionSwitching.kt`](../core/src/commonMain/kotlin/com/cardgames/core/multiplayer/ConnectionSwitching.kt) |
| When a turn alert is due | [`TurnWatch.kt`](../core/src/commonMain/kotlin/com/cardgames/core/multiplayer/TurnWatch.kt) |
| Checks on incoming moves | [`RemoteMoveGate.kt`](../core/src/commonMain/kotlin/com/cardgames/core/multiplayer/RemoteMoveGate.kt) |
| Quick callouts, and how often each Player is heard | [`TableCallouts.kt`](../core/src/commonMain/kotlin/com/cardgames/core/table/TableCallouts.kt) |
| What each guest is allowed to see | [`SeatViews.kt`](../core/src/commonMain/kotlin/com/cardgames/core/multiplayer/SeatViews.kt) |
| Android connections | [`app/…/network/`](../app/src/main/kotlin/com/cardgames/app/network) |
| Browser connections | [`web/…/net/`](../web/src/wasmJsMain/kotlin/com/cardgames/web/net) |

[ADR 1](adr/0001-per-seat-connections-through-a-hub.md) explains why the design uses a Hub.
