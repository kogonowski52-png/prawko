# Etap 7 — hosting Prawko na home.pl (autofence.pl)

## Zmiana infrastruktury

Użytkownik wybrał **home.pl i domenę autofence.pl ZAMIAST AZ.pl/budowlaneai.pl**. Nie konfiguruj ani nie hardcoduj poprzedniego hostingu.

**Wybrany wariant:** główna domena z już istniejącym certyfikatem SSL, **https://autofence.pl/prawko-media/**; NIE używać media.autofence.pl, ponieważ certyfikat homeSSL Start użytkownika obejmuje autofence.pl i www.autofence.pl, a nie media.autofence.pl. Potwierdź przez HTTPS, że główna domena działa oraz że odpowiednie pliki są serwowane. Nie znamy pakietu hostingowego home.pl ani wolnego miejsca — nie zakładaj, że 7,26 GiB się zmieści.

Wskazówki od home.pl:
- Nie zmieniaj przypisania głównej domeny `autofence.pl`. W Panelu klienta home.pl sprawdź jej obecny katalog WWW (Usługi WWW → serwer → Przypisane domeny → autofence.pl); może to być główny katalog lub podkatalog. Utwórz folder prawko-media WEWNĄTRZ aktywnego katalogu WWW tej domeny, aby nie naruszyć istniejącej witryny. Instrukcja: https://pomoc.home.pl/baza-wiedzy/z-jakiej-bazy-danych-i-folderu-z-plikami-korzysta-moja-strona-www .
- Katalogi publiczne WWW: https://pomoc.home.pl/baza-wiedzy/umiescic-strone-www-serwerze-home-pl-struktura-katalogow . Nie zakładaj automatycznie, że root domeny to /public_html; często domenę skierowano do oddzielnego podkatalogu.
- SFTP: https://pomoc.home.pl/baza-wiedzy/bezpieczne-polaczenie-sftp-z-serwerem-w-home-pl . Oficjalny port home.pl SFTP: **22222**; dane FTP dostępne w panelu. Nie udostępniaj loginu ani hasła.

## Dane pozostające lokalnie na komputerze

- Katalog TEST: C:\Prawko\prawko\local-data\review-2026-07-B-media-ready-v2\questions.json
- Wersja: DEMO-2026-07-B-MEDIA-2, 2128 pytań.
- Paczki: C:\Prawko\prawko\local-data\packs-2026-07-B-media-ready-v2\ — 60 plików ZIP, SHA256SUMS, 3003 JPG/MP4, ok. 7,26 GiB.
- Nieprzygotowane ok. 36 problematycznych materiałów i 1 brakujący oryginał. Nie obiecuj pełnego pokrycia.
- **Nie publikuj danych ministerialnych na GitHubie**. Na WWW udostępniaj wyłącznie materiały, dla których użytkownik ma uprawnienia do publicznego komercyjnego hostowania.

## Docelowa struktura we właściwym katalogu WWW autofence.pl

prawko-media/DEMO-2026-07-B-MEDIA-2/SHA256SUMS
prawko-media/DEMO-2026-07-B-MEDIA-2/DEMO-2026-07-B-MEDIA-2-pack-001.zip
...
prawko-media/DEMO-2026-07-B-MEDIA-2/DEMO-2026-07-B-MEDIA-2-pack-060.zip

Docelowy bazowy HTTPS: https://autofence.pl/prawko-media/
Docelowy indeks: https://autofence.pl/prawko-media/DEMO-2026-07-B-MEDIA-2/SHA256SUMS

## Test serwera przed przeniesieniem 7,26 GiB

