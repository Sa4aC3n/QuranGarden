# Whole-app and account-deletion privacy draft — 10 October 2026

`backend/supabase/web/privacy.html` now contains a matched Arabic/English draft for the actual Android app and its account-deletion website. Public developer/contact fields are complete with the owner-supplied **ajilika technologies** and **ajilika.tec@gmail.com**. Independent corporate verification is not a prerequisite for displaying those authorized values.

This is a completed **source draft**, not a final approved/published policy. Actual provider infrastructure/log retention, processing/hosting details, a public HTTPS host, effective date and release acceptance remain pending. This work does not create a public URL or change how the app or service handles data.

## Data flow described in the draft

| Flow | Actual data and purpose | Choice, storage and deletion scope |
| --- | --- | --- |
| Local child learning | Random identifiers; alias and age band; daily ayah quantity; progress, recall/review outcomes and dates, parent confirmation, practice state, garden unlocks, journeys/items, habits/labels/clocks and companion state. | Private app storage on the device. Ordinary Room learning database has no added database encryption. A child needs no Auth account, real name or birth date. Parent-confirmed child deletion cascades related local records. |
| Local settings | Interface/reading/audio repetition settings, selected child, download metadata and independent reminder consent/delivery metadata. Device clock/time zone organizes journeys/reminders without geographic location. | DataStore/private preferences and audio metadata files. Reading preferences and notification consent are not automatically included in the family snapshot; saved habit clock/labels are included. |
| Parent access | Derived PIN verifier and attempt/throttle metadata. Native cloud email/session/access and refresh tokens. | Separate AES-GCM vaults protected by device-bound Android Keystore keys. These vaults do not encrypt the Room learning database. PIN/session credentials are excluded from portable family snapshots. |
| Optional parent Auth | Parent email/password sent over HTTPS to Supabase Auth; parent-account/session and connection metadata processed by the service. | Explicit parent authorization and consent. Signing in does not upload child learning data. Local vault saves session credentials, not the account password. No child sign-in account. |
| Manual family sync | Learning/journey/habit/companion/garden/deletion data inside a client-encrypted family snapshot; owner-account ID, family UUID, revision/update metadata and ciphertext visible to the sync service. | Parent starts sync with an independent passphrase. AES-GCM encryption occurs on device; passphrase is not uploaded or stored for automatic later sync. Devices need the same passphrase to decrypt. Current client/server behavior is documented, not claimed as completed real two-device acceptance. |
| Export/import | Same passphrase-encrypted family file through Android document selection; preview/confirmation before restore. | Destination can be local or a user-selected file service. Old exported files/copies must be erased where saved and are outside automatic child/cloud-account deletion. No PIN/tokens/account password/audio file inclusion. |
| Recitation playback/download | Bundled Quran/meaning/timing assets read locally; requested audio from MP3Quran's `cdn.mp3quran.net`. Provider sees connection IP and requested recording/ordinary request information. | Playback prefers a verified local file and can stream a requested recording if absent/unusable or after local playback failure. Parent approval is for downloads retained on device. Downloads/private audio metadata are separately managed; no child names/progress/Auth data is added to audio requests. Source-link visits use the browser/site policy. |
| Device reminders | Generic notification text, device-local schedule/consent; saved habit time may be carried by a family snapshot. | Optional parent device consent and platform notification permission. Restored/synced clock alone does not schedule notifications. No child name, progress or habit label in notification content; no reminder network traffic/audio playback. |
| Deletion tracking | Deletion identifiers/revision metadata, including a permanent random child-UUID marker; no alias/age band in that child marker. | Prevents revival by restore/merge; do not claim every child-related identifier disappears after local deletion. Next explicit manual sync propagates updated deletion state. Old exports/old remote snapshots/other devices are not instantly erased by a local child deletion. |
| Cloud-account deletion | Separately confirmed owner deletion removes the active parent account, live sessions and owned encrypted snapshot. | Does not erase local records, downloaded audio, old exports or other-device copies. Disconnect/logout removes this device's consent/session rather than the remote backup. Provider infrastructure backups/logs have unresolved retention. |
| Website session and support | Website email/password Auth, transient session and family UUID/deletion request; plain support `mailto:` link. | No child-data or encrypted-payload read on deletion page; no browser storage/cookies/URL/session logging/analytics by page code. Existing clearing-on-error/hide/sign-out statements preserved. Support link opens the user's mail client without automatic family attachments or outgoing mail. |

