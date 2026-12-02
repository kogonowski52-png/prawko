# Etap 7 — hosting paczek Prawko na AZ.pl

## Konfiguracja

- Hosting użytkownika: AZ.pl Basic; domena: `budowlaneai.pl`.
- Proponowana subdomena do wydzielonego hostingu statycznych plików: `media.budowlaneai.pl` (użytkownik musi ją najpierw utworzyć w panelu AZ.pl i zapewnić poprawny HTTPS).
- W katalogu WWW przypisanym do subdomeny utwórz `prawko/DEMO-2026-07-B-MEDIA-2/`.
- **Projektowane** adresy (NIE potwierdzono jeszcze, że istnieją):
  - `https://media.budowlaneai.pl/prawko/DEMO-2026-07-B-MEDIA-2/SHA256SUMS`
  - `https://media.budowlaneai.pl/prawko/DEMO-2026-07-B-MEDIA-2/DEMO-2026-07-B-MEDIA-2-pack-001.zip`
- Źródła tylko na komputerze użytkownika:
  - `C:\Prawko\prawko\local-data\review-2026-07-B-media-ready-v2\questions.json` (2128 pytań; lokalny import do APK TEST)
  - `C:\Prawko\prawko\local-data\packs-2026-07-B-media-ready-v2\` (60 ZIP, 7,26 GiB, 3003 JPG/MP4, plik `SHA256SUMS`).
- Zdecydowanie NIE kopiuj oryginalnego XLSX ani źródłowych archiwów 19 GiB na publiczny serwer. Nie wgrywaj pliku `questions.json` na publiczny serwer bez wyraźnego planu jego udostępniania; w TEST katalog jest importowany z telefonu.

## Najpierw test jednej paczki

1. AZ.pl → Domeny → `budowlaneai.pl` → Subdomeny → Dodaj subdomenę `media`, przypisz do Basic, ustaw dedykowany katalog WWW i certyfikat SSL.
2. Przez **szyfrowany** SFTP/FTPS (zależnie od wsparcia na koncie), lub bezpieczną przeglądarkową funkcję hostingu, wgraj do WWW w `prawko/DEMO-2026-07-B-MEDIA-2/` tylko `SHA256SUMS` i pierwszy `DEMO-2026-07-B-MEDIA-2-pack-001.zip`. Nie udostępniaj loginu ani hasła do hostingu w czacie, repo lub w apce.
3. Na PC sprawdź poprzez HTTPS `curl.exe -I` na obu zaprojektowanych URL-ach i pobierz pierwszą paczkę z przeglądarki do niezależnego pliku; porównaj SHA-256 z pierwszym wierszem `SHA256SUMS`. Sprawdź nagłówki `Content-Length`, `Content-Type`, `Accept-Ranges` (jeśli serwer wspiera wznawianie), `200 OK`/ `206 Partial Content`; nie zakładaj wsparcia Range bez testu. Unikaj przezroczystych transformacji ZIP przez serwer.
4. Dopiero po sukcesie prześlij pozostałe 59 paczek. Nie modyfikuj nazw, nie przepakowuj, nie zmieniaj SHA256SUMS. Nie ustawiaj publicznego listing directory i nie ujawniaj FTP; pamiętaj, że bez uwierzytelnienia każdy znający URL może pobrać media. Sprawdź, czy komercyjne prawa obejmują publiczne hostowanie i udostępnianie paczek.

## Następny etap Codexa — pobieranie przez HTTPS

Po potwierdzeniu pierwszego URL zaimplementuj w **Prawko Katalog TEST** (nie udawaj, że już działa):

- W Ustawienia → Multimedia przycisk `Pobierz multimedia`, wyświetl wersję katalogu, 60 paczek, łączny rozmiar i wymagane wolne miejsce.
- Wymagaj HTTPS oraz jednej jawnej, nieedytowalnej bazy URL skonfigurowanej wyłącznie dla TEST: `https://media.budowlaneai.pl/prawko/`; znaki w nazwach tylko zgodne z regexem wersji/paczki i bez przekierowań na HTTP/obce hosty.
- Pobierz `SHA256SUMS` z limitami bajtów i precyzyjnym parserem; zweryfikuj autentyczność manifestu (pin SHA-256 manifestu w zaufanej konfiguracji apki lub podpis cyfrowy, NIE wyłącznie hash ZIP z tego samego hosta). Powiąż manifest z aktywnym `datasetVersion`. Nie instaluj paczek innych wersji.
- Pobieraj ZIP po jednym do pliku tymczasowego, z limitem 128 MiB, strumieniowo bez wczytywania do RAM; porównuj hash i instaluj przez istniejący `MediaPackCache.install`. Po udanej instalacji usuwaj tymczasowy ZIP. Nie trzymaj 7,26 GiB skompresowanych i 7,26 GiB rozpakowanych danych naraz.
- Zapisuj media na stałe (`filesDir`/`noBackupFilesDir`), nie w `cacheDir`, aby Android nie usuwał ich samoczynnie. Ogranicz pamięć podręczną i wydajność; brak podwójnego pobrania zainstalowanych ZIP. Po przerwaniu wznawiaj od ostatniej zweryfikowanej paczki, również po restarcie apki.
- Pozwól użytkownikowi wybrać Wi-Fi only, pauza, anulowanie, ponów, pokaż postęp X/60, zajęte miejsce, błędy. Praca w tle tylko z prawidłowym mechanizmem Android i powiadomieniami; respektuj ograniczenia platformy, nie obiecuj nieprzerwanego pobierania po ubiciu procesu.
- Zadbaj o retry/backoff dla HTTP 429/5xx, obsługę błędów sieci, timeoutów, niekompletnych pobrań, przekierowań, 404 i braku miejsca. Nie bombarduj AZ.pl requestami.
- Zachowaj możliwość importu lokalnego ZIP i katalogu przez SAF, a także obecny DEMO APK. Nie dodawaj prawdziwych materiałów do publicznego GitHuba.
- Testy JVM: zaufany manifest, traversal, niezgodne wersje, niepełna paczka, błędna suma, niska przestrzeń, restart i wznawianie, timeout; na emulatorze przejście import→media→nauka z małą paczką syntetyczną. CI buduje APK bez prywatnych danych.
- Ostateczne wydanie produkcyjne wymaga niezależnej kontroli aktualności prawnej katalogu i prawa użytkownika do publicznego hostowania/licencjonowania zdjęć/filmów oraz obciążenia i warunków hostingu.

**Błąd do uniknięcia:** nie implementować pobierania 60 ZIP zanim test pierwszej paczki potwierdzi publiczną dostępność, HTTPS i poprawny SHA. Konfiguracja domeny nie jest wykonywana automatycznie przez samo dodanie tego dokumentu do GitHub.
