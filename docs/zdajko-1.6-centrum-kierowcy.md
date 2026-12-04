# Zdajko 1.6 — Centrum kierowcy

Centrum kierowcy jest dostępne z ekranu Start i z głównej nawigacji. Na węższych ekranach lub przy powiększonym tekście znajduje się w menu **Więcej**. Dostęp do wszystkich sześciu sekcji jest bezpłatny.

## Ekrany i zasady działania

- **PKK i PKZ** objaśniają przeznaczenie obu profili, przygotowanie dokumentów, szkolenie i kwalifikacje zawodowe. Sprawy prowadzi Info‑Kierowca lub właściwy urząd.
- **Zapisz się na egzamin** pomaga wybrać właściwy profil, część egzaminu i WORD. Rezerwację i opłatę prowadzi portal lub wybrany ośrodek.
- **Moje prawo jazdy** prowadzi do dwóch usług. Info‑Kierowca pokazuje status wydawania dokumentu, a mObywatel udostępnia informacje o uprawnieniach kierowcy.
- **Mój egzamin** przyjmuje ręcznie wpisany termin, rodzaj egzaminu, kategorię, WORD i organizacyjną notatkę. Pokazuje odliczanie, wskazówki do powtórek i edytowalną checklistę. Przycisk nauki korzysta z istniejącej sekcji Nauka. Jeśli inna kategoria jest dostępna, aplikacja ją przełącza.
- **Jak zdobyć prawo jazdy** zapisuje postęp osobno dla poszczególnych kategorii. Dla kategorii z przyczepą pokazuje odpowiednią ścieżkę praktyczną. Użytkownik może wykonywać etapy w kolejności odpowiadającej swojej sprawie.

Aplikacja otwiera oficjalne adresy przez systemową obsługę HTTPS po potwierdzeniu. Poradniki, termin i checklisty działają lokalnie. Błędy połączenia i brak aplikacji obsługującej adres mają osobne komunikaty. Dane modułu są w prywatnym pliku `zdajko_driver_center.preferences_pb`. Reguły kopii zapasowych wykluczają katalog DataStore. Formularz zawiera wyłącznie pola organizacyjne i sprawdza typowe formaty numerów identyfikacyjnych w notatkach. Wnioski oraz logowanie obsługuje zewnętrzny serwis.

## Przypomnienia

Opcja jest domyślnie wyłączona. Prośba Androida o `POST_NOTIFICATIONS` pojawia się po włączeniu przypomnień przez użytkownika. Kiedy Android zezwala na powiadomienia i kanał jest włączony, aplikacja wyznacza cztery okna czasowe. Przypomnienia na tydzień, trzy dni i dzień przed egzaminem są planowane o 09.00. W dniu egzaminu przypomnienie jest zaplanowane dwie godziny wcześniej, najwcześniej o północy. Gdy Android dostarczy alarm po zakończeniu jego okna czasowego, przypomnienie wygasa.

Termin i okna liczą się według `Europe/Warsaw`. Przy jesiennej zmianie czasu pierwsze wystąpienie powtarzającej się godziny jest używane do odliczania. Godzina, która wypada z zegara przy wiosennej zmianie czasu, wymaga poprawienia. Aplikacja używa niedokładnych alarmów Androida i przelicza je po uruchomieniu telefonu, aktualizacji aplikacji, zmianie zegara, zmianie strefy i ponownym wejściu do aplikacji. Sięgnięcie do zapisanej informacji o dostarczeniu zapobiega powtórzeniu tego samego powiadomienia po zmianie zegara. Powiadomienia otwierają **Mój egzamin** i zawierają wyłącznie krótki komunikat organizacyjny.

## Źródła i status weryfikacji

Treść opracowano 4 grudnia 2026 r. W tym środowisku bezpośrednia próba otwarcia stron urzędowych otrzymała HTTP 403. W aplikacji treści proceduralne i prawne są oznaczone do późniejszego potwierdzenia. Testy aplikacji weryfikują przypisanie docelowych adresów, nawigację, potwierdzenie przejścia i obsługę problemów z przeglądarką.

