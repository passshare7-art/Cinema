# Native Android beta release gate

Native code uses the same DCT Cinema account and existing Supabase tables. Package remains com.dctcinema.nativebeta and the workflow generates debug artifacts, not public production releases.

## Required before public distribution
- Verify all unit tests and compile on the current commit.
- Install latest APK on Android 8+ and Android 13+ / current Android, test startup and edge-to-edge layout.
- Test two independently registered accounts: signup/verification, password recovery, remembered login, local sign-out, access isolation, edit/create/delete, tombstone persistence after relogin and web/native consistency.
- Verify actual gift vault passwords, recovery and biometric enrollment changes using test gift cards only; verify ciphertext round-trip with existing website and no sensitive data in logs/screenshots.
- Verify scanner on real ticket screenshots and PDFs and calendar live feed, notification permission, timing and rescheduling.
- Compare every screen and animation against production UI. Complete missing parity: exact Liquid Glass header and motion, exact profile-picture parity and account deletion workflow verification; verify native backup import against synthetic deleted and duplicate rows, and any other current functionality absent in native beta. Verify newly added legacy migration, custom poster selection, review support, and redemption links.
- Check policies, auth restrictions, privacy/terms, support and account removal flow. Perform dependency/security review.
- Choose stable production app ID, configure protected release signing, versioning, reproducible release build, APK signature and hash checks, and test upgrade path.
- Publish only the tested signed release, update official download landing page with version and checksum.

No production APK is published by native-beta.yml. Unit tests and compilation are necessary but not sufficient to declare feature parity or release readiness.

## Verification log — 13 December 2026
- Commit f78effa: debug build passed (49129198516); emulator setup failed before app execution (49129198577), because setup-android@v3 requested the obsolete SDK package `tools`. Removed that action and use the runner's existing command-line SDK directly. Retry pending; runtime not verified.
- Production signing credentials and physical-device/account acceptance tests remain unverified. No public release.

- Backup import source commit 36ff145: debug build and unit tests passed (49131210506); end-to-end import still unverified.
- Navigation commit f017d3c: build/runtime tests started, not yet verified. Layout is a native glass-inspired approximation, not verified identical refraction.
- Security hardening: secure vault editor dialog, verify newly encrypted card data before write, retain unknown encrypted fields, mask short codes, disable keyboard suggestions. CI will compile release variant and verify debug APK signature/checksum. These checks are not a production signing certificate or runtime security test.

- Latest successful CI d52c434 (49132052615): debug and unsigned release variants compiled, unit tests passed, debug APK signing and SHA-256 verified. Runtime test still pending.
- A production-candidate build option uses the original application ID com.dctcinema, version code 11 and version name 2.0, with minSdk 26 (old wrapper supported API 23–25 too). Default beta remains separately installable. Signing check uses the existing protected repository key to sign locally, verifies the certificate against the old v10 public APK, checks package/version/alignment, and uploads only the verification report, not the candidate APK. Compatibility is conditional on the check succeeding; actual upgrade, local-data behavior, accounts and physical-device acceptance remain mandatory. No release or download-page change.

- Native UI instrumentation now includes synthetic monthly/year page switching, diary search across months, Masterpiece selection, and Android-platform AES-GCM/PBKDF2 checks. No live account data is used. Emulator boot wait is bounded and diagnostics collected; tests still require a completed CI run.

- Production signing verified at 1d9c066 (49134168722): candidate matches the existing v10 signer certificate, application ID, version 2.0 (11), alignment, and SHA-256. No APK published. Added a clean API35 install-over-v10 smoke test using a signed candidate; actual upgrade test result pending. Does not establish existing user-data migration or account/device acceptance.

- Upgrade safety: source inspection confirmed the older APK uses WebView-origin storage, while native sessions, avatars, and reminders use different stores. Do not claim seamless transfer of device-only data. Production sign-in explains using the existing account and vault credentials, possible biometric re-enrollment, and limits for unsynced local content. Export now fetches synced diary from the server instead of a potentially stale screen state. Verify this flow and old reminder behavior on a synthetic upgrade before release; no migration of real data was attempted.

- Calendar now has account-specific, month-scoped release cache (24-hour freshness, up to seven-day explicitly labelled fallback), real bell icons, and account-checked reminder navigation. Cache data never triggers alert rescheduling without a successful live refresh. Debug CI now also compiles instrumentation test APK. Runtime verification remains pending.

