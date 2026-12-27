# Google Play Console Submission Checklist — Multiplayer Card Games

Step-by-step release checklist for submitting `Multiplayer Card Games` (`com.cardgames.app`) to Google Play.

---

## 1. Pre-Upload Blockers (Complete First!)

- [ ] **Verify Application ID availability (`com.cardgames.app`):**
  > **IMPORTANT:** Generic package names like `com.cardgames.app` are frequently already claimed on Google Play. Before your first AAB upload, create the app entry in Play Console or test uploading an internal-track AAB. If `com.cardgames.app` is taken, update `applicationId` in `app/build.gradle.kts` (for example, `io.github.senorsunday.cardgames`) **and** update the package name listed in [PRIVACY_POLICY.md](./PRIVACY_POLICY.md), [privacy-policy.html](./pages/privacy-policy.html), and `app/src/main/assets/licenses/PRIVACY_POLICY.txt`.
- [ ] **Check the contact details** in all three copies of the privacy policy:
  - The policy names **Alex Palson** as the developer. Your Play Console developer display name must match it.
  - Each place has its own contact address, so you can tell where a message came from. They all reach the `multiplayercardgames@gmail.com` inbox, because Gmail ignores the plus sign and what follows it:

    | Where people see it | Address |
    | :--- | :--- |
    | Website (`docs/pages/privacy-policy.html`) | `multiplayercardgames+website@gmail.com` |
    | Android app (`app/src/main/assets/licenses/PRIVACY_POLICY.txt`) | `multiplayercardgames+android@gmail.com` |
    | GitHub (`docs/PRIVACY_POLICY.md`) | `multiplayercardgames+github@gmail.com` |
    | Google Play listing (entered in Play Console) | `multiplayercardgames+play@gmail.com` |

  - In `mailto:` links, write the plus sign as `%2B`. Some mail apps turn a bare `+` into a space.
- [ ] **Publish Privacy Policy URL via GitHub Pages:**
  - The Pages workflow (`.github/workflows/pages.yml`, Pages source **GitHub Actions**) publishes the browser build with `docs/pages/privacy-policy.html` copied to the site root, so it is served at `https://senorsunday.github.io/Multiplayer-Card-Games/privacy-policy.html`.
  - Confirm the URL returns HTTP `200 OK` without login walls and renders cleanly on mobile.
