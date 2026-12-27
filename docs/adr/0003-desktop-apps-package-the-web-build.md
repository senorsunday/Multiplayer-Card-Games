# Desktop apps package the web build in Electron

The Windows, Mac and Linux apps are the `:web` build inside Electron (`desktop/`). The browser version already has every game, the lobby, the relay, WebRTC invites and turn codes, so the desktop apps get all of it, and every later change to it, without a second user interface.

The app serves its packaged files under the published address, `https://senorsunday.github.io/Multiplayer-Card-Games/`, and answers every other `https` request with an error. The one exception is the fonts for letters that the game's own fonts lack, which Compose asks Google Fonts for: the app carries all of them and answers itself, so every language works offline and Google sees no one. Invite and turn links made in the app therefore open for anyone, the relay sees the origin it already accepts, and no code is loaded from the network. The page runs sandboxed, without access to Node.js. For turn alerts it can bring its own window forward and mark the app's icon (`page-preload.js`), and nothing else. Other links open in the user's browser.

## Considered Options

- **Compose for Desktop on the JVM.** The downloads would be smaller, but the relay client, encryption, WebRTC, sound and storage in `:web` are browser code and would be written and maintained twice. The JVM has no WebRTC of its own.
- **Tauri, which uses the system's web view.** Much smaller downloads, but the game needs WebAssembly garbage collection and WebRTC, which the web views on older Macs and many Linux distributions lack.
- **An installable web app (PWA).** This needs no installer, but gives no files to download and doesn't work in every browser. The website can be installed this way since [ADR 5](0005-a-home-screen-game-keeps-its-own-copy.md), beside these apps and not instead of them.

## Consequences

- Each download is over 100 MB, because it includes Chromium. The fonts add 24 MB.
- Chromium security fixes reach players only through a new release. apt and the Snap Store then install it; everyone else has to download it. Keep Electron current and publish after its security releases.
- Moving the site to another address means changing it in `desktop/site.js` too.
- The app and the browser keep separate saved games and Player IDs.
- The Windows and Mac apps stay unsigned, because certificates cost money. Both systems warn on first open.
- The apt repository is a set of files on the latest GitHub release rather than on Pages, whose 1 GB limit a few versions would fill. Only the latest version is installable that way.
- The snap runs without Chromium's own sandbox, which the Snap Store allows only for browsers. snapd confines the whole app instead.
