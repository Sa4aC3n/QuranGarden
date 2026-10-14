#!/usr/bin/env python3
"""Verify the deployed public policy resources with unauthenticated HTTP only."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import re
import urllib.error
import urllib.request

ORIGIN = "https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages"


def expected_pages(root):
    source = (root / "backend/supabase/functions/qg-public-pages/pages.mjs").read_text(encoding="utf-8")
    values = {}
    for name, route in [("privacyText", "/privacy"), ("deletionText", "/delete-account")]:
        match = re.search(r"^export const " + name + r" = (.+);$", source, re.MULTILINE)
        if match is None:
            raise ValueError("Expected public resource is missing")
        value = json.loads(match.group(1))
        if not isinstance(value, str) or not value:
            raise ValueError("Expected public resource is invalid")
        values[route] = value.encode("utf-8")
    return values


def probe(case):
    name, path, method, status, expected = case
    request = urllib.request.Request(
        ORIGIN + path,
        data=b"" if method == "POST" else None,
        method=method,
        headers={"Accept": "text/plain", "User-Agent": "QuranGarden-public-information-verification/1"},
    )
    try:
        response = urllib.request.urlopen(request, timeout=15)
    except urllib.error.HTTPError as error:
        response = error
    except (OSError, urllib.error.URLError, TimeoutError):
        return {"case": name, "status": "FAIL", "reason": "network_request_failed"}
    with response:
        actual_status = response.code
        headers = response.headers
        body = response.read(128 * 1024 + 1)
    good = actual_status == status and len(body) <= 128 * 1024
    result = {"case": name, "status": "PASS" if good else "FAIL", "httpStatus": actual_status}
    if expected is not None:
        content_type = headers.get("Content-Type", "").lower().replace(" ", "")
        checks = {
            "exactSourceBody": body == expected,
            "plainUtf8": "text/plain" in content_type and "charset=utf-8" in content_type,
            "nosniff": headers.get("X-Content-Type-Options", "").lower() == "nosniff",
            "noFraming": headers.get("X-Frame-Options", "").upper() == "DENY",
            "noActiveContent": "default-src 'none'" in headers.get("Content-Security-Policy", ""),
        }
        result.update({"bodySha256": hashlib.sha256(body).hexdigest(), "bodyBytes": len(body), "checks": checks})
        if not all(checks.values()):
            result["status"] = "FAIL"
    return result


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--root", type=Path, required=True)
    cli.add_argument("--output", type=Path, required=True)
    args = cli.parse_args()
    expected = expected_pages(args.root)
    cases = [
        ("public_privacy_exact", "/privacy", "GET", 200, expected["/privacy"]),
        ("public_deletion_exact", "/delete-account", "GET", 200, expected["/delete-account"]),
        ("public_endpoint_refuses_mutation", "/delete-account", "POST", 405, None),
        ("missing_route", "/not-a-page", "GET", 404, None),
        ("query_refused", "/privacy?probe=verification", "GET", 400, None),
    ]
    with ThreadPoolExecutor(max_workers=5) as pool:
        results = list(pool.map(probe, cases))
    receipt = {
        "schemaVersion": 1,
        "status": "PASS_PUBLIC_HTTP_ONLY" if all(r["status"] == "PASS" for r in results) else "FAIL",
        "origin": ORIGIN,
        "authenticated": False,
        "accountMutation": False,
        "provesEmailDeliveryOrAccountDeletion": False,
        "cases": results,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(receipt))
    return 0 if receipt["status"] == "PASS_PUBLIC_HTTP_ONLY" else 1


if __name__ == "__main__":
    raise SystemExit(main())
