#!/usr/bin/env python3
"""Prepare an offline editorial workbook; never generate content or approvals."""

import argparse
import csv
import hashlib
import json
from pathlib import Path


def prepare(root: Path, destination: Path) -> dict:
    root = root.resolve(strict=True)
    destination = destination.resolve()
    assets = root / "app/src/main/assets"
    if destination == assets or assets in destination.parents:
        raise ValueError("Review workbooks must stay outside Android assets")
    schema_path = root / "content/templates/daily-purpose-card-schema.json"
    provenance_path = root / "content/provenance.json"
    schema_bytes = schema_path.read_bytes()
    provenance_bytes = provenance_path.read_bytes()
    schema = json.loads(schema_bytes)
    card = schema["properties"]["cards"]["items"]
    fields = []
    for name in card["required"]:
        specification = card["properties"][name]
        if specification.get("type") == "object":
            fields.extend(name + "." + child for child in specification["required"])
        else:
            fields.append(name)
    provenance = json.loads(provenance_bytes)
    inventory = {
        "schemaVersion": 1,
        "status": "DRAFT_NOT_APPLICATION_CONTENT",
        "schemaSha256": hashlib.sha256(schema_bytes).hexdigest(),
        "provenanceSha256": hashlib.sha256(provenance_bytes).hexdigest(),
        "blankEditorialSlots": 365,
        "approvedCardsGenerated": 0,
        "datasets": [{
            "id": entry["id"], "status": entry["status"],
            "source": entry.get("source"), "version": entry.get("version"),
            "rights": entry.get("rights"),
            "payloadCount": len(entry.get("payloads", [])),
            "reviewer": entry.get("reviewer"),
        } for entry in provenance["datasets"]],
    }
    # Refuse existing output, including an existing empty directory. No input,
    # admission, runtime asset, attestation, or protected contract is modified.
    destination.mkdir(parents=True, exist_ok=False)
    with (destination / "editorial-workbook.csv").open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=["editorialSlot"] + fields)
        writer.writeheader()
        for slot in range(1, 366):
            writer.writerow({"editorialSlot": slot, "verificationStatus": "DRAFT"})
    (destination / "source-inventory.json").write_text(
        json.dumps(inventory, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (destination / "README.md").write_text(
        "# Editorial workbook — DRAFT\n\n"
        "These are 365 blank work slots, not approved cards or an importable library. "
        "No religious wording, age choice, rights grant, reviewer identity or approval was generated. "
        "The CSV fields come from the current library schema. Nested reviewer/rights fields use dotted names.\n\n"
        "Inventory metadata is copied from provenance; its hashes bind the inventory inputs, "
        "not a new independent source audit or human approval. Read docs/CONTENT-REVIEW-HANDOFF-2026-10-14.md "
        "and docs/HUMAN-CONTENT-IMPORT.md in the application repository. Human editors supply the actual "
        "JSON library and evidence. Do not turn DRAFT into VERIFIED without the documented review. "
        "Never copy this workbook into application assets.\n", encoding="utf-8")
    return {"status": inventory["status"], "blankEditorialSlots": 365,
            "approvedCardsGenerated": 0, "files": 3}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = prepare(args.root, args.output_dir)
    except (OSError, ValueError, KeyError) as error:
        parser.exit(1, "Workbook not prepared: " + type(error).__name__ + "\n")
    print(json.dumps(result))


if __name__ == "__main__":
    main()
