# Card Game Catalog, Tagging Taxonomy & House-Rule Matrix

This reference document captures the card-game research, extensible **Catalog Tag** taxonomy, **Deck Systems**, **10 seeded Game Families** (within an open, uncapped **Family Registry**), and configurable **House Rule / Custom Ruleset** surfaces agreed upon during design discovery. All games, artwork, and rule implementations are strictly **MIT-licensed** and trademark-clean.

---

## 1. Multiplayer Foundation & Jargon-Free Fair-Play Disclosure

Multiplayer architecture designed for 2-player duels, standard 4–10 player tables, larger party tables (>10 players), and real-time play:

- **Local Play Modes**: `Solo vs AI` (1–10 difficulty tiers), `Pass-and-Play` (single device with privacy handoff), and `Same-Device Split-Table` (2–4 players sharing one screen for real-time Speed/Slap games).
- **Offline Proximity P2P**: Google Nearby Connections (Bluetooth + Wi-Fi Direct, no internet/router needed). It runs on Google Play services, so the app hides every Nearby option on devices without it.
- **Bluetooth P2P (No Play Services)**: Bluetooth LE advertising for discovery and an L2CAP channel for play, on Android 10 and newer. No pairing: it uses the same signed handshake and AES-256-GCM frames as Same-Wi-Fi P2P.
- **Same-Wi-Fi P2P (No Play Services)**: Android NSD + length-prefixed TCP sockets.
- **Internet P2P**: End-to-end encrypted game messages relayed through a stateless Go WebSocket relay (6-character Room Codes, up to 32 peers), plus a zero-server `MCG2` invite/reply code exchange (QR or copyable text) that opens a direct encrypted link using STUN-discovered UDP endpoints with a direct TCP fallback. Signaling and STUN URLs are user-configurable; TURN settings are saved but not yet used by any transport, so there is no TURN relay fallback.
- **Identity**: Local Ed25519 **Player Profiles** (zero central accounts, signed actions, local per-Family/Preset/head-to-head stats).

### Plain-Language Fair-Play Modes (Shown at Game Selection & Lobby)

UI copy avoids networking and cryptographic jargon:

| Fair-Play Mode (UI Label) | When Active | Plain-English Explanation Shown to Players |
| :--- | :--- | :--- |
| **Private Shuffling (Mesh)** | Turn-based games, 2–10 peers (default) | *"Peer-to-peer mesh table for 2–10 players with end-to-end encrypted moves. The host deals and each guest receives only its own hand and the face-up cards; cryptographic Mental Poker shuffling primitives live in `:core` (`PrivateShuffling` / `CardTableSession`)."* |
| **Host-Dealt (Fast / Large Table)** | Automatic for Real-Time reflex games or >10 peers | *"Fast-action and big-group tables coordinate through the host's device so plays register immediately. Signed commitment and post-deal audit primitives live in `:core` (`HostDealtAudit`)."* |

---

## 2. Main Menu Discovery & Extensible Catalog Tag Schema

Instead of scrolling through 50–200 flat game entries, the Main Menu displays:
1. **Quick Launch Strip**: Favorites, Recent Presets, Saved Custom Rulesets, Active Paused Matches, and Join Lobby.
2. **Game Family Hubs**: Compact cards for each registered Game Family opening into curated Presets + *"Build Custom Game in this Family"*.
3. **Faceted Search & Filter Bar**: Instant multi-facet filtering backed by an **extensible Catalog Tag Registry** (supports arbitrary future facets and user-defined tags on saved custom Rulesets), seeded with **14 facets**:

