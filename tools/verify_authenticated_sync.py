#!/usr/bin/env python3
"""Read-only two-session preflight; never claims two Android device acceptance.

Bearer tokens are read with getpass, kept in memory, and never reported. This
tool cannot create accounts, send mail, write snapshots, refresh, revoke, or
delete. Those acceptance steps remain explicitly NOT_RUN.
"""
from __future__ import annotations

import argparse
import base64
from datetime import datetime, timezone
import getpass
import http.client
import json
from pathlib import Path
import sys
import urllib.error
import urllib.request
import uuid

from verify_supabase_http import CheckFailure, MAX_RESPONSE_BYTES, public_opener, read_project

PENDING = ["encrypted_snapshot_round_trip", "stale_revision_conflict",
           "other_parent_isolation", "refresh_rotation", "logout_revocation",
           "confirmed_account_deletion", "two_android_devices"]


def session_id(token: str) -> str:
    """Only distinguish sessions; the server /user endpoint verifies identity."""
    try:
        part = token.split(".")[1]
        claims = json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))
        value = claims["session_id"]
        if not isinstance(value, str) or not value or len(value) > 128:
            raise ValueError()
        return value
    except (ValueError, KeyError, IndexError, TypeError, UnicodeError):
        raise CheckFailure("invalid_session_identifier") from None


def session_get(project, token: str, path: str, *, rpc: bool = False, opener=None):
    if not token or len(token) > 16384 or any(c.isspace() for c in token):
        raise CheckFailure("invalid_session_token")
    request = urllib.request.Request(project.origin + path,
        data=b"{}" if rpc else None, method="POST" if rpc else "GET",
        headers={"apikey": project.publishable_key, "Authorization": "Bearer " + token,
                 "Content-Type": "application/json", "Accept": "application/json",
                 "Accept-Encoding": "identity"})
    response = None
    try:
        try:
            response = (opener or public_opener()).open(request, timeout=15)
        except urllib.error.HTTPError as failure:
            response = failure
        if response.getcode() != 200:
            raise CheckFailure("authenticated_request_rejected")
        raw = response.read(MAX_RESPONSE_BYTES + 1)
        if len(raw) > MAX_RESPONSE_BYTES:
            raise CheckFailure("response_limit_exceeded")
        result = json.loads(raw)
        if result is not None and not isinstance(result, dict):
            raise CheckFailure("invalid_authenticated_response")
        return result
    except (OSError, http.client.HTTPException, urllib.error.URLError):
        raise CheckFailure("network_request_failed") from None
    except (ValueError, UnicodeError):
        raise CheckFailure("invalid_authenticated_response") from None
    finally:
        if response is not None:
            response.close()


def verify_sessions(project, tokens, *, opener=None):
    report = {"schemaVersion": 1, "checkedAt": datetime.now(timezone.utc).isoformat(),
              "status": "failed", "scope": "two_authenticated_http_sessions_read_only",
              "androidDeviceAcceptance": "NOT_RUN", "checks": [],
              "remaining": {name: "NOT_RUN" for name in PENDING}}
    try:
        if len(tokens) != 2 or session_id(tokens[0]) == session_id(tokens[1]):
            raise CheckFailure("two_independent_sessions_required")
        identities = [session_get(project, token, "/auth/v1/user", opener=opener)
                      for token in tokens]
        if any(not isinstance(user, dict) or not isinstance(user.get("id"), str)
               or not user["id"] or user.get("is_anonymous") is not False
               or not user.get("email_confirmed_at")
               for user in identities):
            raise CheckFailure("confirmed_parent_identity_required")
        if identities[0]["id"] != identities[1]["id"]:
            raise CheckFailure("same_parent_required")
        report["checks"].append({"name": "same_parent_independent_sessions", "passed": True})
        # Metadata only: never retrieve encrypted payloads or child/family contents.
        families = [session_get(project, token, "/rest/v1/rpc/qg_remote_family",
                                rpc=True, opener=opener) for token in tokens]
        for family in families:
            if family is not None:
                if set(family) != {"family_id"} or not isinstance(family["family_id"], str):
                    raise CheckFailure("invalid_remote_metadata_contract")
                try:
                    uuid.UUID(family["family_id"])
                except ValueError:
                    raise CheckFailure("invalid_remote_metadata_contract") from None
        if families[0] != families[1]:
            raise CheckFailure("remote_metadata_changed_or_mismatch")
        report["checks"].append({"name": "same_remote_metadata", "passed": True,
                                  "backupPresent": bool(families[0])})
        report["status"] = "passed_read_only_preflight"
    except CheckFailure as failure:
        report["error"] = failure.identifier
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--read-only-session-checks", action="store_true")
    args = parser.parse_args()
    if not args.read_only_session_checks:
        report = {"schemaVersion": 1, "status": "NOT_RUN",
                  "reason": "explicit_read_only_session_mode_not_selected",
                  "remaining": {name: "NOT_RUN" for name in PENDING}}
    else:
        try:
            if not sys.stdin.isatty():
                raise CheckFailure("hidden_terminal_required")
            project = read_project(args.root.resolve())
            tokens = [getpass.getpass("Parent session A bearer (hidden): "),
                      getpass.getpass("Parent session B bearer (hidden): ")]
            report = verify_sessions(project, tokens)
        except (CheckFailure, EOFError, KeyboardInterrupt):
            report = {"schemaVersion": 1, "status": "failed", "error": "preflight_unavailable"}
    print(json.dumps(report, indent=2))
    return 0 if report["status"] in {"NOT_RUN", "passed_read_only_preflight"} else 1


if __name__ == "__main__":
    raise SystemExit(main())
