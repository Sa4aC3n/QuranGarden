# Additional trusted reciter — pre-implementation audit

Date: 2026-10-13. Scope: G08 source acquisition only, following REQUIREMENTS, SPEC-KIT and MASTER-PROMPT. Original contracts, religious assets and approval ledger remain unchanged.

The existing reader is official MP3Quran timed read 123. An additional reader needs fresh publisher permission evidence, an exact complete Hafs reciter/server match, exact chapter MP3 links from the publisher directory and all 114 unchanged timing responses covering all 6,236 canonical positive ayahs. A declaration of 114 chapters or an Al-Fatihah preflight pass alone is insufficient. Rejected reads 1 and 118 must not be repaired or renumbered.

The [official MP3Quran policy](https://www.mp3quran.net/ar/privacy) was rechecked through the connected web tool today. Its rights section still permits developers to copy/use its materials and links. This is publisher permission evidence; no Creative Commons licence or independent recording-rights approval is invented. The [official API documentation](https://www.mp3quran.net/eng/api) identifies the timed-read endpoints. Its historical example servers are not current identity evidence.

Candidate IDs 112, 54, 53, 74, 31 and 5 have unique complete Hafs/server matches in the preserved original October 7 metadata. Their identities must be confirmed again from fresh API bytes. The official [Minshawi page](https://www.mp3quran.net/ar/minsh), [Sudais page](https://www.mp3quran.net/ar/sds) and [Minshawi CDN directory](https://cdn.mp3quran.net/audio/muhammad-minshawi/r1/) remain available. The web extractor could not fetch the raw timing endpoints, so no additional canonical mapping has yet been established.

The original acquisition helper's preferred-read preflight may fall back to another reader, including the existing read 123. The additional-reader helper will instead try only the explicit bounded candidate order, exclude read 123, retain every rejected publisher response and diagnostic, and continue after a failed full mapping. It will emit a runtime manifest only for the first wholly valid additional reader.

Acquisition runs only in GitHub Actions using the existing HTTPS allowlist, request timeouts, size limits and four-worker timing fetch. Original Tanzil metadata bytes are checked against the established SHA-256 before deriving canonical counts. No MP3 recording is fetched. No Android package, paid service, runtime asset import or provenance approval is performed.

Evidence is an artifact with exact source bytes, request URLs and per-file hashes. A bounded compressed transport copy may be emitted as machine-readable base64 log chunks when at most 20 MiB, enabling authenticated retrieval without altering original bytes. The archive index identifies every enclosed file. Incomplete acquisition is a failing result, with explicit `PENDING` human editorial/playback review.

Verification will cover exclusion/fallback prevention, missing publisher permission, strict source identity, complete and incomplete canonical maps, unchanged rejected boundaries, all-candidate rejection, byte/hash-preserving evidence transport, bounded transport and refusal of unsafe output paths. Source acquisition success remains separate from recording byte integrity and actual playback review.

## Implemented source-only helper

`tools/acquire_additional_reciter.py` implements this bounded acquisition. It does not modify the original acquisition script. Only explicit candidate IDs are attempted; read 123 is refused even when requested explicitly. A failed Fatihah or later chapter retains its exact bytes, gets a rejection diagnostic, and advances to the next requested candidate. Fresh policy is required before requesting reciter/timing metadata. The saved canonical metadata is the previously acquired, SHA-256-pinned original file.

Actions invocation:

```text
python3 tools/acquire_additional_reciter.py --output /tmp/additional-reciter-artifacts --emit-log-payload
```

`--candidate-read ID` may be repeated up to six times to select a specific deterministic order. Complete evidence must fit both the 128 MiB uncompressed transport limit and the 20 MiB base64 log limit before any chunk is printed. Log transport consists of `QG_ADDITIONAL_RECITER_TRANSPORT` JSON, consecutively numbered `QG_ADDITIONAL_RECITER_PART` chunks and a `QG_ADDITIONAL_RECITER_END` digest. Its ZIP contains original bytes, the acquisition manifest and a separate per-file SHA-256 transport index. Neither permission nor acquisition records grant project-specific human editorial approval.

Local verification: 21 dedicated synthetic, network-free tests passed; the complete Python suite passed 165 tests. Source baseline, no-APK workflow audit and whitespace checks passed. These checks establish helper behavior only. Actual additional-reader publisher acquisition and playback review remain pending; no additional reader has yet been activated.