| # | Facet | Example Values |
| :--- | :--- | :--- |
| 1 | **Game Family** | Trick-Taking, Poker & Vying, Shedding & Climbing, Rummy & Melding, Fishing & Capturing, Real-Time & Reflex, Bluffing/Deduction & Social, Memory/Grid & Exchange, Layout/Connecting & Adding, Compendium |
| 2 | **Player Count** | Exact `min..max` range, recommended count, and 1-tap **"Fits My Current Lobby"** auto-filter |
| 3 | **Partnership Structure** | `Solo`, `Free-for-All`, `Fixed Partnerships`, `Calling / Dynamic Partners`, `1 vs. Many` |
| 4 | **Deck System** | `French 52`, `Stripped 24/32/36`, `Latin 40`, `Hanafuda 48`, `Doubled 48`, `Tarot 78`, `Multi-Deck 104/108`, `4-Color Action 108`, `Special Climbing 56`, `Mahjong-Card 136/144`, `Micro-Deck 15–16` |
| 5 | **Region of Origin** | `Global`, `North America`, `Western Europe`, `Central/Eastern Europe`, `Mediterranean`, `East Asia`, `South Asia`, `Middle East`, `Latin America`, `Africa` |
| 6 | **Play Tempo & Modes** | `Turn-Based`, `Simultaneous`, `Real-Time Reflex`; `Pass-and-Play`, `Split-Table`, `Private Shuffling`, `Host-Dealt` |
| 7 | **Mechanics / Features** | `Bidding`, `Bluffing`, `Betting Chips`, `Wild Cards`, `Trump Suit`, `Melding`, `Memory`, `Push-Your-Luck`, `Card Passing`, `Slap/Grab`, `Table Building` |
| 8 | **Estimated Game Time (Session Length)** | Standardized 5-tier searchable scale: `Quick (<10 min)`, `Short (10–20 min)`, `Medium (20–30 min)`, `Long (30–60 min)`, `Extended (60+ min)` (surfaced as live-counted filter chips, card subtitles, text search, and `maxEstimatedMinutes` cap) |
| 9 | **Difficulty** | Standardized 4-tier searchable scale: `Easy`, `Medium`, `Hard`, `Expert` (surfaced as live-counted filter chips & card badges) |
| 10 | **Suggested Minimum Player Age** | Bicycle-aligned age tiers: `4+`, `6+`, `8+`, `10+`, `13+`, `18+` (supports exact age-tier chips, search queries, and `maxSuggestedMinAge` family filtering) |
| 11 | **Skill vs. Luck Balance** | `High Strategy`, `Balanced`, `Light / Party` |
| 12 | **Language Independence** | `Pure Symbols` vs. `Text / Role Cards` |
| 13 | **Accessibility & Ergonomics** | `No Fast Reflexes`, `Color-Independent`, `One-Handed Friendly`, `Small Hand Size` |
| 14 | **Related Games / Lineage** | Cross-links such as *"If you like Hearts → try Spades, Oh Hell, Barbu"* |

---

## 3. Deck Systems, Regional Suit Skins & Learner Overlays

All cards are rendered procedurally via Jetpack Compose Canvas + original MIT-licensed vector geometry. Any compatible Family Engine supports **Deck System swapping** and **auto-multi-deck scaling** when Seat count exceeds single-deck capacity.

| Deck System | Card Structure | Swappable Regional Suit Skins | Optional Learner Overlay |
| :--- | :--- | :--- | :--- |
| **French 52 (+ Jokers)** | 4 suits × 13 (`2–A`) + 0–2 Jokers | Standard French, 4-Color Tournament, High-Contrast | Hand-rank helper / active wild badge |
| **Stripped 24 / 32 / 36** | 4 suits × (`9–A`, `7–A`, or `6–A`) | French ♠♥♦♣, German (Acorns/Leaves/Hearts/Bells), 4-Color | Card point values & trump rank order |
| **Latin 40 / 48** | 4 suits × (`1–7` + Knave/Knight/King, optional 8–9) | Italian/Spanish (Coins/Cups/Swords/Batons), French | Card point values (Briscola/Scopa/Truco) |
| **Doubled 48** | 2× (`9–A` in 4 suits) | French, German, 4-Color | Meld combo hints & point values |
| **Hanafuda 48** | 12 flower months × 4 cards (Bright, Animal, Ribbon, Chaff) | Traditional Japanese, Korean Hwatu style | Month number (`1–12`) + Bright/Animal/Ribbon/Chaff icons |
| **Tarot 78** | 4 suits × 14 (adds Knight) + 21 Trumps + Fool/Excuse | Tarot Nouveau, Italian-style clean vector | Trump number & Oudler/point value badges |
| **4-Color Action 108** | 4 colors × (`0–9` + Skip, Reverse, +2) + Wilds/+4s | Distinct color+shape patterns (colorblind-safe) | Action-effect icons |
| **Special Climbing 56** | French 52 + 4 special cards (Start-1, Hound, Phoenix, Dragon) | Classic East-West vector | Special-card rule badges |
| **Mahjong-Card 136/144** | 3 suits (`1–9` × 4) + Winds + Dragons (+ optional Flowers) | Clean geometric symbol cards | Arabic numerals + Wind/Dragon labels |
| **Micro-Decks (15–16)** | Role cards with counts & rank numbers | Original MIT icon cards | Concise role-action summary |

