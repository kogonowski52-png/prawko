# Etap 5B — automatyczna instalacja 60 paczek multimediów na Samsungu

## Status i zakres

Użytkownik zakończył lokalne przygotowanie mediów kategorii B na Windowsie. Katalog Prawko TEST `DEMO-2026-07-B-MEDIA-2` zawiera 2128 pytań; lokalnie przygotowano 3003 multimediów, podzielonych na **60 ZIP** o sumie **7,26 GiB według pomiaru PowerShell (`Length/1GB`)**. SHA256SUMS zawiera 60 wierszy w formacie `<64 hex><dwie spacje><nazwa>.zip`; przykładowo `DEMO-2026-07-B-MEDIA-2-pack-001.zip`. Nazwa wersji musi odpowiadać katalogowi. Zostało ok. 36 błędów w odzyskiwaniu niektórych plików (m.in. PJM), a 1 odwołanie nie miało źródła w archiwach. Nie obiecuj pełnego pokrycia mediów. Pakiety i katalog istnieją WYŁĄCZNIE na komputerze użytkownika `C:\Prawko\prawko\local-data\...`; repo GitHub jest publiczne — niczego z oficjalnych danych/ZIP nie dodawaj.

Istniejąca aplikacja `Prawko Katalog TEST` (wariant `-PprawkoLocalPreview=true`, `pl.prawko.app.preview`) umożliwia import lokalnego `questions.json` i **ręczną** instalację 1 ZIP + 1 SHA w `MediaPackScreen.kt`. `LocalMediaRepository` używa `MediaPackCache(File(context.cacheDir, "catalog-media"), ::parseManifest)`; `MediaPackCache.kt` weryfikuje sumy ZIP, manifest, wszystkie nazwy plików SHA-256, limity 128 MiB / 128 plików i zapisuje każdą paczkę atomowo. Test z pojedynczą syntetyczną paczką JPG+MP4 na fizycznym Samsungu zaliczony. Obecne przechowywanie w `cacheDir` jest **niewłaściwe** dla ponad 7 GiB ważnych offline multimediów; Android może wymazać pliki.

## Cel użytkownika

W telefonie umieścić `questions.json` z `review-2026-07-B-media-ready-v2` oraz `SHA256SUMS` i 60 ZIP z `packs-2026-07-B-media-ready-v2` w jednym folderze, np. `Pobrane/Prawko-2026-B`. W Prawko Katalog TEST zaimportować `questions.json` raz, potem w `Ustawienia → Paczki multimediów → Importuj cały folder` wskazać katalog za pomocą Android Storage Access Framework `ACTION_OPEN_DOCUMENT_TREE`, nacisnąć `Zainstaluj wszystkie paczki`, obserwować postęp, w razie przerwania wznowić bez ponownego importowania ukończonych paczek. Po instalacji użytkownik może usunąć ZIP-y z katalogu Pobrane, a multimedia nadal działają offline.

## Wymagania techniczne

### 1. Bulk-import z folderu SAF

