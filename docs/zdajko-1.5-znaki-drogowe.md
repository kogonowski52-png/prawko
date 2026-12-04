# Zdajko 1.5 — znaki drogowe

Moduł działa w zakładkach **Start** i **Nauka**. Ma wyszukiwanie lokalne, listy grup, szczegóły, ulubione, ostatnio przeglądane znaki i cztery tryby quizu. W quizie można wybrać 10, 20 albo 40 pytań oraz utworzyć własny zestaw z wybranej grupy. Maksymalna liczba pytań wynika z zadań dostępnych w danym trybie. Po wyjściu z quizu zapisane pytanie i wybór odpowiedzi czekają na wznowienie.

Wyniki, błędy i postępy wszystkich znaków są wspólne dla kategorii prawa jazdy. Room 9 dodaje trzy tabele przeznaczone dla znaków. Migracja z Room 8 zachowuje katalog pytań, przypisania do kategorii, wyniki WORD, ulubione i plany nauki. Kolejne powtórki znaków stosują odstępy 1, 3, 7 i 14 dni. Błędna odpowiedź przywraca znak do powtórek na dziś.

## Katalog w aplikacji

Katalog `pl-2026-02-19` zawiera **380 oznaczeń i 380 urzędowych grafik** porównanych z załącznikiem do rozporządzenia i nowelizacjami dostępnymi w przekazanych PDF-ach. Aktualność przepisów wymaga potwierdzenia przed wydaniem. Katalog obejmuje 13 grup. Grafiki i tekst zajmują około 10 MiB i są dostępne po instalacji aplikacji. Każda grafika ma adres oryginalnej strony PDF, sumę SHA-256 oraz opis wyglądu dla TalkBack. Opisy w quizie podają widoczne cechy wzoru. Nazwa i kod pojawiają się w opisie grafiki po sprawdzeniu odpowiedzi.

| Grupa | Liczba |
| --- | ---: |
| Ostrzegawcze | 42 |
| Zakazu | 46 |
| Nakazu | 21 |
| Informacyjne | 76 |
| Kierunku i miejscowości | 36 |
| Uzupełniające | 30 |
| Przed przejazdami kolejowymi | 9 |
| Poziome | 30 |
| Tabliczki | 50 |
| Dodatkowe dla rowerzystów | 10 |
| Dodatkowe dla tramwajów | 9 |
| Dodatkowe dla pojazdów wojskowych | 7 |
| Sygnały świetlne i sygnały dla komunikacji | 14 |

W trybach z czterema odpowiedziami dostępnych jest 370 znaków. Dziesięć oznaczeń o podobnych wariantach graficznych pozostaje w trybie prawda–fałsz. Powtórka błędów dobiera pytania z obu formatów na podstawie odpowiedzi użytkownika.

Zrzuty pokazują wyszukanie urzędowego znaku A-7 i quiz rozwiązany na emulatorze Androida w trybie samolotowym. [Start modułu](obrazy/zdajko-1.5/znaki-start.png) · [Karta znaku](obrazy/zdajko-1.5/znaki-szczegoly.png) · [Quiz](obrazy/zdajko-1.5/znaki-quiz.png) · [Wynik](obrazy/zdajko-1.5/znaki-wynik.png)

