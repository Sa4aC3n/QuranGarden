# App identity and brand pre-audit — 12 October 2026

The owner explicitly selected release application ID `com.ajilika.qurangarden`, Arabic display title `روضة القرآن: حفظ ومراجعة`, and English display title `Quran Garden: Memorize & Review`. This audit precedes source edits. Starting published main is `0f86ad3ebe4967c31d327a28e46b3bf21c06def0`, tree `53387eef2377867c8eff8b85d7d1f336863dc6be`; all665 local blobs/modes matched that tree before editing.

## Scoped source changes

- Change only Gradle applicationId; retain the debug `.debug` suffix, native code namespace/packages and Room schema paths.
- Update both launcher `app_name` and functional header `f_app_name` for default/Arabic/English resources, plus old Arabic brand references in welcome/preview copy.
- Update the explicitly gated device workflow screenshot directory to the new debug ID. The default no-package workflow and its guard stay intact.
- Align user-facing names in the existing local privacy/account-deletion page sources; keep client behavior, forms, policy scope, draft labels, CSP and public configuration unchanged. No hosting or cloud update is required.
- Amend current identity documentation without rewriting original contracts or historical verification receipts.

## Identity and compatibility boundaries

Changing applicationId creates a separate Android installation/storage/Keystore namespace, including its own parent PIN and device consent. It cannot update the already installed old-ID application or automatically read its private files. Families with old-ID data must export an encrypted backup from the old app before uninstalling it, then explicitly restore it into the new app and configure the new installation's parent PIN. This does not authorize copying keys or merging profiles automatically.

Keep database entities/migrations/exported Room1/2/3, Snapshotv1/v2 compatibility, QGE1 envelope/KDF/limits, existing key aliases/AAD, cloud account/config and religious assets byte-identical. Native source class names and the private GitHub repository retain their technical identifiers. Package/Play availability and installed-device acceptance are not established by this source edit.

The requested English display title is31 Unicode characters. Preserve it inside the app. For a future30-character Play title, document `Quran Garden Memorize & Review` (30 characters) as the space-preserving variant without the colon; do not submit a store listing now. The Arabic title includes a space between `روضة` and `القرآن`.

## Verification

Use existing Python safety/no-APK gates, matching XML/localization labels, existing local account-page security/browser checks where available, and the native workflow's compile/JVM/lint/R8 verification without application packaging. No new tests are needed for this bounded identity/copy change; preserve all424 existing JVM cases. Inspect the genuine completed CI reports and actual merged-manifest identity before main promotion. Check final delta and all local/published bytes/modes. No APK/AAB, installation, paid service, email, account or Supabase mutation is authorized by this batch.

### Verification finding after the initial edit

The existing local browser fixture's `configured:false` case read the real public configuration, which is now configured by the historical activation batch. It consequently failed the pending-page assertion before exercising the renamed page. Make the fixture explicitly return an empty synthetic public configuration for that case; retain all six cases and all security assertions. This test-only correction isolates the stated scenario from real project configuration. No production client/configuration change is needed. An initial browser launch under the default command sandbox was also blocked by local socket permissions; the supported additional-network command permission allowed the same locally intercepted browser check to run.
