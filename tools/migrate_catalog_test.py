#!/usr/bin/env python3
"""Copy the old Prawko Katalog TEST data into the separately installed 2027 build."""

import argparse
import os
import shlex
import shutil
import subprocess
import sys
from pathlib import Path


SOURCE = "pl.prawko.app.preview"
DESTINATION = "pl.prawko.app.catalogtest"
STAGING = ".prawko-catalog-transfer"
PATHS = ("no_backup/catalog-media", "cache/catalog-media", "files/datastore", "databases")
RESERVE_KIB = 64 * 1024


class Device:
    def __init__(self, adb: str, serial: str | None):
        self.adb = [adb] + (["-s", serial] if serial else [])

    def shell(self, command: str) -> str:
        result = subprocess.run([*self.adb, "shell", "-T", command], capture_output=True, text=True, encoding="utf-8")
        if result.returncode:
            details = result.stderr.strip() or result.stdout.strip()
            raise RuntimeError(details or f"Polecenie ADB zakończyło się kodem {result.returncode}.")
        return result.stdout.strip()

    def app(self, package: str, command: str) -> str:
        return self.shell(as_app(package, command))


def as_app(package: str, command: str) -> str:
    return f"run-as {package} sh -c {shlex.quote(command)}"


def directories(device: Device, package: str) -> list[str]:
    paths = " ".join(PATHS)
    return device.app(package, f"for path in {paths}; do if [ -e \"$path\" ]; then echo \"$path\"; fi; done").splitlines()


def hashes(device: Device, package: str, path: str, staged: bool = False) -> list[str]:
    directory = f"cd {STAGING} && " if staged else ""
    return sorted(device.app(package, f"{directory}find {path} -type f -exec sha256sum {{}} +").splitlines())


def free_kib(device: Device) -> int:
    line = device.app(DESTINATION, "df -k .").splitlines()[-1]
    return int(line.split()[3])


def migrate(device: Device) -> None:
    device.app(SOURCE, "test -f databases/prawko.db || { echo 'Wczytaj katalog w poprzedniej aplikacji.'; exit 1; }")
    try:
        device.app(DESTINATION, "true")
    except RuntimeError as error:
        raise RuntimeError("Najpierw zainstaluj podpisane APK Prawko Katalog TEST 2027.") from error

    device.shell(f"am force-stop {SOURCE} && am force-stop {DESTINATION}")
    source_paths = directories(device, SOURCE)
    destination_paths = directories(device, DESTINATION)
    expected = {}
    print("Sprawdzam katalog, postęp i multimedia ze starej aplikacji.", flush=True)
    for path in source_paths:
        if device.app(SOURCE, f"find {path} ! -type d ! -type f -print"):
            raise RuntimeError("Katalog aplikacji zawiera pliki w nieobsługiwanym formacie.")
        expected[path] = hashes(device, SOURCE, path)
    for path in destination_paths:
        if path not in expected or hashes(device, DESTINATION, path) != expected[path]:
            raise RuntimeError("Nowa aplikacja ma już własne dane. Przerwano, aby ich nie zastąpić.")

    pending = [path for path in source_paths if path not in destination_paths]
    device.app(DESTINATION, f"rm -rf {STAGING}")
    if not pending:
        print("Sprawdzona kopia jest już dostępna w Prawko Katalog TEST 2027.")
        return

    files = " ".join(pending)
    usage = device.app(SOURCE, f"du -sk {files}")
    required = sum(int(line.split()[0]) for line in usage.splitlines()) + RESERVE_KIB
    available = free_kib(device)
    if available < required:
        raise RuntimeError(f"Potrzeba {required / 1024**2:.2f} GiB wolnego miejsca w telefonie. Dostępne {available / 1024**2:.2f} GiB.")

    device.app(DESTINATION, f"mkdir -m 700 {STAGING}")
    try:
        print("Kopiuję dane między aplikacjami na telefonie. Zaczekaj z otwieraniem Prawka.", flush=True)
        device.shell(f"set -o pipefail; run-as {SOURCE} tar -cf - {files} | run-as {DESTINATION} tar -xf - -C {STAGING}")
        print("Porównuję sumy SHA-256 skopiowanych plików.", flush=True)
        for path in pending:
            if hashes(device, DESTINATION, path, staged=True) != expected[path]:
                raise RuntimeError("Kopia różni się od oryginału. Połącz telefon ponownie i powtórz przeniesienie.")
        for path in pending:
            parent = path.rpartition("/")[0] or "."
            device.app(DESTINATION, f"test ! -e {path} && mkdir -p {parent} && mv {STAGING}/{path} {path}")
    finally:
        try:
            device.app(DESTINATION, f"rm -rf {STAGING}")
        except RuntimeError:
            # A disconnected phone may still have the staging directory. A retry removes it.
            pass
    print("Sprawdzona kopia jest gotowa. Otwórz Prawko Katalog TEST 2027.")


def find_adb() -> str:
    on_path = shutil.which("adb")
    if on_path is not None:
        return on_path
    roots = [Path(os.environ[key]) for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT") if os.environ.get(key)]
    if os.environ.get("LOCALAPPDATA"):
        roots.append(Path(os.environ["LOCALAPPDATA"]) / "Android" / "Sdk")
    name = "adb.exe" if os.name == "nt" else "adb"
    for root in roots:
        adb = root / "platform-tools" / name
        if adb.is_file():
            return str(adb)
    raise ValueError("Nie znaleziono adb. Podaj ścieżkę do platform-tools przez --adb.")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", help="Ścieżka do adb lub adb.exe")
    parser.add_argument("--serial", help="Identyfikator urządzenia z adb devices")
    args = parser.parse_args()
    try:
        migrate(Device(args.adb or find_adb(), args.serial))
    except (OSError, ValueError, RuntimeError) as error:
        sys.exit(f"Przeniesienie przerwane. {error}")


if __name__ == "__main__":
    main()
