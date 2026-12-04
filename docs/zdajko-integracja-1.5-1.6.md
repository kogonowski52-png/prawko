# Zdajko — integracja znaków i Centrum kierowcy

Gałąź `integration/zdajko-1-5-1-6` wychodzi z `74c7c74` z PR #1 i zawiera `bc5715d` z PR #2. Git automatycznie połączył wspólne pliki Gradle, nawigacji, dashboardu, kontenera aplikacji i testów. [Znaki drogowe](https://github.com/kogonowski52-png/prawko/pull/1) · [Centrum kierowcy](https://github.com/kogonowski52-png/prawko/pull/2) · [Szkic integracji](https://github.com/kogonowski52-png/prawko/pull/3)

Znaki są dostępne z ekranu Start i z Nauki. Centrum kierowcy jest dostępne z ekranu Start i głównej nawigacji. Na węższych ekranach otworzysz je przez **Więcej**. Katalog znaków, quizy, termin i checklista działają offline. Sprawy urzędowe otwierają się w przeglądarce po potwierdzeniu.

## Dane i kategorie

Migracja Room 8 → 9 dodaje trzy tabele znaków. Pytania, odpowiedzi, ulubione, powtórki, historia WORD, sesje planu nauki i zestawy PRO zachowują swoje tabele oraz klucze kategorii. Centrum kierowcy używa osobnego DataStore. Połączenie modułów korzysta z istniejącego schematu Room 9.

Próba aktualizacji z APK 1.5.0 do APK 1.6.0 na emulatorze używała oddzielnego pakietu QA z tym samym podpisem po obu stronach. Porównanie sprawdziło zawartość 18 tabel, integralność bazy oraz zapis preferencji planu nauki. W katalogu zachowało się 3 084 pytań, w tym 2 128 przypisań do B. Zachowały się także testowe odpowiedzi, historia WORD, ulubione, stan powtórek, sesja planu, zestaw PRO oraz zapisany i rozpoczęty quiz znaków.

Prywatny katalog użyty w kompilacji zawiera 3 084 odrębne pytania. Kategoria B pozostaje aktywna. Wiersze poniżej przedstawiają liczbę przypisań i braki mapowań zdjęcia lub filmu pytania w tym pliku. Zasoby serwera wymagają osobnej weryfikacji przed aktywacją kolejnych kategorii.

| Kategoria | Pytania | Pytania bez wymaganego mapowania |
| --- | ---: | ---: |
| AM | 1506 | 294 |
| A1 | 1407 | 131 |
| A2 | 1405 | 130 |
| A | 1421 | 129 |
| B1 | 1417 | 24 |
| B | 2128 | 8 |
| C1 | 1435 | 106 |
| C | 1468 | 124 |
| D1 | 1471 | 121 |
| D | 1484 | 126 |
| T | 1301 | 114 |

Test Room włącza 11 kategorii na syntetycznych pytaniach DEMO. W każdej kategorii sprawdza pytanie wspólne i pytanie przeznaczone tylko dla niej. Testy silnika egzaminu sprawdzają dobór pytań i punktację osobno dla wszystkich kategorii.

## Wydajność importu

Na emulatorze Android 15 z emulacją programową wykonano po jednej próbie instalacji tego samego katalogu 3 084 pytań do pustej bazy. Etapy mierzono osobno w `PrawkoCatalog`. Weryfikacja obejmuje odczyt i sprawdzenie pliku, sumę SHA‑256 oraz odczyt metadanych bazy. Zapis odbywa się w jednej transakcji.

| Wersja | Weryfikacja | Zapis Room | Łącznie |
| --- | ---: | ---: | ---: |
| 1.5 | 146,87 s | 98,23 s | 245,10 s |
| Integracja 1.6 | 60,73 s | 44,42 s | 105,15 s |

Różnica obejmuje też warunki pracy emulatora. Zmienił się czas zapisu, chociaż obie wersje używają tej samej transakcji Room. Osobny pomiar JVM pomaga ocenić koszt samego parsera.

Parser sprawdza znaki sterujące i pary zastępcze Unicode w jednym przejściu po tekście i omija tworzenie zbioru brakujących pól w poprawnych rekordach. Porównanie całego wyniku parsera na tym samym katalogu potwierdziło identyczne dane. Mediana czasu procesora dla pięciu naprzemiennych prób JVM bez JIT spadła z 8,33 s do 6,85 s. W piętnastu próbach na rozgrzanej JVM mediana wyniosła około 51 ms dla obu wersji.

## Czas startu

Uzgadnianie przypomnień przy wznowieniu aplikacji wykonuje się w tle. Porównanie pierwszej klatki wykonano przez `adb shell am start -W` po zatrzymaniu procesu. Oba APK miały ten sam katalog, postęp i ustawienia oraz były wstępnie skompilowane przez ART w trybie `speed`.

| Wersja | Trzy pomiary `TotalTime` | Mediana |
| --- | --- | ---: |
| 1.5 | 12,324 s · 12,162 s · 12,352 s | 12,324 s |
| Integracja 1.6 | 11,604 s · 13,125 s · 12,592 s | 12,592 s |

Mediany dzieli 0,268 s, a zakresy prób częściowo się pokrywają. Pomiary wykonano przed poprawką wątku nawigacji. Powtórzenie pomiaru na Samsungu pozwoli ocenić wpływ na czas startu na urządzeniu fizycznym.

## Zrzuty z wersji zintegrowanej

Zrzuty wykonano na emulatorze. Quiz pokazuje urzędową grafikę A-7. Termin WORD wpisano na potrzeby testu.

