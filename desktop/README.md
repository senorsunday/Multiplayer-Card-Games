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

`phone-picker.*` is the list of phones shown when a player joins a Bluetooth table, because Electron has none of its own. Web Bluetooth is off in Chromium on Linux, so the Linux app doesn't offer it.

To check that a packaged app opens the game: `node scripts/smoke-test.js <program> [screenshot.png]`.

## Publish a version

On GitHub, open **Actions → Desktop apps → Run workflow**, stay on `main`, and enter a version such as `0.1.0`. The workflow builds and opens the app on all three systems, then creates the release `v0.1.0`. The [download page](https://senorsunday.github.io/Multiplayer-Card-Games/download/) picks it up by itself.

Pushing a tag such as `v0.1.0` does the same, but also starts the Android release build, which fails without its signing secrets.

Every release that is marked as latest must come from this workflow. The download page and apt both read the latest release, so one without these files breaks them.

## Turn on apt and the Snap Store

Releases work without these. Each needs one secret, which only the repository's owner can add. Run the commands on Linux, signed in to the [GitHub CLI](https://cli.github.com/).

### apt, for Ubuntu and Debian

apt accepts only signed repositories. This makes a signing key and stores it as the `APT_SIGNING_KEY` secret:

```bash
gpg --quick-generate-key "Multiplayer Card Games" ed25519 sign never   # leave the passphrase empty
gpg --armor --export-secret-keys "Multiplayer Card Games" | gh secret set APT_SIGNING_KEY --repo senorsunday/multiplayer-card-games
```

Keep a private backup of the key. With a new key, everyone who installed through apt has to set it up again.

The next release then carries the apt repository, and the download page shows the setup commands.

### Snap Store

1. Create a free account at <https://snapcraft.io/account>.
2. Register the name `multiplayer-card-games` at <https://dashboard.snapcraft.io/register-snap/>. The store may review a new name by hand, so this can take a few days. (`snapcraft register` does the same, but fails on a computer without a keyring to keep the login in.)
3. Once the name is yours, store a login that is limited to this snap as the `SNAPCRAFT_STORE_CREDENTIALS` secret. Run these one at a time:

```bash
sudo snap install snapcraft --classic
snapcraft export-login --snaps=multiplayer-card-games --acls=package_access,package_push,package_update,package_release snap-login.txt
gh secret set SNAPCRAFT_STORE_CREDENTIALS --repo senorsunday/multiplayer-card-games < snap-login.txt
rm snap-login.txt
```

The next release is then published to the store as well. When the login expires, repeat the last three commands. Joining a table by sound needs the microphone, which snap users allow with `sudo snap connect multiplayer-card-games:audio-record`.

## No paid signing

The Windows and Mac apps stay unsigned, because the certificates cost money. Both systems warn people the first time they open the app; the download page explains how to continue.
