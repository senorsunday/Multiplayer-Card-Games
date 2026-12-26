# Third-Party Licenses, Copyrights & Trademark Attributions

Multiplayer Card Games is licensed under the **MIT License** (see [`LICENSE`](LICENSE)).

This project uses only permissive open-source software, SIL Open Font License fonts, Google Play Services Nearby APIs, clean-room implementations of open technical standards, original procedural artwork/audio, and traditional/public-domain card game rules. **No GPL, LGPL, or AGPL copyleft dependencies and no copyrighted third-party card artwork or rulebook text are bundled.**

Verbatim license texts for bundled fonts and Apache-2.0 libraries are also distributed inside the Android application (`app/src/main/assets/licenses/`) and viewable in-app under **Profile & Settings → About & Legal → Licenses, Copyrights & Trademarks**.

---

## 1. Bundled Fonts (SIL Open Font License 1.1)

Both fonts below are bundled unmodified and remain governed exclusively by the **SIL Open Font License, Version 1.1 (OFL-1.1)** — full text in [`app/src/main/assets/licenses/OFL-1.1.txt`](app/src/main/assets/licenses/OFL-1.1.txt).

### Fraunces
- **Bundled Asset:** `app/src/main/res/font/fraunces.ttf` (Version 1.000)
- **Copyright:** Copyright 2020 The Fraunces Project Authors (https://github.com/undercasetype/Fraunces) — Undercase Type
- **License:** SIL Open Font License, Version 1.1 (OFL-1.1) — https://scripts.sil.org/OFL

### Plus Jakarta Sans
- **Bundled Asset:** `app/src/main/res/font/plus_jakarta_sans.ttf` (Version 2.071)
- **Copyright:** Copyright 2020 The Plus Jakarta Sans Project Authors (https://github.com/tokotype/PlusJakartaSans) — Tokotype
- **License:** SIL Open Font License, Version 1.1 (OFL-1.1) — https://scripts.sil.org/OFL

---

## 2. Android Application Runtime Dependencies

Full text of the Apache License, Version 2.0 is included in [`app/src/main/assets/licenses/APACHE-2.0.txt`](app/src/main/assets/licenses/APACHE-2.0.txt).

### AndroidX & Jetpack Libraries
- **Artifacts:** `androidx.activity:*`, `androidx.annotation:*`, `androidx.arch.core:*`, `androidx.autofill:*`, `androidx.collection:*`, `androidx.compose.*` (Animation, Foundation, Material 3, Material Icons Core, Runtime, UI), `androidx.concurrent:*`, `androidx.core:*`, `androidx.customview:*`, `androidx.emoji2:*`, `androidx.fragment:*`, `androidx.graphics:*`, `androidx.interpolator:*`, `androidx.lifecycle:*`, `androidx.loader:*`, `androidx.navigation:*`, `androidx.profileinstaller:*`, `androidx.savedstate:*`, `androidx.startup:*`, `androidx.tracing:*`, `androidx.versionedparcelable:*`, `androidx.viewpager:*`, `androidx.window:*`
- **Copyright:** Copyright (c) The Android Open Source Project
- **License:** Apache License, Version 2.0

### Kotlin Standard Library, Coroutines, Serialization & Annotations
- **Artifacts:** `org.jetbrains.kotlin:kotlin-stdlib*`, `org.jetbrains.kotlinx:kotlinx-coroutines-android`, `org.jetbrains.kotlinx:kotlinx-coroutines-core*`, `org.jetbrains.kotlinx:kotlinx-serialization-core*`, `org.jetbrains:annotations`
- **Copyright:** Copyright (c) 2010–present JetBrains s.r.o. and Kotlin Programming Language contributors
- **License:** Apache License, Version 2.0

### OkHttp & Okio
- **Artifacts:** `com.squareup.okhttp3:okhttp:4.12.0`, `com.squareup.okio:okio:3.6.0`
- **Copyright:** Copyright (c) 2019–present Square, Inc.
- **License:** Apache License, Version 2.0

### Guava ListenableFuture Stub
- **Artifact:** `com.google.guava:listenablefuture:1.0`
- **Copyright:** Copyright (c) The Guava Authors / Google LLC
- **License:** Apache License, Version 2.0

### Google Play Services — Nearby Connections
- **Artifacts:** `com.google.android.gms:play-services-nearby:19.3.0`, `play-services-base:18.5.0`, `play-services-basement:18.4.0`, `play-services-tasks:18.2.0`
- **Copyright:** Copyright (c) Google LLC
- **License:** Google APIs Terms of Service (https://developers.google.com/terms) and Android Software Development Kit License Agreement

## 2a. Web Build Runtime Dependencies (GitHub Pages site, `:web`)

The web build bundles the shared `:core` engine and Compose screens with the libraries below. The site serves every license text under `/licenses/` (`APACHE-2.0.txt`, `BSD-3-Clause.txt`, `OFL-1.1.txt`, `LICENSE.txt`, `NOTICE.txt`, `WEB-NOTICES.txt`) and lists them on its **About** screen; the source copies live in [`web/licenses/`](web/licenses/).

### Compose Multiplatform
- **Artifacts:** `org.jetbrains.compose.runtime:*`, `org.jetbrains.compose.foundation:*`, `org.jetbrains.compose.ui:*`, `org.jetbrains.compose.material3:*`, `org.jetbrains.compose.material:material-icons-core`, `org.jetbrains.compose.components:components-resources` (1.13.0 / 1.7.3), with their `org.jetbrains.androidx.*` dependencies
- **Copyright:** Copyright (c) JetBrains s.r.o. and the Android Open Source Project
- **License:** Apache License, Version 2.0

### Skiko (Skia for Kotlin)
- **Artifacts:** `org.jetbrains.skiko:skiko*` (`skiko.mjs`, `skiko.wasm`)
- **Copyright:** Copyright (c) JetBrains s.r.o.
- **License:** Apache License, Version 2.0
- **Includes:** **Skia**, Copyright (c) 2011 Google Inc., BSD 3-Clause License (full text in [`web/licenses/BSD-3-Clause.txt`](web/licenses/BSD-3-Clause.txt)), and the permissively licensed libraries Skia is built with (for example FreeType, HarfBuzz, ICU, libpng, zlib, expat and libwebp); their notices ship with Skia's and Skiko's sources.

### Kotlin for WebAssembly, kotlinx.coroutines, kotlinx-datetime, kotlinx-browser
- **Artifacts:** `org.jetbrains.kotlin:kotlin-stdlib-wasm-js`, `org.jetbrains.kotlinx:kotlinx-coroutines-core-wasm-js`, `org.jetbrains.kotlinx:kotlinx-datetime-wasm-js`, `org.jetbrains.kotlinx:kotlinx-browser-wasm-js`
- **Copyright:** Copyright (c) 2010–present JetBrains s.r.o. and Kotlin Programming Language contributors
- **License:** Apache License, Version 2.0

### js-joda
- **Package:** `@js-joda/core` (bundled into `cardgames.js` through kotlinx-datetime)
- **Copyright:** Copyright (c) 2016 Philipp Thürwächter & Pattrick Hüper; Copyright (c) 2007–present Stephen Colebourne & Michael Nascimento Santos
- **License:** BSD 3-Clause License

### Network services used by the web build (not bundled)
- **Google public STUN server** (`stun:stun.l.google.com:19302`): used by browser direct invites only to discover a public address, under Google's Terms of Service and Privacy Policy. No game data passes through it.
- **GitHub Pages:** hosts the static site under GitHub's Terms of Service.

## 2b. Desktop App Runtime Dependencies (`desktop/`)

The Windows, Mac and Linux apps package the web build above, plus:

### Electron (`electron:45.8.2`)
- **Copyright:** Copyright (c) Electron contributors; Copyright (c) 2013–2020 GitHub Inc.
- **License:** MIT License
- **Includes:** Chromium, Node.js, FFmpeg and their dependencies. Every app ships their full notices as `LICENSES.chromium.html`, next to `LICENSE.electron.txt`.

### Noto fonts (letters that Fraunces and Plus Jakarta Sans lack)
- **Bundled Assets:** the 148 font families that Compose falls back to (Noto Sans and its scripts, Noto Serif Tibetan, Noto Music, Noto Color Emoji), in the unmodified files that Google Fonts serves, under `fonts/` in the app
- **Copyright:** Copyright 2022–2025 The Noto Project Authors (https://github.com/notofonts); Copyright 2017–2022 Google Inc. / Google LLC; Copyright 2018–2023 David Corbett (Noto Sans Duployan); (c) 2014–2021 Adobe (http://www.adobe.com/), with Reserved Font Name 'Source' (Noto Sans HK, JP, KR, SC and TC)
- **License:** SIL Open Font License, Version 1.1 (OFL-1.1) — https://scripts.sil.org/OFL. The app ships the full text as `licenses/OFL-1.1.txt` with the web build.

---

## 3. Build, Test & Server Tooling (Not Shipped in Android APK)

### Go Standard Library (`signaling-server/`)
- **Usage:** The optional relay/signaling server in `signaling-server/` is built exclusively on the Go 1.24 standard library with zero external Go modules.
- **Copyright:** Copyright (c) 2009 The Go Authors
- **License:** BSD 3-Clause License

### Gradle Wrapper (`gradle/wrapper/`)
- **Copyright:** Copyright (c) Gradle, Inc.
- **License:** Apache License, Version 2.0

### JUnit 4 (`junit:junit:4.13.2` — Test-Only)
- **Usage:** JVM unit tests (`testImplementation`) only; not packaged into the Android APK.
- **Copyright:** Copyright (c) 2002–2021 JUnit Contributors
- **License:** Eclipse Public License 1.0 (EPL-1.0)

### JSON-Java (`org.json:json:20240303` — Test-Only)
- **Usage:** JVM unit tests (`testImplementation`) only; not packaged into the Android APK (Android devices provide AOSP's clean-room Apache-2.0 `org.json` implementation).
- **License:** Public Domain / JSON License

---

## 4. Original Code, Artwork & Open Standards

All card suit vectors (`docs/assets/suits/*.svg`, `SuitVectorIcons.kt`), procedural playing card & Hanafuda/Tarot artwork (`ProceduralCardView.kt`), procedural Web Audio / PCM sound synthesis (`TableFeedbackEffects.kt`), and clean-room implementations of open technical standards — including Ed25519 (RFC 8032), ISO/IEC 18004 QR encoding/decoding, Goertzel 4-FSK acoustic signaling, RFC 1951 DEFLATE framing, ISO/IEC 7816-4 NFC HCE APDU framing, and RFC 6455 WebSocket signaling — are original works authored for Multiplayer Card Games and released under the MIT License.

---

## 5. Card Game Rules, Copyright & Historical Bibliography

- **Game Rules & Mechanics:** Under copyright law (e.g., 17 U.S.C. § 102(b)), game rules, procedures, and mathematical scoring systems are not subject to copyright. All rule summaries, tutorials, glossary explanations, and house-rule descriptions in this repository are originally written for this project rather than copied from external rulebooks.
- **Historical Citations:** Game history summaries cite authoritative public reference works for educational bibliography only — including works by David Parlett (*The Oxford Guide to Card Games*, *The Penguin Book of Card Games*), John McLeod (*Pagat.com*), Sir Michael Dummett, Sid Sackson, Edmond Hoyle (1742, public domain), Encyclopædia Britannica, the International Playing-Card Society (IPCS), and The World of Playing Cards (WOPC). Citation does not imply endorsement or affiliation.

---

## 6. Trademarks & Non-Affiliation Notice

Multiplayer Card Games is an independent open-source project and is **not affiliated with, sponsored by, or endorsed by** any playing-card manufacturer, commercial board/card game publisher, or platform vendor.

The following technical and platform trademarks are referenced solely for accurate interoperability and compatibility descriptions and remain the property of their respective owners:

- **QR Code®** is a registered trademark of **DENSO WAVE INCORPORATED** in Japan and in other countries.
- **Bluetooth®** word mark is a registered trademark owned by **Bluetooth SIG, Inc.**
- **Wi-Fi®** and **Wi-Fi Direct®** are registered trademarks of **Wi-Fi Alliance®**.
- **Android™**, **Google Play™**, and **Nearby Connections** are trademarks of **Google LLC**.
- **iOS** is a trademark or registered trademark of **Cisco** in the U.S. and other countries and is used under license by **Apple Inc.**
- **USB-C®** is a registered trademark of **USB Implementers Forum (USB-IF)**.
- **Kotlin™** is a trademark of the **Kotlin Foundation**.
- **Java™** is a registered trademark of **Oracle and/or its affiliates**.
- Any historical or third-party company/publication names referenced in bibliographic citations remain the trademarks of their respective owners.
