# Zdajko 1.4 — kategorie prawa jazdy

Użytkownik wybiera kategorię z nagłówka **Start** lub z **Ustawień**. Aplikacja zapamiętuje wybór i pokazuje na kartach liczbę dostępnych pytań oraz postęp. Nauka, ulubione, powtórki, plan siedmiodniowy, statystyki, trening PRO i obie formy egzaminu korzystają z wybranej kategorii. Dostęp do Premium jest wspólny dla całej aplikacji.

Room 8 zachowuje pytania, wyniki, odpowiedzi, ulubione, zapisane zestawy, sesje nauki i otwarte egzaminy z poprzednich instalacji. Wspólne pytanie ma jeden rekord treści. Wyniki i ulubione dla tego pytania są zapisywane osobno w każdej kategorii. Domyślna kategoria aktualizowanej instalacji to B.

## Wynik importu katalogu z lipca 2026 r.

Odczytano arkusz `katalog`. Pominięto arkusz `W trakcie weryfikacji`. Wczytano 3084 odrębne prawidłowe pytania z przynajmniej jedną obsługiwaną kategorią. Importer odrzucił 11 błędnych wierszy w całym arkuszu, w tym 10 przypisanych do obsługiwanej kategorii. Szczegóły zapisuje w `import-report.json`.

| Kategoria | Pytania | Odrębne główne materiały | Bez mapowania w katalogu B |
| --- | ---: | ---: | ---: |
| AM | 1506 | 1262 | 232 |
| A1 | 1407 | 1209 | 130 |
| A2 | 1405 | 1208 | 129 |
| A | 1421 | 1210 | 128 |
| B1 | 1417 | 1196 | 23 |
| B | 2128 | 1700 | 7 |
| C1 | 1435 | 1211 | 104 |
| C | 1468 | 1230 | 121 |
| D1 | 1471 | 1225 | 119 |
| D | 1484 | 1232 | 123 |
| T | 1301 | 1121 | 113 |

Istniejąca mapa B obejmuje 3003 pliki, w tym 760 JPG i 2243 MP4. Dla całego katalogu brakuje mapowania 1289 nazw z XLSX. Wśród nich jest 679 materiałów głównych wymaganych do aktywacji kategorii, czyli 567 JPG i 112 WMV. Pozostałe 610 nazw dotyczy tłumaczeń PJM. Szczegóły raportu pokazują, które pliki udało się odnaleźć w dostarczonych ZIP-ach i które trzeba uzupełnić. Część nazw powtarza się między kategoriami.

Wersja z katalogiem używanym w 1.3 udostępnia B. Siedem brakujących głównych materiałów B występowało już w poprzednim katalogu. Egzamin nadal pomija pytania z brakującymi materiałami i sprawdza każdą kwotę losowania. Nową kategorię uaktywnia dopiero katalog z kompletem mapowań głównych materiałów i poprawną kontrolą HTTPS.