The draft states the actual permission set, absence of ads/analytics, and no microphone/location/camera/photo/contacts permissions or child-voice recording. It describes disabled Android automatic cloud backup/device transfer. It does not invent future avatars/photos/social features, country-specific rights, fixed retention periods, provider log settings, legal registration or automatic recovery.

## Source reviewed before drafting

The pre-implementation audit was written before HTML changes. Relevant source was read directly from the shared checkout for root-reported published source `5ac18decf5fe047e92b4c406383b3c5cd57ab73f`; the root independently owns CI/publication evidence. The source references below describe the inspected behavior, not a new deployed-device or Auth test.

| Evidence source | Inspected behavior |
| --- | --- |
| `app/src/main/AndroidManifest.xml`; `app/src/main/res/xml/data_extraction_rules.xml`; `app/build.gradle.kts`; `gradle/libs.versions.toml` | Four permissions only; `allowBackup=false`, no cleartext traffic, backup/transfer domain exclusions; actual dependency set without ads/analytics/recording or encrypted-DB library. |
| `app/src/main/java/com/qurangarden/app/data/QuranGardenDatabase.java`; `ChildEntity.java`; `ProgressEntity.java`; `RecallAttemptEntity.java`; `SessionEntity.java`; `GardenUnlockEntity.java` | Ordinary Room builder and owned local fields/relationships; alias/age band rather than date of birth; recall/learning data categories and parent confirmation. |
| `app/src/main/java/com/qurangarden/app/journey/JourneyEntity.java`; `JourneyItemEntity.java`; `HabitAnchorEntity.java`; `CompanionEntity.java` | Journey timezone/date/steps/evidence, habit labels/clock, companion state and child-owned relationships. |
| `app/src/main/java/com/qurangarden/app/feature/AppPreferences.kt`; `app/src/main/java/com/qurangarden/app/quran/GuidedAudioPreferencesStore.kt` | Non-secret DataStore language/selected-child/reading/repetition preferences. |
| `core/model/src/main/kotlin/com/qurangarden/core/learning/ParentPin.kt`; `app/src/main/java/com/qurangarden/app/data/PinVault.kt`; `app/src/main/java/com/qurangarden/app/sync/SupabaseSessionVault.kt` | PBKDF2 PIN verifier; AES-GCM/device Keystore vaults; parent consent defaults off; encrypted session email/tokens, no saved account password/passphrase. |
| `app/src/main/java/com/qurangarden/app/feature/BackupFeatureController.kt`; `app/src/main/java/com/qurangarden/app/MainActivity.kt`; `app/src/main/java/com/qurangarden/app/sync/SupabaseAuthClient.kt` | Explicit Auth consent/manual sync/passphrase flow, document selection and preview/confirmation, local disconnect/logout, parent-account deletion, permanent-parent HTTPS Auth contract. |
| `core/model/src/main/kotlin/com/qurangarden/core/sync/EncryptedFamilyBackup.kt`; `FamilySnapshot.kt`; `app/src/main/java/com/qurangarden/app/sync/RoomFamilySyncStore.kt`; `SupabaseCloudTransport.kt`; `backend/supabase/schema.sql` | Independent PBKDF2/AES-GCM portable envelope; actual family fields/exclusions; encrypted payload/family/revision RPC fields and owner/family/revision/update table metadata. |
| `app/src/main/java/com/qurangarden/app/quran/AndroidQuranProvider.kt`; `meanings/AndroidMeaningProvider.kt`; `AndroidAyahAudio.kt`; `app/src/main/assets/audio/mp3quran-manifest.json` | Bundled local scripture/meanings, actual 114 chapter audio URLs, local playback preference and actual streaming fallback. |
| `app/src/main/java/com/qurangarden/app/downloads/AudioDownloads.kt`; `AudioDownloadStore.kt`; `AudioDownloadWorker.kt`; `VerifiedAudioFiles.kt` | Parent authorization/request commit before scheduling; private `filesDir/offline-audio`; provider GET/HEAD/range requests and private download status; audio deletion independent of learning. |
| `app/src/main/java/com/qurangarden/app/reminders/HabitReminderStore.kt`; `HabitReminderScheduler.kt`; `HabitReminderWorker.kt`; `app/src/main/res/values/reminders.xml` | Independent device reminder consent, saved clock does not imply notification approval, generic text and local-only notification, no child labels or network/playback. |
| `app/src/main/java/com/qurangarden/app/data/QuranGardenRepository.kt`; `app/src/main/java/com/qurangarden/app/feature/AppViewModel.kt`; `app/src/main/java/com/qurangarden/app/sync/SyncSchema.kt`; `core/model/src/main/kotlin/com/qurangarden/core/sync/FamilySnapshotMerger.kt` | Parent child deletion/cancelled reminders; cascade cleanup; retained deletion/revision identifiers and permanent UUID marker blocking revival. |
| `backend/supabase/web/account-client.mjs`; `app.mjs`; `index.html` | Existing website parent Auth/deletion contract, ephemeral session, actual field clearing/privacy behavior, ordinary public contact link; these files were not changed. |
| `REQUIREMENTS.md` §22; `SPEC-KIT.md` §29; `MASTER-PROMPT.md` §24 | Data minimization, local/synced explanation, child/account deletion distinction and required prior audit. These original contracts were not changed. |

