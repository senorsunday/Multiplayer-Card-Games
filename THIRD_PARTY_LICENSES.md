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
- **Artifacts:** `androidx.activity:*`, `androidx.annotation:*`, `androidx.arch.core:*`, `androidx.autofill:*`, `androidx.collection:*`, `androidx.compose.*` (Animation, Foundation, Material 3, Material Icons Core, Runtime, UI), `androidx.concurrent:*`, `androidx.core:*`, `androidx.customview:*`, `androidx.emoji2:*`, `androidx.fragment:*`, `androidx.graphics:*`, `androidx.interpolator:*`, `androidx.lifecycle:*`, `androidx.loader:*`, `androidx.navigation:*`, `androidx.profileinstaller:*`, `androidx.savedstate:*`, `androidx.startup:*`, `androidx.tracing:*`, `androidx.versionedparcelable:*`, `androidx.viewpager:*`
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
