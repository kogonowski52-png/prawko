# Zdajko 1.9 · Premium i pakiety przedpłacone

Zdajko w Google Play używa pakietu `pl.prawko.app`, targetSdk 36 i Google Play Billing Library **9.1.0**. Wersja Free obejmuje dwie pełne próby WORD łącznie dla dostępnych kategorii A, B, C, D i T. Pierwsza zapisana odpowiedź zużywa próbę. Wynik i zapisane odpowiedzi z darmowych prób są dostępne po ich zakończeniu. Pakiety Premium odblokowują całą aplikację na opłacony okres i zachowują dane po jego wygaśnięciu. [Metadane biblioteki w Google Maven](https://dl.google.com/dl/android/maven2/com/android/billingclient/billing/maven-metadata.xml)

## Co jest w repozytorium

Klient Billing, ekran pakietów, kontrola limitu w Room, podpisane uprawnienia i endpoint HTTPS są częścią tej gałęzi. Testy klienta i PHP używają scenariuszy syntetycznych. Oddzielny wariant `pl.prawko.app.qa` pozwala testować pakiety i blokady na Samsungu. W testach QA zakup i cena są symulowane. [Kompilacja i testy Zdajko QA](zdajko-1.9-qa.md)

| Produkt | Typ | Plan bazowy | Okres | Sugerowana cena w Polsce |
| --- | --- | --- | --- | --- |
| `zdajko_premium` | `SUBS` prepaid | `week` | 1 tydzień · `P1W` | 9,99 zł |
| `zdajko_premium` | `SUBS` prepaid | `month` | 1 miesiąc · `P1M` | 19,99 zł |
| `zdajko_premium` | `SUBS` prepaid | `quarter` | 3 miesiące · `P3M` | 39,99 zł |
| `zdajko_premium_lifetime` | `INAPP` | opcja `lifetime` | Bezterminowy · przywracanie istniejących zakupów | — |

Aplikacja pobiera lokalizowane ceny z Google Play. Sprawdza identyfikator planu, dokładny okres i podstawowy wariant przedpłacony. Nie uruchomi zakupu bez ceny i dostępnego weryfikatora. Google Play ustala datę końca dostępu i najwcześniejszą datę doładowania. Przy zmianie długości pakietu w trakcie doładowania Google Play ma zachować niewykorzystany czas. Zweryfikuj zachowanie na koncie testowym przed udostępnieniem. [Pakiety i doładowania w Billing](https://developer.android.com/google/play/billing/subscriptions)

## Play Console · właściciel aplikacji

1. W **Zarabianie w Google Play → Konfiguracja zarabiania** połącz profil płatności sprzedawcy i zakończ jego weryfikację. [Profil płatności](https://support.google.com/googleplay/android-developer/answer/7161426)
2. W aplikacji `pl.prawko.app` otwórz **Zarabianie w Google Play → Produkty → Subskrypcje**. Utwórz produkt `zdajko_premium` o nazwie **Zdajko Premium**.
3. Dodaj plany bazowe `week`, `month` i `quarter` typu **przedpłacony**. Wybierz odpowiednio tydzień, miesiąc i trzy miesiące. Potwierdź dostępność tych okresów w Konsoli przed zapisaniem. Identyfikator i okres planu są trwałe. Włącz możliwość przedłużania i pozostaw standardowe opcje zakupu planów bazowych. [Konfiguracja subskrypcji](https://support.google.com/googleplay/android-developer/answer/140504)
4. Dla Polski ustaw uzgodnione ceny. Sprawdź waluty, dostępność regionalną i cenę końcową dla kupującego.
5. Aktywuj plany oraz produkt na potrzeby uzgodnionego testu. Zachowaj istniejący produkt `zdajko_premium_lifetime` i jego opcję `lifetime`, jeżeli ten produkt był wcześniej sprzedawany. Kod odczytuje i przywraca te zakupy.
6. W Google Cloud włącz **Google Play Android Developer API** dla projektu konta serwisowego. [Konfiguracja API](https://developers.google.com/android-publisher/getting_started)
7. Utwórz konto serwisowe na potrzeby serwera weryfikacji. Przenieś dane konta do prywatnego katalogu hostingu.
8. W **Użytkownicy i uprawnienia** w Play Console zaproś adres konta serwisowego. Ogranicz jego dostęp do Zdajko. Nadaj wgląd w aplikację, dane o zamówieniach i zarządzanie zamówieniami potrzebne do potwierdzenia zakupu. Sprawdź dostęp do odczytu produktu prepaid, `purchases.subscriptionsv2.get` i `purchases.subscriptions.acknowledge`. Dla klientów starszej wersji zachowaj dostęp do `monetization.onetimeproducts.get`, `purchases.productsv2.getproductpurchasev2` i `purchases.products.acknowledge`. [Google Play Developer API](https://developers.google.com/android-publisher/api-ref/rest/v3/purchases.subscriptionsv2/get)
9. Wdróż weryfikator i ustaw jego adres oraz klucz publiczny według poniższej instrukcji.
10. Dodaj konta w **Ustawienia → Testowanie licencji** oraz do listy testów zamkniętych. Gdy zatwierdzisz osobną kompilację do testów sklepowych, tester dołącza do testu i instaluje aplikację ze Sklepu Play na tym samym koncie.
11. Na Samsungu wykonaj po jednym zakupie testowym dla każdego planu, używając **testowej metody płatności**. Sprawdź cenę, powrót z okna Google, stan uprawnienia, potwierdzenie w Play i dostęp do modułów. Osobno sprawdź anulowanie, odrzucenie i oczekiwanie. Płatność oczekująca daje dostęp dopiero po zakończeniu i weryfikacji. [Testowanie Billing i metody testowe](https://developer.android.com/google/play/billing/test)
12. Przy aktywnym pakiecie spróbuj przedłużenia. Sprawdź termin, od którego Play dopuszcza doładowanie. Gdy jest możliwe, sprawdź doładowanie tego samego planu i innego planu. Porównaj nową datę z Google. Sprawdź, czy zachowano niewykorzystany czas.
13. Sprawdź wygaśnięcie i zachowanie offline. Google może przyspieszać okresy w środowisku testowym. Wróć do trybu Free, kup kolejny pakiet i potwierdź powrót historii, ulubionych oraz postępów.
14. W Play Console wykonaj **zwrot z cofnięciem uprawnienia** dla zamówienia testowego. Po synchronizacji sprawdź, czy dostęp wygasł. Zwrot bez cofnięcia uprawnienia może pozostawić opłacony dostęp według stanu Google.
15. Na osobnej instalacji testowej lub drugim telefonie użyj tego samego konta Play i wybierz **Przywróć zakup**. Sprawdź aktywny pakiet i posiadany wcześniej produkt bezterminowy, jeśli masz taki zakup. Przywracanie zakupu nie przenosi lokalnej historii na drugi telefon.
16. Uzupełnij i opublikuj politykę prywatności. Użyj tego samego adresu w Play Console i konfiguracji AAB. W sekcji **Bezpieczeństwo danych** opisz obsługę zakupów, identyfikator instalacji oraz rzeczywiste dane i retencję hostingu. [Szablon polityki Zdajko](zdajko-polityka-prywatnosci.html) · [Formularz Bezpieczeństwo danych](https://support.google.com/googleplay/android-developer/answer/10787469)
17. Po akceptacji katalogu i testach użyj workflow **Zdajko Google Play Closed Testing** z wersją `1.9.0` i tym samym kluczem przesyłania. Kod wersji musi przewyższać najwyższy użyty w Eksploratorze pakietów aplikacji. Sprawdź SHA-256, podpis i `applicationId`, a potem ręcznie prześlij AAB na przygotowaną ścieżkę testową. Publikację zatwierdza właściciel po sprawdzeniu zakupów. [Instrukcja budowania i podpisywania](etap-10-aab-google-play-closed-testing.md)

Do testowania kontem właściciela użyj licencji testowej lub oddzielnego QA. Przyznawanie bezpłatnego dostępu w wersji publicznej wymagałoby osobnego uprawnienia z wygasaniem, podpisywanego przez serwer i przypisanego do zweryfikowanej tożsamości. Wydanie nie zawiera takiego uprawnienia. Dokumentacja kodów promocyjnych opisuje produkty i bezpłatne okresy próbne. Zastosowanie kodu do konkretnego planu prepaid wymaga potwierdzenia w Play Console, przed obiecaniem go użytkownikom. [Kody promocyjne Google Play](https://support.google.com/googleplay/android-developer/answer/6321495)

## Hosting · wdrożenie przez właściciela

Opublikuj `server/premium/verify.php` pod bezpośrednim adresem HTTPS z poprawnym certyfikatem. Hosting potrzebuje PHP 8.2 lub nowszego, cURL, OpenSSL, SQLite3, poprawnego czasu serwera i połączenia z `oauth2.googleapis.com` oraz `androidpublisher.googleapis.com`. Pliki kluczy i katalog bazy limitów mają być poza katalogiem WWW oraz dostępne wyłącznie dla konta PHP. Przy dotychczasowym wdrożeniu zachowaj klucz podpisywania uprawnień, którego klucz publiczny zna starsza aplikacja.

Jeśli konfigurujesz weryfikator po raz pierwszy, wygeneruj niezależny klucz RSA do podpisywania uprawnień w katalogu prywatnym.

```sh
umask 077
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out entitlement-signing.pem
openssl pkey -in entitlement-signing.pem -pubout -outform DER | openssl base64 -A
```

| Zmienna procesu PHP | Wartość |
| --- | --- |
| `ZDAJKO_GOOGLE_ACCOUNT_FILE` | Bezwzględna ścieżka prywatnego JSON konta serwisowego |
| `ZDAJKO_ENTITLEMENT_KEY_FILE` | Bezwzględna ścieżka prywatnego klucza RSA |
| `ZDAJKO_RATE_LIMIT_DIR` | Wydzielony katalog poza WWW, zapisywalny przez PHP |
| `ZDAJKO_BILLING_ENABLED` | `1` po przygotowaniu środowiska do testów |

Za zaufanym reverse proxy ustaw `HTTPS=on` po stronie PHP. Wyłącz zapisywanie treści żądań, odpowiedzi i nagłówków autoryzacji w logach. Ustaw regularne sprawdzanie odpowiedzi HTTP i uprawnień hostingu. Endpoint przyjmuje małe żądania POST, ogranicza częstotliwość i odrzuca wykorzystany identyfikator żądania. W SQLite przechowuje krótkotrwałe skróty służące do limitowania, a token zakupu przetwarza tylko na potrzeby komunikacji z Google. Google potwierdza zakup i jego faktyczne wygaśnięcie. Wielokrotna weryfikacja tokenu nie dodaje kolejnych okresów.

W GitHub **Settings → Secrets and variables → Actions → Variables** ustaw wartości. Klucz publiczny to wynik drugiego polecenia OpenSSL.

| Zmienna GitHub Actions | Wartość |
| --- | --- |
| `PRAWKO_PREMIUM_VERIFY_URL` | Pełny adres HTTPS `verify.php`, bez przekierowania i parametrów |
| `PRAWKO_PREMIUM_PUBLIC_KEY` | Publiczny klucz RSA jako pojedyncza linia Base64 DER SPKI |

Te same wartości można przekazać przez `-PprawkoPremiumVerifyUrl` i `-PprawkoPremiumPublicKey`. Bez pary wartości produkcyjny checkout pozostaje niedostępny. Klucz konta serwisowego i prywatny klucz RSA pozostają na hostingu. Sekret dotychczasowego klucza upload AAB pozostaje w konfiguracji wydania.

### Ponowna weryfikacja i działanie offline

Aplikacja sprawdza zakupy po otwarciu lub powrocie do aplikacji, przy przywracaniu, po powiadomieniu z Billing oraz w trakcie pracy w odstępach około 15 minut. Po błędzie lub dla zakupu oczekującego ponawia próbę wcześniej. Podpisane potwierdzenie jest ważne do **24 godzin**, najwyżej do końca opłaconego okresu. Sprawdzenie offline opiera się na czasie od uruchomienia urządzenia i podpisanym czasie serwera. Po restarcie telefonu lub końcu ważności potwierdzenia wymagane jest połączenie. Stary zakup bezterminowy również może wymagać jednorazowego przywrócenia online po aktualizacji.

Zwrot i cofnięcie dostępu wykrywa się przy kolejnej skutecznej synchronizacji. Offline uprawnienie może działać do końca ważności zapisanego potwierdzenia. RTDN wymaga osobnego tematu Pub/Sub i zweryfikowanego odbiorcy. W przyszłości można wykorzystać powiadomienie do ponownego odczytu zakupu z API. Autorytatywna nadal jest odpowiedź Google. [Real-time Developer Notifications](https://developer.android.com/google/play/billing/rtdn-reference)

Migracja Room zachowuje historię. Z dawnych egzaminów WORD zalicza do limitu najwcześniejsze dwie próby z zapisaną odpowiedzią. Limit jest lokalny dla instalacji, więc czyszczenie danych i ponowna instalacja mogą go zresetować.
