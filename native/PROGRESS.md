# DCT Cinema for Android

Work on `native/android-compose`. Open `native/` as the Android Studio project. Production was left at its existing site and wrapper. The new app is a standalone development build for Android 6.0 or later. Its package `com.dctcinema.dev` is distinct from both `com.dctcinema` and `com.dctcinema.app`. Release variants are disabled.

## Verification on 13 December 2026

[Run 49105965987](https://github.com/passshare7-art/Cinema/actions/runs/49105965987) built commit `67f30e0`. All 24 JVM and Robolectric tests passed. They included a Compose save through the UI, navigation, Room imports, backups, stale writes, repeat visits, mock Supabase requests, offline title matching, ticket text parsing and synthetic vault checks. Node also verified that the original Web Crypto library could decrypt the Kotlin output with both password and recovery wrapping.

The [debug archive](https://github.com/passshare7-art/Cinema/actions/runs/49105965987/artifacts/16672837307) was downloaded and checked against GitHub's artifact digest. The APK SHA-256 is `25456dd35306683a367fbf061cfaef0f20b0292667b46c1e02c1d271cd38ab79`. Android build tools verified the separate package, 16 KiB ZIP alignment and v1 and v2 signatures. The v1 verifier warns about unprotected META-INF metadata. The v2 whole-APK signature verified. These checks do not establish physical device compatibility. No device, live backend, real account, old installation or personal gift card was used.

## Try the isolated app

Use synthetic data only. Keep the existing app installed. The Actions artifact contains a debug APK and its SHA-256 checksum. Each clean runner can generate a different debug certificate. Treat all test installations as disposable and keep a verified backup before any later change. Do not remove the existing production app.

- Enter a screening with **Add** or tap **Explore with 3 sample films** in the empty diary. Posters can load from TMDB's public image CDN. The default guest app has no Supabase connection or credentials.
- Tap the DCT Cinema heading to open the hub. Settings contains the backup and recovery screen. Guest visits, memories and settings stay on the device.
- Cloud search, release data, sign-in and sync require a separate test deployment. The optional Gradle user properties `dctTestProject` and `dctTestPublishableKey` accept a project reference and a publishable key. The known production project reference is blocked. The two Pages sites share a production backend and cannot serve as test environments.

## Build and verify

Use JDK 17, Android SDK 35, Build Tools 35.0.0 and Node 20 or newer. The wrapper pins Gradle 8.9. The Android plugin is 8.7.3 with Kotlin 2.0.21. From this directory run

```sh
node tools/check-recovery.mjs
node tools/check-vault.mjs
./gradlew --rerun-tasks testDebugUnitTest assembleDebug
node tools/check-vault.mjs --android
```

The workflow in `.github/workflows/native-debug.yml` runs on this branch. It verifies the package and APK signature before sharing the debug build for 14 days. Debug output is `app/build/outputs/apk/debug/app-debug.apk`. Test reports are separate artifacts. Never add a production signing key.

## Source and constraints

- Compose provides the intro, animated floating dock, serif headings, poster cards and grid, monthly and annual summaries, search, screening forms, reviews, Masterpiece, Insights, spending, local scrapbook, profile and backup. Large libraries and accessibility still need device testing.
- Room version 1 stores visits by owner and ID. Each visit keeps its full JSON and local revision. Money is computed in paise. A similar booking prompts for repeat confirmation on entry. Distinct imported IDs are retained to preserve repeat visits. Hidden IDs survive imports. Conflicting imports roll back.
- WorkManager queues network-constrained jobs per signed-in test user. Pulls page through deletions and movies. Inserts reject collisions, patches compare updated_at and the existing deletion RPC handles removal. Divergent edits are retained for review. Acknowledgements cannot erase a newer local draft. A complete resolution UI, concurrent device tests and failure recovery are pending. The legacy backend contracts still need staging verification.
- Password sign-in, signup, recovery email, resend, local logout and token refresh use Supabase HTTP contracts. The refresh token is wrapped with Android Keystore. Complete link callbacks, password reset completion, account lifecycle and device token tests before enabling accounts.
- Native image and PDF selection passes up to 20 MiB to bundled ML Kit Latin recognition. PDFs render the first two pages. Suggestions require review. Title matching uses visible diary rows offline and TMDB search on a configured test account. Verify real OCR accuracy, rotation, calendar paging, alert permissions, scheduling, account switching and alert navigation on devices.
- Gift card operations remain locked. Synthetic Web Crypto and Kotlin tests use the existing version 1 format, password and recovery wrapping, owner and card binding and tamper checks. Device crypto providers, biometric unlock, vault notice, upgrades and management remain unverified.
- Other remaining parity work includes profile artwork, personal metadata settings, full scrapbook link synchronization, help and legal flows, and a feature-by-feature comparison against the existing wrappers. No production cutover is authorized.

## Migration release gate

1. The browser fixture runs the original recovery script in an isolated JS context with fake storage. The Android test reads that exact export, including repeat visits, deleted IDs, a profile image, linked and unlinked stories, a photo and caption, appearance and both spending periods. Separate tests cover compact legacy memories, duplicate replay, conflict rollback and encrypted native archives.
2. The file importer selects the current owner and ignores unrelated keys. Only the legacy owner hash is eligible for unscoped v2 records. A plain diary export contains visits only. It cannot replace a full recovery file. The current transfer limit is 16 MiB and a visit must fit within 700,000 bytes. Oversized or unsupported data must be retained at source. Review may cache private photo files before the transaction. Cancellation and failure cleanup still need testing.
3. The dev package cannot access the original WebView sandbox. Chrome storage is a separate source. Before any upgrade, use a disposable offline copy of the old wrapper with a test-only package and synthetic data. Rehearse a same-package, same-test-signature export from within that sandbox. Scope export to allowlisted keys and the correct origin and account. Never capture tokens or gift secrets. Verify source and destination counts, IDs, checksums, captions, covers, budgets, hidden IDs and unrelated accounts after restart and after repeated imports.
4. Test interrupted and corrupt transfers, rollback, account relinking, revoked access, multiple devices and data larger than the current limits. Retain original storage and an independent encrypted backup. No production wrapper, credential, website, record or release may be changed as part of this rehearsal.