- W Kotlin/Compose dodaj opcję `Importuj cały folder` obok zachowanej opcji ręcznej. Użyj `ActivityResultContracts.OpenDocumentTree`, `ContentResolver`, `DocumentsContract` lub `DocumentFile` (jeśli potrzebny, sprawdź zależności). Gdy system nie pozwala wybrać korzenia Pobrane, użytkownik wybiera **podfolder** `Pobrane/Prawko-2026-B`. Nie żądaj szerokich uprawnień do pamięci.
- Persistable URI permission dla wznowień tylko po realnej zgodzie użytkownika. Nie wysyłaj plików do sieci. Wybór folderu tylko przez interakcję użytkownika.
- Wymagaj `SHA256SUMS`; parser linia po linii, tylko 64 heksadecymalnych znaków + białe znaki w precyzyjnie udokumentowanym formacie i nazwa `DEMO-2026-07-B-MEDIA-2-pack-NNN.zip` zgodna z **aktywną** wersją (bez hardcode konkretnej wersji w aplikacji). Odrzuć traversal `../`, ścieżki bezpośrednie i zagnieżdżone, duplikaty nazw/hash, błędne lub nieznane wpisy i brakujące ZIP-y. Maksymalna liczba wpisów / rozmiar sumaryczny oraz limit na każdą paczkę; plik manifestu musi być czytany z limitem bajtów. Wstępny podgląd: liczba znalezionych paczek, spodziewana wielkość, brakujące, gotowe, błędne, wolne miejsce.
- Weryfikuj ZIP i zawartość przez istniejący `MediaPackCache.install`, **nie** powielaj ani nie obchodź warstw walidacji. Dla każdej paczki dane ze `SHA256SUMS` to oczekiwana suma ZIP, nie skrót poszczególnego zasobu. Czytaj strumieniowo po jednym ZIP, bez wczytywania 128 MiB do RAM. Nie wykonuj 60 instalacji równocześnie; ogranicz tymczasowe zużycie dysku. Żadne pakiety z niezgodną wersją nie mogą zostać zainstalowane.
- Wyświetl status `X/60 paczek`, liczbę plików, informację o błędach z identyfikatorem paczki, możliwość `Ponów nieudane` i przyjazne komunikaty. Nie wyświetlaj fałszywego 100% po załadowaniu indeksu, lecz po potwierdzonym zakończeniu.
- Kontynuacja po zamknięciu ekranu/aplikacji i restarcie telefonu: jeśli implementujesz pracę w tle, użyj prawidłowej do długiego importu architektury (np. foreground service / odpowiednio skonfigurowany WorkManager z foreground i wymaganymi uprawnieniami według target SDK), trwała kolejka/status i prawdziwe powiadomienie. Jeśli brak kompatybilnego API do wybranej wersji Androida, uczciwie nie obiecuj importu w tle: import może być wznawiany po ponownym uruchomieniu na podstawie zweryfikowanych ukończonych paczek. Nie wymagaj wyłączenia ochrony systemu. Testy obejmują zabicie procesu po paczce 3/60, błąd jednej paczki i wznowienie.

### 2. Trwała pamięć na media

- Zamień docelowy katalog z `context.cacheDir` na `context.filesDir` lub `context.noBackupFilesDir` (opcjonalnie osobny folder aplikacji) dla bulk i ręcznego importu; aktualne media są potrzebne offline. Zapobiegaj dublowaniu tych samych zasobów. Zachowaj bezpieczeństwo atomowej instalacji i istniejące formaty manifestów.
- Przeanalizuj migrację dotychczasowych sprawdzonych paczek z cache: mogą działać bez migracji dzięki readonly fallback lub być bezpiecznie przeniesione po sprawdzeniu; nie tracimy syntetycznego testu.
- Weryfikacja `pack installed`: na podstawie hash ZIP oraz wszystkich plików z manifestu, nie na podstawie samego istnienia katalogu. Można optymalizować pełną walidację po pierwszej instalacji, ale po wznowieniu nie ufać pustemu/zdegradowanemu plikowi. Przed skasowaniem ZIP-ów z Pobrane program musi faktycznie wyświetlić pełny sukces (60/60 i 3003 zasoby przy podanym katalogu).
- Dopilnuj wolnego miejsca, gdy na telefonie jednocześnie istnieje ~7,26 GiB ZIP i ~7,26 GiB zainstalowanych zasobów, plus miejsce na pojedyncze kopie robocze ~256 MiB i bufor bezpieczeństwa. Nie obiecuj sukcesu na urządzeniu bez >= 16 GiB wolnego miejsca; użytkownik powinien widzieć komunikat o szacunku (lub dokładnym oszacowaniu). Zaproponuj alternatywę importu małych podzbiorów ZIP z opcją dołożenia kolejnych, bez łamania integralności.

### 3. Zgodność z istniejącą aplikacją

