# Development guide

How to set up, build, test and release the project. For how the code is organized, see [Architecture](architecture.md).

## What you need

| To work on | Install |
| :--- | :--- |
| Game rules (`core`) and the browser version (`web`) | JDK 21 |
| The Android app (`app`) | JDK 21, and the Android SDK with platform 36. Android Studio includes both. |
| The Windows, Mac and Linux apps (`desktop`) | JDK 21, and Node.js 22.12 or newer |
| The relay (`signaling-server`) | Go 1.24 or newer |

Use the included `./gradlew` (`gradlew.bat` on Windows), which downloads the right version of Gradle. The first build also downloads Kotlin, Node.js and WebAssembly tools, so it needs internet and takes several minutes.

Gradle configures every module, but you don't need the Android SDK to build `:core` or `:web`. For Android, set `ANDROID_HOME`, or let Android Studio write the SDK's path to `local.properties`.

## Common tasks

| Task | Command |
| :--- | :--- |
| Run the browser version, with a local server | `./gradlew :web:wasmJsBrowserDevelopmentRun` |
| Build the website into `web/build/dist/wasmJs/productionExecutable` | `./gradlew :web:wasmJsBrowserDistribution` |
| Build the Android app into `app/build/outputs/apk/debug` | `./gradlew :app:assembleDebug` |
| Build the shrunken release version, unsigned without a keystore | `./gradlew :app:assembleRelease` |
| Install it on a connected device | `./gradlew :app:installDebug` |
| Test the engine on the JVM | `./gradlew :core:jvmTest` |
| Run one test class | `./gradlew :core:jvmTest --tests 'com.cardgames.core.GoFishTest'` |
| Test the engine on the JVM and WebAssembly | `./gradlew :core:allTests` |
| Test the Android app, with no device needed | `./gradlew :app:testDebugUnitTest` |
| Play the built website in Chromium and WebKit, Safari's engine (needs Node.js and Go) | `cd web/e2e && npm ci && npx playwright install chromium webkit && npm test`, after building the website |
| Build or run the desktop apps | See the [desktop guide](../desktop/README.md) |
| Test the relay | `cd signaling-server && go test -race -v ./...` |
| Report `core` and `app` test coverage into `build/reports/kover/html` | `./gradlew koverHtmlReport` |
| Show the relay's test coverage | `cd signaling-server && go test -coverprofile=coverage.out ./... && go tool cover -html=coverage.out` |

### Try a table with two players locally

1. Start the browser version and note its address, such as `http://localhost:8080`.
2. In another terminal, start the relay with that address allowed:

   ```bash
   cd signaling-server
   PORT=8090 ALLOWED_ORIGINS=http://localhost:8080 go run .
   ```

3. Open the game in a normal window and in a private one, so that each gets its own Player identity.
4. In both, go to **Settings → Connection**, set the relay address to `ws://localhost:8090/ws`, and save.
5. Host a game with a **Relay room code** Seat in one window, and join it from the other.

## Which tests to run

| You changed | Run |
| :--- | :--- |
| Rules, catalog or messages in `core/` | `:core:allTests`. Code that passes on the JVM can still fail on WebAssembly. |
| A shared screen | `:app:testDebugUnitTest` and `:web:wasmJsBrowserDistribution`, because both apps compile it |
| The browser version | `:web:wasmJsBrowserDistribution`, then `npm test` in `web/e2e` |
| Android connections or storage | `:app:testDebugUnitTest` |
| Text or translations | `:core:jvmTest` and `:app:testDebugUnitTest`, which compare all 14 languages |
| The relay | `go test -race ./...` |

Most engine tests are in `core/src/jvmTest`. Put a test in `core/src/commonTest` when it should also run on WebAssembly. Use JUnit's asserts in `jvmTest`, because `scripts/run-core-tests-offline.sh` has no `kotlin.test`.

The browser tests start a relay of their own on port 8090, so the two-player ones never open rooms on the public relay. To run them in one engine, add `-- --project=chromium` or `-- --project=webkit`. WebKit here is Safari's engine built for your computer: it finds what the engine gets wrong, but not what depends on iOS, touch or a phone's screen, so check those on an iPhone.

CI shows coverage totals on each run's summary page and attaches the full `core` and `app` report.

## Things to know before you change code