1. Zweryfikuj minimum 8–10 GiB wolnej przestrzeni WWW i ważny HTTPS dla autofence.pl. Najpierw przetestuj mały testowy plik tekstowy w katalogu prawko-media, aby upewnić się, że nie zmieniono dotychczasowej strony.
2. Prześlij przez SFTP **tylko SHA256SUMS i pack-001.zip**, w tej samej wersji i z oryginalnymi nazwami.
3. Na PC sprawdź żądaniem curl.exe -I oba adresy HTTPS, status 200, certyfikat, Content-Length, ewentualnie Range 206. Pobierz pierwszy ZIP do osobnego folderu i porównaj SHA-256 z odpowiednim wierszem SHA256SUMS. Nie myl odpowiedzi HTML 200 z rzeczywistym plikiem ZIP.
4. Dopiero po potwierdzonym sukcesie prześlij pozostałe 59 ZIP. Nie zmieniaj nazw/sum. Wyłącz listowanie katalogów. Jeśli adres jest publiczny, każdy posiadający URL może pobierać materiał. Przed produkcją sprawdź obciążenie i regulamin swojego pakietu home.pl.

## Potwierdzony stan wdrożenia (2026-12-02)

- Użytkownik przesłał **60/60 ZIP-ów** na home.pl do `https://autofence.pl/prawko-media/DEMO-2026-07-B-MEDIA-2/`; następnie PowerShell potwierdził metodą HEAD **HTTP 200 i identyczny rozmiar dla każdej paczki 001–060**.
- `curl.exe -I` zwrócił `200 OK` dla `SHA256SUMS` (6180 bajtów) i `pack-001.zip` (133902111 bajtów); certyfikat `autofence.pl` działa poprawnie.
- Użytkownik pobrał `pack-001.zip` przez HTTPS i uzyskał identyczne SHA-256 jak w lokalnym `SHA256SUMS`.
- SHA-256 pliku `SHA256SUMS` pobranego z serwera zgadzał się z lokalnym oryginałem. HEAD i zgodne rozmiary pozostałych 59 ZIP **nie** zastępują pełnej weryfikacji SHA-256 każdej paczki podczas instalacji.
- **Nie wracaj do media.autofence.pl** (niezgodny certyfikat). Nie używaj AZ.pl.

## Etap 8 — implementacja automatycznego pobierania HTTPS

**Wszystkie 60 ZIP-ów i indeks są dostępne, pierwsza paczka przeszła pełne SHA-256.** Dalszą implementację, realne ścieżki Kotlin i testy opisuje [Etap 8 — pobieranie multimediów HTTPS](etap-8-pobieranie-multimediow-https.md). Ten dokument to konfiguracja serwera, a implementację prowadź według Etapu 8.

### Wcześniejsze założenia implementacyjne

- Dostosuj **Prawko Katalog TEST** do automatycznego pobierania przez HTTPS z konfigurowalnej bazy https://autofence.pl/prawko-media/ zamiast AZ.pl. Nie koduj działającego URL, zanim go nie sprawdzimy.
- Pobieraj SHA256SUMS z limitem i waliduj na podstawie **zaufanego podpisu lub SHA-256 indeksu umieszczonego w konfiguracji aplikacji**; nie ufaj jedynie hashom z tego samego niezaufanego hosta co ZIP.
- Pobieraj strumieniowo po jednym ZIP i instaluj po SHA/manifest przez istniejący MediaPackCache. Usuwaj plik tymczasowy po instalacji, zapisuj media do filesDir lub noBackupFilesDir zamiast cacheDir.
- Pokaż łączny postęp, stan zainstalowanych paczek, przycisk Wi-Fi only/pauza/ponów, kontrolę miejsca, przejrzyste błędy. Wznawiaj poprawne już zweryfikowane paczki; nie pobieraj ich ponownie.
- Obsłuż błędy 404/429/5xx, timeouty, przekierowania HTTP, niespójny manifest, uszkodzony ZIP, zmianę wersji, przepełnienie dysku. Zachowaj lokalny import przez SAF.
- Testy syntetyczne e2e i jednostkowe, debug TEST APK przez GitHub Actions. Nie wysyłaj prawdziwych materiałów do repozytorium.

Ten dokument opisuje zweryfikowaną **główną domenę** `autofence.pl`, nie subdomenę; nazwa pakietu home.pl nadal jest nieznana.
