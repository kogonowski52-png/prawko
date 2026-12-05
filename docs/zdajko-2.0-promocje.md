# Zdajko 2.0.0 · Bezpłatne kody Premium

## Jak działa dostęp

Kod aktywujesz w **Ustawienia → Zdajko Premium → Masz kod promocyjny?**. Przy pierwszej aktywacji aplikacja tworzy anonimowe konto. W sekcji **Konto promocyjne** można zapisać klucz odzyskiwania i użyć go po zmianie telefonu lub reinstalacji. Użytkownik przekazuje wsparciu tylko widoczny identyfikator konta. Klucz odzyskiwania służy wyłącznie do uwierzytelnienia w aplikacji.

Promocje i Google Play są niezależnymi źródłami uprawnień. Do korzystania z Premium wystarczy jedno ważne źródło. **Twój dostęp Premium** w ustawieniach pokazuje aktywne okresy oddzielnie. Płatności, ceny, plany prepaid `week`, `month`, `quarter`, przywracanie starszego `zdajko_premium_lifetime` i dwie bezpłatne próby WORD korzystają z mechanizmów wersji 1.9. W kodzie 1.9 nie było osobnej oferty okresu próbnego Google Play.

Kod ograniczony czasowo zaczyna działać w chwili aktywacji. Kolejny kod czasowy wydłuża aktywny okres od jego końca. Daty kampanii określają okno aktywacji i są interpretowane w strefie `Europe/Warsaw`. Doba dostępu to 24 godziny. Dostęp bezterminowy można nadać kodem lub operacją administratora. Cofnięcie konkretnego uprawnienia skraca dostęp o jego niewykorzystaną część. Wyłączenie kodu albo archiwizacja kampanii blokuje kolejne użycia.

## Dane i architektura

| Element | Implementacja |
| --- | --- |
| Android | `domain/promo`, `data/promo`, `ui/promo` i wspólne sprawdzanie dostępu w `data/premium` |
| Usługa promocji | PHP 8.2+ i SQLite z PDO, wyłącznie przez HTTPS |
| Panel operatora | `server/promo/public/index.php`, osobne logowanie, jasny i ciemny motyw |
| Reguły danych | `server/promo/src/schema.sql`, klucze obce, unikalność `(kod, konto)` i `(konto, żądanie)`, serwerowa autoryzacja |
| Weryfikacja zakupów | Dotychczasowy `server/premium/verify.php`, z opcjonalną datą pierwszej płatności podpisaną przez weryfikator |

Aplikacja 1.9 nie używała Firebase ani Analytics. Publiczna część hostingu serwuje `public/`. Baza danych, sesje i prywatne klucze znajdują się poza katalogiem WWW. W bazie są kluczowane skróty HMAC-SHA-256 kodów, identyfikatorów uwierzytelnienia i adresów IP do limitów. Konto i urządzenie mają osobne identyfikatory. Przez „jeden raz na użytkownika” rozumiemy jeden raz na konto promocyjne, także na dwóch telefonach po odzyskaniu tego samego konta. Aplikacja nie identyfikuje osoby fizycznej.

Serwer zatwierdza aktywacje w transakcji `BEGIN IMMEDIATE`. To samo żądanie po utracie odpowiedzi zwraca przyznany wynik bez zużywania kolejnej aktywacji. Limity nieudanych prób obejmują konto i adres połączenia. Panel sprawdza uprawnienie operatora przy każdym żądaniu oraz token CSRF przy zapisie. Sesja używa ciasteczka `Secure`, `HttpOnly`, `SameSite=Strict`, wygasa po 30 minutach bezczynności i najpóźniej po 8 godzinach. Operacje zapisu panelu są rejestrowane w dzienniku.

