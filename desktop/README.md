# Desktop apps

Windows, Mac and Linux apps that open the `:web` build in their own window. The game's files are inside the app, so it starts without internet. [docs/adr/0003](../docs/adr/0003-desktop-apps-package-the-web-build.md) explains the design.

## Build

You need Node.js 22.12 or newer, plus the JDK the web build uses. Each system builds its own files.

```bash
./gradlew :web:wasmJsBrowserDistribution   # from the repository root
cd desktop
npm ci
npm run fonts      # download the fonts for other alphabets to desktop/fonts
npm test
npm start          # run the app without packaging it
npm run dist       # write the installers to desktop/dist
```

Building the `.rpm` also needs `rpmbuild` (`sudo apt install rpm`).

The game's own two fonts cover Latin letters. A browser gets the rest, from ♠ to Japanese, from Google Fonts, but the app loads nothing from other sites. So `npm run fonts` downloads every font that Compose names, about 24 MB, and the app answers those requests from its own files. Without them, those letters show as empty boxes.

`phone-picker.*` is the list of phones shown when a player joins a Bluetooth table, because Electron has none of its own. Web Bluetooth is off in Chromium on Linux, so the Linux app doesn't offer it.

To check that a packaged app opens the game and has the letters of every language, and that a chosen language is still there after a restart: `node scripts/smoke-test.js <program> [screenshot.png]`. It also saves a picture of each language that needs those fonts.

## Publish a version

On GitHub, open **Actions → Desktop apps → Run workflow**, stay on `main`, and enter a version such as `0.1.0`. The workflow builds and opens the app on all three systems, then creates the release `v0.1.0`. The [download page](https://senorsunday.github.io/Multiplayer-Card-Games/download/) picks it up by itself.

Pushing a tag such as `v0.1.0` does the same, but also starts the Android release build, which fails without its signing secrets.

Every release that is marked as latest must come from this workflow. The download page and apt both read the latest release, so one without these files breaks them.

The workflow also publishes to apt and the Snap Store, always together with the GitHub release and only from `main` or a `v` tag. The secrets `APT_SIGNING_KEY` and `SNAPCRAFT_STORE_CREDENTIALS` belong in the `stores` environment, limited to `main` and `v*` tags, so that no other branch can use them. Without one of them, the workflow skips that store and says so in a warning.

## No paid signing

The Windows and Mac apps stay unsigned, because the certificates cost money. Both systems warn people the first time they open the app; the download page explains how to continue.
