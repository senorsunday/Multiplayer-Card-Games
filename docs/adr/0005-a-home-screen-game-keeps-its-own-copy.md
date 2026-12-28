# A game on the home screen keeps its own copy

The website can be added to a home screen or installed from the browser's menu. Opened from there, it fills the screen and works without internet. This is mostly for iPhones and iPads, which have no app of their own. It replaces nothing: visits in a browser work as before, and the desktop apps ([ADR 3](0003-desktop-apps-package-the-web-build.md)) and the Android app stay as they are.

`site.json` gives the browser the name and icons. `sw.js`, a service worker, keeps the files, and `mcg-offline.js` is the page's side of it.

**Only the installed game keeps a copy.** An ordinary visit registers no service worker, so it always gets the site as it is now. That limits a mistake in this code to the people who asked for a copy. On Android and in desktop browsers, tabs share the copy once there is one. The game registers nothing over plain HTTP (a Wi-Fi host's `/play/`) or in the desktop apps, which carry their own files.

**One release at a time.** The build writes every file's SHA-256 into `sw.js`. A copy is filled in a cache of its own, and each file must match its hash. If one is missing, cut off or from another release, nothing changes: the release in use stays, and a later start tries again, with the files that did arrive already in place. If the cache turns out to have lost files (Safari's private windows do that after a broken-off install), it is filled again from scratch. Files that are the same in both releases are not downloaded again.

## How an update arrives

1. At every start, and every hour while the app is open, the browser asks the site for `sw.js` itself, past its cache.
2. If the script changed, the new release downloads while the player plays the old one.
3. It is used from the next start. Before that, the tabs show **A new version is ready**, with a button to switch at once.

Two open windows would otherwise share files from two releases, so at a start a new release waits until its window is the only one.

None of this runs inside the game. If a release shows a blank screen, as [Safari 27.2 once did](https://github.com/senorsunday/Multiplayer-Card-Games/pull/55), the fixed one still downloads and opens at the start after that.

## Ways out

- **Try again**, on the page that says the game couldn't load, drops the copy if the site can be reached and loads the site.
- Removing the game from the home screen and adding it again starts from nothing. On an iPhone this also removes its saved games.
- To turn the feature off for everyone, publish an `sw.js` that deletes the `mcg-` caches and unregisters itself. **Never delete `sw.js` from the site**: browsers would keep the last one they have.

## Languages and fonts

The texts of all 14 languages are 18 MB, so a copy has English and each language used so far, and updates bring those along. A language's lessons are a file of their own, about 120 KB compressed, which the game fetches once it has started. Choosing another one offline says that it needs internet and keeps the current language.

The game's two fonts cover Latin letters. Compose downloads others from Google Fonts when a letter first needs them, which is too late offline. So `KeepFontsFor` lays out every letter of the chosen language once, out of sight, and `sw.js` keeps the fonts that this fetches. At each start `WithKeptFonts` hands them back to Compose. Without this a Japanese game could show empty boxes offline.

## Considered Options

- **Keep a copy for every visitor.** It would open faster the second time, but each player would be one release behind on their first visit after an update, and any mistake here would reach everyone.
- **Ask the site first and fall back to the copy.** It is always current online, but a deploy in the middle of loading mixes two releases, and a weak connection makes every start slow.
- **Keep all languages.** This is simpler, but adds 17 MB to the 21 MB of a copy for texts most players never read, and they would still need their fonts.

## Consequences

- A player's first start after a release still shows the old one. Tables between different releases already have to work, because Android and desktop players update late too.
- The home-screen game on an iPhone has its own saved games, name and Player ID, apart from Safari's.
- iPhones open invite links in Safari, not in the installed game. A room code can be typed on the **Join** screen instead.
