# Multiplayer Card Games

An MIT-licensed multiplayer card game platform supporting classic 52-card and global non-52-card decks across Local, Same-room, and Remote play with customizable family-based rulesets.

## Language

### Catalog & Configuration

**Game Family**:
A mechanical cluster of card games powered by a shared parameterized engine (such as Trick-Taking, Poker & Vying, Shedding & Climbing, Rummy & Melding, or Fishing & Capturing).
_Avoid_: Genre, category, mode

**Family Registry**:
The extensible catalog of registered Game Families available in the application, with no fixed upper limit on the number of families.
_Avoid_: Game list, module list

**Preset**:
A curated, named Ruleset bundled inside a Game Family representing a recognized traditional or trademark-clean original card game (such as Texas Hold'em, Briscola, or Koi-Koi).
_Avoid_: Game, template, built-in

**Ruleset**:
A reusable, P2P-synced, exportable configuration within a Game Family defining its Deck System, dealing rules, turn or real-time mechanics, scoring, and win conditions.
_Avoid_: Config, settings, variant

**House Rule**:
A configurable rule override toggled on top of a Preset or saved into a custom Ruleset.
_Avoid_: Mod, mutator, tweak

**Built Game**:
A Ruleset a Player put together in the Game Builder from rules that catalog games already play. It has a name of its own and belongs to one of four kinds: trick, matching, climbing or rummy.
_Avoid_: Mod, custom preset, homebrew

**Deck System**:
A structural card pack definition specifying suits, ranks, special cards, and copy counts (such as French 52, Latin 40, Stripped 32, Hanafuda 48, Tarot 78, Mahjong-Card 136/144, or 4-Color Action 108).
_Avoid_: Deck type, card pack, skin

**Catalog Tag**:
An extensible metadata facet attached to a Preset or Ruleset—including custom user tags and seeded facets such as Game Family, Player Count, Partnership Structure, Deck System, Region of Origin, Play Tempo, Mechanics, Session Length, Complexity, Skill/Luck Balance, Language Independence, Accessibility, and Related Games—used to filter and discover games without scrolling a flat list.
_Avoid_: Filter, category, label

**Regional Suit Skin**:
A per-player visual presentation of a compatible Deck System's suits and indices (such as German Acorns/Leaves/Hearts/Bells, Latin Coins/Cups/Swords/Batons, French ♠♥♦♣, or 4-Color Tournament suits) that does not alter game rules.
_Avoid_: Theme, deck type, texture pack

**Learner Overlay**:
An optional per-player visual aid rendered on cards (such as Hanafuda month numbers and scoring-tier badges, or card point values in Trick-Taking games) to help newcomers learn unfamiliar Deck Systems.
_Avoid_: Hint, cheat sheet, tutorial mode

**Quick Rules**:
An in-Match reference sheet summarizing the active Preset's objective, turn flow, scoring table, and highlighted active House Rules.
_Avoid_: Manual, help screen, wiki

### Players, Tables & Sessions

**Player Profile**:
A local device identity consisting of a display name, avatar badge, and persistent Ed25519 cryptographic keypair used to sign actions and recognize returning peers across Matches without central accounts.
_Avoid_: Account, user

**AI Player**:
A computer-controlled participant occupying a Seat in solo, local, or P2P play, assigned a difficulty tier from 1 to 10 (including human-calibrated reaction curves in Real-Time games) and transparently attributed to a runner peer in P2P Lobbies.
_Avoid_: Bot, CPU, NPC

**Seat**:
A position at the table occupied by a human Player, an AI Player, or a sitting-out peer.
_Avoid_: Slot, chair, spot

**Spectator**:
A Peer connected to a Drop-In Table who observes public table state, face-up cards, wagers, and Showdowns without occupying an active playing Seat or receiving private Hand keys.
_Avoid_: Observer, ghost, viewer

**Partnership**:
A fixed or Deal-specific alliance of Seats sharing an objective or score (such as fixed 2v2 partners, a dynamically called partner, or defenders playing against a Soloist).
_Avoid_: Team, side, faction

**Lobby**:
The pre-Match staging state where Peers connect, select or receive the Host's Ruleset, view the plain-language Fair-Play Mode, assign Seats, and prepare the deck.
_Avoid_: Waiting room, party

**Match**:
A complete play session governed by a fixed Ruleset, consisting of one or more Deals and running as either a Structured Match or a Drop-In Table.
_Avoid_: Game, room, session

**Structured Match**:
A Match with a defined ending condition (target score, fixed Deal count, or elimination) that supports pause and resume across sessions.
_Avoid_: Tournament, ranked game

**Drop-In Table**:
An open-ended Match session where Peers may join, sit out, rebuy, or spectate between Deals.
_Avoid_: Cash game, casual room, freeplay

**Deal**:
A single complete play-through of cards within a Match, from shuffle and dealing through Deal scoring or pot settlement.
_Avoid_: Round, hand, sub-game

**Hand**:
The private set of cards currently held by a Seat during a Deal.
_Avoid_: Rack, deal, deck

**Play-Chips**:
Strictly virtual, non-monetary chips used for wagering and stack tracking in Poker, Vying, and Banking Presets.
_Avoid_: Money, coins, credits, currency

**Turn Timer**:
An optional Ruleset time limit per action that executes a Family-appropriate default move (such as check, fold, pass, or lowest legal play) when time expires.
_Avoid_: Countdown, timeout

**Rule Lock**:
A Match setting that freezes House Rules once play begins—enabled by default in Structured Matches and disabled by default in Drop-In Tables so Peers may confirm House-Rule adjustments between Deals.
_Avoid_: Rule freeze, lock mode

**Fair-Play Mode**:
The plain-language shuffling and network trust tier displayed during game selection and Lobby setup: either Private Shuffling (mesh table for 2–10 Peers) or Host-Dealt (star-relayed host arbiter for real-time reflex play or tables exceeding 10 players). In both modes the Hub currently deals and sends each Guest only its own Seat View, so players must trust the Hub not to look at other hands; the trustless Mental Poker shuffle and signed post-deal audit primitives exist in `:core` (`PrivateShuffling`, `CardTableSession`, `HostDealtAudit`) but live deals don't use them yet.
_Avoid_: Consensus mode, P2P topology, Mental Poker mode

### Multiplayer Connections

**Connection Bucket**:
The plain-language grouping of every way a human Player can reach a table, named by where that Player physically is relative to the Hub: Local, Same-room, or Remote.
_Avoid_: Category, transport type, network mode

**Local**:
The Connection Bucket for human Players sharing the Hub's own screen, either by Pass-and-Play (taking turns behind a privacy handoff screen) or Split Table (each Player owning a region of one screen).
_Avoid_: Local network, LAN, offline, this device

**Same-room**:
The Connection Bucket for human Players on their own device within sight of the Hub, reached over the same Wi-Fi, a Wi-Fi Browser Host page, Nearby, Bluetooth, a USB cable, an NFC tap, a QR scan, or the audio modem.
_Avoid_: Local, local network, LAN play, offline P2P

**Remote**:
The Connection Bucket for human Players anywhere else, reached through an Ephemeral Relay room code, a zero-server direct invite, or turn codes sent through a messenger.
_Avoid_: Online, internet play, cloud

**Hub**:
The device holding the authoritative table for a Match (normally the Host's device), which every Same-room and Remote Seat Connection reaches and which relays each accepted move to every other Seat. Its Player can hand the table to another Player's device during a Match (a **Handover**), which then holds every hand.
_Avoid_: Server, master, owner

**Party Room**:
The room a TV opens for Players' phones to meet in before and between Matches. The first Player to join is the Host, and the TV follows each table they open as a Spectator.
_Avoid_: Party lobby, TV room

**Seat Connection**:
The single way one human Player's Seat currently reaches the Hub, chosen per Player so one Match can mix Local, Same-room, and Remote Players.
_Avoid_: Play mode, room transport, sync method (as a table-wide setting)

**Live Connection**:
A Seat Connection that carries moves as they happen and so can serve Real-Time and Simultaneous games.
_Avoid_: Online mode, realtime transport

**Turn-by-Turn Connection**:
A Seat Connection that carries one turn at a time as a code (messenger turn codes, QR or NFC turn transfer, audio modem) and is refused for Real-Time and Simultaneous games, as is Pass-and-Play.
_Avoid_: Async mode, offline sync, handoff transport

**Connection Switch**:
A Player's request to replace their Seat Connection during a Match, applied only at that Seat's next Safe Point and recorded in the Match log for every Player.
_Avoid_: Reconnect, transport swap, migration

**Safe Point**:
The moment a Connection Switch may take effect: between that Seat's turns in turn-based games, or between Deals in Real-Time and Simultaneous games.
_Avoid_: Checkpoint, pause point

**Held Seat**:
A Seat whose Connection Switch or dropped connection is in progress, during which the Turn Timer is paused and no AI Player moves for it until its grace period ends.
_Avoid_: Frozen seat, AFK, bot takeover

**Paused Match**:
A Match stopped because no human Player remains connected; it never continues with AI Players alone.
_Avoid_: Abandoned match, bot match

### Privacy & Connectivity

**Local-Only Storage**:
Device-private persistence for a player's Player Profile, custom Rulesets, paused Matches, Deal replays, statistics, and preferences without any central developer-operated user database.
_Avoid_: Cloud account, user database, server profile

**Ephemeral Relay**:
A stateless, in-memory signaling and message-forwarding service (such as the optional Go WebSocket relay) that temporarily bridges Peers using 6-character room codes with automatic time-to-live expiry and zero persistent user records or move logs.
_Avoid_: Matchmaking server, game backend, account server