- Zmiany lokalnego importu zbiorczego w Prawko Katalog TEST, zachowaj działający import jednego ZIP. Nie modyfikuj zasad egzaminu ani sposobu dopasowywania pytań. Nie aktywuj w release danych z `source=DEMO`.
- Po zmianie aktywnego katalogu (np. 2-pytaniowy syntetyczny demo → `DEMO-2026-07-B-MEDIA-2`) poprzednie media nie mogą być widziane jako pliki nowego katalogu. Zakres w cache/plikach po `datasetVersion` i hash paczki.
- Użytkownik już posiada skrypt `build_media_packs.py` i 60 plików, nie każ mu jeszcze raz przetwarzać ~19 GiB oryginalnych ZIP.
- Zachowaj obecny wariant Android Katalog TEST APK CI. Po zmianach workflow powinien wygenerować nowe `prawko-katalog-test-apk` bez dołączonych danych źródłowych.

### 4. Testy i akceptacja

- JVM jednostkowe: parser SHA256SUMS (poprawny, błędne, duplikaty, traversal, niezgodne wersje, za dużo plików), planowanie instalacji i wykrywanie wznowienia; utrwalanie statusu; obsługa niskiej przestrzeni i korupcji ZIP.
- Android/emulator: dwa syntetyczne ZIP-y + SHA256SUMS z `tools/generate_demo_media.py` lub odrębne testy fixture; pokazanie 2/2 w UI, integracja SAF, odtwarzanie JPG i MP4 z trwałej pamięci po restarcie aplikacji, test ręcznego ZIP po zmianie folderu, test niezgodności wersji.
- Udokumentuj fakt, czy długotrwały import może działać po zablokowaniu ekranu. Nie zgaduj.
- Uruchom odpowiednie assemble + lint + testy; zapisz poprawki i testy na GitHub `main`, dołącz polską instrukcję instalacji na Samsungu (włącznie z oczekiwanym zapotrzebowaniem na pamięć).
- Nie przechowuj żadnych oryginalnych plików XLSX/ZIP/JPG/MP4 w repozytorium lub GitHub Actions; tylko kod, testowe syntetyczne fixture o małych rozmiarach.

## Istotny szczegół

Paczki są **niekompletne** w rozumieniu pełnego katalogu: przygotowane 3003 pliki, 36 nadal nieprzekonwertowanych, plus 1 wcześniejszy brakujący oryginał. Egzamin nadal może blokować niektóre pytania bez materiału; nie pozwalaj UI udawać pełnej dostępności. Nie mieszaj liczb pytań (2128), mediów (3003) i odwołań do mediów (~3k).

## Oczekiwany rezultat od Codexa

KOMPLETNY kod działającego importera zbiorczego + aktualizacje testów i UI + dokumentacja + commit do repozytorium + link do udanego GitHub Actions `Android Katalog TEST APK`. Nie kończ na samym planie. Jeżeli popełniono błąd w istniejącym mechanizmie mediów, napraw go z testem regresji.

## Instalacja na Samsungu