- Emulator run 49133449322 failed before app execution. Downloaded diagnostic artifact 16685410039: emulator explicitly reported unknown AVD dct_ci and missing dct_ci.ini under HOME. Both emulator workflows now pin ANDROID_AVD_HOME/ANDROID_USER_HOME, verify config and registration, check acceleration, and fail fast on an early emulator exit. Retry required.

- CI 49135201415 passed debug/release compilation, unit tests, instrumentation APK compilation, and debug signature checks. Emulator 49135201444 reached a booted API35 device; AVD registration fix worked. Gradle then failed before instrumentation because Maven Central returned HTTP 429. Prepare APKs before emulator boot, use cache first, retry dependency resolution with bounded backoff, and run connected tests offline. Runtime result still pending.

- Signed upgrade run 49135201367: successful old v10 install and in-place signed v11 install, package version changed to 11 and UID comparison passed. Activity manager launch returned Status: ok. Subsequent process/foreground assertion failed before crash diagnostics were collected. Artifact 16684838412 confirms Android abbreviates activity component to com.dctcinema/.nativebeta.MainActivity; previous foreground regex did not accept abbreviation. Corrected matching and capture process/activity/crash/logcat diagnostics before assertions. App runtime and data-preservation verification remain pending; no publication.

- Runtime attempt 49135735521: prebuilding instrumentation APK succeeded and API35 booted, but Gradle connectedDebugAndroidTest failed resolving a separate UTP host artifact in offline mode. Changed runtime CI to install both already compiled APKs directly and execute AndroidJUnitRunner with adb am instrument. Require normal completion, no reported failures and at least six executed passing tests. Preserve raw output. Actual test result pending.

- Signed upgrade verification 49135870248 passed: installation over v10 without uninstall, unchanged UID, v11 version, resumed activity, process survival and no recorded app crash. Signed-in real data and device-only migration remain unverified. Runtime test 49136296070 was in progress when reviewed. Matched native header filmstrip emblem, gradient lettering, Masterpiece crown and Insights glyph to website index.html header/navigation source, retaining five native tabs as requested. Visual parity and compile checks remain required. PUBLIC RELEASE HOLD: 14–20 December 2026 target only; no publication or public APK link without explicit user launch approval and all gates passing.

- Android instrumentation run 49136296070 executed all six tests, four passed, two failed. Auth navigation did not locate the Forgot password button after returning from signup on the small test screen; diary search found both horizontal pager and vertical list for a scroll selector. Updated auth interaction to scroll into view and wait for screen transitions; select only vertical search list. Functional assertions retained, retry required; do not claim auth/search passed before successful rerun.

- Exact commit 9ca2922 passed build/unit tests (49137044772) and all six real Android API35 instrumentation tests (49137044768): startup/auth navigation, platform AES-GCM owner/card authentication, Android PBKDF2, Masterpiece selection, independent monthly/year navigation and cross-month search. Signed clean upgrade separately verified 49135870248. Account-backed workflows, real ticket scanner and physical-device acceptance remain unverified. Added a null-safe optimistic timestamp predicate for legacy gift-card migration, edit and delete, preserving row-owner/ID filters and exact timestamps for existing records; two JVM tests cover SQL NULL and encoded timestamp. No production rows modified. Rebuild and test required. Public release hold remains until explicit user approval.

- Added monthly/yearly spending CSV export in Settings > Data, matching live website's seven columns, UTF-8 BOM, CRLF, original = paid + savings, and excluding release-only entries. Uses freshly loaded synced records, native document picker and formula-neutralized text fields. Three unit tests cover period filters, precision, quoting and formula safety. Build/device verification pending. No production data writes or public release.

- Spending CSV and gift card compatibility build/unit tests passed at fd8825b (49138001028) and 8a64539 (49137815299), respectively. Repeated separate emulator build 49137815233 failed dependency resolution before execution despite the successful sibling build. Integrated runtime smoke job into native-beta.yml: consumes app and test APKs from the same successful build, verifies SHA256 manifest, executes all instrumentation directly. Legacy standalone diagnostic workflow is manual-only to avoid redundant dependency resolution. Combined runtime verification pending. No public distribution.

- Combined build/runtime CI 49138400046 passed at c6a0b14: debug/release compilation, unit tests, exact APK transfer with verified hashes and all six API35 Android instrumentation tests. Prior spending/gift-card commit fd8825b also passed runtime CI 49138001118. Expanded protected production signing verification trigger to all app sources and build settings so any code change revalidates the actual production package. Recheck current signed upgrade, without publishing APK or modifying real user data. Public release requires explicit approval; device/account acceptance and visual parity are still open.
