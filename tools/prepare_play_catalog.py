#!/usr/bin/env python3
"""Match the prepared category B catalog to its source workbook before compiling Zdajko."""

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import sys
from zipfile import BadZipFile, ZipFile

from build_media_packs import ASSET, MAX_FILE_BYTES, MAX_FILES, MAX_PACK_BYTES
from import_questions import MAX_BUNDLE_BYTES, load_questions


VERSION = "DEMO-2026-07-B-MEDIA-2"
QUESTION_COUNT = 2128
PACK_COUNT = 60
INDEX_LIMIT = 64 * 1024
BASE_URL = f"https://autofence.pl/prawko-media/{VERSION}/"
SHA256 = re.compile(r"[a-f0-9]{64}")
TEST_LABEL = re.compile(r"^\s*DEMO(?:\b|_)", re.IGNORECASE)
EXAM_QUOTAS = {("BASIC", 3): 10, ("BASIC", 2): 6, ("BASIC", 1): 4,
               ("SPECIALIST", 3): 6, ("SPECIALIST", 2): 4, ("SPECIALIST", 1): 2}


def read_bounded(path: Path, limit: int) -> bytes:
    with path.open("rb") as stream:
        data = stream.read(limit + 1)
    if not 0 < len(data) <= limit:
        raise ValueError(f"Nieprawidłowy rozmiar pliku {path.name}.")
    return data


def unique_fields(pairs):
    fields = dict(pairs)
    if len(fields) != len(pairs):
        raise ValueError("JSON zawiera powtórzone pole.")
    return fields


def read_catalog(data: bytes, *, source: str) -> dict:
    catalog = json.loads(data.decode("utf-8"), object_pairs_hook=unique_fields)
    if not isinstance(catalog, dict) or set(catalog) != {
        "schemaVersion", "datasetVersion", "category", "source", "sourceReference", "sourceSha256", "questions",
    }:
        raise ValueError("Niepoprawne pola katalogu pytań.")
    if catalog["schemaVersion"] != 1 or catalog["category"] != "B" or catalog["datasetVersion"] != VERSION:
        raise ValueError(f"Wymagany jest katalog kategorii B zgodny z paczkami {VERSION}.")
    if catalog["source"] != source:
        raise ValueError("Nieprawidłowe oznaczenie źródła katalogu. Porównaj go z oryginalnym XLSX.")
    if not isinstance(catalog["sourceSha256"], str) or not SHA256.fullmatch(catalog["sourceSha256"]):
        raise ValueError("Brak poprawnej sumy oryginalnego XLSX.")
    questions = catalog["questions"]
    if not isinstance(questions, list) or len(questions) != QUESTION_COUNT:
        raise ValueError(f"Katalog musi zawierać dokładnie {QUESTION_COUNT} pytań.")
    ids = set()
    playable = Counter()
    mappings = 0
    for question in questions:
        identifier, prompt, categories = question["id"], question["prompt"], question["categories"]
        if not isinstance(identifier, str) or not identifier or identifier in ids or TEST_LABEL.match(identifier):
            raise ValueError("Niepoprawny, powtórzony lub testowy identyfikator pytania.")
        if not isinstance(prompt, str) or not prompt.strip() or TEST_LABEL.match(prompt):
            raise ValueError("Katalog zawiera pustą lub testową treść pytania.")
        if not isinstance(categories, list) or "B" not in categories:
            raise ValueError("Znaleziono pytanie spoza kategorii B.")
        ids.add(identifier)
        required_media_available = True
        for media in question["media"]:
            path = media["assetPath"]
            if path is not None and (not isinstance(path, str) or not ASSET.fullmatch(path)):
                raise ValueError("Katalog zawiera niepoprawną ścieżkę multimediów.")
            if media["role"] == "QUESTION":
                required_media_available = path is not None
                mappings += int(path is not None)
        if required_media_available:
            playable[question["type"], question["points"]] += 1
    if not mappings or any(playable[quota] < count for quota, count in EXAM_QUOTAS.items()):
        raise ValueError("Brakuje powiązań mediów lub pytań w grupach potrzebnych do uruchomienia egzaminu.")
    return catalog


