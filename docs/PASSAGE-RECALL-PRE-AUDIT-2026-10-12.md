# Passage recall — pre-implementation audit, 12 October 2026

The owner authorized the remaining implementation and incremental checked publication to `main`. The reviewed starting point is remote `f18b42ed7ff7a91f89ef74eaa704a371ca73ff6f`, tree `26beaf05c30692f89ac4999b2ba3f0390901b306`: all 686 local source blobs and modes matched that remote tree before this batch. The local checkout's Git HEAD remains the older `58ef36c3294d7324e97e9212d1e427bbb81fc208`; it is not the publication baseline. No reset, force push, signing-key access or application packaging is authorized by this implementation request.

## Observed behavior

- Room version 3 contains 13 tables. `recall_attempts` identifies an individual ayah and stores boolean recall/link confirmation. A completed session credits exactly that ayah through ReviewEngine version 1.
- LINK and CONNECTED_RECITATION journey steps currently accept a set of individual-ayah attempts. That set does not establish continuous passage recall or a direction of linking.
- FamilySnapshot version 2 transports those records and accepts version 1. Captured legacy vectors, encrypted envelopes, child tombstones and immutable event identities must remain valid.
- ReadingSettingsScreen embeds Arabic/English labels and an Arabic fallback preview. The production inventory classifies the exact public Supabase configuration as unregistered religious content. Both fixes are independent of the learning migration.
- The prior source receipt reports 424 JVM cases and 117 Python cases. Those are historical results, not results of this batch. Human religious approval, physical-device acceptance, authenticated two-device acceptance and Play upload remain separate requirements.

## Planned additive change and ownership

Introduce a separate passage event, never reinterpret a historical single-ayah attempt. A passage target has kind, surah, start/end and anchor ayah. Kinds distinguish continuous recall, previous-to-current, current-to-next and range-start-to-current. A valid target contains at least two canonical adjacent ayahs. A successful proof requires hidden text, uninterrupted recall, no assistance, success and fresh explicit parent confirmation. Practice and failures grant no individual-ayah mastery credit.

The core learning owner implements target/evidence validation and deterministic journey requirements. The Room owner adds the passage table/DAO, guarded idempotent transaction and conservative 3→4 migration, and changes journey completion to consume passage evidence. The backup owner appends version-3 passage records and a sync record kind while preserving version-1/version-2 wire bytes and existing encrypted envelopes; Room import/export and triggers include the new records. The UI owner implements a child-scoped passage flow and a fresh PIN request bound to an immutable draft/epoch; switching children, backgrounding, cancellation and restore invalidate pending confirmation. The localization owner extracts reading strings to all three resource sets. The inventory owner implements a narrow byte-validated public-configuration classification, preserving fail-closed religious gates.

Persisted older completed journeys remain historical records. New passage proof does not add per-ayah awards, sum progress on merge, change ReviewEngine version 1, or bless old single-ayah evidence as connected passage recall. The same child deletion and immutable-event rules apply to passage events.

## Verification before publication

Validate canonical range boundaries, all four directions, assisted/revealed/failed attempts, cross-child and stale confirmations, event reuse, transaction rollback and conservative Room upgrades. Capture compiler-generated Room schema 4 rather than hand-writing it. Verify all legacy snapshot/envelope vectors, v3 round trips, merge/tombstone/restore idempotency and journey evidence rejection. Compile debug/release and AndroidTest sources, run JVM and Python tests, lint and R8 with source-only tasks. Inspect the task graph for packaging and keep generated files and secrets out of the publication inventory. Fresh-read `main`, publish with a non-force expected-SHA lease, then reconcile the entire remote tree.

Further product batches follow the gap report and remaining implementation plan; this document does not claim all phases complete. No content review is fabricated, no paid service is provisioned, and no new APK/AAB is built.