- **Rules code must be deterministic.** Pausing, resuming and replays all depend on it. See [`TableMatchController`](architecture.md#tablematchcontroller).
- **`core` has no dependencies.** Anything the JVM and WebAssembly do differently goes in its `platform` package.
- **Guests must never receive hidden cards.** Send table state through `SeatViews`, which leaves out everything a Seat shouldn't see.
- **Never delete `web/src/wasmJsMain/resources/sw.js`.** Games on a home screen get every update through it. See [ADR 5](adr/0005-a-home-screen-game-keeps-its-own-copy.md).
- **Inside something tappable, describe pictures with `spokenAsText`.** In a browser, a `contentDescription` there replaces all the text that screen readers would say.
- **Mark one of a few options with `spokenAsOption`, and what a tap turns on or off, like a filter or a card, with `spokenAsToggle`.** Put a menu's choice in its `contentDescription`. Browsers leave out `selected` and `stateDescription`.
- **Don't reuse message field numbers.** `mcg_wire.proto` lists the rules for changing messages.
- **Use the glossary's words.** The [glossary](../GLOSSARY.md) defines terms such as Seat, Deal and Match, and names the ones to avoid.
- **Avoid trademarked game names.** Give such games an original name.
- **Keep the three copies of the privacy policy in step:** `docs/PRIVACY_POLICY.md`, `docs/pages/privacy-policy.html` and `app/src/main/assets/licenses/PRIVACY_POLICY.txt`. Only the contact address differs: each copy has [its own](PLAY_CONSOLE_CHECKLIST.md#1-pre-upload-blockers-complete-first).

## Game guides

The pages in [`docs/games/`](games/README.md) are generated from the text the app shows. To correct or extend one, change the text in the code:

| Text | Where |
| :--- | :--- |
| Setup, examples, tips and common mistakes | `core/.../tutorial/TutorialBlueprints*.kt` |
| Summary, goal, turn and scoring | `core/.../families/*Family.kt` |
| History, fun facts and sources | `core/.../catalog/GameHistory*.kt` |
| House rules | `core/.../games/*.kt`, or the family file for the few games on older engines |

Then rewrite the guides and the English catalog bundle (`catalog/i18n/en.json`):

```bash
./gradlew :core:jvmTest --tests '*GameGuideDocsTest' -PupdateGameGuides
```

Without the last option the same test only checks, so CI fails when the guides are out of date. The setup texts in the other 13 languages are translated by hand in the same folder. Examples, tips and common mistakes are in `catalog/i18n/lessons/`, one file per language, and the sentences that every lesson shares are the `lesson.` texts of `catalog/i18n/gameplay/`. When you change a lesson's English text, change it in all 13 as well: `LessonLocalizationTest` notices a missing text or a different card, but not a changed rule.

## Continuous integration

| Workflow | On a pull request to `main` | After merging to `main` |
| :--- | :--- | :--- |
| [`android.yml`](../.github/workflows/android.yml) | Tests `core` and `app`, checks that the release version builds, and builds a debug APK you can download from the run | The same |
| [`pages.yml`](../.github/workflows/pages.yml) | Builds the website, checks that its files are there, and plays games on it in a browser | Also publishes it to GitHub Pages |
| [`desktop.yml`](../.github/workflows/desktop.yml) | Builds and opens the desktop apps, if `desktop/` changed | Nothing. Releases are started by hand or by a `v` tag. |
| [`signaling-server.yml`](../.github/workflows/signaling-server.yml) | Tests and builds the relay, if it changed | Also publishes a Docker image. GitHub currently refuses the upload, so this step fails. |

## Releasing the Android app

Pushing a tag that starts with `v` builds a signed APK and an app bundle, which you can download from the workflow run. The workflow stops if any of these repository secrets is missing:

- `RELEASE_KEYSTORE_BASE64`, the keystore file encoded as Base64
- `RELEASE_KEYSTORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

The same tag also publishes the desktop apps as a GitHub release. To release only those, follow the [desktop guide](../desktop/README.md#publish-a-version).

Before you tag, raise `versionCode` and `versionName` in [`app/build.gradle.kts`](../app/build.gradle.kts).

To sign a release on your own computer, create `keystore.properties` in the project's root folder. Git ignores it.

```properties
storeFile=/path/to/upload.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

Then run `./gradlew :app:bundleRelease`. Without signing details, the release build is unsigned. The [Play Console checklist](PLAY_CONSOLE_CHECKLIST.md) covers the rest of publishing.

## Troubleshooting

| Problem | What to do |
| :--- | :--- |
| `SDK location not found` | Set `ANDROID_HOME`, or add `sdk.dir=/path/to/sdk` to `local.properties`. |
| `Could not find …jar` from Maven Central, for a file that exists | Run the build again. If it keeps happening, use a Maven Central mirror in a personal Gradle init script, and don't commit it. |
| Out of memory during a build | Raise `-Xmx3g` in your own `~/.gradle/gradle.properties` with `org.gradle.jvmargs=-Xmx4g`. |
| The browser says it can't run WebAssembly with garbage collection | Update it. Safari needs 18.2 or newer. |
| The relay refuses a local browser | Make `ALLOWED_ORIGINS` match the page's address exactly, including the port. |
| A `kotlin-js-store/` folder appears after a web build | Gradle created it. Leave it out of your commit. |
