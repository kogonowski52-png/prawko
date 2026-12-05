#!/usr/bin/env python3
"""Check release inputs and compare the finished bundle with the approved Zdajko configuration."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import build_opener, HTTPRedirectHandler, Request
from xml.etree import ElementTree as XML
from zipfile import BadZipFile, ZipFile

from prepare_play_catalog import BASE_URL, INDEX_LIMIT, SHA256, validate_index, validate_release
from import_questions import MAX_BUNDLE_BYTES
from sign_catalog_test import java_tool
from road_signs_catalog import ASSET_ROOT as SIGN_ASSET_ROOT, validate_bundle as validate_road_signs
from theory_course import DEFAULT_ASSETS, verify_pack as validate_theory_pack


APP_ID = "pl.prawko.app"
APP_LABEL = "Zdajko"
CATALOG_ASSET = "base/assets/catalog/questions.json"
BUNDLE_ASSETS = {CATALOG_ASSET, "base/assets/licenses/dm_sans_ofl.txt"}
THEORY_FILES = frozenset({
    "explanations.json", "lessons.json", "topics-questions.json",
    "lessons/manewry-01.json", "lessons/pierwszenstwo-01.json",
    "lessons/podstawy-01.json", "lessons/postoj-01.json",
    "lessons/predkosc-01.json", "lessons/skrzyzowania-01.json",
    "lessons/uczestnicy-01.json", "lessons/znaki-01.json",
})
THEORY_ROOT = "base/assets/theory/"
THEORY_ASSETS = {THEORY_ROOT + name for name in THEORY_FILES}
ANDROID = "{http://schemas.android.com/apk/res/android}"
VERSION_NAME = re.compile(r"[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}")
REQUIRED_PERMISSIONS = {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"}
BILLING_PERMISSION = "com.android.vending.BILLING"
REMINDER_PERMISSIONS = {"android.permission.POST_NOTIFICATIONS", "android.permission.RECEIVE_BOOT_COMPLETED"}
ALLOWED_PERMISSIONS = REQUIRED_PERMISSIONS | REMINDER_PERMISSIONS | {BILLING_PERMISSION, f"{APP_ID}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, new_url):
        return None


def config() -> dict[str, str]:
    required = {
        "PRAWKO_PLAY_CATALOG_URL": "sekret z prywatnym adresem HTTPS pliku questions.json",
        "PRAWKO_PLAY_CATALOG_SHA256": "SHA-256 zatwierdzonego questions.json",
        "PRAWKO_MEDIA_INDEX_SHA256": "SHA-256 oryginalnego SHA256SUMS",
        "PRAWKO_PLAY_PRIVACY_URL": "publiczny adres HTTPS polityki prywatności",
        "PRAWKO_PLAY_UPLOAD_CERT_SHA256": "SHA-256 certyfikatu przesyłania Google Play",
    }
    values = {name: os.environ.get(name, "").strip() for name in required}
    missing = [f"{name} ({required[name]})" for name, value in values.items() if not value]
    if os.environ.get("PRAWKO_PLAY_SIGNING_CONFIGURED") != "true":
        missing.append("PRAWKO_PLAY_UPLOAD_SIGNING (osobny klucz przesyłania Play)")
    if os.environ.get("PRAWKO_PLAY_RIGHTS_CONFIRMED") != "true":
        missing.append("potwierdzenie praw do katalogu i mediów w formularzu Run workflow")
    if missing:
        if os.environ.get("GITHUB_ACTIONS") == "true":
            fields = ", ".join(setting.partition(" (")[0] for setting in missing)
            print(f"::error title=Brak konfiguracji wydania Zdajko::{fields}")
        raise ValueError("Skonfiguruj wydanie zgodnie z dokumentacją etapu 10. Brakuje:\n- " + "\n- ".join(missing))
    for name in ("PRAWKO_PLAY_CATALOG_SHA256", "PRAWKO_MEDIA_INDEX_SHA256", "PRAWKO_PLAY_UPLOAD_CERT_SHA256"):
        values[name] = values[name].lower()
        if not SHA256.fullmatch(values[name]):
            raise ValueError(f"{name} musi zawierać 64 cyfry szesnastkowe.")
    return values


def fetch(url: str, *, name: str, limit: int, allow_query: bool = False) -> tuple[bytes, str]:
    try:
        location = urlsplit(url)
        if (location.scheme != "https" or not location.hostname or location.username is not None
                or location.fragment or (not allow_query and location.query) or any(c.isspace() for c in url)):
            raise ValueError
    except ValueError:
        raise ValueError(f"{name}: użyj bezpośredniego adresu HTTPS.") from None

    # This URL can carry a read-only access token. Keep it out of errors and workflow output.
    try:
        request = Request(url, headers={"Accept-Encoding": "identity", "User-Agent": "Zdajko-release-check"})
        with build_opener(NoRedirect).open(request, timeout=30) as response:
            if response.status != 200 or response.headers.get("Content-Encoding", "identity").lower() != "identity":
                raise ValueError(f"{name}: nieobsługiwana odpowiedź serwera.")
            content = response.read(limit + 1)
            media_type = response.headers.get_content_type()
    except HTTPError as error:
        raise ValueError(f"{name}: serwer zwrócił HTTP {error.code}.") from None
    except (OSError, URLError, ValueError) as error:
        raise ValueError(f"{name}: odczyt przez HTTPS nie powiódł się.") from None
    if not 0 < len(content) <= limit:
        raise ValueError(f"{name}: rozmiar odpowiedzi poza dozwolonym zakresem.")
    return content, media_type


def prepare(directory: Path) -> None:
    settings = config()
    index, _ = fetch(BASE_URL + "SHA256SUMS", name="Spis multimediów", limit=INDEX_LIMIT)
    if validate_index(index) != settings["PRAWKO_MEDIA_INDEX_SHA256"]:
        raise ValueError("SHA256SUMS z autofence.pl różni się od lokalnego spisu.")
    policy, media_type = fetch(settings["PRAWKO_PLAY_PRIVACY_URL"], name="Polityka prywatności", limit=256 * 1024)
    if media_type != "text/html" or b"zdajko" not in policy.lower() or b"UZUPELNIJ_" in policy:
        raise ValueError("Polityka prywatności musi być opublikowaną stroną HTML Zdajko z danymi wydawcy.")
    catalog, _ = fetch(settings["PRAWKO_PLAY_CATALOG_URL"], name="Katalog pytań", limit=MAX_BUNDLE_BYTES, allow_query=True)
    approved = validate_release(catalog, settings["PRAWKO_PLAY_CATALOG_SHA256"])
    directory.mkdir(parents=True, exist_ok=True)
    with (directory / "questions.json").open("xb") as output:
        output.write(catalog)
    enabled = approved.get("enabledCategories", ["B"])
    print(f"Sprawdzono katalog, spis 60 paczek B i publiczną politykę prywatności. Dostępne kategorie: {', '.join(enabled)}.")


def inspect_manifest(manifest: XML.Element, code: int, version_name: str) -> None:
    if manifest.get("package") != APP_ID or manifest.get(ANDROID + "versionCode") != str(code):
        raise ValueError("Bundle ma nieprawidłowy identyfikator lub versionCode.")
    if manifest.get(ANDROID + "versionName") != version_name:
        raise ValueError("Bundle ma nieprawidłowy versionName.")
    sdk = manifest.find("uses-sdk")
    if sdk is None or sdk.get(ANDROID + "targetSdkVersion") != "36":
        raise ValueError("Wydanie Play musi mieć targetSdk 36.")
    application = manifest.find("application")
    if (application is None or application.get(ANDROID + "label") != APP_LABEL
            or application.get(ANDROID + "debuggable") == "true" or application.get(ANDROID + "testOnly") == "true"
            or application.get(ANDROID + "usesCleartextTraffic") != "false"):
        raise ValueError("Oczekiwano wydania Zdajko z wyłączonym debugowaniem i ruchem HTTP.")
    permissions = {entry.get(ANDROID + "name") for entry in manifest if entry.tag.startswith("uses-permission")}
    needs_billing = tuple(map(int, version_name.split("."))) >= (1, 3, 0)
    required = REQUIRED_PERMISSIONS | ({BILLING_PERMISSION} if needs_billing else set())
    if not required <= permissions <= ALLOWED_PERMISSIONS:
        raise ValueError("Wydanie ma nieprawidłowy zestaw uprawnień Androida.")
    if needs_billing:
        library = next((entry for entry in application.findall("meta-data")
                        if entry.get(ANDROID + "name") == "com.google.android.play.billingclient.version"), None)
        if library is None or library.get(ANDROID + "value") != "9.1.0":
            raise ValueError("Wydanie wymaga Google Play Billing Library 9.1.0.")


def verify_theory_assets(archive, catalog):
    # The release's exact editorial files must be present and byte-identical
    # to the reviewed source checkout. No arbitrary theory assets are allowed.
    for name in sorted(THEORY_FILES):
        expected = (DEFAULT_ASSETS / "theory" / name).read_bytes()
        with archive.open(THEORY_ROOT + name) as stream:
            actual = stream.read(len(expected) + 1)
        if actual != expected:
            raise ValueError(f"Plik teorii w AAB różni się od zatwierdzonego źródła: {name}")
    expected_signs = (DEFAULT_ASSETS / "road-signs" / "catalog.json").read_bytes()
    with archive.open(SIGN_ASSET_ROOT + "catalog.json") as stream:
        if stream.read(len(expected_signs) + 1) != expected_signs:
            raise ValueError("Katalog znaków w AAB różni się od źródła teorii.")
    report = validate_theory_pack(DEFAULT_ASSETS / "theory",
                                  {q["id"]: q for q in catalog["questions"]},
                                  DEFAULT_ASSETS / "road-signs")
    print(f"Sprawdzono teorię {report['version']}: {report['lessons_verified']} lekcji, "
          f"{report['explanations_verified']} wyjaśnień i {len(THEORY_FILES)} plików.")


def inspect_bundle(bundle: Path, bundletool: Path, sha: str, code: int, version_name: str) -> None:
    if not 1 <= code <= 2_100_000_000 or not VERSION_NAME.fullmatch(version_name):
        raise ValueError("Niepoprawne versionCode lub versionName.")
    java = [java_tool("java"), "-jar", str(bundletool)]
    subprocess.run([*java, "validate", f"--bundle={bundle}"], check=True, stdout=subprocess.DEVNULL)
    data = subprocess.check_output([*java, "dump", "manifest", f"--bundle={bundle}"], encoding="utf-8")
    inspect_manifest(XML.fromstring(data), code, version_name)
    options = json.loads(subprocess.check_output([*java, "dump", "config", f"--bundle={bundle}"], encoding="utf-8"))
    if options.get("optimizations", {}).get("uncompressNativeLibraries", {}).get("alignment") != "PAGE_ALIGNMENT_16K":
        raise ValueError("Nieprawidłowe wyrównanie bibliotek natywnych dla stron pamięci 16 KB.")
    with ZipFile(bundle) as archive:
        entries = [name for name in archive.namelist() if not name.endswith("/") and "/assets/" in name]
        assets = set(entries)
        if len(entries) != len(assets):
            raise ValueError("AAB zawiera zduplikowane pliki assets.")
        has_theory = tuple(map(int, version_name.split("."))) >= (1, 9, 0)
        expected = BUNDLE_ASSETS | (THEORY_ASSETS if has_theory else set())
        actual = {name for name in assets if not name.startswith(SIGN_ASSET_ROOT)}
        if actual != expected:
            raise ValueError("Bundle powinien zawierać zatwierdzone katalogi i licencję kroju pisma jako jedyne pliki assets. "
                             f"Brakujące: {sorted(expected - actual)}; nadmiarowe: {sorted(actual - expected)}.")

        signs = validate_road_signs(archive)
        if signs is not None:
            print(f"Sprawdzono katalog znaków {signs['version']}: {signs['signs']} znaków i {signs['graphics']} grafik.")
        with archive.open(CATALOG_ASSET) as stream:
            catalog = stream.read(MAX_BUNDLE_BYTES + 1)
        if len(catalog) > MAX_BUNDLE_BYTES:
            raise ValueError("Katalog w AAB przekracza limit rozmiaru.")
        approved = validate_release(catalog, sha)
        if has_theory:
            if signs is None:
                raise ValueError("Wydanie z teorią wymaga katalogu znaków.")
            verify_theory_assets(archive, approved)
    print(f"Sprawdzono AAB {APP_ID}, {version_name} ({code}), API 36 i zgodność katalogu w pakiecie.")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    staging = commands.add_parser("prepare")
    staging.add_argument("--directory", required=True, type=Path)
    bundle = commands.add_parser("verify")
    bundle.add_argument("aab", type=Path)
    bundle.add_argument("--bundletool", required=True, type=Path)
    bundle.add_argument("--catalog-sha256", required=True)
    bundle.add_argument("--version-code", required=True, type=int)
    bundle.add_argument("--version-name", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            prepare(args.directory)
        else:
            inspect_bundle(args.aab, args.bundletool, args.catalog_sha256.lower(), args.version_code, args.version_name)
    except (OSError, ValueError, TypeError, KeyError, BadZipFile, subprocess.CalledProcessError, XML.ParseError) as error:
        print(f"Weryfikacja wydania przerwana. {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
