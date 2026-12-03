# DCT Cinema Journal — commercialization foundation

Status: planning/audit branch. This document does not change the production website or APK.

## Product decisions

- Launch completely free: no subscriptions, advertisements, or donation flow.
- Reconsider optional voluntary donations only after the first 2–3 successful months.
- Every person gets an independent account and private journal.
- Private journal content must be end-to-end encrypted before leaving the user's device.
- No developer backdoor and no routine staff access to private journal content.
- Build and test experimental features privately; publish only approved releases.
- Keep the existing Android WebView app working. Web-only changes may ship through the hosted site; native Android changes require a signed APK update.

## Repository audit — observed on the current main branch

Repository: `passshare7-art/Cinema`

- Root `index.html` is the hosted web application (large single-file HTML/JS app).
- `app/src/main/java/com/dctcinema/MainActivity.kt` is one Android WebView application. It loads `https://passshare7-art.github.io/Cinema/`.
- A second Android project exists under `dct-android/`; it has a separate Java MainActivity and a separate debug APK workflow. Confirm which project is canonical before further Android work.
- `.github/workflows/build-apk.yml` builds from the root Android project and publishes a GitHub Release. Its release tag/name are currently hard-coded, so release automation needs versioning cleanup.
- `.github/workflows/build-dct-cinema.yml` builds the second Android project.
- The web app contains Supabase authentication and a `movies` table sync implementation, but the current account UI exposes sign-in only; no public sign-up flow was found in the inspected section.
- The web app also stores movie records in browser localStorage as a fallback and exports JSON backups.
- The public HTML currently contains a hardcoded TMDB API credential. Treat it as exposed: revoke/rotate it at the provider and remove it from client code. Do not copy the value into documentation, commits, logs, or issue reports.
- A Supabase publishable key is present in the client. A publishable key is designed for client use, but only safe when every exposed table has correct Row Level Security (RLS). Never put a Supabase secret/service-role key in the client.
- The current sync code writes `user_id` on upsert and filters records through Supabase Auth/RLS; database policies have not yet been verified. Do not assume account isolation is safe until policies and grants are inspected.
- The current app is not end-to-end encrypted. Supabase Auth, HTTPS, and RLS alone do not provide E2EE.

## Target architecture

### Environments and release workflow

1. Keep `main` as production. Do not deploy this branch to the public GitHub Pages site.
2. Use this branch for commercialization work and a separate protected preview/staging deployment.
3. Staging must use a separate Supabase project (or a strictly isolated staging schema/project), separate API credentials, test accounts, and synthetic data.
4. Protect staging with access control (for example, Vercel Preview Deployment Protection/SSO or an equivalent authenticated preview host). A public GitHub branch is not a private environment.
5. Merge to `main` only after manual approval and regression tests.
6. Web changes can update the remotely hosted WebView content without an APK rebuild. Native Kotlin, permissions, signing, package configuration, and native dependencies require a new signed APK. Use cache-safe asset versioning and a rollback path.
7. Add release versioning and signing checks; do not overwrite or reuse a release tag.

### Authentication and account lifecycle

- Add email/password sign-up, email verification, sign-in, sign-out, password reset, and account deletion.
- Consider Google sign-in after email authentication is stable.
- Keep authentication credentials separate from the journal encryption key.
- A password reset must not silently reset or regenerate the E2EE key.
- Provide a user-held recovery key or recovery phrase, with clear warnings and an exportable encrypted backup.
- Do not provide an administrator decryption/recovery bypass.

### End-to-end encryption

- Encrypt journal payloads on the client before upload; decrypt only on an authenticated user's device.
- Use a reviewed cryptographic design and maintained libraries/Web Crypto primitives. Use authenticated encryption (AES-256-GCM or a reviewed equivalent), unique nonces, versioned ciphertext envelopes, and per-user/per-device key management.
- Use Argon2id (through a maintained, reviewed implementation) for password-based key derivation where appropriate; use random salts and calibrated parameters. Do not invent a custom cryptographic protocol.
- Never store plaintext journal records, keys, passwords, recovery phrases, or decrypted payloads in logs, analytics, crash reports, or support tickets.
- Support multi-device enrollment using a user-approved encrypted key transfer/recovery flow.
- Define conflict resolution and encrypted backup/restore before rollout.
- Explain that E2EE protects journal payloads, not all metadata. Account email, login events, IP/network metadata, storage sizes, and request timing may still be visible to service providers.
- Movie searches sent directly to TMDB or another catalog provider are visible to that provider. If search privacy is required, design a proxy/cache or a local search strategy and document its limitations.

### Database and service security

- Inspect all tables, views, functions, storage buckets, grants, and RLS policies before public sign-up.
- Enable RLS on every exposed table and write ownership policies for SELECT, INSERT, UPDATE, and DELETE.
- Test that user A cannot read, update, delete, or enumerate user B's records, including via guessed IDs and direct API calls.
- Ensure views do not bypass RLS; avoid unnecessary SECURITY DEFINER functions.
- Keep service-role/secret keys and TMDB credentials only in server-side secrets/Edge Functions.
- Add server-side rate limits, abuse protection, request validation, and caching for catalog lookups.
- Minimize telemetry and retain only operational metadata needed for reliability and abuse prevention.

### Data migration and compatibility

- Preserve the current user's localStorage data and existing cloud records.
- Build a tested, explicit migration path from plaintext local records to encrypted records. Show users what is being migrated and verify counts/checksums before removing old data.
- Never silently overwrite a device's local journal with an incomplete cloud pull.
- Provide encrypted export/import and recovery tests.
- Keep the current production experience unchanged until migration and rollback are tested in staging.

## Release gates

A public multi-user launch is blocked until all are true:

- TMDB exposed credential rotated and removed from browser source.
- Supabase schema, grants, and RLS independently reviewed and tested.
- Signup, email verification, reset, deletion, and session handling tested.
- Cross-account isolation tests pass.
- E2EE design reviewed; key recovery and multi-device sync tested.
- No plaintext journal content or keys in network payloads, logs, telemetry, or support diagnostics.
- Local-to-cloud migration and restore tested against copies of real-format data.
- Staging and production are isolated and staging is access-protected.
- Android package identity, signing key continuity, backup policy, and release workflow verified.
- Privacy policy, terms, data deletion process, and third-party content licensing reviewed.

## Immediate next tasks

1. Rotate the exposed TMDB credential and remove the hardcoded client fallback.
2. Inspect the live Supabase schema and RLS policies; do not enable public registration until ownership policies pass tests.
3. Confirm the canonical Android project and release workflow.
4. Set up a protected staging host and separate staging Supabase project.
5. Implement account registration and encrypted journal storage in staging only.
