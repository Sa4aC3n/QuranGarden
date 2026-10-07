# Source meanings: permission, editorial evidence, and display scope

Research date: 2026-10-07. No generated scripture, translation, explanation, vocabulary definition,
religious ruling, or child paraphrase is used by this implementation.

## Selected original sources

| Language | Official QuranEnc key | Original publisher | Scope |
| --- | --- | --- | --- |
| Arabic | `arabic_mokhtasar` | Tafsir Center for Quranic Studies | Original concise Al-Mukhtasar explanation, unchanged |
| English | `english_rwwad` | Rowwad Translation Center | Original published translation of meanings and footnotes, unchanged |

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

Runtime `AndroidMeaningProvider` loads only the locally packaged source for the requested language,
validates manifest scope, hashes and complete Quran reference mapping, and returns a typed unavailable
status on missing/corrupt/unapproved data. It returns no partial catalog and no generated fallback.
Successfully validated catalogs are immutable and cached locally; content works without Internet.

## Validation performed and release boundary

Eight Python adversarial importer tests pass locally. Eight Android provider tests cover complete loading,
verbatim strings and footnotes, independent language availability, corruption, malformed canonical
mapping, removed notes, draft/untrusted manifests, and missing-source retry. Android tests require
the project's non-packaging JVM verification workflow; an APK build is not authorized.

Release readiness still requires integration checks and the existing production provenance gate.
Original publisher review can support approval of unchanged source content when the actual
documentation satisfies that gate. It cannot approve a child explanation, app-written religious
card, or age-specific paraphrase that the publisher never reviewed.
