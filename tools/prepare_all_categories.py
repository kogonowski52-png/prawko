#!/usr/bin/env python3
"""Stage the July 2026 multi-category catalog, upload additions, and verify them before activation."""

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from uuid import uuid4

from build_media_packs import ASSET, MAX_FILE_BYTES
from catalog_media import resolve_media
from import_questions import MAX_BUNDLE_BYTES, THEORY_CATEGORIES, load_questions, write_json
from prepare_play_catalog import (
    VERSION, exam_buckets, match_workbook, missing_primary, read_bounded, read_catalog,
    require_exam_buckets, validate_all_categories,
)
from prepare_web_media import audit_assets, primary_paths


def media_index(catalog):
    names = {}
    for question in catalog["questions"]:
        for item in question["media"]:
            path = item["assetPath"]
            if path is not None:
                old = names.setdefault(item["originalName"], path)
                if old != path:
                    raise ValueError(f"Niejednoznaczne dotychczasowe mapowanie: {item['originalName']}.")
    return names


def inventory(questions, report, paths, additions, media_report):
    def names(group, only_primary=False):
        return {item["originalName"] for q in group for item in q["media"] if not only_primary or item["role"] == "QUESTION"}

    def breakdown(values):
        return dict(sorted(Counter(Path(name).suffix.lower() for name in values).items()))

    for category, counts in report["categories"].items():
        group = [question for question in questions if category in question["categories"]]
        primary = names(group, only_primary=True)
        counts["primaryNames"] = len(primary)
        counts["missingPrimary"] = len(primary - paths.keys())
        counts["examBucketsWithMapping"] = {
            f"{kind}:{points}": count for (kind, points), count in sorted(exam_buckets(group).items())
        }
    all_names = names(questions)
    report["media"] = {
        "originalNames": len(all_names),
        "primaryNames": len(names(questions, only_primary=True)),
        "mappedFiles": breakdown(set(paths.values())),
        "newFiles": breakdown(additions),
        "missingNames": breakdown(all_names - paths.keys()),
        "missingPrimaryNames": breakdown(names(questions, only_primary=True) - paths.keys()),
        "zip": media_report,
    }


def stage(workbook, base, output, archives, ffmpeg):
    if output.exists():
        raise ValueError("Wybierz nowy folder wyjściowy.")
    legacy = read_catalog(read_bounded(base, MAX_BUNDLE_BYTES), source="VERIFIED_OFFICIAL")
    if legacy["schemaVersion"] != 1:
        raise ValueError("Wskaż zatwierdzony katalog B z wersji 1.3, aby zachować adresy plików.")
    match_workbook(legacy, workbook)
    report = {"sheet": "katalog", "counts": {}, "errors": []}
    questions = load_questions(workbook, None, report)
    if report["sourceSha256"] != legacy["sourceSha256"]:
        raise ValueError("Skoroszyt zmienił się pomiędzy odczytami.")
    paths = media_index(legacy)
    previous = set(paths.values())
    original_names = {item["originalName"] for question in questions for item in question["media"]}
    output.parent.mkdir(parents=True, exist_ok=True)
    temp = Path(tempfile.mkdtemp(prefix=".prawko-media-", dir=output.parent))
    try:
        extra, zip_details = resolve_media(
            original_names - paths.keys(), archives,
            output_dir=temp, prepare=bool(archives), rights_confirmed=True, ffmpeg=ffmpeg,
        )
        additions = {path for path in extra.values() if path not in previous}
        for path in set(extra.values()) & previous:
            (temp / path).unlink()
        for path in set(additions):
            if (temp / path).stat().st_size > MAX_FILE_BYTES:
                (temp / path).unlink()
                additions.remove(path)
                zip_details["failures"].append({"path": path, "message": "Powyżej limitu 64 MiB odtwarzacza."})
        paths.update({name: path for name, path in extra.items() if path in additions or path in previous})
        for question in questions:
            for item in question["media"]:
                item["assetPath"] = paths.get(item["originalName"])
        catalog = {
            "schemaVersion": 2, "datasetVersion": VERSION, "enabledCategories": ["B"],
            "source": "VERIFIED_OFFICIAL", "sourceReference": legacy["sourceReference"],
            "sourceSha256": report["sourceSha256"], "questions": questions,
        }
        validate_all_categories(catalog, "VERIFIED_OFFICIAL")
        inventory(questions, report, paths, additions, zip_details)
        catalog_file = temp / "questions.json"
        write_json(catalog_file, catalog)
        read_bounded(catalog_file, MAX_BUNDLE_BYTES)
        write_json(temp / "import-report.json", report)
        write_json(temp / "upload-manifest.json", sorted(additions))
        temp.replace(output)
    finally:
        if temp.exists():
            shutil.rmtree(temp)
    print(f"Zapisano {len(questions)} odrębnych pytań oraz raport w {output}. Wstępnie dostępna kategoria B.")
    return report


