#!/usr/bin/env python3
"""Manage the separate Zdajko Play upload key and sign an Android App Bundle."""

import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile

from sign_catalog_test import java_tool


ALIAS = "zdajko-play-upload"
SECRET = "PRAWKO_PLAY_UPLOAD_SIGNING"
PASSWORD = "ZDAJKO_PLAY_KEY_PASSWORD"


def key_file() -> Path:
    local = os.environ.get("LOCALAPPDATA")
    base = Path(local) / "Zdajko" if local else Path.home() / ".local" / "share" / "zdajko"
    return base / "play-upload-signing.json"


def private_file(path: Path, content: bytes) -> None:
    fd = os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    with os.fdopen(fd, "wb") as stream:
        stream.write(content)


def key_environment(password: str) -> dict:
    return {**{k: v for k, v in os.environ.items() if k != SECRET}, PASSWORD: password}


def export_certificate(store: Path, environment: dict) -> bytes:
    return subprocess.check_output([
        java_tool("keytool"), "-exportcert", "-alias", ALIAS, "-storetype", "PKCS12",
        "-keystore", str(store), "-storepass:env", PASSWORD,
    ], env=environment)


def create_key(destination: Path) -> None:
    if destination.exists():
        raise ValueError(f"Klucz już istnieje w {destination}. Zachowaj go do aktualizacji.")
    password = secrets.token_urlsafe(32)
    environment = key_environment(password)
    with tempfile.TemporaryDirectory() as temporary:
        store = Path(temporary) / "upload.p12"
        subprocess.run([
            java_tool("keytool"), "-genkeypair", "-noprompt", "-keystore", str(store), "-storetype", "PKCS12",
            "-storepass:env", PASSWORD, "-keypass:env", PASSWORD, "-alias", ALIAS, "-keyalg", "RSA", "-keysize", "3072",
            "-validity", "10000", "-dname", "CN=Zdajko Google Play Upload",
        ], check=True, env=environment)
        certificate = export_certificate(store, environment)
        payload = {"keystore": base64.b64encode(store.read_bytes()).decode("ascii"), "password": password}
        destination.parent.mkdir(parents=True, exist_ok=True)
        private_file(destination, json.dumps(payload, separators=(",", ":")).encode("ascii"))
    certificate_path = destination.with_name("play-upload-certificate.der")
    certificate_path.write_bytes(certificate)
    print(f"Prywatny klucz zapisano w {destination}")
    print(f"Certyfikat publiczny zapisano w {certificate_path}")
    print(f"PRAWKO_PLAY_UPLOAD_CERT_SHA256={hashlib.sha256(certificate).hexdigest()}")


def load_key(from_environment: bool) -> tuple[bytes, str]:
    value = os.environ.get(SECRET, "") if from_environment else key_file().read_text(encoding="utf-8")
    try:
        payload = json.loads(value)
        store = base64.b64decode(payload["keystore"], validate=True)
        password = payload["password"]
        if not store or not isinstance(password, str) or not password:
            raise ValueError
    except (ValueError, KeyError, TypeError) as error:
        raise ValueError(f"Nieprawidłowy klucz. Skonfiguruj {SECRET} wygenerowany poleceniem key.") from error
    return store, password


def sign(source: Path, destination: Path, expected_certificate: str, from_environment: bool) -> None:
    if not source.is_file() or source.suffix.lower() != ".aab" or destination.suffix.lower() != ".aab" or destination.exists():
        raise ValueError("Podaj plik AAB oraz nową ścieżkę dla podpisanego AAB.")
    with ZipFile(source) as bundle:
        names = set(bundle.namelist())
        if not {"BundleConfig.pb", "base/manifest/AndroidManifest.xml"} <= names:
            raise ValueError("Wejście musi być pakietem Android App Bundle.")
        if any(name.upper().startswith("META-INF/") and name.upper().endswith((".SF", ".RSA", ".DSA", ".EC")) for name in names):
            raise ValueError("Wskaż niepodpisany AAB z Gradle.")
    store, password = load_key(from_environment)
    environment = key_environment(password)
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as temporary:
        store_path = Path(temporary) / "upload.p12"
        pending = Path(temporary) / "signed.aab"
        private_file(store_path, store)
        digest = hashlib.sha256(export_certificate(store_path, environment)).hexdigest()
        if digest != expected_certificate.lower():
            raise ValueError("Certyfikat nie odpowiada PRAWKO_PLAY_UPLOAD_CERT_SHA256. Sprawdź skonfigurowany klucz Play.")
        jarsigner = java_tool("jarsigner")
        key_options = ["-keystore", str(store_path), "-storetype", "PKCS12", "-storepass:env", PASSWORD]
        subprocess.run([
            jarsigner, *key_options, "-keypass:env", PASSWORD, "-digestalg", "SHA-256", "-sigalg", "SHA256withRSA",
            "-signedjar", str(pending), str(source), ALIAS,
        ], check=True, env=environment)
        subprocess.run([jarsigner, "-verify", "-strict", *key_options, str(pending), ALIAS], check=True, env=environment)
        pending.rename(destination)
    print(f"Podpis AAB zweryfikowany. SHA-256 certyfikatu przesyłania: {digest}")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("key", help="Utwórz klucz przesyłania w prywatnym katalogu użytkownika")
    bundle = commands.add_parser("sign")
    bundle.add_argument("aab", type=Path)
    bundle.add_argument("--output", type=Path, required=True)
    bundle.add_argument("--certificate-sha256", required=True)
    bundle.add_argument("--from-environment", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.command == "key":
            create_key(key_file())
        else:
            sign(args.aab, args.output, args.certificate_sha256, args.from_environment)
    except (OSError, ValueError, BadZipFile, subprocess.CalledProcessError) as error:
        print(f"Podpisywanie Play przerwane. {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
