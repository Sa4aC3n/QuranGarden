# Native source restoration and direct Play preparation — 12 October 2026

The owner cancelled the AI Studio handoff and explicitly requested restoring the application to main and preparing direct Google Play Console access. This supersedes the earlier freeze; no completed AI Studio push is required after that cancellation.

## Restored source

The original668 files were moved back from `01 test` to the repository root with every Git blob hash and executable mode preserved. File permissions are writable again; the archive folder and temporary root freeze instructions are removed. Original contracts, Android source, schemas/migrations, encrypted backups, religious assets and native workflow configuration are unchanged. The backup branch and verified source ZIP remain available.

Restoration commit `cdadbce49b245fa67633f5f5e01a25f1f9b95ff9` was appended normally to parked main `515283baff48cd3868f23a151ba6d5b1cbcf6da3`, using the exact original source tree `80f97ad6fdbb6b3127eb086891be8c241e2d39f1`. Main was independently read afterward. No reset or force push occurred. No AI Studio source changes were found on the parked main. The [handoff history](AI-STUDIO-HANDOFF-2026-10-12.json) records actual restoration completion and the lifted freeze.

The existing licensed-meanings importer subsequently appended `5059400fcdb00e2fa87a899d41b3a31dd52878dd`, removing only one redundant final blank line from `content/provenance.json`. Its JSON data and every licensed payload are unchanged. This concurrent published change is preserved rather than overwritten.

## Actual Play connection state

**NOT CONNECTED — app creation and authenticated account access are pending.** The owner confirmed that no Play Console app has been created. The supplied `/console/u/0/developers` URL is a general account list, not an app identifier or credential. Current managed-environment observations have no configured Google publishing identity/secrets, and no relevant Play Console publishing connector was found. Google Drive/Calendar/Contacts access cannot authorize Android Publisher.

The requested route uses the official Google Play Developer API, with Google authentication and an app-scoped service identity; no AI Studio or separate publishing service is required. Preparing configuration or passing mocked tests does not establish a live connection, package reservation, upload privilege or store acceptance.

The [direct connection guide](GOOGLE-PLAY-DIRECT.md) describes the local/offline readiness check and explicitly requested read-only authenticated check. The package is `com.ajilika.qurangarden`; planned future testing is internal/draft, with automatic publication disabled. A successful read-only probe establishes only the access it actually checked, not signing/upload/production permissions.

## Next account steps

Create the app in the owner's Play Console account. The supplied Arabic title **روضة القرآن: حفظ ومراجعة** has24 characters and fits the30-character store limit; choose Arabic as the default language, App as the type, and support **ajilika.tec@gmail.com**. Free/Paid pricing is an owner choice, separate from the USD0 monthly service budget. The future English store candidate **Quran Garden Memorize & Review** has30 characters; the existing31-character in-app English title stays intact. Only the owner reviews and accepts the Console's required declarations.

Google's Edits guide requires an existing app with an initial binary uploaded through Console before API-managed updates. Modern new-app submission uses a signed Android App Bundle and Play App Signing. Creating a Console page alone does not bind or prove availability of the package name. The first artifact, signing setup, content/privacy/store acceptance and any later release need their own actual evidence; no file is built or uploaded by this batch.

Then enable the official API in an authorized Google Cloud project and invite the service-account email to the intended app with only the needed Console permissions. Do not paste private keys/passwords into chat or commit them. User authentication/credentials must be configured through a secure local or managed credential binding. No account/project/identity provisioning, billing enablement, email or Google Play mutation was performed here.

## Evidence and limits

Original source integrity, restoration history and local default safety/no-packaging gates were checked. The prior identity receipt remains exact-source native evidence; the structural restoration is not a new claim of installed-device acceptance. Default native CI resumed from the restored root automatically; it retains the explicit package/device opt-in guards.

The full local Python suite passed100 cases:88 prior cases and12 new direct-check cases, without network/Google credentials. Source safety and no-packaging gates passed. The default CLI truthfully reports `PENDING_APP_CREATION_AND_AUTH` without network; the explicit connection check exits2 before authentication/network while `app_created` is false. The [verification receipt](RESTORATION-PLAY-VERIFICATION-2026-10-12.json) records these results separately from live account access.

The restored-source Android workflow [38244446600](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38244446600) completed successfully at `2026-10-12T11:54:22Z` for restoration source `cdadbce49b245fa67633f5f5e01a25f1f9b95ff9`. This is completed-run status evidence; no new artifact/XML totals are inferred. The added Google tooling is checked locally and is separate from that earlier source run.

There is no authenticated live Play read or upload result to report while the app/credentials are missing. Production religious-content approval remains BLOCKED and the wider product/release remains PARTIAL. No APK/AAB or release package was created, no signing key was generated, and no supporting paid resource was enabled.

## Official references checked

- [Create and set up an app](https://support.google.com/googleplay/android-developer/answer/9859152).
- [Google Play API account access setup](https://developers.google.com/android-publisher/getting_started).
- [Read-only device tier configuration list](https://developers.google.com/android-publisher/api-ref/rest/v3/applications.deviceTierConfigs/list).
- [Edits prerequisites and transactional behavior](https://developers.google.com/android-publisher/edits).
- [Signed bundle upload through Play Console](https://developer.android.com/studio/publish/upload-bundle).

These sources support the concrete API/setup steps, not a claim that the owner's account has been accessed.