- [ ] **Check targetSdk requirement:**
  - `app/build.gradle.kts` targets `targetSdk = 36` (Android 16), which Google Play has required of new apps and updates since August 31, 2026. Check the [current requirement](https://developer.android.com/google/play/requirements/target-sdk) first.
- [ ] **Configure release signing & Play App Signing:**
  - Generate an upload keystore (store securely outside git) and enroll in **Google Play App Signing**.
  - Provide the keystore path and passwords through an untracked `keystore.properties` file or environment variables. `app/build.gradle.kts` already reads both, and leaves the release build unsigned when they are missing. See [Releasing the Android app](./development.md#releasing-the-android-app).
  - Build the signed release AAB with `./gradlew :app:bundleRelease` (verify ProGuard/R8 rules do not strip Compose/Ed25519 classes).

---

## 2. App Content Declarations (Play Console → Policy → App content)

- [ ] **Privacy policy:** Paste your live HTTPS URL for `privacy-policy.html`.
- [ ] **App access:** Select **"All functionality is available without special access"** (no login or credentials required).
- [ ] **Ads:** Select **"No, my app does not contain ads"**.
- [ ] **Content rating (IARC questionnaire):**
  - Category: **Game**
  - **Simulated gambling:** Answer **`Yes`** — explain that traditional casino card presets (Poker, Blackjack, Baccarat, Teen Patti) use strictly virtual **Play-Chips** with zero monetary value, no IAP, and no cash-out.
  - **Real-money gambling / cash prizes:** Answer **`No`**.
  - **User interaction (online multiplayer):** Answer **`Yes`** (optional peer-to-peer rooms and custom display names; in-table callouts are **preset quick callouts only** such as *"Nice Play!"*, *"Thinking..."*, *"Good Game!"*, *"Gin!"*, or *"Scopa!"* — there is **no free-text chat**).
  - **Shares location / digital purchases:** Answer **`No`**.
  - Expect an **18+ / Teen–Mature** regional rating (e.g., PEGI 18 / IARC 12+–18+ depending on territory) because of simulated casino card games — this is expected and compliant.
- [ ] **Target audience and content:**
  - Target age group: Select **`18 and over`** (keeps the app cleanly outside Google Play's Families Policy and matches the simulated casino games).
  - Store listing appeal to children: Select **`No`**.
- [ ] **News apps:** **`No`**.
- [ ] **COVID-19 contact tracing / status:** **`No`**.
- [ ] **Data safety:** Follow [DATA_SAFETY_AND_PERMISSIONS.md](./DATA_SAFETY_AND_PERMISSIONS.md).
- [ ] **Government apps:** **`No`**.
- [ ] **Financial features:** Select **"My app doesn't provide any financial features"**.
- [ ] **Health:** Select **"My app does not have any health features"**.
- [ ] **Foreground service permissions (`FOREGROUND_SERVICE_SPECIAL_USE`):**
  - Two services use it: `LocalWebHostService` and `SharedTableService` (turn alerts). Declare both.
  - Paste the justification from [DATA_SAFETY_AND_PERMISSIONS.md](./DATA_SAFETY_AND_PERMISSIONS.md#2-foreground-service-permission-declaration-foreground_service_special_use).
  - Attach your 15–30s screen-recording demos of both services.
- [ ] **Advertising ID (`AD_ID`):** Declare **`No`** (`com.google.android.gms.permission.AD_ID` is defensively stripped via `tools:node="remove"` in `AndroidManifest.xml`; still spot-check the merged release manifest before uploading).

---

## 3. Store Listing & Release Track

- [ ] Paste App Name, Short Description, Full Description, and Release Notes from [PLAY_STORE_LISTING.md](./PLAY_STORE_LISTING.md).
- [ ] Upload App Icon (512×512), Feature Graphic (1024×500), and 2–8 Phone Screenshots.
- [ ] Set **App category:** `Games → Card` and add up to 5 tags.
- [ ] Enter Developer contact email (`multiplayercardgames+play@gmail.com`, or `multiplayercardgames@gmail.com` if Play Console refuses the plus sign) and optional GitHub website URL.
- [ ] If using a **personal Play Developer account created after November 2023**, complete the required **Closed Testing** track (12+ testers opted in for 14 continuous days) before applying for Production access.

---

## 4. In-App Compliance Verification (Before Building Release AAB)

- [ ] Open **Profile & Settings → About & Legal** and verify:
  - **Privacy Policy** button opens the full in-app policy cleanly.
  - **Licenses, Copyrights & Trademarks** dialog opens and displays Fraunces/Plus Jakarta Sans SIL OFL 1.1 text, Apache 2.0 text, Google Play Services Nearby notice, and trademark non-affiliation notices.
  - **View the source code on GitHub** opens the project's repository.
- [ ] Verify **Lobbies** tab does **not** prompt for Wi-Fi/Bluetooth/Location permissions on fresh install until the user taps **Scan** or enables Auto-Scan.
- [ ] Verify **QR Scanner** (`CAMERA`), **Audio/Ultrasonic Listen** (`RECORD_AUDIO`), **Local Wi-Fi Browser Host** and **Turn alerts** (`POST_NOTIFICATIONS`) each request permissions strictly on demand and degrade gracefully if denied.
- [ ] Run full verification suite:
  ```bash
  ./gradlew :core:allTests :app:testDebugUnitTest :app:assembleDebug --no-daemon
  ```
