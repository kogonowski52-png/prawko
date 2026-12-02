# Etap 10 — pierwszy AAB dla Google Play: test zamknięty

Stan projektu sprawdzony 2 grudnia 2026, repozytorium `kogonowski52-png/prawko`, HEAD `de41bbc772bddbd03c3266d928b4b99cabce9531` (przed nowymi zmianami).

## Cel

**Jak najszybciej dostarczyć instalowalny, podpisany `.aab` dla Google Play closed testing**, z realnie działającymi 2128 pytaniami kategorii B i opcjonalnym pobieraniem multimediów z home.pl. Następne aktualizacje w czasie testów bez zmiany package name, upload key ani utraty historii. AAB nie oznacza jeszcze zatwierdzenia aplikacji przez Google.

## Wymagania Google Play potwierdzone 2026-12-02

- Nowe **osobiste** konta deweloperskie założone po 2023-11-13: **minimum 12 testerów utrzymujących opt-in przez minimum 14 kolejnych dni** w **closed testing**, potem wniosek o produkcję, który podlega ocenie. Samo wrzucenie AAB ani internal testing nie rozpoczyna 14 dni.
- Target Android 16 / **API 36** dla nowych aplikacji w 2026 (projekt już ma `targetSdk=36`).
- Nowe aplikacje korzystają z Google Play App Signing; przesyłany AAB musi być podpisany **kluczem przesyłania (upload key)**.
- Polityka prywatności: działający publiczny adres URL w Play Console oraz w aplikacji (lub tekst w aplikacji), prawdziwie wypełniony Data safety, deklaracje treści i dane dewelopera.
- Konto Play Console może rejestrować **osoba co najmniej 18-letnia**; przestrzegać wymogu i weryfikacji tożsamości.
- Źródła: https://support.google.com/googleplay/android-developer/answer/14151465 , https://developer.android.com/google/play/requirements/target-sdk , https://developer.android.com/studio/publish/preparing , https://support.google.com/googleplay/android-developer/answer/18265346 , https://support.google.com/googleplay/android-developer/answer/6112435 .

## Krytyczna luka w aktualnym repo

**Nie wysyłaj do Play zwykłego `./gradlew :app:bundleRelease`!** Aktualnie `app/build.gradle.kts` dla buildType `release` wybiera `src/noCatalogPreview/java`, który zwraca `createCatalogPreview = null` i `createMediaDownloader = null`. Bez dodanego `questions.json` aplikacja **startuje bez bazy pytań i bez importu**, a testerzy nie mogą egzaminować się tak jak na Samsungu.

Aktualny wariant podpisanego debug APK `pl.prawko.app.catalogtest` **NIE** jest właściwą finalną nazwą pakietu Play; utrwaliłby sufiks `.catalogtest`. Dla Play użyj od początku stabilnego docelowego `applicationId = "pl.prawko.app"`, po weryfikacji że identyfikator nie został już użyty w Play Console.

## Wymagania implementacyjne dla Codexa (zrealizować kod, nie sam plan)

