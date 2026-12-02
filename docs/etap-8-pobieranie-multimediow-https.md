# ETAP 8 — Prawko 2027: automatyczne pobieranie multimediów HTTPS (Katalog TEST)

## Punkt wyjścia — potwierdzone 2 grudnia 2026

Użytkownik zakończył publikację **60/60 paczek** (łączna wielkość 7,26 GiB, 3003 JPG/MP4) na hostingu home.pl.

- Bazowy URL publicznych plików: **https://autofence.pl/prawko-media/DEMO-2026-07-B-MEDIA-2/**
- Spis: **https://autofence.pl/prawko-media/DEMO-2026-07-B-MEDIA-2/SHA256SUMS**
- Paczki: `DEMO-2026-07-B-MEDIA-2-pack-001.zip` do `...-060.zip`.
- **Użytkownik uruchomił lokalny skrypt PowerShell, który pobrał manifest SHA256SUMS i porównał jego SHA-256 z lokalnym oryginałem, po czym sprawdził wszystkie 60 adresów ZIP metodą HEAD: HTTP 200 i długości zgodne z lokalnymi plikami. Wynik: 60 / 60.**
- Pierwsza paczka `pack-001.zip` została rzeczywiście pobrana przez HTTPS i uzyskała **identyczny** SHA-256 jak w lokalnym `SHA256SUMS`. Pozostałe 59 paczek przeszło tylko HEAD/rozmiar; podczas instalacji konieczne jest sprawdzenie pełnego ZIP SHA256.
- Na komputerze pliki źródłowe są w `C:\Prawko\prawko\local-data\packs-2026-07-B-media-ready-v2\`; katalog pytań `C:\Prawko\prawko\local-data\review-2026-07-B-media-ready-v2\questions.json` zawiera 2128 pytań kat. B.
- Wcześniejsza subdomena `media.autofence.pl` nie ma właściwego certyfikatu SSL; **nie używać**. AZ.pl/budowlaneai.pl to odrzucony plan.
- Nie oznacza to 100% kompletności mediów względem katalogu: wcześniejszy konwerter zgłosił 36 nadal nieudanych materiałów oraz 1 brakujący oryginał. Działający zestaw 60 paczek zawiera **wszystkie przygotowane** 3003 pliki.

## Istniejący kod — wykorzystaj, a nie pisz od nowa

Repozytorium: `kogonowski52-png/prawko`. **Sprawdź aktualny HEAD** — wcześniejszy folder importer został już zaimplementowany w repozytorium.

- `app/src/main/java/pl/prawko/app/data/media/MediaPackStore.kt` — trwała prywatna pamięć `noBackupFilesDir/catalog-media`, weryfikacja manifestów, ZIP SHA256 i zawartości (hash nazw plików), deduplikacja oraz potwierdzenia zainstalowanych paczek.
- `LocalMediaRepository.kt` — `installPack`, `verifiedInstallation`, `availableSpace`, lock, `recoverInterruptedInstallations`.
- `MediaPackBatch.kt` — parser `SHA256SUMS`, limit 128 plików, model `MediaPackChecksum`, plan, istniejące wspólne walidacje.
- `MediaFolderImport.kt` / `MediaFolderScreen.kt` / `MediaFolderViewModel.kt` — **istniejący i działający import zbiorczy z folderu na telefonie**. Nie usuwaj ani nie regresuj!
- `MediaPackScreen.kt` — ręczne instalowanie paczki, sekcja importu folderu; rozszerzyć o `Pobierz z internetu` tylko dla Katalog TEST i tylko gdy aktywny katalog jest kompatybilny.
- `PrawkoApp.kt` / `PrawkoFeatures` / `AppContainer` — wstrzyknięcie repozytorium, routingu i instalacji.
- `app/src/main/AndroidManifest.xml` obecnie **NIE** zawiera `android.permission.INTERNET`, a `ACCESS_NETWORK_STATE` jest usuwane narzędziem manifest merge. Dodaj tylko rzeczywiście wymagane uprawnienia; networking tylko w wariancie Katalog TEST jeżeli możliwe, unikaj bezcelowego włączania go w DEMO/release.
- `.github/workflows/android-catalog-test.yml` workflow **Android Katalog TEST APK**, manual `workflow_dispatch` i push na main po zmianach `app/**`, artifact `prawko-katalog-test-apk`. Build: `./gradlew :app:assembleDebug -PprawkoLocalPreview=true`. Nie dodawaj XLSX, ZIP ani realnych mediów do APK ani GitHub.

## Cel etapu

Użytkownik uruchamia Katalog TEST na Samsungu, importuje lokalny katalog `questions.json` wersji `DEMO-2026-07-B-MEDIA-2` raz, w `Ustawienia → Paczki multimediów` klika **Pobierz multimedia**, widzi wykryte 60 paczek i ~7,26 GiB, wybiera pobieranie (preferowane Wi-Fi), widzi postęp; media są weryfikowane i instalowane po jednej paczce, zostają na telefonie offline. Użytkownik może przerwać i później wznowić bez pobierania już poprawnie zapisanych paczek.

## Funkcjonalne wymagania bez kompromisów

1. **Network i integracja:** skonfiguruj wyłącznie https://autofence.pl/prawko-media/ jako bazę HTTPS wariantu TEST; nie używaj subdomeny i innych domen. URL paczki buduj z aktywnego `datasetVersion` i nazwy dopuszczonej przez parser `parseMediaChecksums`; zabezpiecz `..,` slash, URL encoding, redirect między hostami, downgrade do HTTP. Nie wysyłaj żadnych sekretów.
2. **Indeks i zaufanie:** pobierz `SHA256SUMS` z limitem np. 64 KiB, kodowaniem UTF-8 i właściwą obsługą statusów. Weryfikuj pełny manifest pod kątem autentyczności względem zaufanej lokalnej wartości: np. **SHA-256 pliku SHA256SUMS w BuildConfig/asset** przekazany przy budowie albo indeks z podpisem cyfrowym. Nie bazuj wyłącznie na sumach z tego samego hosta co paczki. Jeśli nie możesz zdobyć kotwicy zaufania w środowisku Codexa, dodaj jasne narzędzie i instrukcję wyliczenia hash z lokalnego `SHA256SUMS`, walidację po otrzymaniu wartości, oraz testową konfigurację z syntetycznym indeksem, bez udawania zaufania do produkcyjnego indeksu. Nie pobieraj żadnych rzeczywistych mediów do repozytorium.
3. **Przesyłanie ZIP:** pobieranie strumieniowe po 1 ZIP (limit 128 MiB plus rozsądny rozmiar odpowiedzi), do pliku tymczasowego w app private cache, nie do RAM; odrzuć HTML, 404 i niekompletne pobranie. Porównaj hash ZIP z manifestem, a następnie zainstaluj przez istniejący `LocalMediaRepository.installPack(version, InputStream, expectedSha, packId, expectedSize?)` / `MediaPackStore`, bez własnego niezaufanego rozpakowywania. Po potwierdzeniu instalacji usuń tymczasowy ZIP, również po błędach. Nie pobieraj i nie przechowuj trwale dwóch kopii ZIP. Respektuj limit rozmiaru, sum SHA i bezpieczeństwo ZIP.
4. **Wznowienie:** użyj `verifiedInstallation`, by pominąć już poprawnie zainstalowane paczki; nie polegaj wyłącznie na lokalnej fladze. Nie pobieraj od nowa tych, które przeszły walidację. Po utracie sieci, wyjściu z ekranu, restarcie apki i telefonu pokaż faktyczny stan i możliwość wznowienia. W razie potrzeby automatycznie czyść porzucony temp ZIP. Zastanów się nad Range (serwer reklamuje Accept-Ranges, ale nie potwierdzono poprawnej obsługi 206) — wznowienie od ostatniej kompletnej paczki jest obowiązkowe, wznawianie części tej samej paczki nie jest wymagane.
5. **UI:** nowoczesna Compose sekcja `Pobieranie z internetu`; aktywna wersja danych, status `X/60`, pobrane GB, aktualnie pobierany ZIP, prędkość jeżeli realnie mierzona, stan sieci, wymagane i wolne miejsce, błędy z przyciskiem `Ponów`, `Pauza`/`Wznów`, opcja `Tylko Wi-Fi`. Pobieranie musi wymagać świadomego tapnięcia. Nie uruchamiaj samoczynnie >7 GiB. Bez reklam i dodatkowych uprawnień użytkownika.
6. **Praca w tle:** Android targetSdk 36. Preferowane profesjonalne rozwiązanie przez WorkManager (foreground worker + powiadomienia i odpowiednie uprawnienia/typ pracy, jeśli poprawnie obsługiwane przez Android 15/16). Jeśli nie da się zgodnie z ograniczeniami platformy zapewnić ciągłości po zablokowaniu telefonu, UI musi uczciwie o tym informować i instalacja może być wznawialna po ponownym wejściu. Nie obiecuj niepotwierdzonego background resume. Nie używaj bezwarunkowych wakelocków.
7. **Storage i oszczędność:** media są w noBackupFilesDir; znana docelowa paczkowana biblioteka ~7,26 GiB, ale nie ustawiaj sztywnej wielkości. Sprawdzaj wolne miejsce i maks. overhead pojedynczej paczki. Jeśli user ma mało miejsca, umożliwiaj pobieranie części paczek, nie blokuj całego procesu bez potrzeby. Zachowaj import istniejącego lokalnego folderu i ręcznego ZIP.
8. **Warianty aplikacji:** najpierw Katalog TEST, nie DEMO/release (bez zaakceptowanej licencji/wersji prod). Nie dołączaj prawdziwego datasetu ani hashów w sposób, który umożliwia nieautoryzowaną publikację? Hashy sum plików wolno użyć jako niesensytywnego indeksu, ale pliki prawdziwe tylko na home.pl z uprawnieniami użytkownika. Nie resetuj postępu nauki przy aktualizacji APK; nie mieszaj wersji katalogu.

## Testy i wydanie

- Unit: parser SHA256SUMS, niewłaściwy manifest/hash, błędna wersja/nazwa, 404/5xx/429, nieobsługiwany redirect, network timeout, przerwany download, za mało miejsca, wznawianie z zainstalowanymi X/60, niepoprawne Content-Length, limit plików, zweryfikowany ZIP/missing ZIP.
- Instrumented/UI: syntetyczny lokalny HTTP(S) fake/fake transport; symulacja 2-3 małych paczek, postęp i wznowienie, odtwarzanie JPG/MP4 offline, reguły wariantów. Bez prawdziwych materiałów i prywatnych danych.
- Kompilacja `./gradlew testDebugUnitTest :app:assembleDebug -PprawkoLocalPreview=true`; odpowiednie instrumented testy i lint; uruchom workflow Android Katalog TEST APK przez push.
- Nie kończ na samym planie: implementacja, testy, commit do main, działający artifact APK oraz klarowna polska instrukcja instalacji na Samsungu, w tym import wersji JSON, pobranie po Wi-Fi, wznawianie i wolne miejsce.

## Weryfikacja hostingu

Zewnętrzna weryfikacja przez część narzędzi/agenta może być niemożliwa (DNS). **Dane z testu użytkownika w PowerShell są wiarygodnym potwierdzeniem 60/60 HEAD**, nie wyciągaj z tego wniosku, że wszystkie ZIP mają poprawne hashe. Aplikacja musi je w pełni sprawdzać.

## Instalacja na Samsungu

Jeśli masz już wersję TEST z pobranymi mediami, skorzystaj z instrukcji przeniesienia przy przejściu na **Prawko Katalog TEST 2027**. [Aktualizacje i przeniesienie danych](etap-9-aktualizacje-katalog-test.md)

1. Pobierz `prawko-katalog-test-apk` z udanego uruchomienia na `main`. Rozpakuj archiwum i zainstaluj `app-debug.apk`. [Android Katalog TEST APK](https://github.com/kogonowski52-png/prawko/actions/workflows/android-catalog-test.yml)
2. Na nowej instalacji otwórz **Ustawienia → O aplikacji** i dotknij **Wersja** siedem razy. W **Narzędziach testowych** wybierz **Wczytaj lokalny katalog (JSON)** i wskaż `questions.json` z folderu Windows `review-2026-07-B-media-ready-v2`. Sprawdź **DEMO-2026-07-B-MEDIA-2** i **2128 pytań**. Aktualizacja zachowuje aktywny katalog.
3. Jeśli pobieranie wymaga konfiguracji wersji testowej, skopiuj oryginalny `SHA256SUMS` z folderu `packs-2026-07-B-media-ready-v2` na telefon. W **Narzędziach testowych** wybierz **Wybierz oryginalny SHA256SUMS**. To jednorazowy wybór pliku o wielkości około 6 KiB. Wróć do **Ustawienia → Multimedia offline** i wybierz **Pobierz multimedia** lub **Dokończ pobieranie**.
4. Połącz się z Wi-Fi. Ekran sprawdzi spis, rozmiary ZIP-ów i stan zapisanych już paczek. Po sprawdzeniu miejsca wybierz **Pobierz paczki** lub **Wznów pobieranie**. Aplikacja zacznie przesyłać ZIP-y po naciśnięciu przycisku. Opcja **Tylko Wi-Fi** jest domyślnie włączona.
5. Zostaw ekran instalacji otwarty. **Pauza**, wyjście z ekranu, blokada telefonu lub utrata wybranej sieci wstrzymują działanie. Po powrocie wybierz **Wznów pobieranie**. Przerwana paczka zostanie pobrana od początku, a ukończone paczki z poprawnymi sumami zostaną pominięte. Po naprawieniu błędu wybierz **Ponów pobieranie** lub **Ponów sprawdzanie**.
6. Gdy komplet 60 paczek z 3003 zdjęciami i filmami jest zapisany, ekran wyświetli **Multimedia offline — gotowe**. Włącz tryb samolotowy i sprawdź pytania ze zdjęciem oraz filmem w nauce. Egzamin nadal sprawdza dostępność wymaganych mediów dla każdego pytania.

Przy pustym magazynie warto mieć około **7,7 GiB** wolnego miejsca. Ekran wylicza szacunek na podstawie długości ZIP-ów z serwera, uwzględnia jedną kopię roboczą i 256 MiB zapasu. Gdy miejsca wystarczy tylko na część zestawu, aplikacja zapisze ukończone paczki i sprawdzi przestrzeń przed kolejną. ZIP roboczy jest sprzątany także po ponownym uruchomieniu. Rozpakowane pliki zostają w `noBackupFilesDir/catalog-media`.

Aktualizacja z tym samym podpisem APK zachowuje lokalny katalog, wyniki, postępy i multimedia. Jeżeli Android zgłosi różnicę w podpisach, odinstalowanie poprzedniego APK usunie te dane.

## SHA-256 w APK

Właściciel katalogu może wyliczyć SHA-256 lokalnego oryginału w Windows PowerShell.

```powershell
$spis = 'C:\Prawko\prawko\local-data\packs-2026-07-B-media-ready-v2\SHA256SUMS'
(Get-FileHash -Algorithm SHA256 -LiteralPath $spis).Hash
```

Ustaw wynik jako zmienną repozytorium `PRAWKO_MEDIA_INDEX_SHA256` w **Settings → Secrets and variables → Actions → Variables**, a następnie uruchom **Android Katalog TEST APK**. W lokalnym Gradle przekaż tę wartość przez `-PprawkoMediaIndexSha256=<64 znaki SHA-256>`. APK z zapisaną sumą weryfikuje spis automatycznie. APK z pustą zmienną umożliwia wskazanie lokalnego oryginału w aplikacji.
