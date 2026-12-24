# Desktop apps

Windows, Mac and Linux apps that open the `:web` build in their own window. The game's files are inside the app, so it starts without internet. [docs/adr/0003](../docs/adr/0003-desktop-apps-package-the-web-build.md) explains the design.

## Build

You need Node.js 22.12 or newer, plus the JDK the web build uses. Each system builds its own files.

```bash
./gradlew :web:wasmJsBrowserDistribution   # from the repository root
cd desktop
npm ci
npm test
npm start          # run the app without packaging it
npm run dist       # write the installers to desktop/dist
```

Building the `.rpm` also needs `rpmbuild` (`sudo apt install rpm`).

To check that a packaged app opens the game: `node scripts/smoke-test.js <program> [screenshot.png]`.

## Publish a version

On GitHub, open **Actions → Desktop apps → Run workflow**, stay on `main`, and enter a version such as `0.1.0`. The workflow builds and opens the app on all three systems, then creates the release `v0.1.0`. The [download page](https://senorsunday.github.io/Multiplayer-Card-Games/download/) picks it up by itself.

Pushing a tag such as `v0.1.0` does the same, but also starts the Android release build, which fails without its signing secrets.

## Not signed yet

Windows and macOS warn people the first time they open the app; the download page explains how to continue. Removing the warnings needs a Windows code signing certificate and an Apple Developer membership.
