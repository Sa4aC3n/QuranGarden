# Phase 1 — Quran source boundary

Scope: functional local Quran catalog and source loading, separate from child-owned Room data. The original SPEC-KIT, REQUIREMENTS and MASTER-PROMPT are unchanged. This boundary does not authorize a production release or assert scholarly review.

## Source and packaged files

The importer must obtain the original Uthmani v1.1 text and publisher metadata directly from Tanzil. The publisher's license/copyright comments remain in the complete original file. Acquisition records, form/license evidence and original SHA-256 values belong to the source research artifacts; they must not be invented by the runtime loader.

The app reads only these bundled assets:

- `quran/tanzil-uthmani.txt`: publisher UTF-8 `surah|ayah|verbatimText`, including the original notice comments.
- `quran/quran-data.xml`: publisher UTF-8 XML metadata, including ordered `sura` entries with `index`, `ayas`, `start`, `name` and `tname`.
- `quran/manifest.json`: acquisition metadata in the following structure. Placeholder hashes below are documentation, never approved payload evidence.

```json
{
  "schemaVersion": 1,
  "contentVersion": "1.1",
  "sourceUrl": "https://tanzil.net",
  "verseCount": 6236,
  "files": {
    "tanzil-uthmani.txt": {"sha256": "<64 lowercase hexadecimal characters>"},
    "quran-data.xml": {"sha256": "<64 lowercase hexadecimal characters>"}
  }
}
```

These assets are religious payloads and must be included in the production content inventory and release checks. The new `quran/` directory must not be used to bypass the existing religious-content gate. Source acquisition, licensing, integrity and the required human review remain separate recorded facts. Matching a manifest proves byte consistency with that manifest; it does not itself establish authenticity or reviewer approval.

## Pure catalog contract

`TanzilQuranParser.parse(textBytes, metadataBytes)` constructs an immutable `QuranCatalog` only after validating:

- Strict UTF-8 decoding; malformed bytes are rejected rather than replaced.
- Exactly 114 uniquely numbered, ordered publisher surah entries with nonempty sourced names and positive verse counts. Publisher `start` offsets, when present, must agree with cumulative counts.
- A unique, continuous, complete sequence of verse keys matching every publisher-declared count. Missing, extra, duplicate and out-of-order keys fail.
- A nonempty verse value for every key. The exact substring after the second separator is retained, including spaces, combining characters and any further separator characters. No trimming, Unicode normalization, religious correction or generated replacement is performed.
- No DTD or entity declaration in XML; external resolution is rejected. Optional JAXP hardening is attempted without requiring factory features unavailable on Android. Transport line endings and `#` copyright/comment lines are parsed without rewriting the source asset.

Public values:

| API | Meaning |
| --- | --- |
| `QuranVerse(key, arabic)` | Source verse value at `AyahKey(surah, ayah)` |
| `SurahInfo(number, nameAr, nameEn, ayahCount)` | Publisher identity and count; `nameEn` is the publisher `tname` transliteration |
| `catalog.surahs` | Immutable publisher-order list |
| `catalog.surah(number)` | Metadata or `null` for an absent number |
| `catalog.verse(key)` | Exact source value or `null` for an absent key |
| `catalog.verses(surah)` | Immutable publisher-order list; empty for an absent surah |
| `catalog.verseCount` | Actual total from the complete parsed payload |

The catalog contains no child ID, progress, parental authorization, generated tafsir or generated English translation. A caller must not interpret the sourced transliteration as a translation of a surah's meaning.

## Android loading contract

`AndroidQuranProvider(context.assets).load()` performs asset I/O on `Dispatchers.IO`. It requires schema version 1, content version 1.1, the exact Tanzil source URL, the 6236 verse count and two correctly formed lowercase SHA-256 fields. Both file hashes are checked before parsing. The parsed total must also be 6236. Asset size limits constrain corrupted inputs.

