# Multiplayer Card Games

An MIT-licensed multiplayer card game platform supporting classic 52-card and global non-52-card decks across local, offline P2P, and internet P2P play with customizable family-based rulesets.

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
The plain-language shuffling and network trust tier displayed during game selection and Lobby setup: either Private Shuffling (mesh table for 2–10 Peers) or Host-Dealt (star-relayed host arbiter for real-time reflex play or tables exceeding 10 players). Live tables in both modes currently deal from a host-generated shared seed that is broadcast to every Peer, so players must trust their tablemates not to inspect it; the trustless Mental Poker shuffle and signed post-deal audit primitives exist in `:core` (`PrivateShuffling`, `CardTableSession`, `HostDealtAudit`) but are not yet wired into live deals.
_Avoid_: Consensus mode, P2P topology, Mental Poker mode

### Privacy & Connectivity

**Local-Only Storage**:
Device-private persistence for a player's Player Profile, custom Rulesets, paused Matches, Deal replays, statistics, and preferences without any central developer-operated user database.
_Avoid_: Cloud account, user database, server profile

**Ephemeral Relay**:
A stateless, in-memory signaling and message-forwarding service (such as the optional Go WebSocket relay) that temporarily bridges Peers using 6-character room codes with automatic time-to-live expiry and zero persistent user records or move logs.
_Avoid_: Matchmaking server, game backend, account server

