#!/usr/bin/env python3
"""Offline setup status, or an explicitly requested read-only Google Play probe.

This tool cannot create apps, build/upload artifacts, create edits, or publish.
Credentials are obtained by Google's optional google-auth library only after an
explicit request and validated app-created configuration. Never log credentials,
HTTP bodies, token refresh errors, or provider-supplied exception text.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

PACKAGE_NAME = "com.ajilika.qurangarden"
API_ROOT = "https://androidpublisher.googleapis.com/androidpublisher/v3"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
MAX_RESPONSE_BYTES = 262_144
DEFAULT_CONFIG = Path(__file__).resolve().parent.parent / "publishing/google-play.json"


class SetupError(Exception):
    """A safe, locally defined message suitable for CLI output."""


@dataclass(frozen=True)
class PlayConfig:
    package_name: str
    app_created: bool


def load_config(path: Path) -> PlayConfig:
    try:
        raw = path.read_bytes()
        if len(raw) > 65_536:
            raise SetupError("CONFIG_INVALID: configuration exceeds the size limit.")
        data = json.loads(raw.decode("utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        raise SetupError("CONFIG_INVALID: configuration cannot be read as JSON.") from None
    if not isinstance(data, dict) or type(data.get("schema_version")) is not int or data["schema_version"] != 1:
        raise SetupError("CONFIG_INVALID: unsupported configuration schema.")
    package = data.get("package_name")
    if not isinstance(package, str) or not re.fullmatch(r"[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*){2,}", package):
        raise SetupError("CONFIG_INVALID: invalid package name.")
    if package != PACKAGE_NAME:
        raise SetupError("CONFIG_INVALID: package does not match this Android application.")
    if data.get("provider") != "google-play-direct":
        raise SetupError("CONFIG_INVALID: unsupported publishing provider.")
    if type(data.get("app_created")) is not bool:
        raise SetupError("CONFIG_INVALID: app_created must be a boolean.")
    if data.get("publishing_enabled") is not False:
        raise SetupError("CONFIG_INVALID: publishing must remain disabled in this preparation tool.")
    if data.get("future_track") != "internal" or data.get("future_release_status") != "draft":
        raise SetupError("CONFIG_INVALID: future release must remain internal and draft.")
    return PlayConfig(package, data["app_created"])


def connection_url(config: PlayConfig) -> str:
    # Revalidate before constructing a URL, including callers outside the CLI.
    if config.package_name != PACKAGE_NAME:
        raise SetupError("CONFIG_INVALID: package does not match this Android application.")
    return f"{API_ROOT}/applications/{config.package_name}/deviceTierConfigs?pageSize=1"


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req: Any, fp: Any, code: int, msg: str, headers: Any, newurl: str) -> None:
        # Bearer credentials must never follow a redirect to another endpoint.
        return None


def _google_access_token() -> str:
    try:
        import google.auth
        from google.auth.transport.requests import Request
    except ImportError:
        raise SetupError("AUTH_DEPENDENCY_MISSING: install Google's google-auth[requests] in a separate environment.") from None
    try:
        transport = Request()

        def bounded_request(*args: Any, **kwargs: Any) -> Any:
            kwargs["timeout"] = 20
            return transport(*args, **kwargs)

        credentials, _ = google.auth.default(scopes=[SCOPE], request=bounded_request)
        credentials.refresh(bounded_request)
        token = credentials.token
    except Exception:
        raise SetupError("AUTH_UNAVAILABLE: configure Google Application Default Credentials outside the repository.") from None
    if not isinstance(token, str) or not token or any(ord(c) < 33 or ord(c) > 126 for c in token):
        raise SetupError("AUTH_UNAVAILABLE: Google credentials did not supply a valid access token.")
    return token


def probe_connection(
    config: PlayConfig,
    token_loader: Callable[[], str] = _google_access_token,
    opener: Any = None,
) -> dict[str, Any]:
    url = connection_url(config)
    if not config.app_created:
        raise SetupError("PENDING_APP_CREATION_AND_AUTH: create the app in Play Console before checking access.")
    try:
        token = token_loader()
    except SetupError:
        raise
    except Exception:
        raise SetupError("AUTH_UNAVAILABLE: Google credentials could not be loaded.") from None
    if not isinstance(token, str) or not token or any(ord(c) < 33 or ord(c) > 126 for c in token):
        raise SetupError("AUTH_UNAVAILABLE: Google credentials did not supply a valid access token.")
    request = urllib.request.Request(
        url,
        headers={"Authorization": f"Bearer {token}", "Accept": "application/json"},
        method="GET",
    )
    transport = opener if opener is not None else urllib.request.build_opener(_NoRedirect())
    try:
        with transport.open(request, timeout=20) as response:
            if response.status != 200:
                raise SetupError("CONNECTION_UNVERIFIED: Google returned an unexpected response status.")
            body = response.read(MAX_RESPONSE_BYTES + 1)
    except urllib.error.HTTPError as exc:
        code = exc.code
        exc.close()
        messages = {
            401: "AUTH_REJECTED: Google did not accept the credentials.",
            403: "ACCESS_DENIED: check API enablement and app-scoped Play Console permissions.",
            404: "APP_UNAVAILABLE: the package or endpoint is not accessible to this identity.",
        }
        raise SetupError(messages.get(code, "CONNECTION_UNVERIFIED: Google rejected the read-only request.")) from None
    except SetupError:
        raise
    except Exception:
        raise SetupError("CONNECTION_UNVERIFIED: the read-only request could not be completed.") from None
    if len(body) > MAX_RESPONSE_BYTES:
        raise SetupError("CONNECTION_UNVERIFIED: Google response exceeded the size limit.")
    try:
        payload = json.loads(body.decode("utf-8"))
    except (UnicodeError, json.JSONDecodeError):
        raise SetupError("CONNECTION_UNVERIFIED: expected a Google JSON response.") from None
    if not isinstance(payload, dict) or any(key not in {"deviceTierConfigs", "nextPageToken"} for key in payload):
        raise SetupError("CONNECTION_UNVERIFIED: unexpected Google response shape.")
    if "deviceTierConfigs" in payload and (
        not isinstance(payload["deviceTierConfigs"], list)
        or not all(isinstance(item, dict) for item in payload["deviceTierConfigs"])
    ):
        raise SetupError("CONNECTION_UNVERIFIED: unexpected Google response shape.")
    if "nextPageToken" in payload and not isinstance(payload["nextPageToken"], str):
        raise SetupError("CONNECTION_UNVERIFIED: unexpected Google response shape.")
    return {
        "status": "READ_ACCESS_VERIFIED",
        "package_name": config.package_name,
        "method": "GET",
        "endpoint": "applications.deviceTierConfigs.list",
        "publishing_enabled": False,
        "upload_permissions_verified": False,
        "signing_verified": False,
        "note": "Authentication and this read endpoint only; no app edit, upload, or publication occurred.",
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=DEFAULT_CONFIG)
    parser.add_argument("--check-connection", action="store_true", help="Explicitly authenticate and send one read-only Google Play GET request.")
    args = parser.parse_args(argv)
    try:
        config = load_config(args.config)
        if args.check_connection:
            result = probe_connection(config)
        else:
            result = {
                "status": "PENDING_APP_CREATION_AND_AUTH" if not config.app_created else "AUTH_NOT_CHECKED",
                "package_name": config.package_name,
                "app_created": config.app_created,
                "network_requested": False,
                "publishing_enabled": False,
                "connection_verified": False,
            }
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 0
    except SetupError as exc:
        print(str(exc), file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