def match_workbook(catalog: dict, workbook: Path) -> None:
    report = {"counts": {}, "errors": [], "ignoredSheets": []}
    imported = load_questions(workbook, "B", report)
    if report["sourceSha256"] != catalog["sourceSha256"]:
        raise ValueError("SHA-256 XLSX nie zgadza się z plikiem użytym do przygotowania questions.json.")
    expected = {question["id"]: question for question in imported}
    if len(expected) != QUESTION_COUNT or set(expected) != {question["id"] for question in catalog["questions"]}:
        raise ValueError(f"Numery {QUESTION_COUNT} pytań w JSON i zweryfikowanym imporcie XLSX muszą być identyczne.")
    for question in catalog["questions"]:
        without_paths = {**question, "media": [{**medium, "assetPath": None} for medium in question["media"]]}
        if without_paths != expected[question["id"]]:
            raise ValueError(f"Pytanie {question['id']} różni się od XLSX. Sprawdź treść, odpowiedzi, punktację i nazwy mediów.")


def index_entries(data: bytes) -> dict[str, str]:
    if not 0 < len(data) <= INDEX_LIMIT:
        raise ValueError("Niepoprawny rozmiar SHA256SUMS.")
    entries = {}
    digests = set()
    for line in data.decode("utf-8-sig").splitlines():
        if not line.strip():
            continue
        match = re.fullmatch(r"([a-fA-F0-9]{64})[ \t]+([^ \t]+)", line)
        if match is None or match[2] in entries or match[1].lower() in digests:
            raise ValueError("Niepoprawny lub powtórzony wpis w SHA256SUMS.")
        digest, name = match.groups()
        entries[name] = digest.lower()
        digests.add(digest.lower())
    required = {f"{VERSION}-pack-{number:03d}.zip" for number in range(1, PACK_COUNT + 1)}
    if entries.keys() != required:
        raise ValueError(f"Spis musi zawierać dokładnie {PACK_COUNT} paczek katalogu {VERSION}.")
    return entries


def validate_index(data: bytes) -> str:
    index_entries(data)
    return hashlib.sha256(data).hexdigest()


def verify_local_packs(directory: Path, entries: dict[str, str], catalog: dict) -> int:
    catalog_paths = {
        medium["assetPath"] for question in catalog["questions"] for medium in question["media"]
        if medium["assetPath"] is not None
    }
    installed_paths = set()
    for name, digest in sorted(entries.items()):
        path = directory / name
        if not path.is_file() or not 0 < path.stat().st_size <= MAX_PACK_BYTES:
            raise ValueError(f"Brakuje paczki lub ma nieprawidłowy rozmiar: {name}.")
        with path.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != digest:
                raise ValueError(f"Paczka {name} różni się od sumy w SHA256SUMS.")
        with ZipFile(path) as archive, archive.open("manifest.json") as stream:
            manifest_data = stream.read(INDEX_LIMIT + 1)
            if len(manifest_data) > INDEX_LIMIT:
                raise ValueError(f"Manifest paczki {name} przekracza limit rozmiaru.")
            manifest = json.loads(manifest_data, object_pairs_hook=unique_fields)
            files = manifest["files"]
            pack_id = name.removeprefix(VERSION + "-").removesuffix(".zip")
            if (manifest["schemaVersion"] != 1 or manifest["datasetVersion"] != VERSION
                    or manifest["packId"] != pack_id or not isinstance(files, list) or not 1 <= len(files) <= MAX_FILES):
                raise ValueError(f"Nieprawidłowy manifest paczki {name}.")
            present = {"manifest.json"}
            for entry in files:
                member = entry["path"]
                size = entry["sizeBytes"]
                if (member not in catalog_paths or member in installed_paths
                        or type(size) is not int or not 0 < size <= MAX_FILE_BYTES
                        or archive.getinfo(member).file_size != size):
                    raise ValueError(f"Nieprawidłowe mapowanie multimediów w paczce {name}.")
                present.add(member)
                installed_paths.add(member)
            if sorted(present) != sorted(archive.namelist()):
                raise ValueError(f"Dodatkowe lub powtórzone pliki w paczce {name}.")
    if installed_paths != catalog_paths:
        raise ValueError(f"Brakuje w paczkach {len(catalog_paths - installed_paths)} plików wskazanych przez katalog.")
    return len(installed_paths)


