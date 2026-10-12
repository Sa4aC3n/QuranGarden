# Direct Google Play setup — 12 October 2026

The Android source is back at the root of `Sa4aC3n/QuranGarden/main`. Publishing will use **Google Play Console and Google's Android Publisher API directly**. AI Studio and third-party publishing services are not needed.

**Current status: `APP_CREATED_AUTH_NOT_CONFIGURED`.** The owner created the app and supplied its [internal-release preparation page](https://play.google.com/console/u/0/developers/6839550047456072292/app/4975960681615790394/tracks/4699950267559527101/releases/1/prepare), then requested the first internal-test AAB and a new upload key with a secure backup. The app-specific Console link and developer/app IDs are recorded in configuration from that owner-provided evidence; this does not prove authenticated account access or package ownership. There is no Google outbound identity or Play upload tool in this workspace. The first upload therefore remains a direct Console action in the owner's authenticated session. Production content approval and public release remain separate. No paid resource is needed.

## Create the app in the official Console

Open [Google Play Console](https://play.google.com/console/u/0/developers), select the developer account, then **Home → Create app**. Google's [official creation instructions](https://support.google.com/googleplay/android-developer/answer/9859152) describe the fields and declarations.

| Field | Prepared value |
| --- | --- |
| Default language | Arabic (`ar`) |
| Arabic title | روضة القرآن: حفظ ومراجعة |
| App or game | App |
| Contact/support email | ajilika.tec@gmail.com |
| Developer display name | ajilika technologies |
| English store title, when adding the translation | Quran Garden Memorize & Review |
| Android application ID, bound by the first uploaded artifact | `com.ajilika.qurangarden` |

The Arabic title is 24 characters and the prepared English store title is 30 characters. The native English display name remains `Quran Garden: Memorize & Review`; its 31-character form is not the proposed Play listing title. **Free/Paid is the owner's pricing decision and remains pending.** The USD 0 monthly service budget does not choose the app's selling price. The owner must review and accept Google's declarations and Play App Signing terms themselves.

The package ID is not established merely by typing a title in this form: it is associated with the first uploaded signed artifact. After creating the app, share only its ordinary app-specific Console page link if needed. Do not send passwords, private keys, signing files, or access tokens through chat or add them to GitHub.

## Authorize the official API when ready

Follow Google's [Android Publisher getting-started guide](https://developers.google.com/android-publisher/getting_started):

1. Use a Google Cloud project and enable **Google Play Android Developer API** (`androidpublisher.googleapis.com`). Do not enable paid services or change billing for this setup.
2. Create a service account for this app, preferably using a managed runtime identity instead of a downloadable long-lived key. If a key is unavoidable, store it outside the repository in the owner's secure environment.
3. In **Play Console → Users and permissions**, invite the service-account email and grant access only to this app. Start with **View app information (read-only)**, which is needed for the connection check; do not grant administrator, account-wide, financial, or production-release permissions for that check. A future explicitly requested internal-test upload needs separately reviewed app-scoped release permissions.
4. Configure [Google Application Default Credentials](https://cloud.google.com/docs/authentication/provide-credentials-adc) in that secure environment. The tool requests only the official `https://www.googleapis.com/auth/androidpublisher` scope. An OAuth scope does not replace the app permissions assigned in Play Console.

Google's current guide says linking the Google Cloud project to the Play developer account is **no longer required**. This preparation does not create a project or service account, invite anyone, obtain credentials, or change account permissions.

## Check setup without building anything

From the project root, the default command uses only the Python standard library and **makes no network requests**:

```bash
python3 tools/play_console.py
```

It now reports `AUTH_NOT_CHECKED`, `app_created: true`, and `connection_verified: false`, without contacting Google. Its configuration is [publishing/google-play.json](../publishing/google-play.json), with the owner-provided Console IDs and `publishing_enabled: false`. The owner's confirmed app creation is independent from API authentication, upload access and package ownership; credentials stay outside this file.

For a later explicitly requested connection check, use Python 3.10+ and Google's optional official authentication library in an isolated environment:

```bash
python3 -m venv /tmp/qurangarden-play-venv
/tmp/qurangarden-play-venv/bin/python -m pip install -r tools/requirements-play.txt
/tmp/qurangarden-play-venv/bin/python tools/play_console.py --check-connection
```

The pinned optional dependency is Google's `google-auth[requests]==2.61.0`, verified on [official PyPI](https://pypi.org/project/google-auth/2.61.0/) as a stable release dated 7 October 2026. No dependency was installed as part of this preparation. Keep the virtual environment outside version control.

With a truly created app and valid Google credentials, the explicit command sends exactly one **read-only GET** to Google's official [deviceTierConfigs.list](https://developers.google.com/android-publisher/api-ref/rest/v3/applications.deviceTierConfigs/list) endpoint:

```text
GET https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.ajilika.qurangarden/deviceTierConfigs?pageSize=1
```

Authentication can also contact the Google credential/token endpoints appropriate to the configured identity. Credential transport and the Play GET use a 20-second per-request timeout. An empty JSON object is a valid successful response. A success verifies authentication and read access to this endpoint **only**; it does not verify upload permissions, signing, an installed app, listing approval, or publication readiness. Redirects of the Play GET are refused; response bodies and credential/error details are not printed. `401`, `403`, and `404` are reported with safe setup guidance. The tool never creates an edit, uploads an artifact, or writes to Play Console. In particular, it does not use `edits.insert` as a connection test, because that can invalidate another active edit.

## First upload and release remain separate

Google's [edit workflow guide](https://developers.google.com/android-publisher/edits) requires an existing app initialized through the Console before the normal API edit workflow can be used. Creating a new app is a Console task; the current applications API does not provide an app-creation operation. When the owner explicitly requests an Android release artifact, the first signed bundle should be uploaded directly through the Console and its package/signing identity confirmed there. Future authorized uploads can use the official API without AI Studio.

This repository has **no upload or publication command and no automated publishing workflow**. `main` pushes continue to verify source without packaging. Internal/draft values in the config describe the chosen review stage, not an enabled release pipeline. The owner has now explicitly requested the first internal-release AAB; this request permits that preparation, while the default no-packaging CI stays unchanged. Production promotion remains blocked on the documented product/content/privacy/device/store checks in [the implementation plan](REMAINING-IMPLEMENTATION-PLAN.md) and [release readiness](RELEASE-READINESS-2026-10-07.md).