Potwierdzenie promocji podpisuje serwer RSA/SHA-256. Aplikacja sprawdza podpis, pakiet, urządzenie, skrót jego poświadczenia i identyfikator żądania. Android Keystore chroni poświadczenie oraz lokalny zapis potwierdzenia i czasu monotonicznego. Bufor działa maksymalnie 72 godziny i najwyżej do końca przyznanego okresu. Zmiana daty telefonu go nie wydłuża. Po restarcie urządzenia aplikacja sprawdza dostęp online. W trakcie pracy online ponowne sprawdzenie następuje po powrocie do aplikacji i okresowo. Dlatego cofnięcie dostępu może dotrzeć do telefonu offline dopiero po połączeniu lub wygaśnięciu bufora.

Dashboard pokazuje aktywacje w polskich dniach kalendarzowych. Konwersja to pierwszy zweryfikowany zakup płatnego prepaid do 30 dni od końca promocji na tym samym koncie. Panel przypisuje ją do ostatniej zakończonej kampanii. Zakup z aktywną promocją, doładowanie tego samego prepaid i zakup testera licencji nie zwiększają wyniku. Pomiar zależy od powrotu użytkownika do aplikacji i połączenia z serwerem, dlatego liczba nie jest raportem wszystkich zamówień ani zwrotów z Play Console.

## 1. Uruchom hosting promocji

1. Utwórz osobną subdomenę HTTPS, np. `promo.example.com`, i użyj ważnego certyfikatu TLS. Ustaw `server/promo/public` jako **DocumentRoot**. Zachowaj `src`, `bin`, bazę, sesje i klucze poza publicznym katalogiem. Na hostingu współdzielonym poproś o PHP 8.2+ z modułami `PDO`, `pdo_sqlite`, `openssl`, `session` oraz obsługą `PASSWORD_ARGON2ID`. PHP musi otrzymywać nagłówek `Authorization`, adres klienta i zaufaną informację `HTTPS=on` od serwera WWW.
2. Na własnym serwerze użyj [przykładu Nginx](../server/promo/deploy/nginx.conf.example) i [konfiguracji puli PHP-FPM](../server/promo/deploy/php-fpm.conf.example). Podmień domenę, ścieżki certyfikatu i użytkownika procesu. Wykonaj `nginx -t`, następnie przeładuj właściwe usługi. Przy CDN lub reverse proxy ustaw rzeczywisty adres klienta tylko z zaufanych proxy.
3. Utwórz katalog prywatny `0700`. Ustaw jego **właściciela na użytkownika procesu PHP**, który prowadzi także inicjalizację przez CLI. Umieść tam klucze `0600`. Utrzymuj SQLite na lokalnym dysku i synchronizację czasu serwera. Poniższe polecenia wykonaj jednokrotnie, jako użytkownik PHP, w nowym katalogu. Zastąp ścieżki swoimi wartościami.

```bash
umask 077
export ZDAJKO_PROMO_DIR=/srv/zdajko-promo-data
export ZDAJKO_PROMO_HASH_KEY_FILE="$ZDAJKO_PROMO_DIR/hmac.hex"
export ZDAJKO_PROMO_SIGNING_KEY_FILE="$ZDAJKO_PROMO_DIR/receipts.pem"
export ZDAJKO_PROMO_PLAY_PUBLIC_KEY_FILE="$ZDAJKO_PROMO_DIR/play-verifier-public.pem"
export ZDAJKO_PROMO_PACKAGE=pl.prawko.app
test ! -e "$ZDAJKO_PROMO_HASH_KEY_FILE" && test ! -e "$ZDAJKO_PROMO_SIGNING_KEY_FILE" && (
  openssl rand -hex 32 > "$ZDAJKO_PROMO_HASH_KEY_FILE" &&
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out "$ZDAJKO_PROMO_SIGNING_KEY_FILE"
)
```

4. Do `play-verifier-public.pem` zapisz **publiczny** klucz istniejącego weryfikatora płatności w formacie PEM. Zachowaj jego prywatny klucz, konto serwisowe i dotychczasową konfigurację na obecnym serwerze. Wdróż aktualny `server/premium/verify.php` pod używanym adresem. Opcjonalne pole `purchaseStartedAt` umożliwia zliczanie konwersji i zachowuje zgodność z klientem 1.9.
5. Zapisz publiczny adres API jako **zmienną GitHub Actions** `PRAWKO_PROMO_URL`, np. `https://promo.example.com/api.php`. Do `PRAWKO_PROMO_PUBLIC_KEY` skopiuj pojedynczą linię z poniższego polecenia. To klucz publiczny do weryfikacji potwierdzeń, inny niż certyfikat przesyłania Google Play.

