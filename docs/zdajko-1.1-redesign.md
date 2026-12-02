# Zdajko 1.1.0

Zrzuty z emulatora pokazują ekran Start ze świeżym postępem w obu wersjach oraz wybór zestawu pytań w 1.1.0.

| Start w 1.0.1 | Start w 1.1.0 | Nauka w 1.1.0 |
| --- | --- | --- |
| <img src="obrazy/zdajko-1.1/start-przed.png" width="230" alt="Start w 1.0.1 z kartą egzaminu i czterema zakładkami" /> | <img src="obrazy/zdajko-1.1/start-po.png" width="230" alt="Start w 1.1.0 z postępem w nauce, czterema skrótami i pięcioma zakładkami" /> | <img src="obrazy/zdajko-1.1/nauka-po.png" width="230" alt="Sześć zestawów nauki z licznikami i przyciskiem rozpoczęcia" /> |

| Ekran | Wersja 1.0.1 | Wersja 1.1 |
| --- | --- | --- |
| Pierwsze uruchomienie | Powitanie z ilustracją i opisem | Krótkie wprowadzenie z opisem nauki, egzaminów i zapisu na urządzeniu |
| Start | Skrót do egzaminu, nauki i postępu | Postęp z Room, ostatni wynik, skuteczność i cztery skróty do zestawów i trybów |
| Nawigacja | Start, Tryby, Postęp, Ustawienia | Start, Nauka, Egzamin, Postępy, Ustawienia. Na szerokim ekranie pasek boczny |
| Nauka | Zestawy i filtry w grupach znaczników | Sześć kart z licznikami, w tym pytania nierozwiązane, dokładne filtry i akcja startu serii dostępna przy dolnej krawędzi |
| Pytanie | Jedna przewijana kolumna | Karta zadania, wyodrębnione odpowiedzi i obszar multimediów. Na szerokim ekranie media obok odpowiedzi |
| Egzamin | Wspólny ekran wyboru trybu i egzaminu | Osobna zakładka, wyraźne tryby i skupienie podczas próby. Przebieg i zegar pozostają w silniku egzaminu |
| Wynik | Karta wyniku i lista do powtórki | Status słowny, wynik na skali i szybkie akcje. Przegląd odpowiedzi otwierany przyciskiem |
| Postępy | Podstawowe liczniki i historia | Osobne wskaźniki postępu i skuteczności, podział na typy i wykres ostatnich ocenionych prób |
| Ustawienia | Motyw, multimedia i informacje na jednej liście | Sekcje wyglądu, multimediów, katalogu i aplikacji z polityką prywatności |

Start pokazuje liczbę różnych pytań z przynajmniej jedną zapisaną odpowiedzią. Skuteczność to udział poprawnych odpowiedzi we wszystkich zapisanych odpowiedziach. Do powtórki trafiają pytania z ostatnią błędną odpowiedzią. Zestaw nierozwiązanych obejmuje także ulubione, na które użytkownik jeszcze nie odpowiedział. Wykres pomija przerwane egzaminy i pojawia się po dwóch ocenionych próbach.

„Kontynuuj naukę” wznawia otwartą serię. Gdy nie ma otwartej serii, zaczyna od nierozwiązanych pytań, a po przerobieniu katalogu proponuje powtórkę błędów lub wszystkich pytań.

## Podglądy i weryfikacja

Android Studio może wyświetlić podglądy Compose dla Startu na telefonie i tablecie, pierwszego uruchomienia, zestawów nauki, wyboru trybu egzaminu, statystyk i ustawień w motywie ciemnym. Testy układu korzystają z szerokości 320, 600 i 960 dp. Przebieg egzaminu, multimedia i dane historyczne są sprawdzane na jawnie oznaczonych danych DEMO i osobnych bazach testowych.

```sh
./gradlew -PprawkoLocalPreview=true :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest
```

W Play użyj istniejącego workflow dla `main` z wersją `1.1.0`. Pobierz podpisany AAB z artefaktu `prawko-play-closed-test-aab`. Wydanie zachowuje pakiet `pl.prawko.app`, klucz przesyłania i strukturę bazy Room z 1.0.1. [Instrukcja budowania i testów zamkniętych](etap-10-aab-google-play-closed-testing.md)
