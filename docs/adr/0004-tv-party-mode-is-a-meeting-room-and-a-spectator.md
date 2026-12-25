# TV party mode is a meeting room and a Spectator

In party mode a TV (a browser at `#tv`, or the Android TV app) shows the table while everyone holds their cards on their own phone. The first phone to join is the host.

The TV opens a small star room on the relay, the party room, and shows its code. Phones join it and send a `PartyUpdate` with their name; the TV answers everyone with a `PartyState` listing who is here. The host's phone picks a game and opens an ordinary table, with that phone as its Hub, then gives the TV the table's room code. The TV passes the code on, the other phones join the table as Guests, and the TV joins it as a Spectator. When the game ends everyone is back in the party room, ready for the next one.

`TvParty` in `:core` holds these rules. The browser and Android TV builds supply only their own connections and share one screen, `TvScreens.kt`.

## Considered Options

- **The TV is the Hub.** A TV never sleeps or takes a call, but the Hub holds every hand, and the TV would need the whole hosting side: lobby, House Rules, Bots and reclaiming. The browser and Android apps already host from a phone.
- **The host's phone opens the table first and the TV joins it.** This needs no party room and still works through "Show an open table". But the TV couldn't show a code before a game was chosen, and everyone would have to join again for each game.
- **A new kind of room on the relay.** Party messages travel as ordinary end-to-end encrypted relay messages, so the relay needs no change and can't read them.

## Consequences

- The TV only ever receives the Spectator's view, so it can't show anyone's hand.
- The host is whoever is first in the party. If the host leaves between games, or is away for 20 seconds, the next phone becomes host. During a game the host's phone is the Hub, so if it's gone for two minutes the game ends and everyone returns to the party room.
- When the host of an app table hands it to another Player, the TV follows the signed handoff to the new Hub.
- A party uses two rooms on the relay, and the TV holds a place in both.
- Phones join in their browser, including phones with the Android app, which can't yet join a party itself.
- Party mode needs the internet. Pass-and-Play and Local Wi-Fi tables have no room code for the TV to join.

## The TV has its own table layout

A TV is read from across a room, and nobody can scroll it. So the TV does not reuse the phone's table: `TvTable.kt` lays out the same `TableUiSnapshot` on a canvas 400dp high, whatever the screen's size, and fits everything on it. The smallest regular text is 16sp there, about 43 pixels at 1080p; only text that would not fit otherwise gets smaller. Cards too narrow to read are replaced by their rank and suit in large type.
