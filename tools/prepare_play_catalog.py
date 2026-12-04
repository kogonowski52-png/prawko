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
from import_questions import (CATEGORY_CODE, MAX_BUNDLE_BYTES, MAX_BUNDLE_ROWS, MEDIA_COLUMNS, THEORY_CATEGORIES,
                              load_questions, valid_text)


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


def read_catalog(data: bytes, *, source: str, qa: bool = False) -> dict:
    catalog = json.loads(data.decode("utf-8"), object_pairs_hook=unique_fields)
    if isinstance(catalog, dict) and catalog.get("schemaVersion") == 2:
        return validate_all_categories(catalog, source, qa=qa)
    if qa:
        raise ValueError("Zdajko QA wymaga katalogu schemaVersion 2 z listą enabledCategories.")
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


def exam_buckets(questions: list[dict]) -> Counter:
    return Counter(
        (question["type"], question["points"]) for question in questions
        if all(m["role"] != "QUESTION" or m["assetPath"] for m in question["media"])
    )


def missing_primary(questions: list[dict]) -> set[str]:
    return {
        item["originalName"] for question in questions for item in question["media"]
        if item["role"] == "QUESTION" and item["assetPath"] is None
    }


def require_exam_buckets(category: str, questions: list[dict]) -> None:
    available = exam_buckets(questions)
    shortages = [f"{kind}/{points} pkt: {available[kind, points]}/{count}"
                 for (kind, points), count in EXAM_QUOTAS.items() if available[kind, points] < count]
    if shortages:
        raise ValueError(f"{category}: niepełne koszyki egzaminu ({', '.join(shortages)}).")


def has_text(value, maximum, *, label=False):
    return isinstance(value, str) and bool(value.strip()) and valid_text(value, maximum, label=label)


def validate_all_categories(catalog: dict, source: str, *, qa: bool = False) -> dict:
    if set(catalog) != {"schemaVersion", "datasetVersion", "enabledCategories", "source",
                        "sourceReference", "sourceSha256", "questions"}:
        raise ValueError("Niepoprawne pola katalogu wielokategorii.")
    source_sha = catalog["sourceSha256"]
    if (catalog["datasetVersion"] != VERSION or catalog["source"] != source
            or not isinstance(source_sha, str) or not SHA256.fullmatch(source_sha)):
        raise ValueError("Wymagany jest zweryfikowany katalog dla obecnej wersji multimediów.")
    if not has_text(catalog["sourceReference"], 2048):
        raise ValueError("Brak poprawnego opisu źródła.")
    enabled = catalog["enabledCategories"]
    if (not isinstance(enabled, list) or not enabled or not all(code in THEORY_CATEGORIES for code in enabled)
            or len(enabled) != len(set(enabled)) or (not qa and "B" not in enabled)):
        raise ValueError("Niepoprawna lista kategorii dostępnych w wydaniu.")
    questions = catalog["questions"]
    if not isinstance(questions, list) or not 1 <= len(questions) <= MAX_BUNDLE_ROWS:
        raise ValueError("Niepoprawna liczba pytań w katalogu.")
    groups = {category: [] for category in THEORY_CATEGORIES}
    ids = set()
    for question in questions:
        identifier = question["id"]
        prompt = question["prompt"]
        if (not has_text(identifier, 128) or identifier != identifier.strip() or identifier in ids or TEST_LABEL.match(identifier)
                or not has_text(prompt, 8192) or TEST_LABEL.match(prompt)):
            raise ValueError("Katalog zawiera powtórzone, testowe lub niepoprawne pytanie.")
        ids.add(identifier)
        categories = question["categories"]
        if (not isinstance(categories, list) or len(categories) != len(set(categories)) or
                not all(isinstance(code, str) and len(code) <= 16 and CATEGORY_CODE.fullmatch(code) for code in categories)):
            raise ValueError(f"{identifier}: błędna lista kategorii.")
        matched = groups.keys() & set(categories)
        if not matched:
            raise ValueError(f"{identifier}: brak obsługiwanej kategorii.")
        for category in matched:
            groups[category].append(question)
        kind, points = question["type"], question["points"]
        if type(points) is not int or (kind, points) not in EXAM_QUOTAS:
            raise ValueError(f"{identifier}: błędny typ lub punktacja pytania.")
        choices = [question[key] for key in ("optionA", "optionB", "optionC")]
        correct = question["correctAnswer"]
        if ((kind == "BASIC" and (correct not in ("YES", "NO") or any(value is not None for value in choices)))
                or (kind == "SPECIALIST" and (correct not in ("A", "B", "C") or any(not has_text(value, 8192) for value in choices)))):
            raise ValueError(f"{identifier}: niepoprawne odpowiedzi.")
        roles = set()
        for medium in question["media"]:
            path, role = medium["assetPath"], medium["role"]
            if role in roles or role not in dict(MEDIA_COLUMNS).values() or not has_text(medium["originalName"], 1024):
                raise ValueError(f"{identifier}: niepoprawne powiązanie multimediów.")
            roles.add(role)
            if path is not None and (not isinstance(path, str) or not ASSET.fullmatch(path)):
                raise ValueError(f"{identifier}: niedozwolona ścieżka multimediów.")
    if qa:
        if any(not groups[category] for category in enabled):
            raise ValueError("Aktywna kategoria QA musi zawierać pytania.")
        return catalog
    if len(groups["B"]) != QUESTION_COUNT or not all(groups.values()):
        raise ValueError("Katalog musi zachować 2128 pytań B i zawierać pozostałe kategorie teoretyczne.")
    for category in enabled:
        if category != "B" and missing_primary(groups[category]):
            raise ValueError(f"{category}: brakuje wymaganych głównych materiałów.")
        require_exam_buckets(category, groups[category])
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


