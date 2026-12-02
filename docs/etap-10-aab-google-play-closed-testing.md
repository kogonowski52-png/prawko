# Zdajko w testach zamkniętych Google Play

| Pole | Wartość |
| --- | --- |
| Nazwa w sklepie | Zdajko: Testy na Prawo Jazdy |
| Nazwa na urządzeniu | Zdajko |
| Identyfikator pakietu | `pl.prawko.app` |
| Docelowy Android | Android 16, API 36 |
| Zawartość | 2128 pytań kategorii B, dostępnych przy pierwszym uruchomieniu |
| Multimedia | Opcjonalne pobranie z `autofence.pl` i odtwarzanie offline |

Wydanie Play jest budowane przez `-PprawkoPlay=true`. Prawko Katalog TEST zachowuje identyfikator `pl.prawko.app.catalogtest`, swój klucz podpisu i dane na telefonie. Obie aplikacje mogą być zainstalowane jednocześnie.

## 1. Zweryfikuj katalog na Windows

Użyj Pythona 3.11 lub nowszego i aktualnej kopii repozytorium. Bez Gita możesz pobrać i rozpakować ZIP z kodem. Jeśli rozpakujesz go obok istniejącego projektu, ustaw w poleceniu `Set-Location` ścieżkę nowego folderu. Pliki źródłowe mogą zostać w dotychczasowym `local-data`. [Pobierz kod z gałęzi main](https://github.com/kogonowski52-png/prawko/archive/refs/heads/main.zip)

Przygotuj trzy pliki:

- `KATALOG_dla_kandydatów_na_kierowców_072026.xlsx`, oryginał Ministerstwa.
- `review-2026-07-B-media-ready-v2\questions.json`, przygotowany katalog używany w Katalog TEST.
- `packs-2026-07-B-media-ready-v2\SHA256SUMS`, oryginalny spis dla 60 paczek na serwerze.

Uruchom w PowerShell. Dostosuj ścieżki, jeśli pliki znajdują się w innym miejscu.

```powershell
Set-Location 'C:\Prawko\prawko'
$dane = 'C:\Prawko\prawko\local-data'
py -3 .\tools\prepare_play_catalog.py prepare --xlsx "$dane\KATALOG_dla_kandydatów_na_kierowców_072026.xlsx" --questions "$dane\review-2026-07-B-media-ready-v2\questions.json" --sums "$dane\packs-2026-07-B-media-ready-v2\SHA256SUMS" --output-dir "$dane\zdajko-play" --rights-confirmed
```

Skrypt porównuje SHA-256 oryginalnego XLSX i wszystkie 2128 rekordów z arkusza `katalog` z wersją przygotowaną do działania z multimediami. Sprawdza identyfikatory, treści, odpowiedzi, punktację, tłumaczenia, kategorie i oryginalne nazwy mediów. W wyniku zachowuje mapowania mediów, tworzy nowy `local-data\zdajko-play\questions.json` i wypisuje wartości `PRAWKO_PLAY_CATALOG_SHA256` oraz `PRAWKO_MEDIA_INDEX_SHA256`. Przy ponownym przygotowaniu użyj nowego folderu wynikowego, aby zachować poprzednią kopię.

Jeśli wszystkie ZIP-y leżą obok `SHA256SUMS`, dopisz `--verify-local-packs`. Skrypt porówna sumę każdej paczki i sprawdzi, czy ich manifesty zawierają dokładnie pliki wskazane w katalogu. Odczyt 7,26 GiB odbywa się lokalnie i strumieniowo.

Udostępnij wyłącznie wynikowy `questions.json` przez prywatny, bezpośredni adres HTTPS z dostępem tylko do odczytu. Możesz użyć tymczasowego podpisanego adresu do pliku w prywatnym magazynie. Adres musi zwracać treść pliku bez przekierowania i być dostępny podczas budowania na GitHub Actions. Zapisz go jako sekret `PRAWKO_PLAY_CATALOG_URL`. Oryginalny XLSX, katalog używany w TEST oraz ZIP-y zachowaj lokalnie. Jeśli katalog ma sprawdzić Codex, przekaż XLSX, wejściowy `questions.json` i `SHA256SUMS` przez prywatne załączniki w wątku, w którym uprawniono dostęp do tych plików.

## 2. Przygotuj osobny podpis Play

Pełnoletni właściciel wydania generuje klucz przesyłania jednorazowo na swoim komputerze. Potrzebuje JDK 17 z `keytool` i `jarsigner` w `JAVA_HOME\bin` albo w PATH.

```powershell
py -3 .\tools\sign_play_bundle.py key
```

Skrypt zapisze prywatny `%LOCALAPPDATA%\Zdajko\play-upload-signing.json`, publiczny certyfikat `play-upload-certificate.der` i wypisze `PRAWKO_PLAY_UPLOAD_CERT_SHA256`. Zachowaj zaszyfrowaną kopię klucza. Ten sam klucz służy do kolejnych wydań Zdajko. Jeśli pakiet `pl.prawko.app` jest już zarejestrowany w Play Console, użyj upload key zarejestrowanego dla tej aplikacji albo skorzystaj z procedury resetu w Play Console.

Skopiuj zawartość pliku JSON bezpośrednio do formularza tworzenia sekretu `PRAWKO_PLAY_UPLOAD_SIGNING`. Po zapisaniu wyczyść schowek. Przechowuj klucz poza repozytorium i czatem.

```powershell
Get-Content -Raw (Join-Path $env:LOCALAPPDATA 'Zdajko\play-upload-signing.json') | Set-Clipboard
# Po zapisaniu sekretu na GitHubie:
Set-Clipboard -Value ' '
```

## 3. Ustaw konfigurację GitHub Actions

W `Settings → Secrets and variables → Actions` dodaj poniższe wartości. Jeśli `PRAWKO_MEDIA_INDEX_SHA256` już jest skonfigurowane dla Katalog TEST, porównaj je z wynikiem z kroku 1. [Ustawienia Actions repozytorium](https://github.com/kogonowski52-png/prawko/settings/secrets/actions)

| Typ | Nazwa | Wartość |
| --- | --- | --- |
| Secret | `PRAWKO_PLAY_CATALOG_URL` | Prywatny adres wynikowego `questions.json` |
| Secret | `PRAWKO_PLAY_UPLOAD_SIGNING` | Zawartość prywatnego JSON z kroku 2 |
| Variable | `PRAWKO_PLAY_CATALOG_SHA256` | Suma wypisana przez skrypt z kroku 1 |
| Variable | `PRAWKO_MEDIA_INDEX_SHA256` | Suma oryginalnego `SHA256SUMS` wypisana przez skrypt z kroku 1 |
| Variable | `PRAWKO_PLAY_UPLOAD_CERT_SHA256` | Odcisk publicznego certyfikatu z kroku 2 |
| Variable | `PRAWKO_PLAY_PRIVACY_URL` | Bezpośredni, publiczny adres HTML polityki Zdajko przez HTTPS |

Uzupełnij wszystkie pola `UZUPELNIJ_...` w [szablonie polityki prywatności](zdajko-polityka-prywatnosci.html), zgodnie z rzeczywistymi danymi wydawcy i zasadami logów hostingu. Opublikuj stronę bez logowania, np. na posiadanym hostingu, i sprawdź adres w prywatnym oknie przeglądarki. Użyj tego samego publicznego adresu w Play Console i zmiennej GitHub. Aplikacja otwiera tę stronę z `Ustawienia → O aplikacji`.

## 4. Zbuduj i pobierz podpisany AAB

Otwórz **Zdajko Google Play Closed Testing**, kliknij **Run workflow**, wybierz `main`, zaznacz pole potwierdzenia praw i podaj wersję, np. `1.0.0`. [Workflow GitHub Actions](https://github.com/kogonowski52-png/prawko/actions/workflows/android-play-closed-test.yml)

Przed budowaniem runner porównuje spis `SHA256SUMS` na serwerze z Twoją sumą, sprawdza stronę prywatności i pobiera zweryfikowany katalog do katalogu tymczasowego. Następnie wykonuje testy JVM, lint, kompilację i weryfikację AAB. Sprawdza nazwę, pakiet, targetSdk, uprawnienia, konfigurację stron pamięci 16 KB, sumę wbudowanego katalogu i certyfikat podpisu.

Jeśli brakuje konfiguracji, w podsumowaniu uruchomienia pojawią się nazwy brakujących zmiennych i sekretów.

Po zielonym wyniku wejdź w dane uruchomienie. W sekcji **Artifacts** pobierz **prawko-play-closed-test-aab**. Rozpakuj ZIP. Zawiera `zdajko-google-play-closed-test.aab` oraz plik jego sumy kontrolnej. Możesz sprawdzić sumę w PowerShell i porównać ją z treścią pliku:

```powershell
Get-FileHash .\zdajko-google-play-closed-test.aab -Algorithm SHA256
Get-Content .\zdajko-google-play-closed-test.aab.sha256
```

Artefakt wygasa po 7 dniach. Na zewnętrzne potrzeby publikuj aplikację przez Closed Testing w Play Console. Właściciel repozytorium powinien pobrać AAB po udanym przebiegu. W publicznym repozytorium pliki do pobrania z Actions mogą być dostępne również dla zalogowanych osób z dostępem do repozytorium. Jeżeli umowa licencyjna ogranicza dostęp do samego pakietu, wykonaj poniższą kompilację na prywatnym komputerze.

### Prywatna kompilacja lokalna

Po przygotowaniu katalogu i opublikowaniu polityki ten sam wariant można zbudować lokalnie w Android SDK 36. Ustaw wartości z poprzednich kroków i wybierz nowy numer większy od każdego już przesłanego do Play. Plik po podpisaniu jest danymi wydania. Trzymaj go poza repozytorium.

```powershell
$env:PRAWKO_MEDIA_INDEX_SHA256 = '<SHA-256 oryginalnego SHA256SUMS>'
$katalogSha = '<SHA-256 wynikowego questions.json>'
$certyfikatSha = '<SHA-256 certyfikatu przesyłania>'
$polityka = '<publiczny HTTPS URL polityki>'
$kodWersji = 10000
.\gradlew.bat :app:testReleaseUnitTest :app:lintRelease :app:bundleRelease -PprawkoPlay=true -PprawkoPlayRightsConfirmed=true "-PprawkoCatalogDir=$dane\zdajko-play" "-PprawkoPlayCatalogSha256=$katalogSha" "-PprawkoPlayPrivacyUrl=$polityka" "-PprawkoPlayVersionCode=$kodWersji" -PprawkoPlayVersionName=1.0.0
```

Po udanej kompilacji, przed podpisaniem, użyj `bundletool-all` pobranego z oficjalnych wydań Androida. Podaj swoją rzeczywistą ścieżkę do JAR. [Wydania bundletool](https://github.com/google/bundletool/releases)

```powershell
py -3 .\tools\verify_play_release.py verify .\app\build\outputs\bundle\release\app-release.aab --bundletool 'C:\Tools\bundletool-all-1.18.3.jar' --catalog-sha256 $katalogSha --version-code $kodWersji --version-name 1.0.0
if ($LASTEXITCODE -eq 0) {
    py -3 .\tools\sign_play_bundle.py sign .\app\build\outputs\bundle\release\app-release.aab --output "$dane\zdajko-play\zdajko-google-play-closed-test.aab" --certificate-sha256 $certyfikatSha
}
```

## 5. Prześlij wydanie w Play Console

1. Na zweryfikowanym koncie Play Console pełnoletni właściciel tworzy aplikację pod nazwą **Zdajko: Testy na Prawo Jazdy**. Po pierwszym przesłaniu pakietu Play przypisze jej identyfikator `pl.prawko.app`. Włącz **Play App Signing**. Klucz Google podpisuje APK pobierane przez użytkowników, a klucz Zdajko służy do przesyłania AAB.
2. Uzupełnij opis, dane kontaktowe, ikonę i aktualne zrzuty ekranów z telefonu i tabletów. Wskaż stronę prywatności w **Treść aplikacji**. Odnotuj niezależność aplikacji od Ministerstwa Infrastruktury i WORD. W razie wymogu deklaracji dotyczącej funkcji publicznych lub informacji rządowych podaj faktyczne źródło pytań i materiałów.
3. Zadeklaruj jako bezpłatną i bez reklam, jeśli przesyłasz ten build. W **Dostęp do aplikacji** wskaż, że funkcje działają bez konta. Wypełnij klasyfikację wiekową oraz deklaracje odbiorców i krajów zgodnie z rzeczywistym przeznaczeniem aplikacji.
4. W **Bezpieczeństwo danych** uwzględnij opis poniżej i rzeczywistą konfigurację logów hostingu. Zapisz odpowiedzi opisujące stan przesyłanej wersji.
5. Otwórz **Testowanie → Testy zamknięte**, utwórz ścieżkę, dodaj listę testerów, wybierz **Utwórz wersję** i przeciągnij podpisany plik AAB. Dodaj informacje o wersji, wybierz **Sprawdź wersję** i wyślij ją do publikacji na wybranej ścieżce.
6. Po udostępnieniu prześlij testerom link opt-in z Play Console. Przy osobistym koncie założonym po 13 listopada 2023 r. Google wymaga co najmniej 12 testerów utrzymujących opt-in przez minimum 14 kolejnych dni przed złożeniem wniosku o dostęp produkcyjny. [Wymagania testowania Google Play](https://support.google.com/googleplay/android-developer/answer/14151465)

Przykładowy krótki opis sklepu

> Pytania kategorii B, nauka i egzaminy próbne na prawo jazdy.

Przykładowy opis pełny

> Przygotuj się do egzaminu teoretycznego na prawo jazdy kategorii B. Ćwicz pytania, zapisuj ulubione i wracaj do popełnionych błędów. Wybierz szybki egzamin lub symulację z limitami czasu. Sprawdzaj historię wyników i pobierz zdjęcia oraz filmy do nauki offline. Zdajko to niezależna aplikacja edukacyjna. Źródłem pytań jest katalog Ministerstwa Infrastruktury.

### Dane i uprawnienia wydania

| Obszar | Stan aplikacji |
| --- | --- |
| Nauka, ulubione, wyniki | Dane w prywatnym Room na urządzeniu. Brak konta i synchronizacji. |
| Preferencje | Na urządzeniu w DataStore. |
| Pobrania | Kontrola dostępności materiałów i pobrania przez HTTPS z `autofence.pl` na ekranie pobierania. Serwer otrzymuje adres IP i dane połączenia. Wydawca ustala zakres, wykorzystanie i retencję logów przed wypełnieniem Data safety. |
| Uprawnienia | `INTERNET` do pobrań, `ACCESS_NETWORK_STATE` do kontroli połączenia i opcji tylko przez Wi-Fi. Prywatna pamięć aplikacji nie wymaga uprawnień do plików użytkownika. |
| Usunięcie | Dane lokalne i multimedia usuwa odinstalowanie lub wyczyszczenie danych aplikacji w Androidzie. |
| Zewnętrzne SDK | W tym wydaniu bez reklam, analityki i zakupów w aplikacji. |

[Wytyczne Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) · [Przygotowanie publikacji Android](https://developer.android.com/studio/publish/preparing) · [Polityka prywatności i dane użytkownika](https://support.google.com/googleplay/android-developer/answer/10144311)

### Aktualizacje w trakcie testów i Premium

Zachowaj pakiet i certyfikat przesyłania. Każde nowe **Run workflow** dostaje wyższy `versionCode` według `10000 + GITHUB_RUN_NUMBER`. Aby przesłać kolejną wersję do Play, rozpocznij nowe uruchomienie workflow i podnieś `versionName`, np. do `1.0.1`. Ponowienie tego samego uruchomienia zachowuje poprzedni `versionCode`. Pozostań na tej samej ścieżce testów i zbieraj uwagi od zapisanych testerów.

Planowany produkt jednorazowy Premium może mieć stały identyfikator `zdajko_premium`. Po pierwszym wydaniu skonfiguruj profil płatności wydawcy i testowych licencjobiorców. Gdy wersja z integracją Billing będzie gotowa, dodaj produkt, sprawdź zakup, przywracanie oraz potwierdzanie płatności, zaktualizuj politykę i Data safety odpowiednio do nowych funkcji. Pierwsze wydanie nie zawiera uprawnienia Billing i działa bez konfiguracji płatności. [Dokumentacja Google Play Billing](https://developer.android.com/google/play/billing)
