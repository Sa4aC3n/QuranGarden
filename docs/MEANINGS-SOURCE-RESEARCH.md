# Source meanings: permission, editorial evidence, and display scope

Research date: 2026-10-07. No generated scripture, translation, explanation, vocabulary definition,
religious ruling, or child paraphrase is used by this implementation.

## Selected original sources

| Language | Official QuranEnc key | Original publisher | Verified publisher version | Scope |
| --- | --- | --- | --- | --- |
| Arabic | `arabic_mokhtasar` | Tafsir Center for Quranic Studies | `1.0.0` | Original concise Al-Mukhtasar explanation, unchanged |
| English | `english_rwwad` | Rowwad Translation Center | `1.0.19` | Original published translation of meanings and footnotes, unchanged |

The [official QuranEnc directory](https://quranenc.com/en/home) names the Rowwad translation team
and its cooperating institutions. The [Arabic directory](https://quranenc.com/ar/home) attributes
Al-Mukhtasar to Tafsir Center. The [publisher's Al-Mukhtasar about page](https://mokhtasr.com/ar/about)
documents named scientific supervision, authorship, review/evaluation/arbitration, and doctrinal
review committees. This is evidence of the **original source's editorial process**; it is not a claim
that these scholars reviewed Quran Garden, the app's UI, or an app-written child adaptation.

The Arabic publisher describes the source as a concise, accessible explanation for a general
readership. It does not provide an app-specific, age-banded child review. The app consequently
labels the original content as **parent-guided general source material**. No child-specific summary
is created, and `childAdaptationReviewed` remains false. Age-specific lessons, practical religious
reflections, and child adaptations continue to require their own actual editorial approval.

## Rights and obligations

[QuranEnc's official API permission page](https://quranenc.com/en/home/api) allows downloading and
republication subject to conditions. This permission is not relabeled as a Creative Commons
license. The app and acquisition process preserve the original payload, all source meaning text,
footnotes, publisher metadata, and version; display publisher/source attribution and a clickable
source link; contain no ads; and keep immutable acquisition evidence. Translation issues must be
reported to the publisher, and future content updates must follow publisher versions.

No interpretation is silently shortened, translated between AR/EN, reformatted into a new religious
statement, or substituted with an AI fallback. Source text and footnotes are separately displayed in
full. Quranic Arabic remains supplied independently by the existing Tanzil corpus.

## Acquisition and verification

`tools/acquire_meanings.py` is a Python-only acquisition tool. It does not invoke Gradle or generate
an APK, Android test APK, bundle, or other installable Android package. Its invocation is:

```sh
python3 tools/acquire_meanings.py --output /tmp/meanings-artifacts
```

It retrieves source evidence and all 114 original chapter API JSON responses in each language.
The publisher's translation-list API omits Arabic tafsir and returns an empty Arabic list. This
does not license guessing metadata: the importer reads the exact `arabic_mokhtasar` card in
the [official Arabic directory](https://quranenc.com/ar/home), including its published version
and date, before and after acquisition. English metadata comes from its original API catalog.
The original Arabic chapter API explicitly uses JSON `null` for absent footnotes. That value
and the original response bytes remain intact; absent fields, invalid types, and dropped
English footnotes are rejected. Meaning text is never normalized to compensate for API shape.
Validation compares every `sura`/`aya` reference, order, and count against the actual existing
Tanzil metadata, requires 6,236 rows per language, rejects missing or duplicate keys, empty text,
dropped footnotes, invalid UTF-8, duplicate JSON fields, nonstandard references, unsafe transport,
and unexpected source metadata. Publisher catalogs are fetched before and after each complete
language acquisition. A version or catalog change during the run blocks the import rather than
mixing versions. SHA-256 receipts cover every original response and rights/editorial evidence.

Successful output is copied without changing publisher bytes into
`app/src/main/assets/meanings/` and `docs/source-evidence/meanings/`. Version numbers are read
from the actual acquired publisher catalog, not from a search snippet or an assumed release.
Acquisition receipts and originals provide the release auditor with concrete reviewer/permission
evidence; no local human approval is fabricated.

The complete acquisition succeeded in [GitHub Actions run 37679874540](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37679874540)
at source commit `e1b25ad3e13c5596c4ed718225e2f4449899fd38`, starting
`2026-10-07T20:09:33.960234+00:00`. Artifact `11508477703` contains 238 files totaling
20,254,774 original/uncompressed bytes. Its ZIP SHA-256 is
`7504ffdceabb7562811a59fdd0498db2f1ba90b35497e74118847a4d882a5ac0`.
The locally imported [meaning manifest](../app/src/main/assets/meanings/manifest.json) has SHA-256
`a3de6839fbcc54056c3c2cc528fa865fb7569846d2a59c2f4f2f4e9f9b7dd7e1`.
The [acquisition receipt](source-evidence/meanings/acquisition-receipt.json) records every original
chapter and permission/editorial response hash. Independent archive verification checked the ZIP
digest, all 235 publisher-response receipts, the 229 asset payloads, unchanged before/after source
metadata, and each complete canonical verse sequence before copying source files into the app.
The receipt file itself is pinned to SHA-256
`3af784aa3db8d22a305484da2d97d6add35443994dfa21ef2fc84fa1cc33ee0a`.

`tools/import_meanings.py` supports the separate Python-only publication job. It requires the
actual manifest and receipt SHA-256 pins, verifies the entire unpacked acquisition and canonical
references, refuses symlinks, extra files and conflicting existing source bytes, and copies only
the exact 238 source/evidence files. It replaces only the meanings ledger entry, registering its
229 payload hashes with `PENDING_REVIEW` and null local reviewer/approval fields; unrelated
provenance records are preserved. Acquisition time is never assigned as an approval date.

All 6,236 Arabic rows preserve explicit null footnotes from the original API; English preserves
4,021 empty footnote strings and 2,215 nonempty footnote strings. No religious sentence or footnote
was authored, repaired, translated, or normalized by the importer. The retrieved publisher versions
are verified source metadata; retrieval time is not a fabricated editorial approval date.

Runtime `AndroidMeaningProvider` loads only the locally packaged source for the requested language,
validates manifest scope, hashes and complete Quran reference mapping, and returns a typed unavailable
status on missing/corrupt/unapproved data. It returns no partial catalog and no generated fallback.
Successfully validated catalogs are immutable and cached locally; content works without Internet.

## Validation performed and release boundary

Twelve Python adversarial importer tests pass locally. Ten Android provider tests cover complete loading,
verbatim strings and footnotes, independent language availability, corruption, malformed canonical
mapping, original Arabic null notes, removed notes, draft/untrusted manifests, and missing-source retry.
The packaged-source test compares every displayed meaning and footnote in both complete catalogs
to the actual original source JSON strings, including preserved Arabic null footnotes. Android tests require
the project's non-packaging JVM verification workflow; an APK build is not authorized.

Release readiness still requires integration checks and the existing production provenance gate.
Original publisher review can support approval of unchanged source content when the actual
documentation satisfies that gate. It cannot approve a child explanation, app-written religious
card, or age-specific paraphrase that the publisher never reviewed.