def validate_release(data: bytes, sha: str) -> dict:
    if not SHA256.fullmatch(sha) or hashlib.sha256(data).hexdigest() != sha:
        raise ValueError("Suma katalogu różni się od zatwierdzonego SHA-256.")
    return read_catalog(data, source="VERIFIED_OFFICIAL")


def prepare(workbook: Path, source: Path, media_index: Path, destination: Path, *, check_packs: bool = False) -> None:
    data = read_bounded(source, MAX_BUNDLE_BYTES)
    original = json.loads(data.decode("utf-8"), object_pairs_hook=unique_fields)
    source_label = original.get("source") if isinstance(original, dict) else None
    if source_label not in ("DEMO", "VERIFIED_OFFICIAL"):
        raise ValueError("Wskaż questions.json przygotowany przez importer Prawko.")
    catalog = read_catalog(data, source=source_label)
    match_workbook(catalog, workbook)
    index = read_bounded(media_index, INDEX_LIMIT)
    entries = index_entries(index)
    if check_packs:
        files = verify_local_packs(media_index.parent, entries, catalog)
        print(f"Sprawdzono sumy {len(entries)} paczek oraz mapowania {files} plików multimediów.")
    # Keep every question and its prepared media mapping. Only provenance is updated after the workbook comparison.
    catalog["source"] = "VERIFIED_OFFICIAL"
    catalog["sourceReference"] = "Ministerstwo Infrastruktury, katalog pytań z lipca 2026"
    content = (json.dumps(catalog, ensure_ascii=False, indent=2, sort_keys=True) + "\n").encode("utf-8")
    if len(content) > MAX_BUNDLE_BYTES:
        raise ValueError("Katalog wynikowy przekracza limit aplikacji.")
    destination.mkdir(parents=True, exist_ok=True)
    path = destination / "questions.json"
    with path.open("xb") as output:
        output.write(content)
    print(f"Zapisano {QUESTION_COUNT} pytań do {path}")
    print(f"PRAWKO_PLAY_CATALOG_SHA256={hashlib.sha256(content).hexdigest()}")
    print(f"PRAWKO_MEDIA_INDEX_SHA256={hashlib.sha256(index).hexdigest()}")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    local = commands.add_parser("prepare")
    local.add_argument("--xlsx", required=True, type=Path)
    local.add_argument("--questions", required=True, type=Path)
    local.add_argument("--sums", required=True, type=Path)
    local.add_argument("--output-dir", required=True, type=Path)
    local.add_argument("--rights-confirmed", action="store_true", required=True)
    local.add_argument("--verify-local-packs", action="store_true", help="Sprawdź sumy i mapowania ZIP-ów obok SHA256SUMS")
    validate = commands.add_parser("validate")
    validate.add_argument("questions", type=Path)
    validate.add_argument("--sha256", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            prepare(args.xlsx, args.questions, args.sums, args.output_dir, check_packs=args.verify_local_packs)
        else:
            validate_release(read_bounded(args.questions, MAX_BUNDLE_BYTES), args.sha256)
            print(f"Zatwierdzony katalog: {QUESTION_COUNT} pytań kategorii B.")
    except (OSError, ValueError, TypeError, KeyError, BadZipFile) as error:
        print(f"Nie można przygotować katalogu Play. {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
