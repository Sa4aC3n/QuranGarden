# First internal Google Play release — 12 October 2026

The owner created the Play app, supplied the exact [internal-release preparation page](https://play.google.com/console/u/0/developers/6839550047456072292/app/4975960681615790394/tracks/4699950267559527101/releases/1/prepare), selected **internal testing**, and authorized a new upload key with a secure backup. This supersedes the previous artifact-preparation restriction for this requested AAB only. Default verification CI remains unchanged and does not package applications.

**Actual artifact status: `SIGNED_INTERNAL_AAB_VERIFIED_CONSOLE_UPLOAD_PENDING`.** The [verification receipt](INTERNAL-RELEASE-VERIFICATION-2026-10-12.json) binds source commit `53fc94f89f7a38182a66f7b356d034ab767e1977`, 424 successful JVM cases and 117 Python cases to the delivered `QuranGarden-0.2.0-internal-v3.aab` (8,906,680 bytes, SHA256 `5ad3208cde044d838bd468d61398239336f1bbf2c9a23c309606fc9c16c5c5ab`). Official bundletool, actual manifest, signature/certificate and packaged-source checks passed; internal lint is 0 errors / 0 warnings / 19 hints. All eight native libraries have 16KB ELF load alignment. Console upload, rollout and installed-device acceptance have not occurred.

## What this build means

The dedicated `internal` build keeps `com.ajilika.qurangarden`, version code `3`, min API `26`, target API `36`, release optimization and both offline languages. It is **not debuggable**, is signed with the private upload identity and shows an Arabic/English internal-preview notice. It does not create a debug APK or claim final product, device, Auth/sync or content acceptance.

The independent `verifyInternalContent` policy verifies the exact acquired publisher sources and their redistribution evidence: 347 packaged Quran/audio-timing/meaning payloads, all canonical ayahs and chapters, pinned receipts and original unadapted meanings. It rejects changed or additional content, missing rights, fake approvals and symlinks. Local human editorial approval remains pending; child-adapted lessons and WHY cards remain unavailable. The existing `verifyProductionContent` task and production prerequisite are preserved and still block ordinary `bundleRelease`.

An Android bundle does not enforce a Play distribution track. This internal preview could technically be promoted by someone with Console permission; **do not promote it to production**. Production promotion requires the separate content, product, device and store acceptance recorded in [release readiness](RELEASE-READINESS-2026-10-07.md).

## Build and protect the upload identity

The first upload key is RSA4096 / SHA256withRSA in PKCS12 format, alias `qurangarden-upload`. It is an **upload key**, not the Google-managed app signing key. Key/password files, SDK/JDK caches, build outputs and the encrypted backup stay outside the source repository. No credential, signing key or secret is stored on GitHub.

The signing settings are the four `QG_UPLOAD_STORE_FILE`, `QG_UPLOAD_STORE_PASSWORD`, `QG_UPLOAD_KEY_ALIAS` and `QG_UPLOAD_KEY_PASSWORD` Gradle properties or process environment variables. The store must be an absolute, readable path resolving outside the repository; debug signing is refused. Supply secrets in the owner's secure build environment, never as chat messages or source files. Missing signing only blocks real internal/release signing and packaging; routine verification CI can still compile without it.

With the pinned Android/JDK toolchain and secure signing configured, the authorized command is:

```bash
./gradlew --no-daemon :app:testDebugUnitTest :app:lintInternal :app:bundleInternal
```

The expected output is `app/build/outputs/bundle/internal/app-internal.aab`. No `-x` gate exclusions are permitted. Before delivery, validate the bundle with Google's official bundletool, inspect the actual manifest/package/version/non-debuggable flag, verify its JAR signature and signing certificate, compare all packaged religious assets against the pinned source policy, and record SHA256. Build and local test evidence must be reported separately from actual installed-device tests and Console upload success.

For this delivery, the unchanged JAR manifest/signature entries were moved before signed payloads so both Java `JarFile` and `JarInputStream` verify the signature. All 468 ZIP entry names, uncompressed contents, compression methods and relevant attributes remain exact; bundletool and signing checks were repeated successfully. The delivery ZIP hash therefore differs from the original AGP output, whose hash is also retained in the receipt. No payload editing, rebuild or re-signing was involved. Internal VCS metadata is disabled because the workspace Git HEAD was stale; the independent source manifest and published implementation tree provide the actual source identity.

Keep the delivered AES256-encrypted signing ZIP and its **separate unlock file** in secure backups. After decrypting with an AES-compatible archive app, `upload-password.txt` unlocks both the PKCS12 store and key. Never upload either backup or its password to GitHub or Console. Subsequent updates use the same upload identity unless the owner performs Google's official upload-key reset. Do not rely on an ephemeral coding workspace as the only backup.

## Upload directly in your authenticated Console session

This workspace has no authenticated Google identity or Console browser/upload capability. An ordinary Console URL does not grant account access. The first upload is performed in the owner's existing Console session, with no AI Studio or publishing intermediary:

1. Download the verified **`.aab` only** from the delivery. Keep the private signing backup separately.
2. Open the supplied internal-release preparation page. Confirm **Testing → Internal testing**, app title and developer account before uploading.
3. Complete Google Play App Signing setup using Google's managed app signing key if that is the owner's choice; the owner reviews Google's terms. Upload the `.aab` in **App bundles**. Do not upload the keystore, backup ZIP, password or certificate as the app bundle.
4. Check that Google reports `com.ajilika.qurangarden`, version code `3` and the intended internal-preview version. If this version code was already used or a different package/signing identity is shown, stop and report the exact nonsecret message before changing anything.
5. Enter a release name such as `0.2.0 Internal Preview (3)` and paste [the Arabic release notes](../publishing/release-notes-ar.txt). Select **Next / Review release**, and resolve the actual Console requirements shown.
6. Configure the internal-test email list and save it. Choose the Console action to start the **internal-test rollout**, then copy the tester opt-in link. Testers must join with an eligible Google account before installing from Play.

Saving a draft, uploading an AAB, starting an internal rollout and a tester installing successfully are four distinct states. Until the Console confirms them, do not report upload, publication or device acceptance as completed. The final source verification receipt records actual build results and any remaining limitation.

Official references: [prepare and roll out a release](https://support.google.com/googleplay/android-developer/answer/9859348), [internal testing](https://support.google.com/googleplay/android-developer/answer/9845334), [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756), [signed bundles](https://developer.android.com/studio/publish/upload-bundle), and [direct API setup](GOOGLE-PLAY-DIRECT.md).