## Verification and scope

Executed after drafting on 10 October 2026: **30 focused static/source-evidence checks passed**. These are one-off review checks outside the repository, not new application test cases or a substitute for runtime acceptance.

- Both language sections have the same 11 topics, valid nested HTML and unchanged existing identifiers; the exact supplied name/email appear in each language with plain support mailto links.
- Existing CSP, referrer/no-index meta values and absence of scripts are unchanged. Eight existing Arabic/English website Auth/session/deletion/infrastructure-retention paragraphs are preserved verbatim.
- Actual manifest/extraction rules, database builder/dependencies, owned entity fields, vaults, Auth/manual-sync/encrypted-envelope metadata, document selection, local scripture/meaning providers, recitation URLs/playback fallback, parent downloads, generic device reminders and deletion tracking were checked against their source.
- **96 immutable-source baselines compared: 95 unchanged; one concurrent root-owned change explicitly accounted for.** `AppScreen.kt` changed from SHA-256 `2ff7b93d3232b888fac429b4c9dd124d7207ddffbd190a44f26fd6ceb413e192` to `f0be18815ebb44b6b0da967a310cf52338a2009eb8717d0eba4b783e7a7f494c` as the root repaired a review-queue label from `stringResource` to `pluralStringResource`. The root confirmed that independent native resource repair on source `29564543...`; it was not an edit by this privacy phase and does not alter these data-flow facts. Original contracts, relevant storage/crypto/Auth/SQL/config and the deletion-page index/client files match their pre-edit hashes.
- The three owned existing-file diffs were inspected. The five owned HTML/documentation files pass UTF-8/final-newline/trailing-whitespace/literal-control checks, and README links resolve to the actual review records.

The earlier publisher metadata phase's **15 passing Node account-client cases were not rerun**, because this phase changes no JavaScript client/auth/deletion behavior and focused HTML/security preservation checks cover the page delta. Their recorded results remain historical source checks, not a new deployed/privacy acceptance result. No new native CI, test-suite case, database schema, config, Android code/assets or workflow was introduced by this privacy draft.

No browser/device run, live Auth signup/login/deletion, email, network permission request, hosting deployment, APK/AAB generation or store submission is performed by this phase. Actual infrastructure/provider retention and a reviewed/published policy remain open.

## Settings and weekly-plan extension — 11 October 2026

The later [settings/weekly-plan batch](CHILD-SETTINGS-WEEKLY-PLAN-IMPLEMENTATION-2026-10-11.md)
extends three data-flow paragraphs in each language: optional child language and local
botanical avatar identifiers, a single-surah ayah range, memorization/review weekdays and
an optional weekly target; their inclusion in the independently encrypted family snapshot;
and the parent's editing controls. Avatars use local presets without photo uploads.

The focused HTML comparison against published source `826b30360208184376e3ce875586dac6b25e044f`
passed: exactly six paragraphs changed and all other HTML bytes remain identical. Both
language sections, identifiers, links, CSP/referrer/no-index metadata, script-free page,
exact publisher/contact values and pending-policy markers are preserved. This is an
additional source-draft review; it does not repeat or relabel the earlier30 checks as
new runtime acceptance. Feature verification belongs to the linked implementation report.
Public hosting, effective date, provider retention and policy approval remain pending.
