# Zdajko: Testy na Prawo Jazdy

Niezależna polskojęzyczna aplikacja na Androida do nauki teorii i rozwiązywania egzaminów próbnych na prawo jazdy.

> Niezależny projekt edukacyjny bez powiązań z WORD lub Ministerstwem Infrastruktury.

## Założenia

- Zdajko 1.4 pozwala wybierać spośród kategorii AM, A1, A2, A, B1, B, C1, C, D1, D i T po udostępnieniu zweryfikowanych danych każdej kategorii. [Import, multimedia i wydanie 1.4](docs/zdajko-1.4-kategorie.md)
- Android: Kotlin + Jetpack Compose + Material 3.
- Architektura MVVM, Room (pytania i wyniki), DataStore (preferencje), Media3 (multimedia).
- Tryb nauki, symulator egzaminu, historia wyników, powtarzanie błędów.
- Wsparcie działania offline po zaimportowaniu kompletnej, uprawnionej do użycia bazy danych.
- Zdajko Premium oferuje trening PRO, statystyki i własny plan nauki. [Konfiguracja Google Play Billing i instrukcja testów](docs/zdajko-premium-google-play.md)

## Jakość i publikacja

Zdjęcia i filmy Zdajko mogą być ładowane pojedynczo przez HTTPS podczas nauki i egzaminu. [Przygotowanie pojedynczych JPG i MP4 dla autofence.pl](docs/zdajko-multimedia-online.md)

Wersja sklepowa **Zdajko** używa pakietu `pl.prawko.app`. Pierwszy podpisany AAB do testów zamkniętych powstaje w osobnym workflow z prywatnie dostarczonym katalogiem. [Przygotowanie katalogu, podpisywanie i przesłanie do Play Console](docs/etap-10-aab-google-play-closed-testing.md)

- Nie wstawiamy fikcyjnych pytań jako oficjalnych.
- Źródło pytań, aktualność i prawa do korzystania z mediów wymagają weryfikacji przed publikacją.
- Nie przechowujemy kluczy API, sekretów ani plików podpisu w repozytorium.
- Egzamin powinien odwzorowywać obowiązujące w chwili publikacji zasady, które trzeba zweryfikować z aktualnym prawem.
- Build i testy uznajemy za zakończone dopiero po rzeczywistym uruchomieniu.

## Nauka i egzamin

Zdajko 1.5 dodaje bezpłatny moduł znaków drogowych z katalogiem offline, czterema trybami quizu i osobnymi powtórkami. Dostęp do nauki znaków zależy od dołączenia zweryfikowanego katalogu. [Przygotowanie katalogu i testy modułu](docs/zdajko-1.5-znaki-drogowe.md)

Zdajko 1.2 dobiera powtórki na podstawie odpowiedzi, zapisuje plan nauki i pokazuje wskaźnik przygotowania. [Plan, terminy i podglądy Zdajko 1.2](docs/zdajko-1.2-nauka.md)

Zdajko 1.1 ma pięć zakładek i osobny widok na szerokim ekranie. Start pokazuje zapisany postęp i skróty do trybów. [Porównanie ekranów i podglądy Compose](docs/zdajko-1.1-redesign.md)

Nauka oferuje kolejność losową lub według identyfikatorów, filtry typu i punktacji oraz serie z ulubionych pytań lub ostatnich błędów. Po sprawdzeniu odpowiedzi użytkownik widzi poprawny wybór. Room zapisuje postęp osobno dla każdej kategorii i wersji katalogu.

Egzamin próbny losuje 32 różne pytania w sześciu koszykach punktowych. Przebieg i zegar są odtwarzane z Room po powrocie do próby. Postęp pokazuje statystyki nauki i historię egzaminów. Z wyniku można przejść do powtórki błędów z tej samej wersji katalogu. [Zasady egzaminu opisane w etapie 2](docs/etap-2-nauka-egzamin.md).

Standardowa kompilacja wyświetla stan braku danych, dopóki nie udostępnisz zweryfikowanego katalogu. APK może zawierać tekst katalogu. Lokalne paczki zdjęć i filmów można sprawdzić w narzędziach wydania TEST. [Instrukcja importu katalogu i przygotowania mediów](docs/import-katalog-072026.md)

## Uruchomienie

### Wymagania

- JDK 17, Android SDK Platform 36 i SDK Build-Tools 35.0.0.
- Android Studio obsługujące Android Gradle Plugin 8.13 lub terminal z dostępem do Android SDK.
- Telefon lub emulator z Androidem 7.0 (API 24) lub nowszym do uruchomienia aplikacji i testów instrumentowanych.

Otwórz katalog repozytorium w Android Studio i uruchom konfigurację `app`. W terminalu wskaż SDK przez `ANDROID_HOME` i użyj dołączonego Gradle Wrappera. Na Windows użyj `gradlew.bat` zamiast `./gradlew`.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Plik APK znajdziesz w `app/build/outputs/apk/debug/app-debug.apk`. Po podłączeniu urządzenia lub uruchomieniu emulatora możesz zainstalować aplikację i wykonać testy instrumentowane.

```sh
./gradlew :app:installDebug
./gradlew :app:connectedDebugAndroidTest
```

### Demonstracja bez katalogu

```sh
./gradlew :app:installDebug -PprawkoDemo=true
```

Wariant **Prawko DEMO** ma osobny identyfikator `pl.prawko.app.demo`, lokalną bazę i stałe oznaczenie na ekranach. Jego syntetyczne pytania ćwiczą obsługę nauki i 32-pytaniowego egzaminu. Flaga działa dla typu kompilacji debug. Użyj osobnego wywołania Gradle do kompilacji z oficjalnym katalogiem.

