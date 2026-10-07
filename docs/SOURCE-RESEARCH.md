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
