#!/usr/bin/env python3
"""Check hosted public configuration and anonymous boundaries without parent accounts.

Only the checked-in publishable key is used. No sign-in, sign-up, email, token,
real family payload, or authenticated deletion request is sent. A rejected RPC
does not prove its authenticated behavior; a 404 does not prove its existence.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass, field
from datetime import datetime, timezone
import http.client
import json
from pathlib import Path
import re
import ssl
import sys
from typing import Any
import urllib.error
import urllib.request


CONFIG_PATH = Path("app/src/main/assets/sync/supabase.json")
MAX_CONFIG_BYTES = 4096
MAX_RESPONSE_BYTES = 64 * 1024
REQUEST_TIMEOUT_SECONDS = 15
PROJECT_ORIGIN = re.compile(r"https://[a-z0-9-]+\.supabase\.co/?")
PUBLISHABLE_KEY = re.compile(r"sb_publishable_[A-Za-z0-9_-]{12,512}")
SAFE_ERROR_CODE = re.compile(r"[A-Z0-9_]{1,32}")
SYNTHETIC_FAMILY_ID = "00000000-0000-4000-8000-000000000000"
# A well-formed envelope header and secular synthetic bytes, never family data.
SYNTHETIC_PAYLOAD = "\\x514745310000000100033450" + "00" * 52
LIMITATIONS = [
    "Anonymous checks do not verify signed-in cross-device sync, email confirmation, logout, or account deletion.",
    "An HTTP 404 rejection does not prove authenticated RPC availability.",
]


class CheckFailure(Exception):
    """Only fixed diagnostic identifiers are retained, never exception causes."""

    def __init__(self, identifier: str, status: int | None = None):
        super().__init__(identifier)
        self.identifier = identifier
        self.status = status


@dataclass(frozen=True)
class PublicProject:
    origin: str
    publishable_key: str = field(repr=False)


class NoRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def _invalid_constant(value: str) -> None:
    raise ValueError("non_json_constant")


def _unique_object(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    result: dict[str, Any] = {}
    for name, value in pairs:
        if name in result:
            raise ValueError("duplicate_json_field")
        result[name] = value
    return result


def _json_object(raw: bytes, identifier: str) -> dict[str, Any]:
    try:
        value = json.loads(raw.decode("utf-8", errors="strict"),
                           object_pairs_hook=_unique_object, parse_constant=_invalid_constant)
    except (UnicodeError, ValueError, RecursionError):
        raise CheckFailure(identifier) from None
    if type(value) is not dict:
        raise CheckFailure(identifier)
    return value


def read_project(root: Path) -> PublicProject:
    path = root / CONFIG_PATH
    try:
        if path.is_symlink() or not path.resolve().is_relative_to(root.resolve()):
            raise CheckFailure("invalid_public_configuration")
        with path.open("rb") as stream:
            raw = stream.read(MAX_CONFIG_BYTES + 1)
    except OSError:
        raise CheckFailure("public_configuration_unavailable") from None
    if len(raw) > MAX_CONFIG_BYTES:
        raise CheckFailure("invalid_public_configuration")
    value = _json_object(raw, "invalid_public_configuration")
    if set(value) != {"url", "publishableKey"}:
        raise CheckFailure("invalid_public_configuration")
    origin, key = value["url"], value["publishableKey"]
    if (type(origin) is not str or len(origin) > 2048 or not PROJECT_ORIGIN.fullmatch(origin)
            or type(key) is not str or not PUBLISHABLE_KEY.fullmatch(key)):
        raise CheckFailure("invalid_public_configuration")
    return PublicProject(origin.rstrip("/"), key)


def public_opener():
    # Default system CA trust is required. Redirects are rejected before a new
    # destination can receive even the public application key.
    return urllib.request.build_opener(
        NoRedirects(), urllib.request.HTTPSHandler(context=ssl.create_default_context()))


def request_object(project: PublicProject, path: str, *, method: str = "GET",
                   body: dict[str, Any] | None = None, private_schema: bool = False,
                   opener=None) -> tuple[int, dict[str, Any]]:
    headers = {"apikey": project.publishable_key, "Accept": "application/json",
               "Accept-Encoding": "identity", "User-Agent": "QuranGarden-public-check/1"}
    payload = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        payload = json.dumps(body, separators=(",", ":")).encode("utf-8")
    if private_schema:
        headers["Accept-Profile"] = "qg_private"
    request = urllib.request.Request(project.origin + path, data=payload, headers=headers, method=method)
    response = None
    status = None
    try:
        try:
            response = (opener or public_opener()).open(request, timeout=REQUEST_TIMEOUT_SECONDS)
        except urllib.error.HTTPError as failure:
            response = failure
        status = response.getcode()
        if type(status) is not int or not 100 <= status <= 599:
            raise CheckFailure("invalid_http_status")
        if 300 <= status <= 399:
            raise CheckFailure("redirect_refused", status)
        raw = response.read(MAX_RESPONSE_BYTES + 1)
        if type(raw) is not bytes or len(raw) > MAX_RESPONSE_BYTES:
            raise CheckFailure("response_limit_exceeded", status)
        try:
            return status, _json_object(raw, "invalid_json_response")
        except CheckFailure as failure:
            raise CheckFailure(failure.identifier, status) from None
    except (OSError, http.client.HTTPException, urllib.error.URLError):
        raise CheckFailure("network_request_failed", status) from None
    finally:
        if response is not None:
            try:
                response.close()
            except (OSError, http.client.HTTPException):
                raise CheckFailure("network_request_failed", status) from None


def _safe_code(value: dict[str, Any]) -> str | None:
    code = value.get("code")
    if code is None:
        return None
    if type(code) is not str or not SAFE_ERROR_CODE.fullmatch(code):
        raise CheckFailure("invalid_error_contract")
    return code


def _auth_flags(value: dict[str, Any]) -> dict[str, bool]:
    external = value.get("external")
    if type(external) is not dict or type(external.get("email")) is not bool:
        raise CheckFailure("invalid_auth_settings_contract")
    flags = {"emailEnabled": external["email"]}
    fields = [
        (external, "anonymous_users", "anonymousUsersEnabled"),
        (value, "disable_signup", "signUpDisabled"),
        (value, "mailer_autoconfirm", "emailAutoConfirm"),
        (value, "phone_autoconfirm", "phoneAutoConfirm"),
    ]
    for source, name, label in fields:
        if name in source:
            if type(source[name]) is not bool:
                raise CheckFailure("invalid_auth_settings_contract")
            flags[label] = source[name]
    return flags


def verify(root: Path, *, opener=None) -> dict[str, Any]:
    report: dict[str, Any] = {
        "schemaVersion": 1,
        "checkedAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "status": "failed",
        "authenticatedChecksPerformed": False,
        "checks": [],
        "limitations": list(LIMITATIONS),
    }
    try:
        project = read_project(root)
    except CheckFailure as failure:
        report["configurationError"] = failure.identifier
        return report
    checks = [
        ("auth_settings", "/auth/v1/settings", "GET", None, False),
        ("anonymous_read_snapshot", "/rest/v1/rpc/qg_read_snapshot", "POST", {}, False),
        ("anonymous_remote_family", "/rest/v1/rpc/qg_remote_family", "POST", {}, False),
        ("anonymous_put_snapshot", "/rest/v1/rpc/qg_put_snapshot", "POST", {
            "p_family_id": SYNTHETIC_FAMILY_ID, "p_payload": SYNTHETIC_PAYLOAD,
            "p_expected_revision": 9223372036854775807,
        }, False),
        ("anonymous_delete_parent_account", "/rest/v1/rpc/qg_delete_parent_account", "POST", {
            "p_family_id": SYNTHETIC_FAMILY_ID,
        }, False),
        ("private_schema_not_exposed", "/rest/v1/encrypted_family_snapshots?select=owner_id&limit=0",
         "GET", None, True),
    ]
    for name, path, method, body, private in checks:
        result: dict[str, Any] = {"name": name, "passed": False, "httpStatus": None, "code": None}
        try:
            status, value = request_object(project, path, method=method, body=body,
                                           private_schema=private, opener=opener)
            result["httpStatus"] = status
            if name == "auth_settings":
                if status != 200:
                    raise CheckFailure("unexpected_auth_status", status)
                result["authFlags"] = _auth_flags(value)
            else:
                result["code"] = _safe_code(value)
                if private:
                    if status != 406 or result["code"] != "PGRST106":
                        raise CheckFailure("private_schema_boundary_not_confirmed", status)
                elif status not in {401, 403, 404}:
                    raise CheckFailure("anonymous_rpc_rejection_not_confirmed", status)
                elif status == 404:
                    result["authenticatedAvailabilityConfirmed"] = False
            result["passed"] = True
        except CheckFailure as failure:
            result["httpStatus"] = failure.status if failure.status is not None else result["httpStatus"]
            result["error"] = failure.identifier
        report["checks"].append(result)
    report["checksPassed"] = sum(check["passed"] for check in report["checks"])
    report["checksTotal"] = len(report["checks"])
    if report["checksPassed"] == report["checksTotal"]:
        report["status"] = "passed"
    return report


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--output", type=Path, default=Path("artifacts/supabase-public-checks.json"))
    args = parser.parse_args(argv)
    report = verify(args.root.resolve())
    output = args.output if args.output.is_absolute() else args.root / args.output
    try:
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    except OSError:
        print("FAIL: hosted public-check report could not be written", file=sys.stderr)
        return 1
    if report["status"] != "passed":
        print("FAIL: Supabase anonymous HTTP checks; see sanitized JSON report", file=sys.stderr)
        return 1
    print("PASS: Supabase anonymous HTTP checks (6/6); authenticated behavior remains unverified")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
