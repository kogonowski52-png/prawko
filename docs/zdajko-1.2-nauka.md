# Zdajko 1.2.0

- **Start → Twoja nauka na dziś** pokazuje liczbę rozwiązanych i zaplanowanych pytań oraz zaległe powtórki. Przycisk otwiera dzisiejszą sesję albo jej podsumowanie.
- **Nauka → Inteligentne powtórki** prowadzi do planu na siedem dni. Cele dzienne to 20, 40 i 60 pytań. Zmiana celu obowiązuje od następnej sesji. Można wrócić do sesji z poprzednich dni i sprawdzić podsumowanie ukończonej sesji.
- **Postępy → Gotowość do egzaminu** pokazuje wyniki prób WORD, skuteczność odpowiedzi i obszary do ćwiczenia. Liczniki opanowania katalogu są też na ekranie Postępy.

## Ekrany aplikacji

Zrzuty po pierwszym uruchomieniu Zdajko 1.2 na emulatorze Androida.

| Start | Mój plan nauki | Gotowość do egzaminu |
| --- | --- | --- |
| <img src="obrazy/zdajko-1.2/start.png" width="230" alt="Ekran Start z dzisiejszą nauką i skrótami do egzaminów" /> | <img src="obrazy/zdajko-1.2/plan.png" width="230" alt="Plan nauki z dziennym celem i listą dni" /> | <img src="obrazy/zdajko-1.2/gotowosc.png" width="230" alt="Gotowość przed rozwiązaniem pierwszych pytań i egzaminów" /> |

## Terminy i dobór pytań

Pierwsza poprawna odpowiedź wyznacza powtórkę po jednym dniu. Kolejne poprawne odpowiedzi w różnych dniach wydłużają odstęp do 3, 7 i 14 dni. Kilka poprawnych odpowiedzi tego samego dnia liczy się do skuteczności, a seria utrwalenia rośnie najwyżej raz danego dnia. Błąd przywraca pytanie do kolejki z terminem tego samego dnia i rozpoczyna nową serię utrwalania. Pytanie jest opanowane po czterech poprawnych odpowiedziach w różnych dniach i wraca do powtórek po upływie ostatniego terminu.

Kolejka przydziela miejsca zaległym powtórkom i nowym pytaniom. Gdy są dostępne oba rodzaje, co trzecie miejsce przypada nowemu pytaniu. Zaległe pytania z powtarzającymi się błędami otrzymują pierwszeństwo. Podstawowe i specjalistyczne pytania są przeplatane wśród nowych. Plan wykorzystuje aktualne terminy i oznacza kolejne dni jako wstępne do chwili rozpoczęcia sesji.

Pierwsza sesja wyznacza początek cyklu siedmiodniowego. Każda sesja ma trwałą datę i kolejność pytań. Zmiana dnia otwiera nową sesję, a wcześniejszą można dokończyć z jej pozycji w planie. Przy cofaniu daty ta sama data otwiera zapisaną sesję, jeśli istnieje. Terminy są zapisane jako dni kalendarzowe, a cofnięcie zegara przed ostatnią odpowiedź nie przesuwa terminu danego pytania wstecz.

## Wskaźnik nauki

Do wyświetlenia wskaźnika potrzeba odpowiedzi na co najmniej 20 różnych pytań i 3 ocenionych prób WORD. Wynik edukacyjny w skali 0–100 uwzględnia średnią z maksymalnie sześciu ostatnich prób WORD (50%), skuteczność w nauce (20%), udział opanowanych pytań (20%) oraz aktualność powtórek wśród rozwiązanych pytań (10%). Wykres pokazuje punkty od najstarszej do najnowszej próby w tym zestawie. Wynik służy do planowania nauki. Zasady losowania, czasu i punktacji nadal określa silnik egzaminu.

## Dane i weryfikacja

Room migruje bazę z wersji 5 do 6, odtwarzając stan utrwalenia z zachowanych odpowiedzi. Każdy zapis w inteligentnych powtórkach aktualizuje odpowiedź, stan powtórki i sesję w jednej transakcji. Dane nauki są przetwarzane na urządzeniu. Pytania z multimediami korzystają z lokalnych plików lub dotychczasowego pobierania HTTPS.

Podglądy Compose można otworzyć w Android Studio.

- Plan nauki na telefonie i tablecie w motywie ciemnym. [StudyPlanScreen.kt](../app/src/main/java/pl/prawko/app/ui/learning/StudyPlanScreen.kt)
- Gotowość dla użytkownika bez historii egzaminów. [ExamReadinessScreen.kt](../app/src/main/java/pl/prawko/app/ui/learning/ExamReadinessScreen.kt)
- Podsumowanie sesji na syntetycznych danych DEMO. [ReviewSessionScreen.kt](../app/src/main/java/pl/prawko/app/ui/learning/ReviewSessionScreen.kt)

Testy instrumentowane korzystają z syntetycznych pytań DEMO i osobnych baz danych.

```sh
./gradlew -PprawkoLocalPreview=true :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest
```

Wydanie podpisuje istniejący workflow Google Play. [Instrukcja budowania i testów zamkniętych](etap-10-aab-google-play-closed-testing.md)