```bash
openssl pkey -in "$ZDAJKO_PROMO_SIGNING_KEY_FILE" -pubout -outform DER | openssl base64 -A
```

6. Po utworzeniu pierwszego operatora otwórz panel przez HTTPS. `GET /api.php` powinien zwrócić `405`, a żądanie POST bez poświadczenia `401`. Sprawdź odmowę dostępu do plików spoza DocumentRoot i zaloguj się. Przed produkcją przejdź scenariusz Samsunga na **osobnej bazie, subdomenie i kluczach**, z `ZDAJKO_PROMO_PACKAGE=pl.prawko.app.qa`.

## 2. Utwórz pierwszego operatora

W bash, w katalogu `server/promo`, przy ustawionym prywatnym katalogu, użyj hasła 16–128 bajtów z menedżera haseł. CLI inicjalizuje bazę i przyjmuje hasło przez standardowe wejście.

```bash
read -rs -p 'Hasło operatora: ' zdajko_operator_password
printf '\n'
printf '%s\n' "$zdajko_operator_password" | php bin/admin.php add operator
unset zdajko_operator_password
```

Kolejnego operatora utworzysz tak samo z innym loginem. `php bin/admin.php disable operator` blokuje logowanie i istniejące sesje tego operatora. Zmianę hasła wykonaj przez utworzenie nowego konta, sprawdzenie logowania, a następnie wyłączenie poprzedniego.

## 3. Generuj kody i obsługuj dostęp

1. Otwórz **Kampanie → Dodaj kampanię** i nadaj nazwę. W **Generatorze** wybierz kampanię i liczbę kodów od 1 do 1000. Dla własnego kodu wybierz jeden i wpisz od 6 do 64 znaków z literami A–Z, cyframi lub łącznikami. Puste pole generuje losowe kody o 80 bitach entropii.
2. Wybierz dostęp na 1, 3, 7, 14, 30, 60, 90, 180 lub 365 dni, wpisz własny okres albo wybierz **Bezterminowy**. Limit `1` tworzy kod jednorazowy. Większa liczba lub puste pole pozwalają używać kodu na różnych kontach. Ustaw daty promocji i notatkę, jeśli są potrzebne.
3. Wybierz **Wygeneruj kody**, a potem **Kopiuj** lub **Pobierz CSV**. Pełne kody pojawiają się w odpowiedzi na utworzenie. Przechowuj CSV prywatnie. Tabela pokazuje tylko zamaskowane końcówki. Ma wyszukiwanie, filtry i historię danego kodu.
4. W **Kodach** zmienisz limit lub przerwiesz nowe aktywacje. Aby odebrać już nadany dostęp, wyszukaj identyfikator konta w **Uprawnieniach**, wybierz konkretny wpis i potwierdź operację z powodem. Na tym samym ekranie operator może przyznać dodatkowe dni albo bezterminowe Premium. W **Dzienniku** sprawdzisz przeprowadzone operacje.

## 4. Prywatne QA na Samsungu

W PowerShell użyj katalogu sprawdzonego dla własnego QA i dotychczasowego klucza debug. Poniższe zmienne wskazują wdrożone środowisko QA. Odczytaj i porównaj SHA-256 z osobno zatwierdzoną sumą. Podpis serwera potwierdzeń promocji nie wpływa na podpis APK.