---

## 4. Game Families, Curated Presets & Configurable House Rules

### Family 1: Trick-Taking *(Phase 1 Core + Phase 2 Tarot)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Spades** | French 52 | 4 (2–6 var.) | Fixed 2v2 / Cutthroat | North America | Phase 1 |
| **Hearts** | French 52 | 4 (3–6 var.) | Free-for-All | Global | Phase 1 |
| **Oh Hell** | French 52 | 3–7 | Free-for-All | Global | Phase 1 |
| **Whist** | French 52 | 4 | Fixed 2v2 | Western Europe | Phase 1 |
| **Euchre** | Stripped 24 | 4 (2–6 var.) | Fixed 2v2 / Go Alone | North America | Phase 1 |
| **Briscola** | Latin 40 | 2, 4, 5 | FFA / 2v2 / Call-Partner | Mediterranean | Phase 1 |
| **Tressette** | Latin 40 | 4 (2 var.) | Fixed 2v2 | Mediterranean | Phase 1 |
| **Skat** | Stripped 32 | 3 | 1 vs. 2 (Auction) | Central Europe | Phase 1 |
| **Belote** | Stripped 32 | 4 | Fixed 2v2 | Western Europe | Phase 1 |
| **Pinochle** | Doubled 48 | 4 (3 var.) | Fixed 2v2 / 1v2 | North America / Europe | Phase 2 |
| **French Tarot** | Tarot 78 | 3–5 | 1 vs. Many / Call-King | Western Europe | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Deck & Rank Order**: Deck System swap; Ace-High vs. Ace-Ten point rank order; Bowers / Jacks-as-top-trumps.
- **Trump & Follow Rules**: Fixed suit, Turned-up card, Auction/Bidding, Rotating, or No-Trump; Must-Break-Trump; Must-Follow-Suit; Must-Trump-When-Void; Must-Overtrump; Free-Play (Briscola).
- **Bidding & Partnerships**: Fixed Partnerships, Free-for-All, Call-a-Partner / Call-an-Ace; Exact-Bid + Hook/Screw-the-Dealer; Nil / Blind Nil + Sandbag/Bags penalty; Widow/Skat/Chien kitty exchange.
- **Scoring & Specials**: Plain Tricks vs. Card-Point Table vs. Penalty Avoidance; Shoot-the-Moon (add to opponents vs. subtract); Pre-Deal Card Passing (direction rotation); In-hand Melds/Marriages (K+Q, Pinochle melds); Last-Trick Bonus.

---

