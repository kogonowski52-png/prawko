#!/usr/bin/env python3
"""Stage single-file Zdajko media for a static HTTPS host and test the published endpoints."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import re
import shutil
import stat
import sys
import tempfile
from urllib.error import HTTPError, URLError
from urllib.request import build_opener, Request
from zipfile import BadZipFile, ZipFile

from build_media_packs import ASSET, MAX_CATALOG_BYTES, MAX_FILES, MAX_FILE_BYTES, MAX_PACK_BYTES
from prepare_play_catalog import BASE_URL, INDEX_LIMIT, VERSION, index_entries, read_bounded, unique_fields, validate_release
from verify_play_release import NoRedirect


ASSET_COUNT = 3003
APACHE_CONFIG = """Options -Indexes
AddType image/jpeg .jpg
AddType video/mp4 .mp4
<IfModule mod_headers.c>
    <FilesMatch "\\.(jpg|mp4)$">
        Header set Cache-Control "public, max-age=31536000, immutable"
        Header set X-Content-Type-Options "nosniff"
    </FilesMatch>
</IfModule>
"""


def paths_in(catalog: dict) -> set[str]:
    return {
        medium["assetPath"]
        for question in catalog["questions"]
        for medium in question["media"]
        if medium["assetPath"] is not None
    }


def extract_pack(source: Path, expected_digest: str, expected_paths: set[str], output: Path, seen: set[str]) -> int:
    if source.is_symlink() or not source.is_file() or not 0 < source.stat().st_size <= MAX_PACK_BYTES:
        raise ValueError(f"Brak prawidłowej paczki {source.name}.")
    with source.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != expected_digest:
            raise ValueError(f"SHA-256 paczki {source.name} różni się od spisu.")
        stream.seek(0)
        with ZipFile(stream) as archive:
            entries = archive.infolist()
            if not entries or entries[0].filename != "manifest.json" or len(entries) > MAX_FILES + 2:
                raise ValueError(f"Nieprawidłowa zawartość paczki {source.name}.")
            if len({item.filename for item in entries}) != len(entries):
                raise ValueError(f"Paczka {source.name} zawiera powtórzone wpisy.")
            if any(item.flag_bits & 1 or stat.S_ISLNK(item.external_attr >> 16) for item in entries):
                raise ValueError(f"Paczka {source.name} zawiera zaszyfrowany plik lub dowiązanie.")
            if not 0 < entries[0].file_size <= INDEX_LIMIT:
                raise ValueError(f"Nieprawidłowy rozmiar manifestu paczki {source.name}.")
            with archive.open(entries[0]) as manifest_stream:
                manifest = json.loads(manifest_stream.read(INDEX_LIMIT + 1), object_pairs_hook=unique_fields)
            pack_id = source.name.removeprefix(VERSION + "-").removesuffix(".zip")
            files = manifest["files"]
            if (manifest["schemaVersion"] != 1 or manifest["datasetVersion"] != VERSION
                    or manifest["packId"] != pack_id or not isinstance(files, list) or not 1 <= len(files) <= MAX_FILES):
                raise ValueError(f"Nieprawidłowy manifest paczki {source.name}.")
            sizes = {}
            for entry in files:
                name, size = entry["path"], entry["sizeBytes"]
                if (not isinstance(name, str) or not ASSET.fullmatch(name) or name not in expected_paths
                        or name in sizes or name in seen or type(size) is not int or not 0 < size <= MAX_FILE_BYTES):
                    raise ValueError(f"Nieprawidłowa ścieżka, duplikat lub rozmiar w manifeście {source.name}.")
                sizes[name] = size
            if sum(sizes.values()) > MAX_PACK_BYTES:
                raise ValueError(f"Paczka {source.name} przekracza limit po rozpakowaniu.")
            members = {}
            for item in entries[1:]:
                if item.filename == "media/" and item.is_dir() and item.file_size == 0:
                    continue
                if item.is_dir() or sizes.get(item.filename) != item.file_size:
                    raise ValueError(f"Niezadeklarowany plik lub nieprawidłowy rozmiar w {source.name}.")
                members[item.filename] = item
            if members.keys() != sizes.keys():
                raise ValueError(f"W paczce {source.name} brakuje zadeklarowanych plików.")
            for name, member in members.items():
                target = output / name
                digest = hashlib.sha256()
                remaining = sizes[name]
                with archive.open(member) as asset, target.open("xb") as destination:
                    while chunk := asset.read(min(1024 * 1024, remaining + 1)):
                        remaining -= len(chunk)
                        if remaining < 0:
                            raise ValueError(f"Nieprawidłowy rozmiar pliku w {source.name}.")
                        digest.update(chunk)
                        destination.write(chunk)
                if remaining or digest.hexdigest() != target.stem:
                    raise ValueError(f"SHA-256 lub rozmiar pliku w {source.name} jest nieprawidłowy.")
                seen.add(name)
    return sum(sizes.values())


def stage(catalog: dict, sums: Path, index_sha: str, output: Path) -> None:
    raw_index = read_bounded(sums, INDEX_LIMIT)
    entries = index_entries(raw_index)
    if hashlib.sha256(raw_index).hexdigest() != index_sha.lower():
        raise ValueError("SHA-256 spisu nie odpowiada zatwierdzonej wersji.")
    paths = paths_in(catalog)
    if len(paths) != ASSET_COUNT:
        raise ValueError(f"Katalog musi wskazywać {ASSET_COUNT} osobnych plików.")
    if output.exists():
        raise ValueError("Wskaż nowy folder wyjściowy.")
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = Path(tempfile.mkdtemp(prefix=".zdajko-www-", dir=output.parent))
    try:
        (temporary / "media").mkdir()
        seen = set()
        total = 0
        for position, (name, digest) in enumerate(sorted(entries.items()), start=1):
            total += extract_pack(sums.parent / name, digest, paths, temporary, seen)
            print(f"Sprawdzono {position}/{len(entries)} paczek.", flush=True)
        if seen != paths:
            raise ValueError(f"Brakuje {len(paths - seen)} plików wskazanych przez katalog.")
        (temporary / "media" / ".htaccess").write_text(APACHE_CONFIG, encoding="ascii", newline="\n")
        temporary.rename(output)
    finally:
        if temporary.exists():
            shutil.rmtree(temporary)
    print(f"Do publikacji: {len(seen)} plików ({total / 1024**3:.2f} GiB) w {output / 'media'}.")


def probe_asset(path: str, mime: str, *, range_request: bool, quiet: bool = False) -> None:
    if not ASSET.fullmatch(path):
        raise ValueError("Niedozwolona ścieżka multimediów.")
    headers = {"Accept-Encoding": "identity", "User-Agent": "Zdajko-media-check"}
    if range_request:
        headers["Range"] = "bytes=0-4095"
    request = Request(BASE_URL + path, headers=headers)
    kind = "MP4" if range_request else "JPG"
    try:
        with build_opener(NoRedirect).open(request, timeout=20) as response:
            if response.status != (206 if range_request else 200) or response.headers.get_content_type() != mime:
                raise ValueError(f"{kind}: niewłaściwy status lub Content-Type.")
            if "immutable" not in response.headers.get("Cache-Control", "").lower() or response.headers.get("Content-Encoding", "identity") != "identity":
                raise ValueError(f"{kind}: nieprawidłowe nagłówki pamięci podręcznej lub kodowania.")
            limit = 4096 if range_request else MAX_FILE_BYTES
            length = int(response.headers.get("Content-Length", "0"))
            if not 1 <= length <= limit:
                raise ValueError(f"{kind}: nieprawidłowy Content-Length.")
            body = response.read(length + 1)
            if len(body) != length:
                raise ValueError(f"{kind}: odpowiedź jest niepełna.")
            if range_request:
                match = re.fullmatch(r"bytes 0-(\d+)/(\d+)", response.headers.get("Content-Range", ""))
                if not match or not length <= int(match[2]) <= MAX_FILE_BYTES or int(match[1]) + 1 != length or length != min(4096, int(match[2])) or body[4:8] != b"ftyp":
                    raise ValueError("MP4: nieprawidłowy Content-Range lub nagłówek filmu.")
            elif not body.startswith(b"\xff\xd8") or hashlib.sha256(body).hexdigest() != Path(path).stem:
                raise ValueError("JPG: treść nie zgadza się z oczekiwanym obrazem.")
    except HTTPError as error:
        raise ValueError(f"{kind}: serwer udostępniania plików zwrócił HTTP {error.code}.") from None
    except (OSError, URLError):
        raise ValueError(f"{kind}: połączenie z serwerem przez HTTPS nie powiodło się.") from None
    if not quiet:
        print(f"{kind}: poprawny HTTPS, {'zakres HTTP 206' if range_request else 'SHA-256'} oraz nagłówki.")


def probe(catalog: dict) -> None:
    enabled = catalog.get("enabledCategories")
    paths = sorted(paths_in(catalog) if enabled is None else primary_paths(catalog, set(enabled)))
    failed = []
    for extension, mime in ((".jpg", "image/jpeg"), (".mp4", "video/mp4")):
        try:
            path = next(value for value in paths if value.endswith(extension))
            probe_asset(path, mime, range_request=extension == ".mp4")
        except (ValueError, StopIteration) as error:
            failed.append(str(error) or f"Brak materiału {extension} w katalogu.")
    if failed:
        raise ValueError(" ".join(failed))


def verify_full_asset(path: str) -> None:
    request = Request(BASE_URL + path, headers={"Accept-Encoding": "identity", "User-Agent": "Zdajko-media-check"})
    with build_opener(NoRedirect).open(request, timeout=30) as response:
        length = int(response.headers.get("Content-Length", "0"))
        mime = "image/jpeg" if path.endswith(".jpg") else "video/mp4"
        if (response.status != 200 or not 1 <= length <= MAX_FILE_BYTES or
                response.headers.get_content_type() != mime or response.headers.get("Content-Encoding", "identity") != "identity"):
            raise ValueError("Niepoprawna odpowiedź podczas pełnej kontroli SHA-256.")
        digest = hashlib.sha256()
        remaining = length
        while remaining:
            chunk = response.read(min(1024 * 1024, remaining))
            if not chunk:
                raise ValueError("Przerwano pobieranie przed sprawdzeniem SHA-256.")
            digest.update(chunk)
            remaining -= len(chunk)
        if response.read(1) or digest.hexdigest() != Path(path).stem:
            raise ValueError("SHA-256 na serwerze różni się od nazwy pliku.")


def audit_assets(paths: set[str], full_mp4: set[str] = frozenset()) -> list[dict]:
    def check(path):
        video = path.endswith(".mp4")
        try:
            probe_asset(path, "video/mp4" if video else "image/jpeg", range_request=video, quiet=True)
            if path in full_mp4 and video:
                verify_full_asset(path)
            return None
        except (ValueError, OSError, URLError) as error:
            return {"path": path, "error": str(error)}

    with ThreadPoolExecutor(max_workers=8) as executor:
        return [failure for failure in executor.map(check, sorted(paths)) if failure is not None]


def primary_paths(catalog: dict, categories: set[str]) -> set[str]:
    return {
        item["assetPath"] for question in catalog["questions"] if categories.intersection(question["categories"])
        for item in question["media"] if item["role"] == "QUESTION" and item["assetPath"] is not None
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    upload = commands.add_parser("prepare", help="Przygotuj folder media do przesłania na hosting")
    upload.add_argument("--sums", type=Path, required=True)
    upload.add_argument("--index-sha256", required=True)
    upload.add_argument("--output", type=Path, required=True)
    upload.add_argument("--catalog", type=Path, required=True)
    upload.add_argument("--catalog-sha256", required=True)
    for command, help_text in (
        ("probe", "Sprawdź po jednym JPG i MP4 z hostingu"),
        ("audit", "Sprawdź każdy główny materiał aktywnych nowych kategorii"),
    ):
        check = commands.add_parser(command, help=help_text)
        check.add_argument("--catalog", type=Path, required=True)
        check.add_argument("--catalog-sha256", required=True)
    args = parser.parse_args(argv)
    try:
        catalog = validate_release(read_bounded(args.catalog, MAX_CATALOG_BYTES), args.catalog_sha256.lower())
        if args.command == "prepare":
            stage(catalog, args.sums, args.index_sha256, args.output)
        elif args.command == "probe":
            probe(catalog)
        else:
            enabled = set(catalog.get("enabledCategories", ["B"])) - {"B"}
            if enabled:
                paths = primary_paths(catalog, enabled)
                failures = audit_assets(paths)
                if failures:
                    raise ValueError(f"{len(failures)} z {len(paths)} głównych materiałów jest niedostępnych. "
                                     f"Przykład: {failures[0]['path']} ({failures[0]['error']})")
                print(f"Sprawdzono {len(paths)} głównych materiałów dla {', '.join(sorted(enabled))}.")
    except (OSError, ValueError, TypeError, KeyError, BadZipFile) as error:
        print(f"Sprawdzanie multimediów przerwane. {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
