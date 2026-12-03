# Zdajko Premium w Google Play

Zdajko 1.3.0 używa pakietu `pl.prawko.app`, API 36 i Google Play Billing Library 9.1.0. Premium rozszerza naukę o własne zestawy, statystyki i personalizację planu. Dotychczasowe pytania, egzaminy, statystyki i multimedia pozostają dostępne w wersji Free.

## Kod, kompilacja i konfiguracja

Kod klienta Billing znajduje się w `app/src/playBilling`. Katalog TEST i DEMO budują się bez biblioteki płatności. `server/premium/verify.php` jest punktem końcowym HTTPS dla Androida. Testy używają lokalnych danych syntetycznych i odpowiedzi przygotowanych specjalnie na potrzeby testów.

Wersję biblioteki potwierdza oficjalne repozytorium Maven Google. [Metadane Billing](https://dl.google.com/dl/android/maven2/com/android/billingclient/billing/maven-metadata.xml)

Workflow **Zdajko Google Play Closed Testing** przygotowuje podpisany AAB i SHA-256. Przy pustych obu zmiennych Premium w sekcji GitHub Actions → Variables przycisk zakupu jest niedostępny. Żeby przygotować kompilację do testu płatności, właściciel uzupełnia obie zmienne i ponownie uruchamia workflow z `main`.

| Zmienna GitHub Actions | Wartość |
| --- | --- |
| `PRAWKO_PREMIUM_VERIFY_URL` | Pełny adres HTTPS opublikowanego `verify.php` bez przekierowania i parametrów adresu |
| `PRAWKO_PREMIUM_PUBLIC_KEY` | Klucz **publiczny** RSA zapisany jako Base64 DER SPKI, jedna linia |

Lokalnie te same wartości można przekazać jako `-PprawkoPremiumVerifyUrl` i `-PprawkoPremiumPublicKey`. Kolejne uruchomienie workflow nada nowy kod wersji. Przed przesłaniem AAB sprawdź maksymalny kod w **Eksploratorze pakietów aplikacji** w Play Console. W kolejnych wydaniach zachowaj klucz przesyłania Google Play oraz ustawienia weryfikatora. [Workflow zamkniętych testów](etap-10-aab-google-play-closed-testing.md)

## Czynności właściciela w Play Console i na hostingu

Te czynności wykonuje uprawniony właściciel konta deweloperskiego i hostingu. Do testowania używa kont testerów licencji.

1. W Play Console otwórz **Zarabianie w Google Play → Konfiguracja zarabiania**. Utwórz lub połącz profil płatności sprzedawcy i przejdź weryfikację wymaganą przez Google. [Konfiguracja profilu płatności](https://support.google.com/googleplay/android-developer/answer/7161426)
2. W aplikacji `pl.prawko.app` otwórz **Zarabianie w Google Play → Produkty → Produkty jednorazowe**. Dodaj produkt `zdajko_premium_lifetime` o nazwie **Zdajko Premium**. Utwórz opcję zakupu typu **Kup** z identyfikatorem `lifetime` i pojedynczą sztuką. To produkt niekonsumowalny. [Produkty jednorazowe](https://support.google.com/googleplay/android-developer/answer/16430488)
3. Ustaw cenę w Polsce, np. **29,99 zł**, dostępność w wybranych krajach i aktywuj podstawową opcję zakupu `lifetime`. Aplikacja używa zlokalizowanej ceny zwróconej przez Google Play dla danego konta.
4. W Google Cloud utwórz konto serwisowe i włącz **Google Play Android Developer API**. W **Użytkownicy i uprawnienia** w Play Console zaproś adres konta serwisowego. Nadaj dostęp do aplikacji Zdajko oraz uprawnienia do odczytu prezentacji aplikacji i produktów, przeglądania zamówień oraz zarządzania zamówieniami potrzebnego do potwierdzenia zakupu. Sprawdź dostęp do operacji `monetization.onetimeproducts.get`, `purchases.productsv2.getproductpurchasev2` i `purchases.products.acknowledge`. [Dostęp do Google Play Developer API](https://developers.google.com/android-publisher/getting_started)
5. Wdróż `server/premium/verify.php` na hostingu z PHP 8.2 lub nowszym, rozszerzeniami cURL i OpenSSL oraz poprawnym certyfikatem HTTPS. Umieść na serwerze tylko `verify.php`. Plik JSON konta serwisowego i nowy prywatny klucz RSA trzymaj w katalogu **poza katalogiem WWW**, z możliwością odczytu wyłącznie przez konto obsługujące aplikację. Wygeneruj klucz do uprawnień, niezależny od klucza AAB.

   ```sh
   umask 077
   openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out entitlement-signing.pem
   openssl pkey -in entitlement-signing.pem -pubout -outform DER | openssl base64 -A
   ```

   Drugie polecenie wypisuje wartość `PRAWKO_PREMIUM_PUBLIC_KEY`. Skonfiguruj zmienne procesu PHP.

   | Zmienna PHP | Wartość |
   | --- | --- |
   | `ZDAJKO_GOOGLE_ACCOUNT_FILE` | Bezwzględna ścieżka do prywatnego JSON konta serwisowego |
   | `ZDAJKO_ENTITLEMENT_KEY_FILE` | Bezwzględna ścieżka do prywatnego `entitlement-signing.pem` |
   | `ZDAJKO_BILLING_ENABLED` | `1` po przygotowaniu środowiska do testów |

   Jeśli TLS kończy się na reverse proxy, ustaw zaufane `HTTPS=on` w konfiguracji PHP z tego proxy. Zastosuj limity żądań w hostingu i wyłącz zapisywanie treści żądań oraz odpowiedzi w logach. Token Google Play trafia w treści POST przez HTTPS. Po potwierdzeniu zakupu serwer podpisuje odpowiedź z identyfikatorem produktu, identyfikatorem instalacji i skrótem tokenu. Endpoint nie zapisuje tokenów, historii nauki ani danych kont Google.
6. W **Ustawienia → Testowanie licencji** dodaj adresy testerów. Dodaj te konta także do testów zamkniętych, prześlij skonfigurowany AAB i udostępnij testerom link do dołączenia. Na Samsungu zainstaluj aplikację z Google Play po dołączeniu tym samym kontem. [Testowanie Google Play Billing](https://developer.android.com/google/play/billing/test)
7. Na Samsungu wybierz **Ustawienia → Zdajko Premium**. Sprawdź aktualną cenę, dotknij **Odblokuj Premium** i wybierz **testową metodę płatności** w oknie Google Play. Sprawdź potwierdzenie zakupu, działanie treningu PRO i brak przycisku ponownego zakupu. Na osobnym koncie licencyjnym sprawdź anulowanie oraz płatność oczekującą. Dostęp pojawia się po zakończeniu płatności i weryfikacji serwerowej.
8. Włącz tryb samolotowy i ponownie uruchom aplikację. Sprawdź, czy wcześniej zweryfikowane Premium pozwala otworzyć lokalne funkcje. Następnie przywróć połączenie. Na **urządzeniu testowym** sprawdź czystą instalację z Google Play i wybierz **Przywróć zakup** na tym samym koncie. Czysta instalacja usuwa lokalny postęp, więc wykonuj ją na urządzeniu lub profilu z danymi testowymi.
9. Odszukaj zamówienie testowe w **Zarządzaniu zamówieniami**, wybierz zwrot z cofnięciem uprawnienia i ponownie otwórz aplikację online lub użyj **Przywróć zakup**. Sprawdź zniknięcie dostępu do nowych narzędzi Premium i dalsze działanie darmowej nauki. [Zwroty i cofnięcie dostępu](https://support.google.com/googleplay/android-developer/answer/2741495)
10. Przed publikacją zapisz wyniki prób zakupu, potwierdzenia, przywracania i zwrotu. Opublikuj aktualną politykę prywatności pod adresem skonfigurowanym w Play oraz uzupełnij **Bezpieczeństwo danych** zgodnie z rzeczywistym wykorzystaniem tokenu zakupu i logami hostingu. Zachowaj możliwość dostępu do pomocy i przywracania zakupu. Wersję do sprzedaży zatwierdza właściciel po testach. [Wzór polityki Zdajko](zdajko-polityka-prywatnosci.html)

## Weryfikacja i działanie offline

Backend najpierw sprawdza dostępność aktywnego produktu w Play Developer API. Przy konkretnej transakcji odczytuje stan zakupu z API, sprawdza aplikację, produkt i opcję zakupu oraz potwierdza płatność, jeśli Google tego wymaga. Ponowienie tego samego żądania sprawdza aktualny stan, a już potwierdzony zakup omija ponowne potwierdzenie.

Aplikacja przechowuje podpisane uprawnienie w pamięci prywatnej urządzenia przez maksymalnie 7 dni od weryfikacji. Próbuje odświeżyć je po powrocie do aplikacji, przy przywracaniu, po zmianie stanu płatności i podczas dłuższej aktywnej sesji. Awaria połączenia zachowuje ważny dowód. Potwierdzone cofnięcie kończy dostęp. Po upływie ważności potrzebne jest połączenie do ponownego potwierdzenia. Zakup pozostaje bezterminowy.

Nauka PRO korzysta z istniejącego katalogu i podstawy Room. Migracja z wersji 6 zachowuje także rozpoczęte sesje z 1.2. Plan Free ma cele 20, 40 i 60. Własny plan przyjmuje cel od 1 do 120, a prognozy zmieniają się wraz z postępem. Analiza opanowania odtwarza zapisaną historię lokalnie podczas otwierania statystyk Premium.