### Family 2: Poker & Vying / Comparing *(Phase 1)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Texas Hold'em** | French 52 | 2–10+ | Free-for-All | North America / Global | Phase 1 |
| **Omaha (High & Hi-Lo)** | French 52 | 2–9 | Free-for-All | North America / Global | Phase 1 |
| **5-Card Draw** | French 52 | 2–6 | Free-for-All | Global | Phase 1 |
| **7-Card Stud** | French 52 | 2–8 | Free-for-All | North America | Phase 1 |
| **Short-Deck 6+ Hold'em** | Stripped 36 | 2–9 | Free-for-All | East Asia / Global | Phase 1 |
| **Teen Patti / 3-Card Brag** | French 52 | 2–10+ | Free-for-All | South Asia / UK | Phase 1 |
| **Badugi** | French 52 | 2–8 | Free-for-All | East Asia | Phase 1 |
| **Truco** | Latin 40 | 2, 4, 6 | FFA / 2v2 / 3v3 | Latin America | Phase 1 |
| **Blackjack (21)** | French 52 (1–6 decks) | 1–8+ | Players vs. Banker | Global | Phase 1 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Street Pipeline**: Custom sequence of private Hole cards, visible Up cards, Community board cards, and Draw/Discard phases; Burn cards on/off; Omaha exact-hole-card constraint (`exact 2` / `at least 1` / `any`).
- **Betting & Play-Chips**: No-Limit, Pot-Limit, Fixed-Limit; Ante & Blinds; Straddle; Run-It-Twice on all-in; Rabbit-Hunting; Blind Escalation timer (Structured) vs. Rebuys (Drop-In).
- **Rankings & Wilds**: Standard High, Lowball (A-5 / 2-7), Hi-Lo Split (8-or-better), Short-Deck (Flush > Full House), 3-Card/Teen Patti rankings; Wild Cards (Jokers, Deuces Wild, One-Eyed Jacks, Follow-the-Queen).
- **Banking & Vying**: Blackjack soft-17 hit/stand, 3:2 vs. 6:5 payout, split/double/surrender, rotating player-banker vs. AI-banker; Truco Envido/Flor side-vying and escalating challenge tiers.

---

### Family 3: Shedding & Climbing *(Phase 1)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Crazy Eights / Mau-Mau** | French 52 (auto multi) | 2–12+ | Free-for-All | Global / Europe | Phase 1 |
| **Color Shift** *(Uno-inspired)* | 4-Color Action 108 | 2–12+ | Free-for-All | Global | Phase 1 |
| **Big Two (Pusoy Dos)** | French 52 | 2–4 | Free-for-All | East / SE Asia | Phase 1 |
| **President / Daifugō** | French 52 (+ Jokers) | 3–10+ | Free-for-All | Japan / Global | Phase 1 |
| **Tiến Lên** | French 52 | 2–4 | Free-for-All | Vietnam | Phase 1 |
| **Dou Dizhu** | French 54 (w/ Jokers) | 3 | 1 vs. 2 (Landlord) | China | Phase 1 |
| **Durak** | Stripped 36 | 2–6 | FFA / 2v2 | Eastern Europe | Phase 1 |
| **Four-Seasons Climbing** *(Tichu-inspired)* | Special Climbing 56 | 4 | Fixed 2v2 | East Asia / Europe | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Play Mode**: Match Suit/Rank/Color vs. Beat-Higher-Combo Climbing vs. Attack-Defend Beating (Durak: passing attacks, throw-in cap).
- **Combos & Ordering**: Singles, Pairs, Triples, Straights (min 3 vs. 5), Full Houses, Bombs; Rank order (2-high vs. Ace-high); Suit tiebreaker order; **Revolution** (4-of-a-kind flips high/low order).
- **Action Cards & House Rules**: Custom card-to-effect map (Skip, Reverse, Draw +2/+4, Wild, 7-Swap-Hands, 0-Rotate-All-Hands); **Stacking Draw Penalties**; **Jump-In** (exact duplicate out of turn); Draw-1 vs. Draw-Until-Playable; Last-Card callout button & penalty.
- **Multi-Deal Hierarchy**: President/Scum card tax (1–2 cards); 1-vs-Many Landlord bidding.

---