def upload_paths(folder):
    manifest = json.loads(read_bounded(folder / "upload-manifest.json", MAX_BUNDLE_BYTES))
    if not isinstance(manifest, list) or len(manifest) != len(set(manifest)) or any(not ASSET.fullmatch(path) for path in manifest):
        raise ValueError("Niepoprawny manifest publikacji.")
    return set(manifest)


def publish(folder, destination, web_root):
    if not re.fullmatch(r"[A-Za-z0-9._-]+@[A-Za-z0-9.-]+", destination):
        raise ValueError("Wskaż konto SFTP w postaci użytkownik@serwer.")
    if not re.fullmatch(r"/?(?:[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+", web_root) or {"..", "."} & set(web_root.split("/")):
        raise ValueError("Wskaż katalog WWW bez spacji i bez segmentów . lub ...")
    items = sorted(upload_paths(folder))
    if not items:
        raise ValueError("Brak nowych plików do publikacji.")
    for path in items:
        file = folder / path
        if file.is_symlink() or not file.is_file() or not 0 < file.stat().st_size <= MAX_FILE_BYTES:
            raise ValueError(f"Niepoprawny przygotowany plik: {path}.")
        with file.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != file.stem:
                raise ValueError(f"Plik nie zgadza się z nazwą SHA-256: {path}.")
    commands = [f"cd {web_root}/prawko-media/{VERSION}/media"]
    suffix = "upload-" + uuid4().hex
    for path in items:
        name = Path(path).name
        pending = f".{name}.{suffix}"
        commands.extend((f"put {path} {pending}", f"rename {pending} {name}"))
    subprocess.run(
        ["sftp", "-o", "StrictHostKeyChecking=yes", "-b", "-", destination], cwd=folder,
        input="\n".join(commands) + "\n", text=True, check=True,
    )


def activate(folder, categories, output):
    if output.exists():
        raise ValueError("Plik zatwierdzonego katalogu musi mieć nową nazwę.")
    catalog = read_catalog(read_bounded(folder / "questions.json", MAX_BUNDLE_BYTES), source="VERIFIED_OFFICIAL")
    if catalog["schemaVersion"] != 2:
        raise ValueError("Wskaż folder przygotowany poleceniem stage.")
    enabled = set(categories) | {"B"}
    for category in sorted(enabled - {"B"}):
        questions = [question for question in catalog["questions"] if category in question["categories"]]
        missing = missing_primary(questions)
        if missing:
            raise ValueError(f"{category}: brakuje {len(missing)} głównych materiałów. Szczegóły w raporcie i listach ZIP.")
        require_exam_buckets(category, questions)
    paths = primary_paths(catalog, enabled - {"B"})
    if paths:
        additions = upload_paths(folder)
        failures = audit_assets(paths, full_mp4=paths & additions)
        write_json(folder / "hosting-report.json", {"requested": len(paths), "failed": failures})
        if failures:
            raise ValueError(f"Nie potwierdzono {len(failures)} głównych materiałów. Sprawdź hosting-report.json.")
    catalog["enabledCategories"] = [category for category in THEORY_CATEGORIES if category in enabled]
    validate_all_categories(catalog, "VERIFIED_OFFICIAL")
    output.parent.mkdir(parents=True, exist_ok=True)
    content = (json.dumps(catalog, ensure_ascii=False, indent=2, sort_keys=True) + "\n").encode()
    if len(content) > MAX_BUNDLE_BYTES:
        raise ValueError("Katalog po zatwierdzeniu przekracza limit.")
    with output.open("xb") as stream:
        stream.write(content)
    print("Dostępne kategorie: " + ", ".join(catalog["enabledCategories"]))
    print("PRAWKO_PLAY_CATALOG_SHA256=" + hashlib.sha256(content).hexdigest())


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    build = commands.add_parser("stage")
    build.add_argument("--xlsx", required=True, type=Path)
    build.add_argument("--base", required=True, type=Path)
    build.add_argument("--output-dir", required=True, type=Path)
    build.add_argument("--media-zip", action="append", type=Path, default=[])
    build.add_argument("--ffmpeg", default="ffmpeg")
    build.add_argument("--rights-confirmed", action="store_true", required=True)
    send = commands.add_parser("publish")
    send.add_argument("--stage-dir", required=True, type=Path)
    send.add_argument("--sftp", required=True)
    send.add_argument("--web-root", required=True)
    confirm = commands.add_parser("activate")
    confirm.add_argument("--stage-dir", required=True, type=Path)
    confirm.add_argument("--categories", nargs="+", choices=THEORY_CATEGORIES, required=True)
    confirm.add_argument("--output", required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        if args.command == "stage":
            stage(args.xlsx, args.base, args.output_dir, args.media_zip, args.ffmpeg)
        elif args.command == "publish":
            publish(args.stage_dir, args.sftp, args.web_root)
        else:
            activate(args.stage_dir, args.categories, args.output)
    except (OSError, ValueError, TypeError, KeyError, subprocess.SubprocessError) as error:
        print(f"Nie udało się przygotować katalogu. {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