Egzamin WORD stosuje 20 pytań podstawowych i 12 specjalistycznych, sześć koszyków o wagach 1–3, maksymalnie 74 punkty, próg 68 oraz limit 25 minut. Silnik stosuje dotychczasowe limity etapów pytań i uniemożliwia powrót do poprzedniego pytania. Przed przekazaniem wydania do Play Console sprawdź wersję obowiązującą w dniu publikacji. [Rozporządzenie MI z 24 listopada 2023 r., § 19](https://eli.gov.pl/eli/DU/2023/2659/ogl) · [Ustawa o kierujących pojazdami, art. 51](https://eli.gov.pl/eli/DU/2011/151/ogl)

## 1. Przygotowanie pytań i plików na Windows 11

Użyj PowerShell, Pythona 3.11 lub nowszego i FFmpeg z enkoderem `libx264`. Potrzebujesz oryginalnego XLSX, **produkcyjnego** `questions.json` B w schemacie 1 używanego do kompilacji 1.3 oraz oryginalnych archiwów ZIP z materiałami Ministerstwa. Dotychczasowych 60 paczek ZIP Zdajko potrzebujesz wyłącznie do odtworzenia istniejących plików B. Sprawdź, czy folder wyjściowy mieści także konwertowane materiały.

Umieść pliki w folderach z przykładu lub zmień poniższe ścieżki na swoje. Przygotuj wszystkie oryginalne ZIP-y ze zdjęciami i filmami w `C:\Prawko\dane\oryginalne-zip`.

```powershell
Set-Location 'C:\Prawko\prawko'
$dane = 'C:\Prawko\dane'
$xlsx = Join-Path $dane 'KATALOG_dla_kandydatów_na_kierowców_072026.xlsx'
$bazaB = Join-Path $dane 'zdajko-1.3\questions.json'
$stage = Join-Path $dane 'zdajko-1.4-stage'
$ffmpeg = (Get-Command ffmpeg.exe -ErrorAction Stop).Source
$archiwa = @()
Get-ChildItem (Join-Path $dane 'oryginalne-zip') -File -Filter '*.zip' | ForEach-Object {
    $archiwa += '--media-zip'
    $archiwa += $_.FullName
}
if ($archiwa.Count -eq 0) { throw 'Brak oryginalnych ZIP-ów do uzupełnienia mediów.' }
py -3 .\tools\prepare_all_categories.py stage --xlsx "$xlsx" --base "$bazaB" `
    --output-dir "$stage" --ffmpeg "$ffmpeg" --rights-confirmed @archiwa
```

Jeśli masz kopię gotowego JSON-u z telefonu lub z narzędzi TEST, najpierw przygotuj zatwierdzone mapowanie B ze swoim oryginalnym `SHA256SUMS`. Wskaż otrzymany `questions.json` w `$bazaB`.

```powershell
py -3 .\tools\prepare_play_catalog.py prepare --xlsx "$xlsx" `
    --questions "$dane\katalog-B-test\questions.json" --sums "$dane\paczki-B\SHA256SUMS" `
    --output-dir "$dane\zdajko-1.3" --rights-confirmed
```

Katalog wyjściowy musi być nowy. Do samego przeliczenia pytań i brakujących nazw uruchom `stage` z nowym `--output-dir`, pomijając `@archiwa` i `--ffmpeg`. `import-report.json` zawiera błędne wiersze, liczniki kategorii, koszyki egzaminu, odnalezione ścieżki i problemy z ZIP. `upload-manifest.json` wymienia wyłącznie nowe zasoby. Zdjęcia trafiają do `media` jako JPG, a nowe WMV są konwertowane na MP4 obsługiwane przez Androida. Te same bajty mają wspólną nazwę SHA-256.

## 2. Publikacja dodatków na autofence.pl

Prześlij zawartość `$stage\media` do istniejącego katalogu WWW `prawko-media/DEMO-2026-07-B-MEDIA-2/media/`. Zachowaj obecne pliki, `.htaccess`, 60 paczek ZIP i `SHA256SUMS`. Zdajko korzysta z tych samych adresów dla materiałów współdzielonych, więc zachowuje cache i pobrane wcześniej dane. Do uruchomienia nowych kategorii wystarczą pojedyncze JPG i MP4.

Jeśli hosting udostępnia SFTP, ustaw konto z kluczem SSH, zweryfikuj odcisk serwera w panelu hostingu i połącz się raz przez `sftp`, aby zapisać zweryfikowany klucz hosta. Zmień `LOGIN@SERWER` oraz `public_html` na wartości z panelu. Skrypt sprawdza SHA-256 każdego lokalnego pliku i zmienia jego zdalną nazwę dopiero po wysłaniu.

```powershell
py -3 .\tools\prepare_all_categories.py publish --stage-dir "$stage" `
    --sftp 'LOGIN@SERWER' --web-root 'public_html'
```

Możesz też przesłać same pliki `*.jpg` i `*.mp4` klientem SFTP lub FTPS. Test HTTPS wymaga `Content-Type: image/jpeg` i `video/mp4`, obsługi `Range` z odpowiedzią `206` dla MP4 oraz `Cache-Control` z `immutable`. [Ustawienia hostingu dla pojedynczych zasobów](zdajko-multimedia-online.md)

## 3. Kontrola dostępności i prywatny katalog do podpisanego AAB

Po wysłaniu plików uruchom `activate`. Polecenie sprawdza wszystkie główne materiały wybranych kategorii, sumy SHA-256 zdjęć, obsługę HTTP Range i pełne SHA-256 nowych filmów. Wyniki zapisuje w `hosting-report.json`. Utworzenie katalogu z nowymi kategoriami wymaga kompletnej kontroli. Listę po `--categories` możesz ograniczyć do kategorii sprawdzanych w danym wydaniu.

```powershell
$katalog = Join-Path $dane 'zdajko-1.4-play\questions.json'
py -3 .\tools\prepare_all_categories.py activate --stage-dir "$stage" `
    --categories AM A1 A2 A B1 B C1 C D1 D T --output "$katalog"
(Get-FileHash -Algorithm SHA256 "$katalog").Hash.ToLowerInvariant()
```

1. Umieść końcowy `questions.json` za prywatnym adresem HTTPS z czasowym dostępem dla workflow. Skoroszyt, raporty i klucze przechowuj poza repozytorium i publicznym katalogiem WWW.
2. W GitHub Actions ustaw prywatny adres w sekrecie `PRAWKO_PLAY_CATALOG_URL` i podaj sumę końcowego pliku w zmiennej `PRAWKO_PLAY_CATALOG_SHA256`. Pozostaw dotychczasowy `PRAWKO_MEDIA_INDEX_SHA256` oraz klucz upload Google Play.
3. Na `main` uruchom **Android Play Closed Testing** z potwierdzeniem praw i `version_name` równym `1.4.0`. Workflow sprawdzi nowe materiały przez HTTPS przed podpisaniem, zweryfikuje tożsamość aplikacji i zachowa rosnący `versionCode`. Pobierz `prawko-play-closed-test-aab` z sekcji **Artifacts**. [Workflow wydania](https://github.com/kogonowski52-png/prawko/actions/workflows/android-play-closed-test.yml)
4. W Play Console ręcznie dodaj AAB do testów zamkniętych. Na Samsungu zaktualizuj aplikację bez odinstalowania 1.3. Sprawdź wyniki, ulubione i otwartą próbę B. Następnie zapisz postęp w nowej kategorii, zmień ją na B i sprawdź przywrócenie właściwego postępu. Otwórz zdjęcie, odtwórz film i sprawdź egzamin z nowej kategorii. [Instrukcja przesłania do Play Console](etap-10-aab-google-play-closed-testing.md)