Testy JVM obejmują limity czasu, koszyki, wznowienie, cały przebieg egzaminu z kontrolowanym zegarem oraz filtrowanie nauki. Testy instrumentowane obejmują migrację Room, przejście przez ekrany, zapis postępu i lokalne odtwarzanie syntetycznego MP4. Testy narzędzi uruchomisz przez `python3 -m unittest discover -s tools/tests -v`.

### Prawko Katalog TEST na Samsungu

Wersja **Prawko Katalog TEST 2027** z trwałym podpisem ma identyfikator `pl.prawko.app.catalogtest`. Dane z pierwszej wersji TEST można przenieść po USB przed rozpoczęciem korzystania z nowej. [Podpisywanie, przeniesienie danych i aktualizacje](docs/etap-9-aktualizacje-katalog-test.md)

Jeśli masz już zainstalowaną pierwszą wersję Katalog TEST, skorzystaj z instrukcji przeniesienia. Poniższe kroki dotyczą instalacji i pierwszego wczytania katalogu.

1. Zaloguj się na GitHubie, otwórz najnowsze udane uruchomienie z gałęzi `main` i w sekcji **Artifacts** pobierz `prawko-katalog-test-apk`. [Android Katalog TEST APK](https://github.com/kogonowski52-png/prawko/actions/workflows/android-catalog-test.yml)
2. Rozpakuj pobrane archiwum i zainstaluj `app-debug.apk` na telefonie. Jeśli Android poprosi o zgodę na instalację z tego źródła, udziel jej aplikacji, z której otwierasz APK. **Prawko Katalog TEST 2027** instaluje się obok **Prawko DEMO**.
3. Skopiuj swój `questions.json` do folderu **Pobrane** na telefonie. Dla katalogu z lipca 2026 r. jest to plik z folderu `C:\Prawko\prawko\local-data\review-2026-07-B-media-4\`.
4. Otwórz **Prawko Katalog TEST 2027 → Ustawienia → O aplikacji**. Dotknij wiersza **Wersja** siedem razy, aby otworzyć **Narzędzia testowe**. Użyj **Wczytaj lokalny katalog (JSON)** i wskaż plik.
5. W ustawieniach sprawdź liczbę pytań i przejdź do **Start → Nauka pytań**. Jeśli aktualizujesz aplikację z gotowym katalogiem, od razu przejdź do nauki.

Importer przyjmuje katalog kategorii B zapisany przez importer Prawko ze źródłem `DEMO`, w formacie JSON do 32 MiB. Dane i postęp są przechowywane w prywatnej bazie Room aplikacji testowej. Ponowny wybór tego samego pliku aktywuje zapisaną wersję. Przy zmianie zawartości wygeneruj katalog z inną wartością `--dataset-version`, aby zachować historię poprzedniego zestawu.

W nauce przy pytaniach bez wymaganych mediów zobaczysz informację o brakującym zdjęciu lub filmie. Egzamin pomija takie pytania i wymaga odpowiedniej liczby dostępnych pytań w każdym koszyku. Katalog bez przygotowanych ścieżek do mediów pozwala przeglądać tekst pytań. Do odtwarzania zdjęć i filmów potrzebny jest katalog z przygotowanymi ścieżkami i odpowiadająca mu paczka ZIP. [Przygotowanie i instalacja paczek multimediów](docs/import-katalog-072026.md)

Dla wersji `DEMO-2026-07-B-MEDIA-2` multimedia można pobrać przez HTTPS w **Ustawienia → Multimedia offline**. Jeśli zestaw jest zapisany, ustawienia pokazują **Multimedia offline — gotowe**. [Instrukcja pobierania na Samsungu](docs/etap-8-pobieranie-multimediow-https.md#instalacja-na-samsungu)

W **Egzaminie próbnym** wybierz **Szybki egzamin**, aby odpowiadać od razu we własnym tempie, albo **Egzamin jak w WORD**, aby ćwiczyć z limitami czasu. Oba tryby mają 32 pytania i próg zaliczenia 68 z 74 punktów.

Lokalna kompilacja i testy wariantu testowego

```sh
./gradlew -PprawkoLocalPreview=true :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
./gradlew -PprawkoLocalPreview=true :app:connectedDebugAndroidTest
```

### Test zdjęcia i filmu

Generator syntetycznej paczki do sprawdzenia JPG i MP4 uruchomisz w PowerShell bez instalowania Gita. [Test multimediów w Prawko Katalog TEST](docs/test-multimediow-android.md)

W **Prawko Katalog TEST** możesz zainstalować wszystkie paczki z jednego folderu i wznowić import z pominięciem gotowych paczek. [Import zbiorczy na Samsungu](docs/etap-5b-import-60-paczek.md#instalacja-na-samsungu)

## Struktura

| Katalog | Odpowiedzialność |
| --- | --- |
| `app/src/main/java/pl/prawko/app/ui/` | Ekrany Compose, motyw, nawigacja i ViewModel ze StateFlow |
| `app/src/main/java/pl/prawko/app/domain/` | Modele pytań i kontrakty repozytoriów |
| `app/src/main/java/pl/prawko/app/data/` | Repozytoria, integracja Room i DataStore |
| `app/schemas/` | Eksport wersji schematu Room |
| `app/src/test/`, `app/src/androidTest/` | Testy jednostkowe i instrumentowane |
