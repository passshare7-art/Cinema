# Native Android progress

Development is isolated in this directory. Open it as a standalone project. The package is `com.dctcinema.dev`. Release variants are disabled and no production signing key is needed. The default build is a local guest diary. Tap **Explore with 3 sample films** for optional synthetic visits. TMDB art loads from its public image CDN.

## Run

Use JDK 17, Android SDK 35, Build Tools 35.0.0 and Node 20 or newer. From this directory run

```sh
node tools/check-vault.mjs
./gradlew testDebugUnitTest assembleDebug
node tools/check-vault.mjs --android
```

The development workflow uploads the test reports and debug APK as Actions artifacts on this branch. No release is published. The APK output is `app/build/outputs/apk/debug/app-debug.apk`.

The optional Gradle user properties `dctTestProject` and `dctTestPublishableKey` are only for a dedicated, disposable Supabase test deployment with a copy of the schema and test mail settings. Production project IDs and secret keys are rejected. The two Pages origins share a production database. Never point a test at either origin. Use mock HTTP or local fixtures by default.

## Implementation

The Compose UI, Room schema, WorkManager merge engine, authenticated test API, ML Kit input pipeline, scrapbook and recovery preview are in source. Run the verification steps before claiming support on a device. This branch is not an upgrade for either existing APK.

## Pending release gates

- Test the v2 and v3 recovery process on a disposable installation of the original wrapper. Android app sandboxes are separate. The file importer cannot extract WebView data directly. Chrome recovery files cover that browser's origin only. Keep original storage. No uninstalls.
- Existing JSON export covers screenings only. Validate full encrypted backups and large files, ownership, unknown fields, local-only and relinked memories, spending goals and deletes. The test importer has a 16 MiB bound.
- Complete vault UI, notice, legacy upgrades, biometric storage and Android-provider tests before enabling real card access. Only synthetic vault fixtures may be used.
- Test auth callbacks, account isolation, schema compatibility, sync under failure, duplicate conflicts and deletion races on an isolated backend. No live accounts.
- Verify notification navigation, camera and OCR quality, accessibility, scrolling, performance and screenshot parity on physical Android devices. Test signing continuity separately before any replacement.