1. Pobierz artefakt `prawko-katalog-test-apk` z udanego uruchomienia na gałęzi `main`, rozpakuj go i zainstaluj `app-debug.apk`. [Android Katalog TEST APK](https://github.com/kogonowski52-png/prawko/actions/workflows/android-catalog-test.yml)
2. Skopiuj `questions.json` z `review-2026-07-B-media-ready-v2` oraz `SHA256SUMS` i 60 ZIP-ów z `packs-2026-07-B-media-ready-v2` do folderu **Pobrane/Prawko-2026-B**. Zachowaj nazwy ZIP-ów i skopiuj je w całości.
3. W **Prawko Katalog TEST → Ustawienia → Wczytaj lokalny katalog (JSON)** wskaż `questions.json`. Sprawdź wersję `DEMO-2026-07-B-MEDIA-2` i **2128 pytań**. Jeśli ta wersja jest już aktywna, przejdź do następnego kroku.
4. Wejdź w **Ustawienia → Paczki multimediów → Importuj cały folder → Wybierz folder**. W pamięci telefonu otwórz **Download/Prawko-2026-B** i zatwierdź przyciskiem **Użyj tego folderu**.
5. Sprawdź liczbę ZIP-ów, wolne miejsce i ewentualne braki. Naciśnij **Zainstaluj wszystkie paczki**. Podczas pracy ekran pozostaje włączony. **Wstrzymaj instalację**, wyjście z ekranu lub ręczne zablokowanie telefonu wstrzymuje import. Po ponownym wejściu wybierz **Wznów instalację**. Jeśli Android cofnie dostęp do folderu, wskaż go ponownie.
6. Gdy paczka zgłosi błąd, sprawdź nazwę na liście, wymień uszkodzony ZIP na kopię z Windowsa i wybierz **Ponów nieudane**. Gotowe paczki są ponownie weryfikowane i pomijane. Do czasu potwierdzenia **60/60 paczek** i **3003 plików** zachowaj źródłowe ZIP-y na telefonie.
7. Po pełnym sukcesie otwórz naukę i sprawdź kilka pytań ze zdjęciem oraz filmem. Zainstalowane media działają z prywatnej pamięci aplikacji również po usunięciu skopiowanych ZIP-ów. Pytania, dla których nie przygotowano wymaganych materiałów, nadal mogą być pomijane w egzaminie.

Przed skopiowaniem plików na tę samą pamięć telefonu przyjmij około **16 GiB wolnego miejsca**. To uwzględnia źródłowe ZIP-y, dane po rozpakowaniu, jedną roboczą kopię ZIP-a i zapas. Ekran po wybraniu folderu pokazuje szacunek dla pozostałej instalacji. Jeśli miejsca jest mniej, można instalować mniejsze grupy z osobnych podfolderów. W każdym podfolderze umieść ZIP-y i kopię `SHA256SUMS` zawierającą dokładnie odpowiadające im wiersze z oryginalnego spisu.

Jeśli Android odrzuci aktualizację APK z powodu różnicy podpisu, odinstalowanie dotychczasowej aplikacji TEST usunie jej lokalny katalog, postęp i multimedia. Zachowaj źródłowe pliki na Windowsie na wypadek ponownego importu.

## Format i wznowienie

- `SHA256SUMS` to plik UTF-8 o rozmiarze do 64 KiB. Dopuszczalny jest początkowy BOM, puste linie oraz LF lub CRLF. Każdy wiersz z wpisem zawiera 64 znaki szesnastkowe, co najmniej jedną spację lub tabulator i samą nazwę `<wersja>-pack-NNN.zip`. Numer ma trzy cyfry od `001` do `999`. Ścieżki, duplikaty oraz ZIP-y spoza spisu są zgłaszane w podglądzie.
- Spis może zawierać do 128 ZIP-ów. Każdy ZIP i łączna zawartość pojedynczej paczki mają limit 128 MiB, co ogranicza sumę rozmiarów ZIP-ów w jednym imporcie do 16 GiB. Wstępny szacunek korzysta z rozmiaru ZIP-ów, które narzędzie Prawko zapisuje bez kompresji. Przed rozpakowaniem aplikacja porównuje dostępne miejsce także z rozmiarami ze sprawdzonego manifestu.
- Suma ZIP-a i wszystkie skróty z manifestu są sprawdzane strumieniowo. Aplikacja zapisuje potwierdzenie dopiero po zainstalowaniu wszystkich zasobów paczki. Po ponownym uruchomieniu sprawdza ich rozmiary i sumy SHA-256, więc przy wielu gigabajtach weryfikacja może zająć chwilę.
- Media są zapisywane w `noBackupFilesDir/catalog-media`, w osobnych katalogach dla wersji pytań. Pliki z takim samym SHA-256 są współdzielone w obrębie wersji. Przechowywane wcześniej paczki z cache pozostają dostępne do odczytu. Ponowna instalacja zapisuje ich trwałą kopię.
