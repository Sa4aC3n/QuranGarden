# QuranGarden temporary source freeze

The owner requested parking the complete native application in `01 test`, pausing all edits until they finish their AI Studio push, and restoring the native files afterward. This instruction supersedes ordinary implementation work while the handoff is pending.

- Do not edit, build, regenerate, reformat or otherwise modify any file inside `01 test` while frozen. Local archived files/directories are read-only. GitHub has no folder-level write lock; the archive can still be removed by a force push to main.
- The exact pre-handoff source is commit `d0857cdf1ac2298040549489166a52960ce1113a`, tree `80f97ad6fdbb6b3127eb086891be8c241e2d39f1`, retained on `backup/native-before-ai-studio-2026-10-12`. Do not modify/delete/force-update that recovery branch.
- Wait for the owner to report that the AI Studio push has finished before restoring. Never assume elapsed time means completion.
- On restoration, fetch and inspect the resulting main, preserve AI Studio files and history, and create a normal new commit based on that head. Where main history was replaced, preserve/reconnect the native history from the backup branch. Resolve root-path collisions explicitly; do not reset or force-push main back to the old commit.
- Restore the original root layout together, including .github workflows, Gradle/wrapper files, app/core/content/backend/tools/docs and original contracts. If `01 test` disappeared, recover from the backup branch/recorded tree or verified source ZIP. Return filesystem permissions to normal only after the owner completes the push.
- Keep REQUIREMENTS.md, SPEC-KIT.md and MASTER-PROMPT.md bytes unchanged. No APK/AAB or packaging/device tasks without explicit request. Supporting services must remain USD0/month; do not deploy, provision, send email or create paid resources for this handoff.
- Publish authorized structural changes with a fresh expected-head lease and no force push. Compare every archived blob and executable mode with the saved tree; do not use the historical local Git HEAD as the source of truth.

See `AI-STUDIO-HANDOFF.json` and README for recovery references. Full product development remains paused, not complete.