def require_catalog_checksum(data: bytes, sha: str) -> None:
    if not SHA256.fullmatch(sha) or hashlib.sha256(data).hexdigest() != sha:
        raise ValueError("Suma katalogu różni się od zatwierdzonego SHA-256.")


def validate_release(data: bytes, sha: str) -> dict:
    require_catalog_checksum(data, sha)
    return read_catalog(data, source="VERIFIED_OFFICIAL")


def validate_qa(data: bytes, sha: str) -> dict:
    require_catalog_checksum(data, sha)
    return read_catalog(data, source="VERIFIED_OFFICIAL", qa=True)


def prepare(workbook: Path, source: Path, media_index: Path, destination: Path, *, check_packs: bool = False) -> None:
    data = read_bounded(source, MAX_BUNDLE_BYTES)
    original = json.loads(data.decode("utf-8"), object_pairs_hook=unique_fields)
    source_label = original.get("source") if isinstance(original, dict) else None
    if source_label not in ("DEMO", "VERIFIED_OFFICIAL"):
        raise ValueError("Wskaż questions.json przygotowany przez importer Prawko.")
    catalog = read_catalog(data, source=source_label)
    if catalog["schemaVersion"] != 1:
        raise ValueError("Katalog wszystkich kategorii przygotuj poleceniem tools/prepare_all_categories.py.")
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
    for mode in ("validate", "validate-qa"):
        validate = commands.add_parser(mode)
        validate.add_argument("questions", type=Path)
        validate.add_argument("--sha256", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            prepare(args.xlsx, args.questions, args.sums, args.output_dir, check_packs=args.verify_local_packs)
        else:
            validator = validate_qa if args.command == "validate-qa" else validate_release
            catalog = validator(read_bounded(args.questions, MAX_BUNDLE_BYTES), args.sha256)
            enabled = catalog.get("enabledCategories", ["B"])
            print(f"Zatwierdzony katalog: {len(catalog['questions'])} odrębnych pytań. Dostępne kategorie: {', '.join(enabled)}.")
    except (OSError, ValueError, TypeError, KeyError, BadZipFile) as error:
        target = "QA" if args.command == "validate-qa" else "Play"
        print(f"Nie można przygotować katalogu {target}. {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