```powershell
Set-Location 'C:\Prawko\prawko'
$catalog = 'C:\Prawko\prawko\local-data\zdajko-qa'
$approvedSha = 'da7d6eaf2a7628cc7e66f6f90d79f58985e1ebb66e2426f5ce86e0b115174aae'
if ((Get-FileHash (Join-Path $catalog 'questions.json') -Algorithm SHA256).Hash -ine $approvedSha) {
    throw 'Katalog QA ma inną sumę SHA-256. Użyj zatwierdzonego pliku i jego zatwierdzonej sumy.'
}
$env:PRAWKO_PROMO_URL = Read-Host 'Adres HTTPS api.php środowiska QA'
$env:PRAWKO_PROMO_PUBLIC_KEY = Read-Host 'Publiczny klucz QA w Base64 DER'
& .\gradlew.bat ':app:assembleDebug' '-PprawkoQa=true' "-PprawkoCatalogDir=$catalog" "-PprawkoQaCatalogSha256=$approvedSha"
if ($LASTEXITCODE -ne 0) { throw 'Kompilacja Zdajko QA nie powiodła się.' }
Get-FileHash '.\app\build\outputs\apk\debug\app-debug.apk' -Algorithm SHA256
```

APK ma nazwę **Zdajko QA**, identyfikator `pl.prawko.app.qa` i `versionCode 5`. Otwórz go na Samsungu i wybierz **Aktualizuj**, zachowując obecną wersję i dane. Jeśli instalator zgłosi inny podpis, zbuduj APK ze swoim dotychczasowym kluczem debug. Plik zawiera prywatny katalog i jest przeznaczony do prywatnych testów. QA z dwiema pustymi zmiennymi służy do sprawdzania aktualizacji i dotychczasowych funkcji, a sekcja promocji pojawia się po skonfigurowaniu API.

Przejdź do **Zdajko Premium**, użyj kodu i sprawdź status, datę ważności oraz działanie egzaminu WORD. Sprawdź powtórzenie kodu, wklejanie, błędny kod, tryb samolotowy oraz zmianę systemowej daty. Wyłącz kod w panelu i zweryfikuj, że poprzednio przyznany dostęp pozostaje aktywny. Cofnij konkretne uprawnienie i odśwież aplikację online. Zapisz klucz odzyskiwania i odtwórz konto na drugiej instalacji QA. Dotychczasową historię zweryfikuj na telefonie po aktualizacji.

## 5. Zbuduj wydanie Google Play