### Family 4: Rummy & Melding *(Phase 2)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Gin Rummy** | French 52 | 2 | Free-for-All | North America | Phase 2 |
| **Classic Rummy & Rummy 500** | French 52 (1–2 decks) | 2–6 | Free-for-All | Global | Phase 2 |
| **Tonk** | French 52 | 2–5 | Free-for-All | North America | Phase 2 |
| **Canasta** | Multi-Deck 108 | 2–6 | Fixed 2v2 / FFA | Latin America | Phase 2 |
| **Indian Rummy (Paplu)** | Multi-Deck 104+ | 2–6 | Free-for-All | South Asia | Phase 2 |
| **Contract / Shanghai Rummy** | Multi-Deck 108 | 3–8 | Free-for-All | Global | Phase 2 |
| **Mahjong-Card Rummy** | Mahjong-Card 136/144 | 2–4 | Free-for-All | East Asia | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Deck & Wilds**: Multi-deck count (1–3); Jokers; Deuces Wild; Cut-Card Dynamic Wild (Indian Rummy); Pure-Sequence requirement before wilds count.
- **Melds & Layoffs**: Sets (3–4), Runs (3+, Ace low/high/wrap K-A-2); Layoffs onto own/opponent melds; Wild-swapping off table melds.
- **Discard Pile**: Top-only vs. Deep-Pick (must meld picked card) vs. Frozen Pile (Canasta); No-Discard-Same-Card.
- **Ending & Contracts**: Gin/Knock deadwood threshold (0–10) + Undercut & Big Gin bonuses; Going-Out Rummy 2× bonus; Custom multi-round Contract schedules.

---

### Family 5: Fishing & Capturing *(Phase 1)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Hanafuda Koi-Koi** | Hanafuda 48 | 2 | Free-for-All | Japan | Phase 1 |
| **Go-Stop (Hwatu)** | Hanafuda 48 | 2–3 | Free-for-All | Korea | Phase 1 |
| **Scopa & Scopone** | Latin 40 | 2, 4 | FFA / Fixed 2v2 | Mediterranean | Phase 1 |
| **Casino (Cassino)** | French 52 | 2–4 | FFA / Fixed 2v2 | Western Europe / NA | Phase 1 |
| **Basra** | French 52 | 2, 4 | FFA / Fixed 2v2 | Middle East | Phase 1 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Match & Capture**: Month/Suit match (Hanafuda) vs. Rank & Sum-to-Target capture (Scopa/Casino); **Building** piles on table; **Sweep** bonuses (Scopa/Basra) & special sweep cards (Jacks / 7♦).
- **Push-Your-Luck & Yaku**: Koi-Koi / Go-Stop continue-or-stop multiplier (2×/3× escalation, 7+ point doubling, opponent-steal risk); Toggleable Yaku / Scoring Sets (Moon/Cherry Viewing, Brights, Ribbons, Inoshikacho, Settebello, Primiera).

---

### Family 6: Real-Time & Reflex *(Phase 1 Core + Phase 2 Expansion)*

| Preset | Deck | Players | Local / Fair-Play Mode | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Speed / Spit** | French 52 | 2 | Split-Table / Host-Dealt | Global | Phase 1 |
| **Egyptian Ratscrew** | French 52 (auto multi) | 2–12+ | Split-Table (2–4p) / Host-Dealt | North America / Global | Phase 1 |
| **Nertz / Racing Patience** | Multi-Deck (1 per Seat) | 2–12+ | Host-Dealt | North America | Phase 2 |
| **Spoons / Pig** | French 52 (auto multi) | 3–16+ | Host-Dealt | Global | Phase 2 |
| **Commodity Exchange (Trading Floor)** | Custom Commodity Deck | 3–12+ | Host-Dealt | North America | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Speed/Spit**: Center pile count (2–4), K↔A wrap-around, hand size, deck-replenish rules.
- **Slap (Egyptian Ratscrew)**: Toggleable slap rules (Doubles, Sandwiches, Top-Bottom, Tens, Marriage K+Q, 3-card Runs), face-card challenge counts (A/K/Q/J), false-slap burn penalty (1–2 cards).
- **Racing Patience (Nertz)**: Blitz pile size (10–13), stock flip (1 vs. 3), foundation vs. blitz scoring.
- **Spoons & Pit**: Grab-object count (`N-1`), bluff-grab toggle, elimination vs. letter-spelling, trade-size caps.

