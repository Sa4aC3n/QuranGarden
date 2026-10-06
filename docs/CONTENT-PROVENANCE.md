# Content provenance

Status: BLOCKED FOR PRODUCTION — no datasets supplied or approved as of 2026-10-06.

| Content | Source | License/permission | Version/date | Integrity | Reviewer/approval |
| --- | --- | --- | --- | --- | --- |
| Quran text and canonical metadata | Not supplied | Not verified | Not supplied | Pending approved canonical counts, ordering, key uniqueness, nonempty text and checksum checks | Not approved |
| Recitation audio | Not supplied | Redistribution rights not verified | Not supplied | Pending asset manifest and validation | Not approved |
| Religious translations/meanings | Not supplied | Not verified | Not supplied | Pending provenance and reviewed AR/EN content | Not approved |
| Daily purpose cards | Not supplied | Not verified | Not supplied | Only VERIFIED records may be served | Not approved |

Do not generate Quran text, metadata, hadith, tafsir or religious translations as substitutes. Infrastructure and empty-source UI can be developed without presenting fabricated religious content. Production promotion must fail until the required source records, rights, versions, checksums and reviews are documented and enforced by release gates.

## Executable production gate

`content/provenance.json` is the machine-readable ledger. All four required categories are currently `MISSING`; no payload has been supplied, licensed, reviewed, generated or bundled. Run:

```bash
python3 tools/verify_content.py --root .
```

Expected current result: exit code 1, `PRODUCTION CONTENT GATE: BLOCKED`, identifying the four missing datasets. Production assemble/bundle tasks must depend on this gate. A debug engineering shell can build without religious payloads; the missing status must not be presented as verified content.

The gate requires each dataset to have all of the following before promotion:

- `status: VERIFIED`, a stable unique `id`, its category, source name and reference, content version, and an ISO import date/time.
- `rights.status: VERIFIED`, a nonempty project-relative rights/permission document, and `rights.allowedUses` explicitly containing `app_distribution`.
- A named reviewer and ISO approval date/time. Approval must come from the authorized human content review process.
- `integrity.status: VERIFIED`, a documented integrity method, and nonempty evidence file. Quran review must later include the selected canonical dataset's 114-surah/count/order/key/text integrity checks; audio review must cover the approved asset manifest and redistribution terms.
- At least one nonempty bundled payload with its project-relative path and exact SHA-256 checksum. All payloads in the production content directories must be registered, and a payload may only be registered once. Missing files, modified bytes, path traversal, escaping symlinks, duplicate JSON fields, and absent categories fail the gate.

Production religious payload roots are `app/src/main/assets/religious/` and `app/src/main/res/raw/`. Do not put Quran/audio/religious content elsewhere to bypass the inventory. Generic baseline vector shapes, UI colors, and other nonreligious visuals are not religious datasets and do not require a ledger entry. Keep license/permission evidence with the source records; do not add approvals by guessing.

This gate checks recorded evidence and byte integrity. It cannot establish religious authenticity, grant redistribution rights, or replace expert source review. Dataset-specific canonical integrity tests and production query filtering to `VERIFIED` records belong to the later content/data phases. Passing a modified ledger alone is never permission to release unknown content.

## Baseline safety verification

```bash
python3 tools/verify_baseline.py --root .
python3 tools/verify_baseline.py --root . --merged-manifest path/to/debug/AndroidManifest.xml
python3 -m unittest discover -s tools/tests -v
```

The source gate checks common destructive database/reset patterns in production sources, signing/credential file names and private-key/token indicators, default/Arabic/English resource keys and format compatibility, RTL support, and the default WorkManager initialization strategy. The merged-manifest form additionally requires exactly one WorkManager initializer inside exactly one non-exported AndroidX Startup provider. Tests use temporary secular byte fixtures and synthetic credential markers; they supply no production Quran/religious content or real secret.

The scanner excludes build/cache/Git output and test Kotlin/Java from the production-source audit. It complements code review and Android lint; indirect calls, arbitrary secret formats, semantic translation quality and runtime database behavior still require appropriate review/tests when those systems exist. Phase 0 contains no user database or destructive startup path.