1. Uzupełnij dane wydawcy, podmiotów przetwarzających, okresy retencji i sposób żądania usunięcia konta w [polityce prywatności](zdajko-polityka-prywatnosci.html). Opublikuj ją i porównaj deklarację **Bezpieczeństwo danych** ze stanem hostingu i kont promocyjnych. Sprawdź bieżące zasady płatności. Projekt ogranicza kody do bezpłatnych promocji, a płatny dostęp kupuje się przez Google Play. Środowisko testowe odrzuciło połączenie z dokumentacją Google kodem HTTP 403, więc aktualne brzmienie i decyzja o publikacji wymagają potwierdzenia przez właściciela. [Zasady płatności Google Play](https://support.google.com/googleplay/android-developer/answer/9858738) · [Wymagania usuwania kont](https://support.google.com/googleplay/android-developer/answer/13327111)
2. Potwierdź najwyższy `versionCode` użyty w Play Console, uwzględniając wszystkie tory i wersje robocze. Zachowaj dotychczasowy klucz przesyłania. W GitHub Actions skonfiguruj istniejące ustawienia wydania, zatwierdzony katalog z aktywnymi A, B, C, D i T oraz ustawienia Google Play Premium i promocji. Katalog udostępnij prywatnym adresem HTTPS z odczytem tylko na czas budowania. [Ustawienia podpisu, katalogu i mediów](etap-10-aab-google-play-closed-testing.md) · [Konfiguracja weryfikatora Play](zdajko-premium-google-play.md)
3. W workflow **Zdajko Google Play Closed Testing** wybierz `feature/zdajko-2-0-promo-premium`, potwierdź prawa i wpisz odczytany `highest_play_version_code`. Workflow sprawdza kompilację i katalog, podpisuje paczkę istniejącym kluczem oraz odkłada `Zdajko-2.0-release.aab` z SHA-256 w artefakcie `Zdajko-2.0-release`. Pobranie pliku jest dostępne z widoku konkretnego wykonania. Workflow kończy się na artefakcie. [GitHub Actions](https://github.com/kogonowski52-png/prawko/actions/workflows/android-play-closed-test.yml)
4. Przed przesłaniem AAB sprawdź kod z produkcyjnego testu promocji, weryfikację i przywracanie zakupu przez konto testera licencji Google Play oraz poprawność mediów w kategoriach. Pomyślna aktywacja promocji mówi o działaniu promocji. Status prawdziwej płatności zweryfikuj osobno w Google Play.

## Utrzymanie i koszty

Przy niewielkich kampaniach usługę można prowadzić na obecnym hostingu PHP z modułami SQLite. Dodatkowy koszt może wynieść 0 zł przy wolnych zasobach i dostępnej subdomenie. Osobny mały VPS to orientacyjnie kilkadziesiąt złotych miesięcznie, zależnie od dostawcy i kopii zapasowych. Koszty pobierania multimediów zależą od obecnego hostingu. Śledź wykorzystanie dysku, błędy API 5xx i czas odpowiedzi przy większych akcjach. Stosuj aktualizacje PHP oraz kopie bazy metodą `sqlite3 .backup`, zgodną z WAL, a także oddzielną zaszyfrowaną kopię kluczy. Sprawdź odtwarzanie kopii przed wprowadzeniem kampanii. Utrata klucza HMAC uniemożliwi dopasowanie dotychczasowych kodów i poświadczeń. Wymiana klucza podpisu potwierdzeń wymaga skoordynowanej aktualizacji klientów.

## Testy i zmiany w repozytorium

```bash
php server/promo/tests/run.php
php server/premium/test_verify.php
python3 -m unittest discover -s tools/tests -v
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Testy promocji sprawdzają równoczesne aktywacje w niezależnych procesach PHP, odzyskanie konta, harmonogram, kroczące przedłużenia, cofnięcie, idempotencję, limity, podpisy i uprawnienia operatora. Testy Androida obejmują Compose, przechowywanie z Android Keystore oraz opcjonalne połączenie z testowym API HTTPS. Zmiany obejmują `app/src/main` w pakietach `promo`, `premium`, `navigation` i `settings`, fabryki `playBilling` i `qaPremium`, `app/build.gradle.kts`, testy JVM i Androida, `server/promo`, `server/premium/verify.php`, test PHP zakupów, workflow Play i tę dokumentację. Schemat Room, dane katalogu pytań i źródła multimediów pozostają zgodne z 1.9.

| Weryfikacja | Wynik |
| --- | --- |
| JVM QA | 114 zaliczonych, 1 pominięty test katalogu przeznaczony dla wariantu Play |
| JVM Play | 115 zaliczonych z udostępnionym katalogiem kontrolnym kategorii B |
| Android | 21 zaliczonych na emulatorze, w tym rzeczywista aktywacja i odzyskanie przez lokalny serwer HTTPS oraz kontrola Android Keystore |
| Aktualizacja QA 1.9 → 2.0 | Podpis debug zgodny, odczyt bazy Room identyczny przed i po aktualizacji, 3084 pytania oraz zapisane wyniki i ulubione |
| PHP i Python | 8 testów promocji, 13 weryfikatora zakupów, 52 testy Python z oryginalnym XLSX |
| Panel | HTTPS, odmowa dostępu i CSRF, generowanie 1000 kodów, CSV, wycofanie dostępu, jasny i ciemny motyw w Chromium przy 1440 i 390 px |
| Android build i lint | APK QA i kompilacja Kotlin Play przeszły. Lint bez błędów, jedno wcześniejsze ostrzeżenie Play o niewykorzystanym domyślnym `app_name` |

Wersja była sprawdzana na emulatorze i lokalnym HTTPS. Test prawdziwego zakupu i przywracania w Google Play, konfiguracja publicznego hostingu promocji, zatwierdzony wielokategoriowy katalog wydania oraz podpisany AAB wymagają czynności z sekcji wdrożenia.
