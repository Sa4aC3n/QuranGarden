# Human-reviewed content import

The application does not yet have the required 365-card human-approved library. This tooling prepares ingestion and eligibility; it does not create religious text, approve a source, identify a human reviewer, change `content/provenance.json`, or promote an internal preview to production.

`content/templates/daily-purpose-card-schema.json` describes a supplied bilingual library. Every record contains the original contract fields, a specific source and version, age bounds, Arabic and English explanation/action, distribution rights, a named and dated human review, and explicit uses: `WHY`, `CLOSING`, `VOCABULARY`, or `CHILD_MEANING`. Vocabulary and child meaning records identify canonical ayahs. A hadith additionally needs a supplied `SAHIH`/`HASAN` grade, the grading authority, and human review of authenticity. This validator checks that metadata and its evidence are present; it does not itself grade hadith or grant distribution permission.

Human editors supply the records and the rights/review documents. Evidence must be a nonempty bounded file inside the project, without symlinks or traversal. Each document has a recorded SHA-256. Reviewers must explicitly approve source, translation, child explanation, practical action, age range and rights; hadith adds `hadith_authenticity`. A review document uses this structure, with actual values supplied by the reviewer:

```text
schemaVersion: 1
decision: VERIFIED
reviewer: {name, approvedAt}
contentSha256: SHA-256 of the exact canonical editorial record
scopes: [source, translation, child_explanation, practical_action, age_band, rights]
```

The review digest binds all card fields except `reviewer` to UTF-8 JSON with sorted object keys, compact separators, Unicode preserved and no nonfinite values. `tools.import_reviewed_cards.card_content_sha256(card)` calculates this digest; it does not write an approval. Editing an explanation, age range, source, translation, rights metadata or practical action invalidates the previous review. The importer checks that the attestation's identity/date match the card and that approval preceded import. File checksums and declarations cannot prove a person's identity or expertise; accepting a real reviewer and their authority remains a human task.

Quran-type cards must match the acquired original publisher text byte for byte after joining their ordered canonical ayahs with newlines. The validator uses the independently pinned acquisition receipt and text/metadata checksums. It cannot repair or paraphrase Quran text. Source updates need separate reviewed provenance and pin changes.

Validate without writes or network:

```sh
python3 tools/import_reviewed_cards.py --root . --input content/editor-supplied/library.json
```

For the release target, add `--require-year-library`. This requires at least 365 distinct verified WHY records and coverage of all declared profile age bands. Arabic and English explanation/action are mandatory. A profile stores an age band, so the core query requires the whole band to fit; `13+` is conservatively represented as 13–99 rather than assuming an exact age that was never collected.

After human review, explicitly stage one immutable version:

```sh
python3 tools/import_reviewed_cards.py --root . --input content/editor-supplied/library.json \
  --require-year-library --publish --output content/reviewed-staging/human-reviewed-version
```

The importer validates the entire input and all evidence first, writes and verifies the complete staged bytes, then renames one directory atomically. It refuses overwrite, writes outside Android assets and produces an integrity receipt. The bundle preserves the input's project-relative evidence references; copies are archived under its `evidence/` directory. Replacing the active Android content set requires a separately reviewed app importer/provenance/policy change. The production gate remains closed until actual human content approval and complete production provenance exist.

The core `ReviewedContentLibrary` queries only verified, age-eligible, bilingual records. It returns no card for an empty or ineligible library and deterministically rotates supplied eligible IDs by local date. Source fixtures used by tests contain secular labels and synthetic reviewer declarations in temporary directories only; they are never application content or real approvals.

The exact existing public synchronization configuration is classified separately from religious datasets only after independent byte-pin, strict schema, HTTPS endpoint and publishable-key checks. A secret key, additional field, altered byte, symlink, neighboring file or variant copy does not inherit that exception. It still does not approve religious content.