---

### Family 7: Bluffing, Deduction & Social *(Phase 2)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Cheat / I Doubt It** | French 52 (auto multi) | 3–16+ | Free-for-All | Global | Phase 2 |
| **Liar's Deck** | French 52 / Stripped | 2–8 | Free-for-All | Global | Phase 2 |
| **Court Intrigue** *(Coup-inspired)* | Micro-Deck 15 | 2–6 | Free-for-All | Global | Phase 2 |
| **Royal Courier** *(Love-Letter-inspired)* | Micro-Deck 16 | 2–6 | Free-for-All | East Asia / Global | Phase 2 |
| **Kemps** | French 52 | 4–8 (even) | Fixed 2v2+ | North America | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Claim & Challenge**: Sequence rule (ascending, ±1 adjacent, free claim), max cards per play (1–4), auto-burn 4-of-a-kind, challenge penalty (whole pile vs. last play).
- **Micro-Deck Deduction**: Role roster toggles & copy counts, token economy (starting tokens, forced-elimination threshold), elimination vs. points-to-win.
- **Secret-Signal Partnerships (Kemps)**: Partner-call & counter-call reward/penalty, pool-refresh timer.

---

### Family 8: Memory, Grid & Exchange *(Phase 2)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **4 / 6 / 9-Card Golf** | French 52 (+ Jokers) | 2–10+ | Free-for-All | North America | Phase 2 |
| **Cambio / Tamalou** | French 52 (+ Jokers) | 2–8 | Free-for-All | Global | Phase 2 |
| **31 (Scat / Blitz)** | French 52 | 2–9 | Free-for-All | Global | Phase 2 |
| **Cuckoo / Chase the Ace** | French 52 (auto multi) | 3–16+ | Free-for-All | Western Europe | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Grid & Powers**: Grid layout (`2×2`, `2×3`, `3×3`), initial peek count, matching column/row cancels to 0, custom action-card powers (peek own, peek opponent, blind swap, look-and-swap).
- **Values & Snapping**: Custom card point map (Red Kings = −1/0, Jokers = −2), out-of-turn "Stick/Match-Discard" snap rule, Knock / Call-Cabo final-turn + failed-call penalty.
- **31 & Cuckoo**: Target total (31, 30.5 for three-of-a-kind), lives/tokens count, pass/swap rules.

---

### Family 9: Layout, Connecting & Adding *(Phase 2)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Cribbage** | French 52 | 2–4 | FFA / Fixed 2v2 | Western Europe / NA | Phase 2 |
| **Sevens / Fan Tan** | French 52 | 3–8 | Free-for-All | Global | Phase 2 |
| **99** | French 52 | 2–10+ | Free-for-All | Global | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Cribbage**: 2p / 3p / 4p (2v2), target score (61 vs. 121), **Muggins** toggle, manual vs. auto-scoring.
- **Sevens / Fan Tan**: Anchor rank (7s or custom), Ace high/low/wrap, pass penalty (chips or draw).
- **99**: Bust ceiling (99 or custom), customizable special card rules (4 reverse, 9 hold, 10 ±10, K = 99, A = 1/11), lives count.

---

### Family 10: Compendium / Multi-Contract *(Phase 2)*

| Preset | Deck | Players | Partnerships | Region | Phase |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Barbu** | French 52 | 4 | Free-for-All | Western Europe | Phase 2 |
| **King** | French 52 | 4 | Free-for-All | Eastern Europe / Global | Phase 2 |
| **Custom Medley** | Any compatible | 2–8 | Configurable | Custom | Phase 2 |

**Configurable House Rules & Custom Ruleset Knobs:**
- **Contract Composition**: Select any roster of sub-deals (No Tricks, No Hearts, No Queens, No King of Hearts, Trumps, Domino/Sevens, Last Two Tricks, or custom sub-Rulesets composed from other Families), Dealer-Chooses vs. Fixed Rotation, Doubling/Redoubling, per-contract point multipliers.

