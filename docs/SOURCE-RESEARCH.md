# Official source acquisition research

Research date: 2026-10-07. User explicitly requested a trusted content source.

## Quran Arabic text and canonical metadata

[Tanzil's official download page](https://tanzil.net/download/) identifies its latest text as version 1.1, published February 2021. [The publisher's text license](https://tanzil.net/docs/Text_License) permits verbatim app distribution, labels the license Creative Commons Attribution 3.0, forbids modifying the text, and requires the publisher notice, visible Tanzil attribution and a link to Tanzil so users can track updates. Preserve these conditions together; do not treat the license label as permission to rewrite verse strings.

[Official metadata documentation](https://tanzil.net/docs/Quran_Metadata) identifies metadata version 1.0 and directly links [quran-data.xml](https://tanzil.net/res/text/metadata/quran-data.xml). Acquisition must verify the actual XML publisher/version/license attributes before using it. All chapter names, counts and boundaries must be read from that source, never generated or transcribed from model memory.

`tools/acquire_sources.py` runs only in GitHub Actions. It fetches the actual official download form, validates its HTTPS publisher action and offered Uthmani/numbered-text options, records the exact method and fields, and preserves the downloaded text bytes, metadata XML and license HTML as a review artifact. It refuses unsupported publisher-form/schema changes. It checks all 114 ordered chapters and 6,236 continuous nonempty verse keys against the per-chapter counts and offsets in the official XML. SHA-256 values identify the bytes acquired; they do not independently prove religious authenticity. No publisher-signed whole-file SHA-256 publication was established in this research.

The initial acquisition run's saved official HTML establishes the current form action as `/pub/download/index.php`, with no declared HTTP method, meaning GET under HTML form rules. The script honors that freshly fetched form, including its default pause/sajdah/tatweel options, instead of assuming the historical unofficial downloader's POST `/pub/download/download.php` behavior. Both known publisher action paths remain checked explicitly.

The artifact's extracted copyright-notice file supplements the unchanged notice inside the raw text. Parsing record delimiters must never normalize, shorten or rewrite verse strings. Acquisition does not approve editorial content, grant permissions beyond the publisher's actual statement, modify the production provenance ledger, or import assets automatically.

## Recitation source

[MP3Quran's official policy](https://www.mp3quran.net/ar/privacy) contains a publisher permission statement allowing visitors and developers to use its material and links. [Its official developer documentation](https://www.mp3quran.net/eng/api/) describes reciter metadata, the available recordings and timed reads. This is an actual source permission statement; it is not a named Creative Commons license for all underlying recordings.

Acquisition preserves the policy and official API responses:

- `https://www.mp3quran.net/api/v3/reciters?language=ar&rewaya=1`
- `https://www.mp3quran.net/api/v3/ayat_timing/reads`

The selected metadata row must declare Hafs, all 114 source chapters, and an HTTPS server on the publisher's domain. Names, identifiers, editions and server URLs remain the publisher's values. An exact server match to a timed-read entry is preferred. No audio recording is downloaded, bundled, checksummed or approved by this script. Actual streaming, audio manifests, canonical ayah mappings, timing validation, optional downloads and recording integrity remain subsequent implementation work. An introductory `ayah=0` timing row must not become an additional canonical Quran verse.

[EveryAyah](https://everyayah.com/recitations_ayat.html) publishes MP3/ZIP links and MD5 listings, but this research did not establish a publisher permission page. Public accessibility and another project's permissive software license are insufficient evidence for recording distribution rights.

## Other content and approval limits

[Quran Foundation's current developer terms](https://api-docs.quran.foundation/legal/developer-terms/) distinguish audio URLs from underlying recordings and restrict ordinary API caching. Content Sync's storage exception does not itself authorize prepackaged Quran databases or build-time bundles. Do not replace the Tanzil acquisition with an unreviewed Quran Foundation API dump.

No verified child-appropriate meanings, daily purpose cards, translator permissions or human editorial approval have been acquired. The acquisition manifest explicitly records editorial review as `PENDING`, with no invented reviewer or approval date. Production promotion stays blocked until the original requirements are satisfied. A trusted publisher's review can be described as publisher review; it must not be represented as a new human review performed for this project.

Default artifact output is `/tmp/source-artifacts`. Partial publisher evidence may be retained for diagnosis, but any nonzero acquisition result must be treated as blocked. If optional audio evidence fails, the manifest labels it `INCOMPLETE`; a successful Quran acquisition does not imply verified audio.

The artifact's `quran/` directory contains `tanzil-uthmani.txt`, `quran-data.xml` and `manifest.json`, matching the future Android asset names. The small runtime manifest records schema/version/source URL, the actual verse count and both acquired-file SHA-256 values. It establishes runtime byte identity and contains no editorial approval fields. The separate acquisition manifest retains the full request, permission and pending-review evidence.

## Completed Arabic acquisition

The corrected acquisition completed successfully in [Actions run 37584652196](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37584652196) at commit `bf6ee51973896a53f6c4fcfc9014dc666f5e3032`. Artifact `11465607862` was downloaded through the authenticated GitHub connector. Its ZIP SHA-256, `d90b71e3bdc9b0e1ce6ef7dddd0c0de176d809f8cb8d1e28f19d74e54a8ff1e9`, matched the GitHub artifact digest, and every manifest-listed file hash was checked again locally before import.

- Arabic text v1.1 SHA-256: `6933e133dd56db778c801bf738848454e43648105a151e8d84d86a7cae39ec5f`.
- Official metadata v1.0 SHA-256: `8867c1d88191472adec9db694b3cd9f135b1a2ef580574d32cf888dcb22c5c7a`.
- Both source structure checks passed again locally: 114 chapters, 6,236 ordered nonempty verses, exact canonical per-chapter counts and offsets from the official XML.

Byte-exact assets are in `app/src/main/assets/quran/`. Original form, permission and API snapshots, the publisher's copyright-notice extraction and acquisition manifest are preserved in `docs/source-evidence/2026-10-07/`. The raw Quran text retains the original complete publisher copyright block. Source acquisition and parser integrity are established; a project-specific human editorial approval remains pending.

The first official reciter and timed-read responses selected source read `1`, إبراهيم الأخضر, حفص عن عاصم, with the same exact publisher server `https://cdn.mp3quran.net/audio/ibrahim-akhdar/r1/`. [The complete timing acquisition](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37585108347) retrieved all 114 arrays, but correctly rejected three source intervals: the last ayahs in chapters 19 and 36 ended before their start, and chapter 93 ayah 10 had zero duration. Those publisher values were never repaired or used for playback. Exact selection/validation diagnostics remain in `docs/source-evidence/2026-10-07-rejected-read-1/`; the full raw responses are retained in Actions artifact `11465239030`.

The retry explicitly selects official timed read `118`, whose fresh publisher response identifies محمود خليل الحصري, حفص عن عاصم, at `https://cdn.mp3quran.net/audio/mahmoud-husary/r1/`. The script requires that this ID still exists and has a unique complete Hafs/server match in the fresh API responses. It fetches all 114 source timing arrays and obtains exact MP3 links from that publisher directory, without downloading recordings. It emits an audio runtime manifest only when every canonical ayah has a valid, ordered, non-overlapping source interval; introductory `ayah=0` records remain excluded. Any missing chapter, malformed interval or conflicting source identity blocks the complete audio mapping. Playback, recording byte integrity and offline downloads are separate checks.

[Read 118 acquisition](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37585384197) obtained all 114 arrays and validated 113 complete canonical chapters. Its Al-Fatihah timing array has keys `0` through `6`; the supported Tanzil canonical chapter has keys `1` through `7`. With introductory zero rows excluded, that source lacks a complete canonical mapping. The script correctly retained `INCOMPLETE` status and emitted no audio runtime manifest. Original selected-source metadata, validation diagnostics and the unchanged Al-Fatihah array remain in `docs/source-evidence/2026-10-07-rejected-read-118/`. Source keys were never reassigned by guess, and no fabricated boundary was substituted.

## Complete canonical audio metadata acquired

The bounded fresh-source preflight selected official timed read123, مشاري العفاسي / حفص عن عاصم - مرتل. [Acquisition run37616804150](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37616804150) at a030a37d758c0189135e45d459dd475eaee0f91e validated every chapter and all6,236 original positive ayah intervals. No source keys or boundaries were repaired. Artifact11479901719 ZIP SHA256 d60982d5e1158937693b131802f9ef0013ba3ea37b7e8f6987b0208a7f4d051f matched its GitHub digest; all recorded file hashes were rechecked before import. The previously imported Tanzil payloads match this acquisition byte-for-byte.

Runtime assets `app/src/main/assets/audio/` contain115 files: the source-derived runtime manifest and114 unchanged timing JSON arrays. Original policy, reciter/read responses, exact CDN directory, chapter list, preflight and acquisition records are preserved in `docs/source-evidence/2026-10-07-audio/`. Recording MP3 bytes were not downloaded or bundled. Media3 streams only upon explicit playback; Quran text and mutable learning data remain local/offline. Runtime integrity tests verify actual source mappings, without connecting to the CDN. Human playback review, recording byte integrity, offline downloads and the final production release remain separate uncompleted checks.
