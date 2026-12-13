# DCT Cinema Android development

- Work on `native/android-compose` in `native/`. Read `native/PROGRESS.md` before starting. Preserve edits made by others.
- Keep the hosted site, both legacy wrappers, Supabase production project, credentials, workflows for legacy releases and existing APKs unchanged. No publishing, production writes or merges to main. Obtain separate approval for those actions.
- Use Kotlin and Compose with no WebView. Build only the side-by-side `com.dctcinema.dev` debug app. Use synthetic fixtures and a local test service. Never use real accounts or vault secrets in testing.
- Keep owner UUIDs, screening IDs, unknown movie JSON fields, financial semantics and deletion markers intact. Preserve conflicting versions. Never wipe a Room database as an upgrade strategy.
- Treat localStorage migration as a release blocker. Verify photos, covers, avatars, goals, unlinked memories, duplicate visits, ownership, deleted rows and restore integrity before replacing an existing installation.
- Keep the v1 gift vault wire format compatible with gift-vault-crypto.js. Never log credentials, journal contents, session tokens, card data, encryption keys or recovery codes.
- From native/ use JDK 17 and Gradle 8.9 with Android SDK 35. Run testDebugUnitTest and assembleDebug. Record tests, exact limitations and next steps in PROGRESS.md. Do not describe untested UI or recovery behavior as verified.