---

## 5. Batch 2 Global Expansion (+3 Non-52 Deck Systems & +26 Curated Presets)

### Additional World Deck Systems
- **Swiss 36 (`swiss-36`)**: 4 Swiss suits (Roses, Shields, Acorns, Bells) × ranks `6–10`, Under, Ober, King, Ace with swappable `SWISS_SUITS` Regional Suit Skin.
- **Japanese Kabufuda 40 (`kabufuda-40`)**: 10 ranks (`1–10`) × 4 cards with `KABUFUDA_JAPANESE` skin.
- **4-Color 57-Card Crown (`four-suit-crown-57`)**: 4 colorblind-coded colors (`1–14`) + 1 High Wild Crown (`20 pts`) — trademark-clean 4-color trick-taking deck.

### Added Presets by Game Family
- **Trick-Taking (+9)**: Swiss Jass / Schieber (`swiss-36`), Schafkopf (`stripped-32`), Baloot (`stripped-32`), Call Break (`french-52`), 28 / 29 (`stripped-32`), 500 (`french-54-jokers`), Sheng Ji / Tractor (double `french-54-jokers`), Crown 57 (`four-suit-crown-57`), Schnapsen / 66 (`stripped-24`).
- **Poker & Vying (+4)**: Oicho-Kabu (`kabufuda-40`), Mus (`latin-40`), Chinese Poker 13-Card / Pusoy (`french-52`), Pineapple & Crazy Pineapple (`french-52`).
- **Shedding & Climbing (+3)**: Palace / Castle (`french-52`), Yaniv with Assaf (`french-54-jokers`), Switch / Last Card (`french-52`).
- **Rummy & Melding (+3)**: Chinchón / Conga (`latin-40`), Buraco (double `french-54-jokers`), Kalooki (`french-54-jokers`).
- **Fishing & Capturing (+2)**: Escoba — Broom of 15 (`latin-40`), Sakura — Hawaiian Hanafuda (`hanafuda-48`).
- **Real-Time & Reflex (+1)**: Snap (`french-52`, 2–12+p).
- **Bluffing & Social (+1)**: Old Maid / Babanuki (`french-54-jokers`).
- **Layout, Connecting & Adding (+2)**: Kings in the Corner (`french-52`), Spite & Malice / Cat & Mouse (`french-52`).
- **Compendium (+1)**: Trix / Trex (`french-52`, Levant / Middle East).

---

## 6. Batch 3 Global Expansion (+2 Non-52 Deck Systems & +28 Curated Presets → **105 Presets Total**)

### Additional World Deck Systems (20 Total)
- **Central European 54-Card Tarock (`tarock-54`)**: 22 Tarocks (`Pagat I` through `Mond XXI` + `Sküs`) + 32 pip/court suit cards (Jack, Knight, Queen, King + 4 pips per suit).
- **Five-Suit 65-Card Pack (`five-suit-65`)**: Spades, Hearts, Diamonds, Clubs, plus a 5th `STARS` (`★`) suit (`2–A` × 5 = 65 cards).

