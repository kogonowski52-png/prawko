# Zdajko QA na Samsungu

Zdajko QA ma pakiet `pl.prawko.app.qa`, nazwę „Zdajko QA” i oznaczenie „Wersja testowa” w aplikacji. Android pozwala zainstalować je obok Zdajko z Google Play i przechowuje ich dane osobno. APK QA zawiera prywatny `questions.json`. Przekazuj go wyłącznie na urządzenia do prywatnych testów.

## Przygotowanie kodu i narzędzi

Użyj JDK 17, Pythona 3.11 lub nowszego z poleceniem `py -3` oraz Android SDK Platform 36, Build-Tools 35.0.0 i Platform-Tools. Otwórz folder kodu w Android Studio, aby ustawić ścieżkę SDK, lub ustaw `ANDROID_HOME` na lokalizację swojego SDK.

Z Git możesz przygotować osobną kopię kodu obok dotychczasowego projektu:

```powershell
Set-Location 'C:\Prawko\prawko'
git fetch origin
git worktree add --detach 'C:\Prawko\zdajko-qa-code' 'origin/test/zdajko-all-categories-qa'
Set-Location 'C:\Prawko\zdajko-qa-code'
```

Bez Git pobierz ZIP z kodem, rozpakuj do oddzielnego folderu i przejdź w PowerShell do katalogu zawierającego `gradlew.bat`. [Pobierz kod gałęzi QA](https://github.com/kogonowski52-png/prawko/archive/refs/heads/test/zdajko-all-categories-qa.zip)

## Budowanie podpisanego debug APK

Pozostaw prywatny `questions.json` w `C:\Prawko\prawko\local-data\zdajko-qa`. Uruchom ten blok PowerShell z katalogu kodu QA:

```powershell
$CatalogDir = 'C:\Prawko\prawko\local-data\zdajko-qa'
$Catalog = Join-Path $CatalogDir 'questions.json'
$Expected = 'da7d6eaf2a7628cc7e66f6f90d79f58985e1ebb66e2426f5ce86e0b115174aae'
if (-not (Test-Path -LiteralPath $Catalog -PathType Leaf)) {
    throw "Nie znaleziono pliku $Catalog"
}
if ((Get-FileHash -LiteralPath $Catalog -Algorithm SHA256).Hash -ine $Expected) {
    throw 'SHA-256 katalogu różni się od zatwierdzonej sumy. Wskaż właściwy plik questions.json.'
}

$QaGradle = @('-PprawkoQa=true', "-PprawkoCatalogDir=$CatalogDir")
& .\gradlew.bat @QaGradle :app:assembleDebug
if ($LASTEXITCODE -ne 0) { throw 'Budowanie Zdajko QA zakończyło się błędem.' }

$Apk = Join-Path $CatalogDir 'Zdajko-QA.apk'
Copy-Item -LiteralPath '.\app\build\outputs\apk\debug\app-debug.apk' -Destination $Apk -Force
Get-Item -LiteralPath $Apk
```

Gradle sprawdza zapisaną sumę SHA-256 przed spakowaniem katalogu. Wymaga `schemaVersion: 2`, źródła `VERIFIED_OFFICIAL` i listy `enabledCategories`. Aplikacja sprawdza sumę przy pierwszej instalacji lub zmianie katalogu, po czym zapisuje pytania w Room. Lista kategorii i liczby pytań pochodzą z katalogu. Kategorie pominięte w `enabledCategories` są niedostępne w nauce i egzaminach. Egzamin WORD wymaga odpowiedniej liczby pytań w każdym koszyku i zachowuje kontrolę dostępności mediów.

Gradle podpisuje APK standardowym kluczem debug z Twojego komputera. Zachowaj ten klucz, jeśli chcesz aktualizować QA z zachowaniem postępu. Kod QA korzysta z wariantu bez Google Play Billing. JPG i MP4 korzystają z dotychczasowego hostingu HTTPS, także dla nowych kategorii. Zdjęcia aplikacja weryfikuje przy zapisie w pamięci podręcznej. Film może odtwarzać się podczas pobierania i korzysta z żądań `Range`. Pakiety offline kategorii B mają osobny spis `SHA256SUMS` i są opcjonalne.

## Instalacja na Samsungu

1. Skopiuj `Zdajko-QA.apk` przez USB do folderu Pobrane na telefonie.
2. Otwórz plik w aplikacji **Moje pliki**. Jeśli system zapyta, zezwól aplikacji Moje pliki na zainstalowanie tego APK.
3. Otwórz **Zdajko QA**, zaczekaj na pierwszy import i sprawdź oznaczenie „Wersja testowa”. Dotychczasową aplikację Zdajko możesz uruchomić oddzielnie.

Przy włączonym debugowaniu USB możesz zainstalować lub zaktualizować QA z PowerShell. Jeśli zainstalowany APK QA ma inny podpis, wróć do komputera z dotychczasowym kluczem debug, aby zachować postęp.

```powershell
$Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
& (Join-Path $Sdk 'build-tools\35.0.0\apksigner.bat') verify --verbose $Apk
if ($LASTEXITCODE -ne 0) { throw 'Weryfikacja podpisu APK nie powiodła się.' }
& (Join-Path $Sdk 'platform-tools\adb.exe') install -r $Apk
```

## Sprawdzenie na telefonie

1. Otwórz wybór kategorii i porównaj listę aktywnych kategorii z listą wypisaną przez Gradle. Sprawdź liczbę pytań i otwórz naukę w każdej aktywnej kategorii.
2. W kategorii innej niż B otwórz pytanie ze zdjęciem oraz pytanie z filmem. Na Wi-Fi odtwórz film i przewiń go. Wróć do tego samego zdjęcia bez połączenia, aby sprawdzić pamięć podręczną.
3. Uruchom egzamin WORD w kategorii z kompletną pulą pytań i dostępnymi mediami. W przypadku brakujących materiałów sprawdź komunikat aplikacji.
4. Zapisz ulubione i odpowiedz na kilka pytań. Zmień kategorię i wróć do poprzedniej. Sprawdź, czy postęp i ulubione pozostały przypisane do właściwej kategorii.
5. Otwórz **Znaki drogowe**, **Centrum kierowcy** i **Kurs teorii**. Zamknij aplikację i uruchom ją ponownie, żeby sprawdzić zapis wybranej kategorii oraz postęp.

Testy lokalne i instrumentowane uruchomisz z tego samego folderu kodu. Druga komenda wymaga emulatora lub podłączonego telefonu z włączonym debugowaniem USB.

```powershell
& .\gradlew.bat @QaGradle :app:testDebugUnitTest :app:lintDebug
& .\gradlew.bat @QaGradle :app:connectedDebugAndroidTest
```
