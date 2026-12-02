#!/usr/bin/env python3
"""Create a local signing key or sign the updateable Prawko Katalog TEST APK."""

import argparse
import base64
import json
import os
import secrets
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


PACKAGE = "pl.prawko.app.catalogtest"
ALIAS = "prawko-catalog-test"
SIGNING_SECRET = "PRAWKO_CATALOG_TEST_SIGNING"
PASSWORD_ENV = "PRAWKO_CATALOG_KEY_PASSWORD"
BUILD_TOOLS = "35.0.0"


def key_file() -> Path:
    local = os.environ.get("LOCALAPPDATA")
    folder = Path(local) / "Prawko" if local else Path.home() / ".local" / "share" / "prawko"
    return folder / "catalog-test-signing.json"


def executable(name: str, *folders: Path) -> str:
    filename = name + ".exe" if os.name == "nt" else name
    for folder in folders:
        path = folder / filename
        if path.is_file():
            return str(path)
    match = shutil.which(name)
    if not match:
        raise ValueError(f"Nie znaleziono narzędzia {name}. Sprawdź instalację JDK i Android SDK.")
    return match


def java_tool(name: str) -> str:
    folders = [Path(os.environ["JAVA_HOME"]) / "bin"] if os.environ.get("JAVA_HOME") else []
    if os.name == "nt" and os.environ.get("ProgramFiles"):
        folders.append(Path(os.environ["ProgramFiles"]) / "Android" / "Android Studio" / "jbr" / "bin")
    return executable(name, *folders)


def android_build_tools() -> Path:
    sdks = [Path(os.environ[key]) for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT") if os.environ.get(key)]
    if os.environ.get("LOCALAPPDATA"):
        sdks.append(Path(os.environ["LOCALAPPDATA"]) / "Android" / "Sdk")
    for sdk in sdks:
        tools = sdk / "build-tools" / BUILD_TOOLS
        if (tools / "lib" / "apksigner.jar").is_file():
            return tools
    raise ValueError(f"Zainstaluj Android SDK Build-Tools {BUILD_TOOLS}.")


def signing_environment(password: str) -> dict[str, str]:
    environment = os.environ.copy()
    environment.pop(SIGNING_SECRET, None)
    environment[PASSWORD_ENV] = password
    return environment


def create_key(destination: Path) -> None:
    if destination.exists():
        raise ValueError(f"Klucz jest już zapisany w {destination}. Użyj go do kolejnych wersji.")
    password = secrets.token_urlsafe(24)
    with tempfile.TemporaryDirectory() as temporary:
        store = Path(temporary) / "key.p12"
        subprocess.run([
            java_tool("keytool"), "-genkeypair", "-noprompt", "-keystore", str(store), "-storetype", "PKCS12",
            "-storepass:env", PASSWORD_ENV, "-keypass:env", PASSWORD_ENV, "-alias", ALIAS,
            "-keyalg", "RSA", "-keysize", "3072", "-validity", "10000", "-dname", "CN=Prawko Katalog TEST",
        ], check=True, env=signing_environment(password))
        payload = {"keystore": base64.b64encode(store.read_bytes()).decode("ascii"), "password": password}
        destination.parent.mkdir(parents=True, exist_ok=True)
        fd = os.open(destination, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as output:
            json.dump(payload, output, separators=(",", ":"))
    print(f"Klucz zapisany prywatnie w {destination}.")


def sign_apk(source: Path, destination: Path, from_environment: bool) -> None:
    if destination.exists() or not source.is_file():
        raise ValueError("Wskaż istniejące APK i nową nazwę pliku wynikowego.")
    tools = android_build_tools()
    info = subprocess.check_output([executable("aapt", tools), "dump", "badging", str(source)], text=True, encoding="utf-8")
    if not info.startswith(f"package: name='{PACKAGE}' "):
        raise ValueError("Plik musi być przeznaczony dla Prawko Katalog TEST 2027.")

    serialized = os.environ.get(SIGNING_SECRET, "") if from_environment else key_file().read_text(encoding="utf-8")
    try:
        payload = json.loads(serialized)
        certificate = base64.b64decode(payload["keystore"], validate=True)
        password = payload["password"]
        if not certificate or not isinstance(password, str) or not password:
            raise ValueError
    except (ValueError, KeyError, TypeError) as error:
        raise ValueError("Nie można odczytać skonfigurowanego klucza Prawko Katalog TEST.") from error

    signer = [java_tool("java"), "-jar", str(tools / "lib" / "apksigner.jar")]
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as temporary:
        store = Path(temporary) / "key.p12"
        signed = Path(temporary) / "signed.apk"
        fd = os.open(store, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        with os.fdopen(fd, "wb") as output:
            output.write(certificate)
        subprocess.run([
            *signer, "sign", "--ks", str(store), "--ks-key-alias", ALIAS,
            "--ks-pass", f"env:{PASSWORD_ENV}", "--key-pass", f"env:{PASSWORD_ENV}",
            "--out", str(signed), str(source),
        ], check=True, env=signing_environment(password))
        subprocess.run([*signer, "verify", "--print-certs", str(signed)], check=True)
        signed.rename(destination)
    print(f"Podpisane APK zapisane w {destination}.")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("key", help="Utwórz klucz na tym komputerze")
    sign = commands.add_parser("sign", help="Podpisz APK zapisanym kluczem")
    sign.add_argument("apk", type=Path)
    sign.add_argument("--output", type=Path, required=True)
    sign.add_argument("--from-environment", action="store_true", help="Użyj sekretu GitHub Actions")
    args = parser.parse_args()
    try:
        if args.command == "key":
            create_key(key_file())
        else:
            sign_apk(args.apk, args.output, args.from_environment)
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(f"Operacja nie powiodła się. {error}")


if __name__ == "__main__":
    main()
