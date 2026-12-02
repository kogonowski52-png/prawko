# Prawko Katalog TEST 2027

Dotychczasowe APK `pl.prawko.app.preview` podpisywał klucz debug tworzony na runnerze GitHub Actions. Workflow przechowywał APK, a prywatny klucz kończył życie wraz z runnerem. Aktualizacja pod tym samym identyfikatorem wymaga tego klucza. Wersja `pl.prawko.app.catalogtest` używa osobnego identyfikatora, dzięki czemu obie instalacje mogą działać obok siebie podczas przenoszenia danych. Kolejne wydania tej wersji używają tego samego klucza oraz numeru `versionCode` z kolejnego uruchomienia workflow.

## Przygotowanie podpisanego APK

1. Pobierz i rozpakuj artefakt **prawko-katalog-test-do-podpisania** z sekcji **Artifacts** udanego uruchomienia na `main`. [Android Katalog TEST APK](https://github.com/kogonowski52-png/prawko/actions/workflows/android-catalog-test.yml)
2. W PowerShellu otwartym w rozpakowanym folderze wykonaj `py -3 .\sign_catalog_test.py key`. Potrzebujesz Pythona 3.10+ i JDK 17+ z `keytool`. Skrypt wykrywa również JDK z domyślnie zainstalowanego Android Studio.
3. Klucz zapisze się w `%LOCALAPPDATA%\Prawko\catalog-test-signing.json`. Przechowuj ten plik prywatnie i zrób jego bezpieczną kopię. Do ustawienia automatycznego podpisywania skopiuj zawartość do schowka poniższym poleceniem.

   ```powershell
   Get-Content -Raw (Join-Path $env:LOCALAPPDATA 'Prawko\catalog-test-signing.json') | Set-Clipboard
   ```

4. W GitHubie kliknij **New repository secret**, wpisz nazwę `PRAWKO_CATALOG_TEST_SIGNING`, wklej zawartość w polu **Secret** i zapisz. To jedyne miejsce w GitHubie, do którego trafia klucz. [Sekrety GitHub Actions w repozytorium](https://github.com/kogonowski52-png/prawko/settings/secrets/actions)
5. Wyczyść schowek poleceniem `Set-Clipboard -Value ''`. W GitHub Actions wybierz **Android Katalog TEST APK → Run workflow → main**. Pobierz artefakt **prawko-katalog-test-apk** z zakończonego uruchomienia. Zawiera podpisany `app-debug.apk` i skrypt przenoszenia. [Android Katalog TEST APK](https://github.com/kogonowski52-png/prawko/actions/workflows/android-catalog-test.yml)

Właściciel klucza może też podpisać pobrany plik na komputerze z zainstalowanymi Android SDK Build-Tools 35.0.0.

```powershell
py -3 .\sign_catalog_test.py sign .\app-debug-unsigned.apk --output .\app-debug.apk
```

## Przeniesienie katalogu i postępów na Samsungu

1. Zachowaj obecną aplikację **Prawko Katalog TEST**. Zainstaluj podpisany `app-debug.apk` i po instalacji wybierz **Gotowe**. Przeniesienie wykonaj przed pierwszym otwarciem aplikacji **Prawko Katalog TEST 2027**.
2. Pobierz **SDK Platform Tools for Windows** i rozpakuj folder `platform-tools` obok pliku `migrate_catalog_test.py`. [Android SDK Platform Tools](https://developer.android.com/tools/releases/platform-tools)
3. Na Samsungu włącz **Opcje programisty → Debugowanie USB**, podłącz telefon do komputera i potwierdź dostęp dla swojego komputera. Stan `device` w wyniku `adb devices` oznacza gotowe połączenie.

   ```powershell
   .\platform-tools\adb.exe devices
   py -3 .\migrate_catalog_test.py --adb .\platform-tools\adb.exe
   ```

4. Poczekaj na komunikat **Sprawdzona kopia jest gotowa**. Przy zestawie 3003 plików zaplanuj około 8 GiB dodatkowego wolnego miejsca w telefonie na czas współistnienia obu aplikacji. Kopiowanie i sprawdzanie SHA‑256 odbywa się w pamięci telefonu. Po odłączeniu kabla można ponowić polecenie.
5. Otwórz **Prawko Katalog TEST 2027** i sprawdź wersję katalogu, wynik w **Postęp → Historia egzaminów** oraz zdjęcie i film w trybie samolotowym. Stary wpis wyboru folderu może wymagać ponownego wskazania folderu w oknie Androida. Wi‑Fi, katalog i dane z ukończonych egzaminów są kopiowane z pamięci aplikacji.

## Kolejne wydania

Instaluj podpisane `app-debug.apk` jako aktualizację **Prawko Katalog TEST 2027**. Android zachowa dane przy takim samym identyfikatorze, zgodnym podpisie i odpowiednim numerze wersji. Przeniesienie przez USB jest potrzebne przy pierwszym przejściu ze starszej aplikacji.

```powershell
.\platform-tools\adb.exe install -r .\app-debug.apk
```

Lokalna kompilacja APK do podpisania. Użyj numeru większego niż użyty w ostatnio zainstalowanym wydaniu.

```powershell
.\gradlew.bat :app:assembleDebug -PprawkoStablePreview=true -PprawkoPreviewVersionCode=7
```
