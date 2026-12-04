# Zdajko 1.7 — Kurs teorii

Z ekranu **Start** lub **Nauka** otwórz **Kurs teorii**. Kurs pokazuje lekcje dla aktywnej kategorii. Zakładka **Nauka działami** korzysta z osobnych przypisań do tematów i otwiera istniejący tryb nauki z jego filtrami, ulubionymi i powtórką błędów. Po sprawdzeniu odpowiedzi aplikacja pokazuje dostępne uzasadnienie, regułę, źródło i datę kontroli. Wyjaśnienia są dostępne także podczas inteligentnych powtórek i powtórki błędów po egzaminie. Przebieg egzaminu WORD nie wyświetla wyjaśnień.

Lekcję można wznowić od ostatniej zapisanej części, wraz z wyborami w sprawdzianie. Do ukończenia lekcji potrzeba wszystkich poprawnych odpowiedzi w krótkim sprawdzianie. Każda próba zapisuje wynik i datę. Po błędzie można otworzyć odpowiednią część lekcji i ponownie wykonać sprawdzian. Dane są przypisane do kategorii. Room 9 → 10 dodaje dwie tabele. Gdy treść lekcji zmieni rewizję, historia wcześniejszych prób pozostaje dostępna, a nową treść można przejść od początku.

## Pilotaż i zakres kontroli

Pakiet `pl-pilot-2026-12-04` zawiera osiem zweryfikowanych lekcji, osiem zaplanowanych lekcji wymagających weryfikacji, osiem wyjaśnień i osiem unikalnych pytań przypisanych do działów. Pytanie może należeć do kilku działów. Lekcje pilotażowe obejmują B-2/D-3, A-7/B-20, C-12 z A-7, S-1 i S-2, B-33/B-34, P-2/P-4, B-35/B-36 oraz D-6/D-6a/D-6b. Ćwiczenia w lekcjach są autorskimi sprawdzianami materiału. Liczba wyjaśnień dotyczy pytań Ministerstwa z prywatnego katalogu 3 084 rekordów.

Treść i cytaty sprawdzono 4 grudnia 2026 r. na podstawie dostarczonych PDF-ów z tekstem jednolitym rozporządzenia oraz czterema zmianami. Dla oznaczeń w pilotażu wybrano przepisy sprawdzone w tym zestawie. Na przykład lekcja o D-6 używa § 47 ust. 1–3, a nowelizacja z 2021 r. uchyliła ust. 4. Ilustracje korzystają z urzędowych wzorów Zdajko. Wyjaśnienia powiązano z numerami i odpowiedziami w katalogu. Opierają się na oznaczeniach i założeniach podanych w treści pytań. Ilustracje pokazują wzory znaków użytych w objaśnieniu.

| Kategoria | Pytania | Wyjaśnienia | Pokrycie |
| --- | ---: | ---: | ---: |
| AM | 1506 | 4 | 0,27% |
| A1 | 1407 | 4 | 0,28% |
| A2 | 1405 | 4 | 0,28% |
| A | 1421 | 4 | 0,28% |
| B1 | 1417 | 4 | 0,28% |
| B | 2128 | 8 | 0,38% |
| C1 | 1435 | 4 | 0,28% |
| C | 1468 | 4 | 0,27% |
| D1 | 1471 | 4 | 0,27% |
| D | 1484 | 4 | 0,27% |
| T | 1301 | 4 | 0,31% |

Aktywna w tym katalogu jest kategoria B. W pozostałych kategoriach pokrycie oznacza przypisanie w prywatnym katalogu, a aktywacja pytań nadal zależy od gotowości multimediów. Osiem wspólnych lekcji można wyświetlić dla każdej z 11 kategorii. Materiały specjalistyczne pojawią się w kursie właściwej kategorii po zatwierdzeniu.

### Materiały do uzupełnienia

- Bieżące teksty Prawa o ruchu drogowym i ustawy o kierujących pojazdami wraz z późniejszymi zmianami.
- Aktualny zakres egzaminowania i oficjalny program szkolenia według kategorii. Podział na 16 działów pełni funkcję organizacyjną. Zgodność całego podziału z wymaganiami egzaminów wymaga potwierdzenia.
- Źródła i recenzja treści z pierwszej pomocy, techniki jazdy, wyposażenia i obowiązków kierowcy, a także materiałów AM–A, C1/C, D1/D i T.
- Zweryfikowany kontekst odpowiednich zdjęć i filmów do kolejnych pytań, zwłaszcza gdy poprawna interpretacja zależy od konkretnego kadru lub momentu nagrania.