| Źródło | Zakres |
| --- | --- |
| [Info‑Kierowca](https://info-kierowca.pl/) | PKK, PKZ, zapisy i status sprawy |
| [gov.pl – Uzyskaj prawo jazdy](https://www.gov.pl/web/gov/uzyskaj-prawo-jazdy) | Wniosek, przygotowanie i wydanie dokumentu |
| [mObywatel – Uprawnienia kierowcy](https://info.mobywatel.gov.pl/uslugi/uprawnienia-kierowcy) | Sprawdzanie uprawnień |
| [Ustawa o kierujących pojazdami](https://eli.gov.pl/eli/DU/2011/151/ogl) | Uzyskiwanie i rozszerzanie uprawnień |
| [Ustawa o transporcie drogowym](https://eli.gov.pl/eli/DU/2001/1371/ogl) | Wymagania dla kierowców zawodowych i kod 95 |
| [Dz.U. 2022 poz. 739](https://eli.gov.pl/eli/DU/2022/739/ogl) | Szkolenie i egzaminy kwalifikacyjne |
| [Dz.U. 2023 poz. 2659](https://eli.gov.pl/eli/DU/2023/2659/ogl) | Egzaminowanie kandydatów na kierowców |

Przed wydaniem sprawdź relacje aktów w ELI, aktualne wymogi PKK i PKZ, zwolnienia z teorii przy rozszerzaniu uprawnień i ścieżkę rezerwacji w używanym WORD. Otwórz odnośniki na fizycznym telefonie i sprawdź, czy prowadzą do opisanej usługi. Zaktualizuj oznaczenie weryfikacji po sprawdzeniu treści.

## Zrzuty ekranu

Zrzuty pochodzą z emulatora Android 15. Termin egzaminu wprowadzono na potrzeby testu.

- [Centrum kierowcy](obrazy/zdajko-1.6/centrum-start.png)
- [PKK](obrazy/zdajko-1.6/centrum-pkk.png)
- [PKZ](obrazy/zdajko-1.6/centrum-pkz.png)
- [Rezerwacje WORD](obrazy/zdajko-1.6/centrum-word.png)
- [Moje prawo jazdy](obrazy/zdajko-1.6/centrum-dokument.png)
- [Mój egzamin](obrazy/zdajko-1.6/centrum-egzamin.png)
- [Przewodnik dla kategorii B+E](obrazy/zdajko-1.6/centrum-przewodnik.png)

## Testy i integracja z 1.5

```powershell
.\gradlew.bat -PprawkoLocalPreview=true :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat -PprawkoLocalPreview=true :app:connectedDebugAndroidTest
```

Na Samsungu dodaj testowy termin, włącz przypomnienia, sprawdź powiadomienie i otwórz z niego **Mój egzamin**. Sprawdź odmowę zgody na powiadomienia, restart urządzenia oraz zmianę strefy telefonu. W trybie samolotowym sprawdź termin, checklistę i poradnik. Sprawdź również TalkBack i większy tekst na ekranie Centrum.

Gałąź `feature/zdajko-1-6-driver-center` wychodzi z 1.4. Lokalnie połączono kod ze stanem gałęzi znaków `74c7c74` i sprawdzono kompilację debug oraz testy JVM. Po ukończeniu wersji 1.5 utwórz gałąź integracyjną ze zweryfikowanego commita 1.5 zawierającego znaki.

```powershell
git fetch origin
git switch -c integration/zdajko-1-6 origin/feature/zdajko-1-5-road-signs
git merge --no-ff origin/feature/zdajko-1-6-driver-center
```

W gałęzi integracyjnej uruchom migrację z bazy wersji 1.5 oraz test aktualizacji na kopii danych. Sprawdź moduł znaków i Centrum kierowcy, przełączenie kategorii, zapis postępów, multimedia i stan Premium. Centrum ma własny DataStore, a migracje Room pochodzą z bazy aplikacji. Nazwę wydania `1.6.0` i kolejny `versionCode` ustaw po integracji. Przesłanie do Play Console wykonuje właściciel aplikacji.