It returns `QuranLoadResult.Available(catalog, provenance)` only after those checks. A successful immutable catalog is cached in memory; concurrent calls are serialized. It never reads or writes child information, downloads content, alters assets or sends telemetry.

On failure it returns `QuranLoadResult.Unavailable(reason)` with one of `MISSING_ASSET`, `INVALID_MANIFEST`, `CHECKSUM_MISMATCH`, `INVALID_DATA`, or `IO_ERROR`. The UI must show an honest localized content-unavailable state and must not substitute invented verses. Failed loads can be retried; failure is not cached as successful content.

## Verification evidence

Added eight pure JVM parser/catalog tests and six Android-boundary Robolectric tests. All fixtures use clearly labeled synthetic secular values, including an arbitrary 6236-record fixture; their counts/names are not canonical metadata. They cover exact source preservation, CRLF/comment handling, immutable lookup, absent/duplicate/out-of-order/extra keys, count/offset/name validation, malformed UTF-8/keys/text, XML external declaration rejection, checksum mismatch, incomplete content despite a matching hash, unapproved manifest source/version, missing assets/retry, successful caching and trailing manifest data.

Source acquisition and Kotlin/Android test execution are recorded separately by CI. The existence of these tests is not evidence that official payload acquisition, Android execution or editorial review has completed.

## Timed audio and foreground playback

`AndroidAyahAudio(context)` exposes `state: StateFlow<AyahAudioState>`, `suspend initialize(QuranCatalog)`, `isAvailable(AyahKey)`, and main-thread `play(AyahKey)`, `pause()`, `stop()` and `release()` controls. The default state is `LOADING`. State records availability, buffering/playing/paused/ended/error status, the current canonical key, sourced reciter/edition names, source link, an explicit network requirement and current connection/error status. It contains no child identity and does not award mastery.

The packaged source boundary requires `audio/mp3quran-manifest.json` and 114 unchanged `audio/timings/NNN.json` files. The manifest identifies the exact publisher reciter/read and chapter URLs and records each timing file's SHA-256. The loader permits only HTTPS MP3Quran host URLs, fixed local timing paths and a complete chapter set. Every positive timing key must match the Quran catalog's per-chapter count. Millisecond intervals must be nonnegative, have positive canonical duration, fit player time conversion and follow a nonoverlapping publisher order. An optional single initial `ayah=0` row remains in the original asset and is excluded from canonical playback.

No interval is guessed or repaired. A missing/corrupt chapter, mismatched checksum, invalid interval or incomplete canonical mapping makes the whole audio catalog unavailable. This matters in practice: acquisition found invalid end/start bounds in the first publisher read considered and must select a different source read only after validating its actual full timing responses.

On an explicit valid play action, Media3 requests the manifest's original chapter URL and applies the source start/end milliseconds through `MediaItem.ClippingConfiguration`. No chapter audio is requested at startup or merely by loading metadata. The controller checks a validated internet connection before requesting streaming, distinguishes unavailable metadata from offline/network/playback failures, handles audio focus and headphone removal, and releases the player explicitly. This increment is network streaming; it does not provide or claim a persistent offline recording cache. Publisher timing boundaries and successful playback do not constitute a tajweed/recitation assessment.

The application requires Android's ordinary `INTERNET` and `ACCESS_NETWORK_STATE` permissions. It requires no microphone, storage, location or playback service permission. The owner must stop playback on background, profile changes, navigation away from listening/seeing, and before recall/connect checks so an unseen audio assist cannot continue.

Five pure synthetic timing-validator tests and six Robolectric timing-loader tests cover introduction exclusion, exact bounds, complete/unique/ordered coverage, invalid durations/overlap, corrupt hashes, missing files, fractional values, unsafe URLs and path traversal. Runtime Media3 playback, streaming availability, lifecycle integration and Android test execution require separate evidence; metadata tests alone do not establish that a device played a recording correctly.
