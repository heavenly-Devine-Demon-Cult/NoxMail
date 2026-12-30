# NoxMail

NoxMail is a native Android client for temporary email addresses powered by the
[NoxFake API](https://noxfake.com/). It is built with Kotlin and Jetpack Compose, follows a
light, warm-neutral theme, and keeps the API key encrypted on the device.

> NoxMail is an independent, unofficial client. It is not affiliated with NoxFake. You need your
> own NoxFake API key, and the app requires an internet connection to use the service.

## Features

- **Onboarding** – first-launch screen that explains what the app needs and asks for a NoxFake API
  key. The key is checked with `action=stats` before it is stored; an invalid key is never saved.
- **Inbox** – shows the active address with a live expiry countdown, copy button, manual refresh,
  extend and create-new actions. Pull-to-refresh is not required: a refresh button and an optional
  auto-refresh timer are provided. Clear loading, empty, expired, rate-limited and error states.
- **Addresses** – workspace of active addresses: generate new addresses, switch the active
  address, check status, extend, delete on NoxFake, or remove from the workspace (keeps history).
- **History** – every address ever stored on this device, including addresses removed from the
  workspace. Restore one to Addresses, forget a single record locally, or clear local history.
- **Reader** – opens from Inbox (not a bottom navigation tab). Shows sender, mailbox address,
  subject, timestamp and the message body, with a plain-text fallback. HTML is sanitized and rendered
  in a hardened WebView: JavaScript, DOM storage, file/content access and mixed content are disabled,
  navigation is restricted to http/https links with confirmation, and remote images are blocked
  until you explicitly allow them for that message.
- **Settings** – change or remove the API key, auto-refresh interval (off, 1, 5, 15, 30 or 60 min),
  refresh when Inbox opens, manual refresh, clear local history, API usage information
  (`X-RateLimit-Limit/Remaining/Reset`), links to NoxFake and its API-key page, and About.

### Bottom navigation

Exactly four destinations: **Inbox**, **Addresses**, **History** and **Settings**. Onboarding and
the reader are not tabs; the bottom bar is hidden there.

## API usage and rate limits

NoxFake allows **60 requests per hour per API key**, shared across every address. NoxMail treats
that budget carefully:

- Every request is counted locally before it is sent; a request that would exceed a known
  exhausted budget is not sent at all.
- `X-RateLimit-Limit`, `X-RateLimit-Remaining` and `X-RateLimit-Reset` (Unix seconds) are
  reconciled into the shared budget after every response.
- A `429` response blocks further requests until the reset time in the body (`reset_at`) or
  headers, falling back to a short 60-second cooldown. The app never retries a rate-limited request
  automatically and never polls indefinitely.
- Only one refresh per address runs at a time; overlapping taps are ignored.
- Auto-refresh is **off by default**; Settings offers Off, 1, 5, 15, 30 and 60 minutes.
- Changing or removing the API key resets the local budget and clears data that belonged to the
  previous key.

Network behaviour:

- Requests are `POST https://noxfake.com/api/index.php` with
  `Content-Type: application/x-www-form-urlencoded`, the `action` form field and an `X-API-Key`
  header.
- HTTPS only. Cleartext traffic is disabled in the manifest and network security config.
- API keys and request contents are never logged. There is no logging interceptor.

## Security and privacy

- The API key is encrypted with an Android Keystore AES-GCM key and stored as ciphertext in
  private `SharedPreferences` (`SecurePreferences`). If the ciphertext cannot be decrypted (for
  example after a backup restore to another device), it is discarded safely.
- Local address history is kept in a Room database in app-private storage. Clearing local history
  or removing the key deletes it from the device. Nothing is uploaded anywhere except the NoxFake
  API calls you trigger.
- Email HTML is sanitized by an allow-list sanitizer (`HtmlSanitizer`), wrapped in a document with
  a restrictive Content-Security-Policy (`EmailHtmlDocument`), and rendered with
  `blockNetworkLoads = true` until you tap **Load remote images**.
- External links are opened only after a confirmation dialog, only for `http`/`https`, via the
  system browser (no Custom Tabs JavaScript bridge, no in-app browser).
- Android backup and device transfer are disabled entirely (`android:allowBackup="false"` plus
  `data_extraction_rules.xml`), so the API key, addresses and preferences never leave the device
  through backup.

## Project structure

```
app/src/main/java/com/noxmail/
├── MainActivity.kt
├── NoxMailApp.kt                 # Application + manual DI container
├── navigation/
│   ├── AppNavigation.kt          # NoxMailRoot, routes, bottom bar
│   └── Routes.kt                 # URL-safe argument encoding
├── data/
│   ├── api/                      # NoxApiService, NoxApi, NoxApiClient, NoxApiFactory, ApiModels, RateLimitManager
│   ├── database/                 # NoxDatabase, AddressDao, AddressEntity
│   ├── preferences/              # SecurePreferences (Keystore), UserPreferences
│   └── repository/               # EmailRepository
├── domain/
│   ├── html/                     # HtmlSanitizer, HtmlTextExtractor, EmailHtmlDocument
│   ├── model/                    # ApiResult/ApiError, TempAddress, EmailMessage, RateLimitState
│   └── util/                     # TimeFormat, SenderInfo
└── presentation/
    ├── theme/                    # Palette, typography, NoxMailTheme
    ├── components/               # Icons, buttons, cards, states, dialogs, headers, error text
    ├── onboarding/
    ├── inbox/
    ├── reader/
    ├── history/
    ├── settings/
    └── addresses/
```

Architecture: unidirectional state flow with one ViewModel per screen. `EmailRepository` is the
single source of truth for addresses, inbox snapshots, the API key and rate-limit state. It
coordinates Room (`AddressDao`), `SecurePreferences`, `UserPreferences`, `RateLimitManager` and
the `NoxApi` interface, whose production implementation is Retrofit + OkHttp (`NoxApiClient`).
Dependencies are wired manually in `NoxMailApp.AppContainer`; there is no DI framework.

## Getting started

### Requirements

- Android Studio with JDK 17 (or newer) and Android SDK Platform 36, Build-Tools 36.0.0,
  Platform-Tools.
- Android 8.0 (API 26) or newer device/emulator.

### Build and run

```bash
./gradlew :app:assembleDebug
# install on a connected device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Get an API key

1. Create an account / sign in at <https://noxfake.com/login.php>.
2. Generate an API key on NoxFake.
3. Open NoxMail, paste the key on the onboarding screen (or later in **Settings → API key**).

The key is validated with `action=stats` before being stored. The app does not ship with a key, and
there is no way to use it without one.

### Tests, lint and CI

```bash
./gradlew :app:testDebugUnitTest   # JVM unit tests
./gradlew :app:lintDebug           # Android Lint
./gradlew :app:assembleDebug       # Debug APK
```

Unit tests live under `app/src/test/java/com/noxmail/` and cover:

- API request construction (method, path, form fields, `X-API-Key`), envelope parsing, error
  mapping (HTTP 401/403/429/5xx, `ok:false` messages), malformed responses and rate-limit headers
  against MockWebServer.
- `RateLimitManager` budget accounting, header reconciliation, 429 back-off, reset and persistence.
- `SecurePreferences` encryption contract, corrupted-ciphertext handling and key replacement.
- `EmailRepository` lifecycle: key validation and clearing, address generation/selection/removal,
  history clearing, remote delete, extend, status, inbox caching, read receipts and offline guards.
- HTML sanitizer, text extractor and CSP document builder, time/sender formatting and error
  messages.
- ViewModels for every screen (state transitions, single-flight requests, error handling, dialogs,
  auto-refresh gating, reader remote-image opt-in).
- Navigation route encoding/decoding and bottom-bar visibility.

GitHub Actions runs two workflows:

- `.github/workflows/android.yml` runs on every push and pull request: unit tests, lint and debug
  APK build. It uploads the APK as a workflow artifact and never creates releases.
- `.github/workflows/release.yml` runs only when a `v*` tag is pushed (or when started manually
  with the name of an existing `v*` tag): it runs the unit tests, lint and debug APK build on the
  tagged commit, then publishes a GitHub release (marked latest) with `NoxMail-<tag>-debug.apk`
  and its `.sha256` checksum attached. The APK is debug-signed; the release notes say so.

To publish a release:

```bash
git tag -a v1.0.0 -m "NoxMail v1.0.0"
git push origin v1.0.0
```

The workflow builds, tests and attaches the APK to the release automatically; no manual APK
download or upload is needed. Re-running the workflow for an existing tag updates the release
notes and replaces the attached assets.

## Credits and licenses

- **Instrument Serif** — © The Instrument Serif Project Authors, SIL Open Font License 1.1
  (`licenses/OFL-InstrumentSerif.txt`).
- **Manrope** — © The Manrope Project Authors, SIL Open Font License 1.1
  (`licenses/OFL-Manrope.txt`).
- Material Icons used for the in-app icon set — Apache License 2.0.
- NoxFake API — <https://noxfake.com/> (NoxMail is not affiliated with or endorsed by NoxFake).

## Disclaimer

Temporary email addresses can receive messages from anyone and are not private. Do not use them
for sensitive accounts or confidential information. NoxMail is provided as-is without warranty; the
availability of addresses depends entirely on the NoxFake service.
