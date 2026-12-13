# DCT Cinema Native Beta
Separate Android package: com.dctcinema.nativebeta. This does not replace the production WebView app.
Jetpack Compose native screens, no WebView. Auth uses the existing project's publishable API key and the signed-in user's JWT. The initial diary is read-only and excludes deletion markers. Sessions are in memory only and no password is stored. No changes to the production database or schema.
Not yet release-ready: device and account-isolation tests, secure session persistence, native ticket scanner and manual editing, calendar, encrypted vault interoperability and biometrics, signing/release and upgrade testing. Never share this as a finished production app. No gift-card data is accessed by this beta.
Build with JDK 17 and Gradle 8.9: gradle -p native-android assembleDebug.