- [Katalog znaków](obrazy/zdajko-integracja/znaki-start.png)
- [Quiz o znakach](obrazy/zdajko-integracja/znaki-quiz.png)
- [Centrum kierowcy](obrazy/zdajko-integracja/centrum-start.png)
- [Mój egzamin](obrazy/zdajko-integracja/centrum-egzamin.png)

## Testy lokalne

Kompilacje `assembleDebug` i `assembleRelease` oraz oba zadania Android Lint zakończyły się powodzeniem. Wariant debug używał lokalnego podglądu katalogu. Wariant release miał pakiet `pl.prawko.app`, `targetSdk` 36 i zweryfikowany katalog. Lint release zgłosił jedno ostrzeżenie o nieużywanym `app_name`. W testach JVM debug zaliczono 93 przypadki, a jeden test wymagający katalogu w kompilacji Play został pominięty. Wariant release zaliczył wszystkie 94 testy JVM. Python zaliczył 41 testów. Walidator znaków sprawdził 380 oznaczeń, 380 grafik, 13 grup i sumy pięciu źródłowych plików PDF.

W kilku przebiegach na emulatorze Android 15 zaliczono 51 z 51 testów instrumentowanych wariantu podglądu. Sprawdzono wspólną nawigację, oba nowe moduły, zapis i migracje danych, pełną sesję inteligentnych powtórek, egzamin, historię, ulubione, dostęp do Treningu PRO z testowym repozytorium Premium oraz pobieranie, pamięć podręczną i odtwarzanie multimediów. Testy układu objęły szerokości 320, 600 i 960 dp. Po przekroczeniu limitu czasu całej serii uruchamiano scenariusze w mniejszych grupach. Próby zakupu i przywrócenia dostępu na koncie Google Play należą do testu na telefonie.

Testy ujawniły, że po odczycie sesji z Room nawigacja mogła wznowić się na wątku roboczym i zostawić niepełny wpis na stosie ekranów. Po ustawieniu jawnego powrotu na główny wątek Androida scenariusz inteligentnych powtórek przeszedł ponownie. Test korzysta z gestów do przewijania ekranu. Sprawdzenie wznawiania na Samsungu znajduje się na liście prób przed wydaniem.

```powershell
py -3 .\tools\road_signs_catalog.py validate --directory .\app\src\main\assets\road-signs
py -3 -m unittest discover -s tools/tests -v
.\gradlew.bat -PprawkoLocalPreview=true :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat -PprawkoLocalPreview=true :app:connectedDebugAndroidTest
```

Kompilacja `release` używa ustawień istniejącego wydania Play, zatwierdzonego prywatnego katalogu i sumy `SHA256SUMS`. Do porównania startu i aktualizacji APK na emulatorze służą osobne kompilacje QA z tym samym identyfikatorem i podpisem debug. [Konfiguracja wydania](etap-10-aab-google-play-closed-testing.md)

## Przed wydaniem na Samsungu

1. Na urządzeniu testowym z wcześniejszą wersją zapisz wynik WORD, odpowiedź, ulubione pytanie i znak, cel planu oraz rozpoczęty quiz znaków. Zapisz stan Premium konta testowego, jeśli weryfikator i konto są skonfigurowane.
2. Zainstaluj aktualizację nad poprzednią wersją. Pakiet i podpis obu kompilacji muszą być zgodne. Po uruchomieniu porównaj wcześniejszy stan, wznów quiz i uruchom trening PRO. W dziennej sesji inteligentnych powtórek wybierz odpowiedź, wróć do planu, wznów sesję i dokończ ją. Powtórz wejście do sesji z blokadą i odblokowaniem telefonu po wybraniu „Wznów dzisiejszą naukę”.
3. Na ekranie Start otwórz Znaki i Centrum. W zakładce Nauka sprawdź galerię znaków, wszystkie tryby quizu i historię quizów. Powtórz sprawdzenie grafiki i quizu ze zwiększoną czcionką, TalkBack i w trybie samolotowym.
4. Otwórz PKK, PKZ, zapisy do WORD oraz status i uprawnienia. Sprawdź usługi w zwykłej sieci i potwierdź aktualność procedur. Sprawdź relacje aktów i przepisy przejściowe w ELI, zwłaszcza dla oznaczeń zmienionych nowelizacją z 2026 r. Weryfikacja online z chmury zwracała HTTP 403. [Gov.pl — prawo jazdy](https://www.gov.pl/web/gov/uzyskaj-prawo-jazdy) · [Info‑Kierowca](https://info-kierowca.pl/) · [mObywatel](https://info.mobywatel.gov.pl/uslugi/uprawnienia-kierowcy) · [ELI — znaki](https://eli.gov.pl/eli/DU/2026/133/ogl)
5. Zapisz testowy termin w **Mój egzamin**, dopisz i zaznacz zadanie. Sprawdź odczyt offline, odmowę zgody na powiadomienia i włączenie przypomnień. Dla terminu w tym samym dniu odczekaj do zaplanowanego okna. Sprawdź, czy powiadomienie otwiera termin, także po restarcie i zmianie strefy telefonu.
6. W kategorii B sprawdź wcześniej pobrane oraz strumieniowane multimedia. Kolejne kategorie włącz po weryfikacji wszystkich mapowań i materiałów potrzebnych w koszykach egzaminacyjnych. [Przygotowanie multimediów kategorii](zdajko-1.4-kategorie.md)
7. Jeśli testujesz usługę Premium, użyj testera licencji Google Play i zatwierdzonej konfiguracji weryfikatora. Sprawdź przywracanie zakupu i dostęp do PRO po aktualizacji. [Procedura Premium](zdajko-premium-google-play.md)