Kompletność porównano 3 grudnia 2026 r. z tekstem jednolitym i czterema nowelizacjami z urzędowych PDF-ów przekazanych do opracowania. Wzory przejściowe opisują warunki przy właściwych znakach E, z uwzględnieniem §§ 2–3 zmiany z 2026 r. Bezpośrednie wejście na oficjalne strony w środowisku kompilacji zwracało HTTP 403. Przed publikacją sprawdź relacje aktu w ELI i ewentualne późniejsze zmiany. [Ministerstwo Infrastruktury](https://www.gov.pl/web/infrastruktura/znaki-i-sygnaly-drogowe) · [Tekst jednolity Dz.U. 2019 poz. 2310](https://eli.gov.pl/eli/DU/2019/2310/ogl) · [Nowelizacja Dz.U. 2026 poz. 133](https://eli.gov.pl/eli/DU/2026/133/ogl)

Grafiki to wycinki urzędowych wzorów, objętych art. 4 pkt 1 i 2 ustawy o prawie autorskim i prawach pokrewnych. Ponowne wycięcie wszystkich rysunków z zapisanych prostokątów w PyMuPDF 1.26.6 dało te same pliki PNG, bajt po bajcie. [Przepisy o prawie autorskim](https://eli.gov.pl/eli/DU/1994/83/ogl) · [Wykaz kodów](dane/zdajko-1.5/codes.txt) · [Strony, współrzędne i sumy SHA-256 grafik](dane/zdajko-1.5/figures.csv) · [Sumy SHA-256 dokumentów](dane/zdajko-1.5/source-digests.csv)

### Weryfikacja przyszłych aktualizacji

1. Pobierz urzędowe PDF-y z tekstem i rysunkami dla Dz.U. 2019 poz. 2310, zmian z 2021 r. poz. 433 i 2065, z 2022 r. poz. 2372 i z 2026 r. poz. 133. Na stronie aktu sprawdź relacje i uwzględnij późniejsze zmiany obowiązujące w dniu opracowania. Zapisz adres źródła, datę kontroli oraz SHA-256 każdego PDF-u.
2. Spisz kody z aktualnego załącznika. Porównaj nazwy i znaczenia z właściwymi paragrafami. Dla nowelizacji z 2026 r. sprawdź m.in. D-23b, D-23c, E-1c, E-2d, E-14, E-20, E-20a, F-23, F-24, W-7 i P-3. Uwzględnij przepisy przejściowe z §§ 2–3, zwłaszcza zasady dotyczące dawnych tablic i drogowskazów.
3. Dla każdego obrazu ustal prawo do użycia. Dla wzoru pochodzącego bezpośrednio z urzędowego załącznika odnotuj numer strony, źródło i podstawę użycia po sprawdzeniu art. 4 ustawy o prawie autorskim. Dla zewnętrznego obrazu zachowaj licencję i informacje wymagane przez właściciela praw. Porównaj proporcje, treść, orientację i kolory z aktualnym wzorem. [Ustawa o prawie autorskim i prawach pokrewnych, art. 4](https://eli.gov.pl/eli/DU/1994/83/ogl)
4. Ułóż trzy lub więcej jednoznacznych odpowiedzi błędnych na podstawie innych zweryfikowanych znaków. Przygotuj parę osobnych twierdzeń prawda/fałsz oraz ich uzasadnienia. Uwzględnij warunki, które decydują o poprawności odpowiedzi. Jeśli zadania dla znaku wymagają dalszej pracy, pozostaw `exercises` puste i udostępnij jedynie kartę znaku.
5. Zatwierdź kompletność w porównaniu z wykazem kodów dla opisanego zakresu. Katalog częściowy używa `complete: false`. Dla katalogu kompletnego `inventory` zawiera `source`, `sha256` wykazu i `codes` wszystkich znaków tego zakresu. Sumę licz z kodów w kolejności wykazu, z separatorem LF i końcowym znakiem nowego wiersza. Zweryfikuj opisy dostępności rysunków, aby mówiły o elementach widocznych w grafice i w quizie nie podawały znaczenia.

## Przygotowanie zweryfikowanego pakietu

Zachowaj oficjalne pliki źródłowe w lokalnym katalogu. W `verified-signs.json` umieść `pdfs` z kluczami dokumentów oraz polami `file`, `sha256` i `source`. Pole `catalog` zawiera `schemaVersion: 1`, `version`, `reviewedOn`, `complete` i tablicę `signs`. Każdy wpis ma poniższe pola.

| Pole | Zawartość |
| --- | --- |
| `id`, `code` | Stabilny identyfikator oraz oficjalny kod znaku |
| `name`, `summary`, `meaning`, `conditions` | Oficjalna nazwa, prosty skrót, znaczenie oraz istotne warunki lub wyjątki |
| `group`, `relatedToCycling` | Klucz grupy z `SignGroup` i informacja o związku z ruchem rowerowym |
| `citation` | Pola `publication`, `reference` i oficjalny adres `url` |
| `verification` | `VERIFIED` po weryfikacji treści i wzoru |
| `graphic` | `source`, `basis`, `rights` i opcjonalnie `visualDescription`. Gotowy rekord zawiera też `path` i `sha256`. |
| `pdfCrop` | `pdf` będący kluczem obiektu `pdfs`, `page` liczona od 1 oraz `bounds` w punktach PDF w kolejności `x0`, `y0`, `x1`, `y1` |
| `exercises` | `answerLabel`, tablica `distractors` zawierająca od 3 do 12 identyfikatorów lub pusta, para `trueClaim` i `falseClaim` z polami `statement` i `explanation`. Całe pole może mieć wartość `null`. |

W PowerShell przygotuj katalog PNG z zatwierdzonych obszarów PDF. `stage-pdfs` wymaga Pythona 3.11 i PyMuPDF, zachowuje proporcje, porównuje sumy dokumentów i sprawdza pakiet przed przekazaniem gotowego folderu.

```powershell
Set-Location 'C:\Prawko\prawko'
$znaki = 'C:\Prawko\dane\znaki'
py -3 -m pip install PyMuPDF
py -3 .\tools\road_signs_catalog.py stage-pdfs `
    --reviewed "$znaki\verified-signs.json" --pdf-directory "$znaki\pdf" `
    --output "$znaki\road-signs"
py -3 .\tools\road_signs_catalog.py validate --directory "$znaki\road-signs"
```

Dla plików z osobną udokumentowaną licencją (`EXPLICIT_LICENSE`) umieść zatwierdzone PNG pod `images/<sha256>.png` i uzupełnij `path` oraz `sha256` w `catalog.json`. Po udanej kontroli przenieś gotowy folder `road-signs` do `app/src/main/assets/road-signs`. Jeżeli plik wejściowy jest SVG, najpierw wyrenderuj zweryfikowaną grafikę jako statyczne PNG, zachowując kolory i proporcje oraz pomijając odwołania sieciowe. Limit grafiki to 512 KiB i 900 × 900 pikseli, a zbiorczy limit grafik to 32 MiB.

## Testy i połączenie z wersją wszystkich kategorii

```powershell
py -3 .\tools\road_signs_catalog.py validate --directory .\app\src\main\assets\road-signs
py -3 -m unittest discover -s tools/tests -v
.\gradlew.bat -PprawkoLocalPreview=true :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat -PprawkoLocalPreview=true :app:connectedDebugAndroidTest
```

1. Dokończ weryfikację multimediów kategorii w wydaniu 1.4 i zachowaj jego prywatny `questions.json` na potrzeby przyszłej kompilacji. Przygotowanie znaków korzysta z osobnego folderu i osobnych zasobów. [Instrukcja 1.4](zdajko-1.4-kategorie.md)
2. Gdy `main` zawiera zatwierdzony kod 1.4, odśwież go i utwórz gałąź integracyjną. Zastosuj zmiany z gałęzi znaków przez Pull Request lub na tej gałęzi roboczej. W razie konfliktu połącz odrębne ścieżki nawigacji, zachowaj migracje w ich kolejności i sprawdź wygenerowany `9.json` z ostatnim schematem opublikowanej wersji.

   ```powershell
   git fetch origin
   git switch -c integration/zdajko-1-5 origin/main
   git merge --no-ff origin/feature/zdajko-1-5-road-signs
   ```

3. Powtórz walidację, lint i test aktualizacji APK na kopii danych. Sprawdź kategorię B oraz jedną z dodatkowych kategorii z gotowymi mediami, pobrane wcześniej multimedia, wznowienie nauki i stan Premium. Włącz tryb samolotowy i przejdź katalog znaków, quiz i historię. Na Samsungu sprawdź grafiki wraz z treścią w każdej grupie oraz quiz z TalkBack i większą czcionką.
4. Dopiero po zatwierdzeniu źródeł i ukończeniu prac 1.4 przenieś gałąź integracyjną do `main`. Wyczyść konflikty wersjonowania w konfiguracji wydania, wybierz `1.5.0` i `versionCode` większy niż ostatni użyty w Play Console. Wysyłkę AAB do testów zamkniętych zatwierdza ręcznie właściciel aplikacji.
