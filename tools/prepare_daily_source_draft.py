#!/usr/bin/env python3
"""Copy pinned original sources into 365 provisional editorial slots, never app content."""

import argparse
import csv
import hashlib
import io
import json
from pathlib import Path

import acquire_sources
import verify_content

QURAN_TEXT = "app/src/main/assets/quran/tanzil-uthmani.txt"
QURAN_METADATA = "app/src/main/assets/quran/quran-data.xml"
MEANINGS_MANIFEST = "app/src/main/assets/meanings/manifest.json"
STATUS = "DRAFT_NOT_APPLICATION_CONTENT"


def encoded(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def prepare(root: Path, destination: Path) -> dict:
    root = root.resolve(strict=True)
    destination = destination.absolute()
    if any(path.is_symlink() for path in (destination, *destination.parents)):
        raise ValueError("Output symlinks are forbidden")
    destination = destination.resolve()
    if destination.exists():
        raise ValueError("Output already exists; choose a new draft directory")
    if destination.is_relative_to(root) and "src" in destination.relative_to(root).parts:
        raise ValueError("Editorial drafts must stay outside every Android source set")

    ledger_bytes = (root / "content/provenance.json").read_bytes()
    ledger = acquire_sources.parse_json(ledger_bytes)
    errors = []
    approved = verify_content.verified_owner_approvals(root, ledger["datasets"], errors)
    if errors or approved != set(verify_content.OWNER_APPROVAL_SOURCES):
        raise ValueError("The exact original-source owner approval and all byte pins must pass first")
    by_id = {row["id"]: row for row in ledger["datasets"]}
    pins = {item["path"]: item["sha256"] for row in ledger["datasets"] for item in row["payloads"]}
    quran_body = verify_content.owner_approval_read(root, QURAN_TEXT)
    _, counts = acquire_sources.parse_metadata(verify_content.owner_approval_read(root, QURAN_METADATA))
    notice, _ = acquire_sources.validate_quran_text(quran_body, counts)
    manifest = acquire_sources.parse_json(verify_content.owner_approval_read(root, MEANINGS_MANIFEST))
    # Only source record delimiters are removed. No scientific text, meaning,
    # diacritic, footnote or publisher metadata is rewritten or completed.
    verses = []
    for line in quran_body.decode("utf-8-sig").split("\n"):
        line = line.removesuffix("\r")
        if line and not line.startswith("#"):
            chapter, ayah, text = line.split("|", 2)
            verses.append((int(chapter), int(ayah), text))
    chapter_cache = {}
    slots = []
    for position, (chapter, ayah, text) in enumerate(verses[:365], 1):
        original_meanings = {}
        for language in ("ar", "en"):
            metadata = manifest["translations"][language]
            entry = metadata["chapters"][str(chapter)]
            relative = "app/src/main/assets/meanings/" + entry["payloadFile"]
            key = language, chapter
            if key not in chapter_cache:
                body = verify_content.owner_approval_read(root, relative)
                if hashlib.sha256(body).hexdigest() != pins[relative] or entry["sha256"] != pins[relative]:
                    raise ValueError("Original meaning source pin mismatch")
                rows = acquire_sources.parse_json(body)["result"]
                if (len(rows) != counts[chapter - 1] or
                        [(int(row["sura"]), int(row["aya"])) for row in rows] !=
                        [(chapter, n) for n in range(1, counts[chapter - 1] + 1)]):
                    raise ValueError("Original meaning source references are incomplete")
                chapter_cache[key] = rows
            original_meanings[language] = {
                "sourceKey": metadata["sourceKey"], "contentVersion": metadata["contentVersion"],
                "title": metadata["title"], "publisher": metadata["publisher"],
                "sourceUrl": metadata["sourceUrl"], "rightsUrl": metadata["rightsUrl"],
                "chapterApiUrl": entry["url"], "payloadPath": relative, "payloadSha256": pins[relative],
                "displayScope": "PARENT_GUIDED_GENERAL_SOURCE_NOT_CHILD_ADAPTED",
                "originalRecord": chapter_cache[key][ayah - 1],
            }
        slots.append({
            "editorialSlot": position, "draftId": f"source-draft-{position:03}",
            "verificationStatus": "DRAFT", "intendedUse": "WHY",
            "selectionStatus": "PROVISIONAL_CANONICAL_ORDER_NOT_REVIEWED_FOR_SUITABILITY",
            "ayahReferences": [{"chapter": chapter, "ayah": ayah}],
            "originalArabic": text, "quranSourcePath": QURAN_TEXT, "quranSourceSha256": pins[QURAN_TEXT],
            "quranSourceVersion": by_id["quran-canonical-text"]["version"],
            "quranSourceUrl": by_id["quran-canonical-text"]["source"]["reference"],
            "originalMeanings": original_meanings,
            "childExplanationAr": "", "childExplanationEn": "", "practicalActionAr": "", "practicalActionEn": "",
            "ageBandMin": None, "ageBandMax": None,
            "reviewer": {"name": None, "approvedAt": None}, "assemblyApprovalInherited": False,
        })
    draft = {
        "schemaVersion": 1, "status": STATUS, "importableLibrary": False,
        "approvedCardsGenerated": 0, "generatedReligiousWording": False,
        "selection": {"strategy": "FIRST_365_CANONICAL_AYAT", "provisional": True,
                      "ageOrContextSuitabilityAssessed": False, "sourceReviewApprovesThisAssembly": False},
        "sourceApproval": {"basis": verify_content.OWNER_APPROVAL_BASIS,
                           "documentPath": verify_content.OWNER_APPROVAL_RECEIPT,
                           "documentSha256": verify_content.OWNER_APPROVAL_RECEIPT_SHA256},
        "sourceProvenanceSha256": hashlib.sha256(ledger_bytes).hexdigest(),
        "copyrightNotices": {"tanzil": notice.decode("utf-8"),
                             "quranEncPermissionFile": "source-terms/quranenc-api-and-permission.html"},
        "sourceInventory": [{"id": by_id[key]["id"], "source": by_id[key]["source"],
                             "version": by_id[key]["version"], "rights": by_id[key]["rights"],
                             "integrity": by_id[key]["integrity"]}
                            for key in ("quran-canonical-text", "trusted-original-meanings")],
        "slots": slots,
    }
    output = {"source-draft.json": encoded(draft), "source-terms/tanzil-notice.txt": notice}
    fields = ["editorialSlot", "verificationStatus", "canonicalReference", "originalArabic", "originalMeaningAr",
              "originalMeaningArFootnotesJson", "originalMeaningEn", "originalMeaningEnFootnotesJson",
              "quranSourceVersion", "quranSourceUrl", "tanzilCopyrightNotice", "arabicMeaningSourceKey",
              "arabicMeaningPublisher", "arabicMeaningVersion", "arabicMeaningApiUrl",
              "englishMeaningSourceKey", "englishMeaningPublisher", "englishMeaningVersion", "englishMeaningApiUrl",
              "childExplanationAr", "childExplanationEn", "practicalActionAr", "practicalActionEn",
              "ageBandMin", "ageBandMax", "reviewerName", "reviewerApprovedAt"]
    stream = io.StringIO(newline="")
    writer = csv.DictWriter(stream, fieldnames=fields)
    writer.writeheader()
    for slot in slots:
        ar, en = slot["originalMeanings"]["ar"], slot["originalMeanings"]["en"]
        ref = slot["ayahReferences"][0]
        writer.writerow({"editorialSlot": slot["editorialSlot"], "verificationStatus": "DRAFT",
                         "canonicalReference": f"{ref['chapter']}:{ref['ayah']}",
                         "originalArabic": slot["originalArabic"], "originalMeaningAr": ar["originalRecord"]["translation"],
                         "originalMeaningEn": en["originalRecord"]["translation"],
                         "originalMeaningArFootnotesJson": json.dumps(ar["originalRecord"]["footnotes"], ensure_ascii=False),
                         "originalMeaningEnFootnotesJson": json.dumps(en["originalRecord"]["footnotes"], ensure_ascii=False),
                         "quranSourceVersion": slot["quranSourceVersion"],
                         "quranSourceUrl": slot["quranSourceUrl"],
                         "tanzilCopyrightNotice": notice.decode("utf-8") if slot["editorialSlot"] == 1 else "",
                         "arabicMeaningSourceKey": ar["sourceKey"], "arabicMeaningPublisher": ar["publisher"],
                         "arabicMeaningVersion": ar["contentVersion"],
                         "arabicMeaningApiUrl": ar["chapterApiUrl"], "englishMeaningSourceKey": en["sourceKey"],
                         "englishMeaningPublisher": en["publisher"], "englishMeaningVersion": en["contentVersion"],
                         "englishMeaningApiUrl": en["chapterApiUrl"]})
    output["source-draft.csv"] = stream.getvalue().encode("utf-8-sig")
    for identifier, name in (("quran-canonical-text", "tanzil-text-license.html"),
                             ("trusted-original-meanings", "quranenc-api-and-permission.html")):
        output["source-terms/" + name] = verify_content.owner_approval_read(root, by_id[identifier]["rights"]["documentPath"])
    output["README.md"] = (
        "# مسودة مصادر365 موضعًا — DRAFT\n\n"
        "هذه مادة عمل للمحرر والمراجع خارج التطبيق، وليست365 بطاقة معتمدة أو مكتبة قابلة للاستيراد. "
        "يضم كل موضع نص الآية من Tanzil ومعناها العربي والإنجليزي الأصليين من QuranEnc، مع سجل الناشر "
        "وحواشيه كاملين دون صياغة دينية مولّدة. ترتيب أول365 آية اختيار تقني مؤقت يبدأ1:1 وينتهي3:72؛ "
        "لا يقرر ملاءمة الموضوع أو السياق أو العمر أو كفاية الآية وحدها.\n\n"
        "اعتماد الأصول السابقة بإقرار المالك لا يعتمد هذا الاختيار أو التجميع أو بطاقة طفل جديدة. "
        "الشرح والفعل العملي باللغتين والعمر وبيانات المراجع فارغة عمدًا. المعاني عامة بإشراف الوالد "
        "وليست صياغة طفل. يختار الإنسان المادة المناسبة وسياقها ثم يحرر ويراجع هذه الحقول وفق مخطط "
        "المكتبة الفعلي؛ لا تحول DRAFT إلى VERIFIED تلقائيًا ولا تنسخ المجلد إلى أصول Android.\n\n"
        "المرجع الحرفي هو source-draft.json؛ جدول CSV يحفظ الحواشي كقيم JSON لتمييز null من النص الفارغ. "
        "وثائق الحقوق الأصلية وإشعار Tanzil محفوظة في source-terms؛ الإشعار كامل أيضًا داخل JSON وفي أول صف CSV. "
        "تبقى نسب المصدر والإصدار والنص "
        "والحواشي ومتابعة تحديث المصدر واجبة. docs/HUMAN-CONTENT-IMPORT.md يوضح الاستيراد اللاحق.\n"
    ).encode("utf-8")
    output["manifest.json"] = encoded({
        "schemaVersion": 1, "status": STATUS, "slots": len(slots), "approvedCardsGenerated": 0,
        "sourceProvenanceSha256": draft["sourceProvenanceSha256"],
        "sourceApprovalReceiptSha256": verify_content.OWNER_APPROVAL_RECEIPT_SHA256,
        "files": {name: {"bytes": len(body), "sha256": hashlib.sha256(body).hexdigest()}
                  for name, body in sorted(output.items())},
    })
    destination.mkdir(parents=True, exist_ok=False)
    for name, body in output.items():
        path = destination / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(body)
    return {"status": STATUS, "slots": len(slots), "approvedCardsGenerated": 0, "files": len(output),
            "manifestSha256": hashlib.sha256(output["manifest.json"]).hexdigest()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = prepare(args.root, args.output_dir)
    except (OSError, ValueError, KeyError, TypeError, acquire_sources.AcquisitionError) as error:
        parser.exit(1, "Source draft not prepared: " + type(error).__name__ + "\n")
    print(json.dumps(result))


if __name__ == "__main__":
    main()
