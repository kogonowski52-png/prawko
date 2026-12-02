# Etap 7 — hosting Prawko na home.pl (autofence.pl)

## Zmiana infrastruktury

Użytkownik wybrał **home.pl i domenę autofence.pl ZAMIAST AZ.pl/budowlaneai.pl**. Nie konfiguruj ani nie hardcoduj poprzedniego hostingu.

Planowana subdomena: **media.autofence.pl**. To adres docelowy, NIE potwierdzony jeszcze jako uruchomiony. Użytkownik musi sam utworzyć go w panelu home.pl, przypisać do hostingu i osobnego katalogu WWW oraz włączyć HTTPS z ważnym certyfikatem. Nie znamy pakietu hostingowego home.pl ani wolnego miejsca — nie zakładaj, że 7,26 GiB się zmieści.

Wskazówki od home.pl:
- Tworzenie subdomeny w Panelu klienta: https://pomoc.home.pl/baza-wiedzy/jak-utworzyc-subdomene-w-panelu-klienta (Domeny → autofence.pl → Dodaj subdomenę → media).
- Katalogi publiczne WWW: https://pomoc.home.pl/baza-wiedzy/umiescic-strone-www-serwerze-home-pl-struktura-katalogow . Oddzielny podkatalog w public_html, np. prawko-media, niezależny od istniejącej witryny.
- SFTP: https://pomoc.home.pl/baza-wiedzy/bezpieczne-polaczenie-sftp-z-serwerem-w-home-pl . Oficjalny port home.pl SFTP: **22222**; dane FTP dostępne w panelu. Nie udostępniaj loginu ani hasła.

## Dane pozostające lokalnie na komputerze

- Katalog TEST: C:\Prawko\prawko\local-data\review-2026-07-B-media-ready-v2\questions.json
- Wersja: DEMO-2026-07-B-MEDIA-2, 2128 pytań.
- Paczki: C:\Prawko\prawko\local-data\packs-2026-07-B-media-ready-v2\ — 60 plików ZIP, SHA256SUMS, 3003 JPG/MP4, ok. 7,26 GiB.
- Nieprzygotowane ok. 36 problematycznych materiałów i 1 brakujący oryginał. Nie obiecuj pełnego pokrycia.
- **Nie publikuj danych ministerialnych na GitHubie**. Na WWW udostępniaj wyłącznie materiały, dla których użytkownik ma uprawnienia do publicznego komercyjnego hostowania.

## Planowana struktura w katalogu WWW subdomeny

prawko/DEMO-2026-07-B-MEDIA-2/SHA256SUMS
prawko/DEMO-2026-07-B-MEDIA-2/DEMO-2026-07-B-MEDIA-2-pack-001.zip
...
prawko/DEMO-2026-07-B-MEDIA-2/DEMO-2026-07-B-MEDIA-2-pack-060.zip

Planowany bazowy HTTPS: https://media.autofence.pl/prawko/
Planowany plik indeksu: https://media.autofence.pl/prawko/DEMO-2026-07-B-MEDIA-2/SHA256SUMS

## Test serwera przed przeniesieniem 7,26 GiB

1. Zweryfikuj minimum 8–10 GiB wolnej przestrzeni WWW i ważny HTTPS.
2. Prześlij przez SFTP **tylko SHA256SUMS i pack-001.zip**, w tej samej wersji i z oryginalnymi nazwami.
3. Na PC sprawdź żądaniem curl.exe -I oba adresy HTTPS, status 200, certyfikat, Content-Length, ewentualnie Range 206. Pobierz pierwszy ZIP do osobnego folderu i porównaj SHA-256 z odpowiednim wierszem SHA256SUMS. Nie myl odpowiedzi HTML 200 z rzeczywistym plikiem ZIP.
4. Dopiero po potwierdzonym sukcesie prześlij pozostałe 59 ZIP. Nie zmieniaj nazw/sum. Wyłącz listowanie katalogów. Jeśli adres jest publiczny, każdy posiadający URL może pobierać materiał. Przed produkcją sprawdź obciążenie i regulamin swojego pakietu home.pl.

## Następny etap Codexa (po udanym teście pierwszej paczki)

- Dostosuj **Prawko Katalog TEST** do automatycznego pobierania przez HTTPS z konfigurowalnej bazy https://media.autofence.pl/prawko/ zamiast AZ.pl. Nie koduj działającego URL, zanim go nie sprawdzimy.
- Pobieraj SHA256SUMS z limitem i waliduj na podstawie **zaufanego podpisu lub SHA-256 indeksu umieszczonego w konfiguracji aplikacji**; nie ufaj jedynie hashom z tego samego niezaufanego hosta co ZIP.
- Pobieraj strumieniowo po jednym ZIP i instaluj po SHA/manifest przez istniejący MediaPackCache. Usuwaj plik tymczasowy po instalacji, zapisuj media do filesDir lub noBackupFilesDir zamiast cacheDir.
- Pokaż łączny postęp, stan zainstalowanych paczek, przycisk Wi-Fi only/pauza/ponów, kontrolę miejsca, przejrzyste błędy. Wznawiaj poprawne już zweryfikowane paczki; nie pobieraj ich ponownie.
- Obsłuż błędy 404/429/5xx, timeouty, przekierowania HTTP, niespójny manifest, uszkodzony ZIP, zmianę wersji, przepełnienie dysku. Zachowaj lokalny import przez SAF.
- Testy syntetyczne e2e i jednostkowe, debug TEST APK przez GitHub Actions. Nie wysyłaj prawdziwych materiałów do repozytorium.

Ten dokument jest planem. Nie potwierdzono jeszcze, że subdomena jest aktywna, ani nazwy pakietu home.pl.