1. Dodaj **oddzielny wariant/build parametr do Play closed test**: `bundleRelease` dla prawdziwego release `pl.prawko.app` z czytelną nazwą „Prawko 2027” bez `TEST/DEMO`. Nie naruszaj istniejących wariantów `pl.prawko.app.catalogtest` i `pl.prawko.app.demo`, aktualizacji podpisanych przez `PRAWKO_CATALOG_TEST_SIGNING`, migracji USB ani lokalnych postępów użytkownika. Nie używaj debug AAB jako wydania Play. Jeśli chcesz wpiąć istniejące `src/catalogPreview/java` w Play, zrób to świadomie, z ograniczeniem importów technicznych w normalnym UI i zabezpieczeniem source setów.
2. **Realne pytania od pierwszego uruchomienia**: 2128 pytań kat. B z lokalnego `C:\Prawko\prawko\local-data\review-2026-07-B-media-ready-v2\questions.json`. Nie ma ich w GitHubie. **Wymagany plan dostarczenia danych do CI**: (a) preferowane — prywatne/tymczasowe dostarczenie `questions.json` przy buildzie albo pobranie z autoryzowanego URL HTTPS i weryfikacja SHA-256 z osobnej zaufanej konfiguracji, następnie włączenie do AAB jako `assets/catalog/questions.json` przez istniejący `-PprawkoCatalogDir`; lub (b) prosty, wyraźny onboarding pobierający i weryfikujący uprawniony katalog z HTTPS. Nie wrzucaj JSON do publicznego repo bez potwierdzonych praw. Nie publikuj pliku bez prawa redystrybucji.
3. **Media**: zachowaj downloader 60 ZIP z `https://autofence.pl/prawko-media/DEMO-2026-07-B-MEDIA-2/`, SHA-256 spisu jako pinned trust root, zrozumiałe Wi-Fi only, rozmiar i postęp. **Nigdy nie pakuj ~7.26 GiB JPG/MP4 do AAB**. Download za wyraźną zgodą użytkownika, offline po instalacji, obsługa dostępnych pytań przy częściowej bibliotece; 38 odwołań bez ścieżki media należy obsłużyć przejrzyście. Dopuszczalne pierwsze zamknięte testy ze stopniowym pobieraniem, ale nie pusta aplikacja.
4. **Podpisywanie Play**: wygeneruj **odrębny upload key**, nie myl go z podpisem debug TEST. Przygotuj na Windows skrypt `tools/sign_play_bundle.py`, który generuje silne lokalne PKCS12, trzyma wyłącznie w profilu użytkownika i tworzy JSON z base64+password do GitHub Secret `PRAWKO_PLAY_UPLOAD_SIGNING`. Zaprojektuj `jarsigner` dla `.aab` albo Gradle signingConfig po bezpiecznej deserializacji klucza na runnerze; waliduj podpis `jarsigner -verify`. Klucza nie umieszczaj w GitHubie, logach ani artefaktach. W Play Console wybierz Play App Signing: oddzielny klucz Google do podpisywania instalowanych APK i nasz upload key do przesyłania AAB. Nie proś o dostęp do konta.
5. Utwórz workflow `.github/workflows/android-play-closed-test.yml` z `workflow_dispatch` i opcjonalnym cron? **BEZ harmonogramu** — ręcznie dla kontrolowanych wersji, artefakt `prawko-play-closed-test-aab`, np. `app-release.aab`. Stabilny, rosnący `versionCode` między wydaniami Play; nie używaj `versionCode=1` w kółko; można `GITHUB_RUN_NUMBER` w ramach nowego workflow, ale unikaj regresji liczby przy zmianie workflow. Zadbaj o `versionName`, checksum AAB, testy, minimalne uprawnienia, brak prywatnych danych w bundle. Jeśli brakuje klucza lub legalnej bazy pytań, workflow **nie może produkować myląco gotowego AAB**; powinien zgłosić jasny błąd/preflight ze wskazaniem, czego brakuje.
6. **Minimalny UX przed testem Play**: popraw stale zasłaniające film przyciski i nakładkę Media3, przełączalne Szybki egzamin / Egzamin jak w WORD, podstawowe ustawienia bez JSON/ZIP/SHA dla normalnego użytkownika. Ukryj/dezaktywuj tester-only rzeczy w wydaniu Play. W opisie zaznacz brak powiązania z Ministerstwem/WORD i prawa do materiałów; nie nazywaj DEMO oficjalnym egzaminem. Te poprawki można kontynuować przez 14 dni, ale pierwsza wersja musi być funkcjonalna.
7. Testy: unit `testReleaseUnitTest`, Compose/wariant, `bundleRelease`, sprawdzenie package name, targetSdk 36, podpisu, obecności `assets/catalog/questions.json` lub sprawnego HTTPS onboarding, linku privacy policy, braku debug/test banner w Play, braku mediów w AAB, policzenia pytań 2128, offline i screenów; sprawdź generowanie APK z AAB przy pomocy `bundletool` w miarę możliwości. Nie podawaj fałszywych wyników. Po implementacji commit na main, ręcznie uruchom workflow jeśli masz autoryzację, podaj link do pobrania konkretnego AAB i opis potrzebnych kroków użytkownika.

## Działania po stronie właściciela aplikacji

- Potwierdzić, że posiada prawo do redystrybucji pytań i zdjęć/filmów w Google Play. Zawartość TEST podpisana jako źródło DEMO nie oznacza prawa do komercyjnego wydania. W razie braku licencji użyć autoryzowanej bazy.
- Ustawić prywatny `PRAWKO_PLAY_UPLOAD_SIGNING` wygenerowany nowym skryptem **dopiero po utworzeniu go przez Codexa**. Zachować bezpieczną prywatną kopię.
- Dostarczyć autoryzowane `questions.json` do budowania aplikacji (przez bezpieczny URL lub do komputera lokalnego; jeśli URL publiczny, wyraźnie świadomie). Ustawić pinned hash; aktualny home.pl sprawdzono jedynie pod kątem `SHA256SUMS` i 60 ZIP, **nie questions.json**.
- Przygotować w Play Console przez pełnoletniego właściciela: nową aplikację, identyfikator docelowy, nazwę, opis, ikonę, zrzuty, kontakt, publiczny URL privacy policy, Data safety, reklamowy status (obecnie bez AdMob), klasyfikację wiekową, kraje, closed testing. Dodać co najmniej 12 testerów, którzy zaakceptują udział i pozostaną zapisani przez pełne 14 dni; najlepiej większą liczbę, zbierać uwagi.
- Publikować kolejne poprawki przez ten sam upload key i wyższe `versionCode`; nie zmieniać package name między testem a produkcją. Po okresie zamkniętym wnioskować o dostęp produkcyjny (akceptacja nie jest automatyczna).

**Najważniejsze:** Build AAB sam w sobie nie uruchamia testu 14 dni. Wymaga opublikowania closed-test release w Play Console i opt-in testerów.