### Added Presets by Game Family
- **Trick-Taking (+9 → 29)**: Contract Bridge (`french-52`), Doppelkopf (`doubled-48`), Klaverjas (`stripped-32`), Königrufen / Tarok (`tarock-54`), Preferans (`stripped-32`), Pitch / Setback High-Low-Jack (`french-52`), Bid Whist (`french-54-jokers`), David Parlett's 99 (`stripped-36`), Kaiser / Troika (`stripped-32`).
- **Poker & Vying (+4 → 17)**: Razz 7-Card Stud Low (`french-52`), Baccarat / Chemin de Fer (`french-52`, 2–14p), Schwimmen / Knack / Blitz (`stripped-32`), 5-Card Omaha (PLO5) & Courchevel (`french-52`).
- **Shedding & Climbing (+3 → 14)**: Mau-Mau (`stripped-32`), Mao Secret-Rule Shedding (`french-52`), Guan Dan / Throwing Eggs (double `french-54-jokers`).
- **Rummy & Melding (+3 → 13)**: Five-Star Progressive Rummy (`five-suit-65`), Michigan Rummy (Boodle) (`french-52`), Scala 40 (`french-54-jokers`).
- **Fishing & Capturing (+2 → 10)**: Royal Casino (`french-52`), Pasur / Chahar-Barg 11-Capture (`french-52`, Iran / Middle East).
- **Real-Time & Reflex (+2 → 8)**: Lightning Deck Race 4-Color Blitz (`four-color-action-108`), Slapjack (`french-52`, 2–12p).
- **Bluffing & Social (+2 → 8)**: Liar's Poker Collective Bid (`french-52`), Bhabhi / Thulla (`french-52`, South Asia).
- **Memory, Grid & Exchange (+1 → 5)**: Memory Pairs / Shinkei-Suijaku (`french-52`).
- **Layout, Connecting & Adding (+1 → 6)**: Pope Joan / Newmarket Stops (`french-52`).
- **Compendium (+1 → 5)**: Coiffeur Jass (`swiss-36`, Switzerland).

---

## 7. Batch 4 Global Expansion (+2 Non-52 Deck Systems & +30 Curated Presets → **135 Presets Total**)

### Additional World Deck Systems (22 Total)
- **West African Five-Symbol 54 (`five-symbol-54`)**: Authentic 5-symbol pack (Circles, Triangles, Crosses, Squares, Stars + 5 Wild 20s = 54 cards) with action badges (`HOLD ON`, `PICK TWO`, `PICK THREE`, `SUSPENSION`, `GENERAL MARKET`).
- **Double-Deck Pinochle 80 (`double-pinochle-80`)**: Quadruple `10, J, Q, K, A` across 4 suits (80 cards, zero 9s).

### Added Presets by Game Family
- **Trick-Taking (+10 → 39)**: Piquet (`stripped-32`), Bézique (double `stripped-32`), Tute (`latin-40`), Sueca (`latin-40`, Portugal/Brazil/Lusophone Africa), Napoleon / Nap (`french-52`), Sheepshead (`stripped-32`), Double-Deck Pinochle (`double-pinochle-80`), Tarneeb (`french-52`, Levant/Middle East), Ulti (`stripped-32`, Hungary), 3-5-8 / Sergeant Major (`french-52`).
- **Poker & Vying (+4 → 21)**: 2-7 Triple Draw Lowball (`french-52`), 5-Card Stud (`french-52`), Seka 3-Card Vying (`stripped-36`), Red Dog / Acey-Deucey (`french-52`).
- **Shedding & Climbing (+4 → 18)**: West African Five-Symbol Shedding (`five-symbol-54`), Kenyan Kadi (`french-54-jokers`), Skitgubbe / Vändtia (`french-52`, Scandinavia), Capsa Banting (`french-52`, Indonesia).
- **Rummy & Melding (+3 → 16)**: Hand & Foot (multi-deck `french-54-jokers`), Continental / May I? Rummy (`french-54-jokers`), Conquián (`latin-40`, Mexico).
- **Fishing & Capturing (+2 → 12)**: Ronda (`latin-40`, Morocco), Pişti (`french-52`, Turkey).
- **Real-Time & Reflex (+2 → 10)**: California Speed (`french-52`), Four-of-a-Kind Dash / James Bond (`french-52`).
- **Bluffing & Social (+2 → 10)**: Go Fish (`french-52`), Quartets / Happy Families (`french-52`).
- **Memory, Grid & Exchange (+1 → 6)**: Trash / Garbage 10-Card Flip Race (`french-52`).
- **Layout, Connecting & Adding (+1 → 7)**: Russian Bank / Crapette (`french-52`).
- **Compendium (+1 → 6)**: Herzeln (`stripped-32`, Austria).