Dostęp do ELI i stron urzędowych z chmury zwracał HTTP 403. Próba pobrania przykładowego zdjęcia pytania z hostingu zwróciła ten sam kod. Przed publikacją potwierdź aktualność i relacje aktów w ELI, również dla pilotażu. [Rozporządzenie o znakach](https://eli.gov.pl/eli/DU/2019/2310/ogl) · [Zmiana z 2026 r.](https://eli.gov.pl/eli/DU/2026/133/ogl) · [Rozporządzenie o egzaminowaniu](https://eli.gov.pl/eli/DU/2023/2659/ogl) · [Prawo o ruchu drogowym](https://eli.gov.pl/eli/DU/2024/1251/ogl) · [Ustawa o kierujących pojazdami](https://eli.gov.pl/eli/DU/2011/151/ogl)

## Uzupełnianie pakietu poza repozytorium

1. Skopiuj folder `app/src/main/assets/theory` do prywatnego katalogu redakcyjnego. Przygotuj rzeczywiste pytania i dokumenty prawne w osobnych katalogach.
2. W `lessons.json` wpisz dział i właściwe kategorie. Każda lekcja ma stabilny `id`, rewizję, tytuł, wstęp i status. Po kontroli dodaj `lessons/<id>.json` z częścią opisową, regułą, sytuacją drogową, cytatem i pytaniami. `quiz[].answer` wskazuje indeks poprawnej opcji, a `quiz[].section` wskazuje sekcję do powtórki. Oba indeksy zaczynają się od zera. Wpis `REVIEW_REQUIRED` pozostaje widoczny jako zapowiedź bez treści lekcji w aplikacji.
3. W `explanations.json` wpisz `questionId`, `questionDigest`, `status`, `body`, `rule` i `citation`. W `topics-questions.json` podaj tę samą parę identyfikatora i skrótu oraz listę działów, cytat i status. Skrót obejmuje numer, treść, typ, punktację, poprawną odpowiedź, warianty odpowiedzi oraz pierwotną nazwę głównego medium. Nowa konwersja pliku nie zmienia skrótu, natomiast zmiana pytania wymaga ponownego potwierdzenia przypisań.
4. Cytat zawiera identyfikator źródła z `lessons.json`, przepis i datę `checkedOn`. Podaj adres ELI, oznaczenie ustępu lub artykułu i SHA‑256 PDF-u użytego podczas kontroli. Dla ilustracji można podać `figure.signId` z katalogu znaków oraz `caption`. Domniemane przypisania i niezweryfikowane wyjaśnienia zostaw ze statusem `REVIEW_REQUIRED`.
5. Uruchom walidację, dołącz raport pokrycia i przejrzyj treść przed zmianą statusu na `VERIFIED`. Zmień `version` w trzech plikach katalogu przy wydaniu nowych materiałów. Po zmianie części lekcji albo sprawdzianu zwiększ rewizję tej lekcji i zaktualizuj ją także w pliku szczegółów.
6. Przenieś zatwierdzony pakiet do `app/src/main/assets/theory` przy kolejnej aktualizacji aplikacji. Budowanie Play sprawdza pakiet względem zatwierdzonego prywatnego `questions.json`. Dane kursu są wbudowane w aplikację, więc działają offline. Źródłowe PDF-y, XLSX, JSON Ministerstwa i pliki filmowe pozostają w prywatnych katalogach.

```powershell
$Theory = 'C:\Zdajko\redakcja\theory'
$Questions = 'C:\Zdajko\dane\questions.json'
$Pdf = 'C:\Zdajko\zrodla-prawne'
py -3 .\tools\theory_course.py fingerprint --questions $Questions --id 599
py -3 .\tools\theory_course.py validate --directory $Theory --questions $Questions --pdf-dir $Pdf --report C:\Zdajko\redakcja\pokrycie.json
```

## Zrzuty z emulatora

- [Kurs teorii](obrazy/zdajko-1.7/kurs-teorii.png)
- [Lekcja o pierwszeństwie](obrazy/zdajko-1.7/lekcja-pierwszenstwo.png)
- [Sprawdzian](obrazy/zdajko-1.7/sprawdzian.png)

## Weryfikacja aplikacji

- Kompilacje APK debug i release przeszły. APK release zawierało katalog identyczny bajt w bajt z zatwierdzonym plikiem 3 084 pytań. Lint debug przeszedł bez ostrzeżeń. Lint release zachował jedno ostrzeżenie o `app_name`.
- JVM debug zaliczył 96 testów i pominął jeden wymagający katalogu Play. JVM release zaliczył 97 testów. Python zaliczył 44 testy. Walidator pakietu sprawdził 18 ilustracji i sumy kontrolne pięciu PDF-ów.
- Na emulatorze Android 15 zaliczono 23 wybrane testy instrumentowane. Sprawdzono migracje, ponowne otwarcie bazy, zachowanie odpowiedzi sprawdzianu i historii po zmianie rewizji, odrębne kategorie, lekcję offline, wyjaśnienie po sprawdzeniu odpowiedzi, powiązania nawigacji z innymi modułami i przebieg egzaminu. Test Room odtworzył schemat 9 i otworzył go jako wersję 10. Porównanie schematów potwierdziło zachowanie wszystkich 17 istniejących definicji tabel.

Na Samsungu otwórz lekcję STOP z obu wejść, opuść ją po drugiej części i wznów po ponownym uruchomieniu. W trybie samolotowym sprawdź tekst, znak, sprawdzian i powtórkę błędu. W **Nauce działami** wybierz pierwszeństwo, sprawdź filtr ulubionych i wyświetlenie uzasadnienia po odpowiedzi. Porównaj stan przed aktualizacją i po niej, jeśli telefon ma poprzednią wersję z tym samym podpisem.
