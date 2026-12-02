# Multimedia Zdajko z autofence.pl

Zdajko pobiera zdjęcia podczas otwierania pytań. W nauce Media3 odtwarza MP4 przez HTTPS i używa żądań Range do przewijania. W egzaminie aplikacja pobiera i sprawdza aktualny materiał oraz jeden nadchodzący, aby film był gotowy lokalnie przed uruchomieniem zegara. Aplikacja używa oryginalnych ścieżek z katalogu, przykładowo `media/<sha256>.mp4`.

Przy ponownym odtworzeniu aplikacja najpierw używa lokalnych plików. Podręczna pamięć HTTPS ma limit 256 MiB i usuwa najdawniej używane materiały. Trafiają do niej zdjęcia oraz filmy odczytane w całości, po sprawdzeniu SHA-256. Film strumieniowany po przewinięciu może wymagać internetu, ponieważ niepełne zakresy są odrzucane po odtwarzaniu. Zapis całej biblioteki jest dostępny w **Ustawienia → Multimedia offline → Pobierz multimedia do nauki offline**.

## Przygotuj folder do wysłania

Na Windows użyj Pythona 3.11 lub nowszego, aktualnego kodu Zdajko, zweryfikowanego produkcyjnego `questions.json` oraz istniejącego folderu zawierającego `SHA256SUMS` i 60 ZIP-ów. Zostaw ok. 8 GiB dodatkowego miejsca na komputerze i na hostingu. Operacja odczytuje paczki strumieniowo.

Jeśli pracujesz bez Gita, pobierz aktualny kod jako ZIP i rozpakuj go. Zmień `Set-Location` na katalog rozpakowanego kodu, a w `$dane` pozostaw ścieżkę do katalogu z plikami. [Kod Zdajko w ZIP](https://github.com/kogonowski52-png/prawko/archive/refs/heads/main.zip)

```powershell
Set-Location 'C:\Prawko\prawko'
$dane = 'C:\Prawko\prawko\local-data'
$katalog = "$dane\zdajko-play\questions.json"
$katalogSha = 'c2caff6447f39a9c7945d4220fce67deb7746fc5ab93015c1e3b9aace18ddf87'
$spis = "$dane\packs-2026-07-B-media-ready-v2\SHA256SUMS"
$spisSha = '6efb48fd9bb305b353fed41c02a3bf9c35ccd3b86ebface557421ac0b165d827'
$publikacja = "$dane\zdajko-www"
py -3 .\tools\prepare_web_media.py prepare --catalog $katalog --catalog-sha256 $katalogSha --sums $spis --index-sha256 $spisSha --output $publikacja
```

Skrypt sprawdza sumę spisu, każdej paczki i każdego pliku, identyfikatory manifestów, rozmiary oraz pełne pokrycie 3003 ścieżek zapisanych w katalogu. Zapisze folder `zdajko-www\media` dopiero po przejściu wszystkich kontroli. Zawiera JPG, MP4 i gotowy `.htaccess`. Wolno skopiować gotowe pliki do katalogu WWW, gdy warunki licencji obejmują publiczny dostęp pod adresami HTTPS.

## Prześlij pliki na home.pl

1. W panelu home.pl sprawdź obecny katalog WWW domeny `autofence.pl`. W WinSCP połącz się z tym samym serwerem przez **SFTP**, port **22222**. Dane logowania wprowadź w WinSCP.
2. Przejdź do istniejącego `prawko-media/DEMO-2026-07-B-MEDIA-2/`. Prześlij cały lokalny folder `zdajko-www\media` jako nowy podfolder, np. `media-przesylanie`. Włącz pokazywanie ukrytych plików i upewnij się, że prześlesz także `.htaccess`. Użyj trybu binarnego.
3. Po ukończeniu transferu zmień na serwerze nazwę nowego folderu na `media`. Zachowaj istniejące ZIP-y i `SHA256SUMS` w katalogu nadrzędnym, ponieważ korzysta z nich pobieranie offline. Folder WWW ma wyglądać tak:

```text
prawko-media/DEMO-2026-07-B-MEDIA-2/
  SHA256SUMS
  DEMO-2026-07-B-MEDIA-2-pack-001.zip
  …
  DEMO-2026-07-B-MEDIA-2-pack-060.zip
  media/
    .htaccess
    <sha256>.jpg
    <sha256>.mp4
```

`.htaccess` wyłącza listowanie, ustawia `image/jpeg`, `video/mp4` i `Cache-Control: public, max-age=31536000, immutable`. Statyczne pliki WWW powinny obsługiwać rzeczywiste zakresy bajtów. W razie HTTP 500 po dodaniu pliku albo braku poprawnych nagłówków sprawdź w logach, które dyrektywy ogranicza hosting. Poproś home.pl o równoważne ustawienia dla folderu `media`, w tym `mod_headers` lub odpowiednik i obsługę HTTP 206. Przekierowania dla folderu wyłącz w regułach domeny. Filmy zachowują oryginalny SHA-256, więc przesyłaj je w przygotowanej postaci.

## Sprawdź HTTPS i telefon

Na Windows uruchom kontrolę reprezentatywnego JPG i MP4. Skrypt porówna SHA-256 zdjęcia oraz potwierdzi typy plików, cache i odpowiedź 206 dla filmu.

```powershell
py -3 .\tools\prepare_web_media.py probe --catalog $katalog --catalog-sha256 $katalogSha
```

Podczas testów na fizycznym telefonie z aktualną wersją Zdajko korzystaj z instalacji bez zapisanej pełnej biblioteki. Na urządzeniu testowym lub w oddzielnym profilu zachowasz dane aktualnej instalacji.

1. W **Nauka pytań** otwórz pytanie ze zdjęciem i pytanie z filmem. Sprawdź, czy zdjęcie się wyświetla i czy film startuje oraz przewija się.
2. Wyłącz internet. Sprawdź ponowne otwarcie zdjęcia i zachowanie przy materiale, którego telefon jeszcze nie pobierał. Po ponownym połączeniu dotknij **Spróbuj ponownie**.
3. Rozpocznij oba tryby egzaminu. W WORD sprawdź, czy licznik i odpowiedzi nie biegną podczas oczekiwania na materiał. Po wczytaniu sprawdź fazy 20 s i 15 s przy pytaniu podstawowym oraz 50 s przy specjalistycznym. Szybki egzamin pokazuje odpowiedzi od razu po przygotowaniu pytania.
4. Sprawdź historię, wyniki i ulubione po aktualizacji aplikacji z 1.0.0. Wydanie zachowuje `pl.prawko.app` i klucz przesyłania Google Play. Migracja Room dodaje tylko pola czasu i stanu materiału.
5. Uzupełnij opublikowaną politykę prywatności treścią o automatycznym ładowaniu zdjęć i filmów na ekranach pytań. [Szablon polityki](zdajko-polityka-prywatnosci.html)

Po potwierdzeniu zdjęć i filmów na telefonie pobierz aktualny podpisany AAB z GitHub Actions. Właściciel wydania dodaje go do **tej samej aplikacji i ścieżki testów zamkniętych** w Play Console. Wersja `1.0.1` ma numer kompilacji większy od `10005`. [Instrukcja utworzenia aktualizacji](etap-10-aab-google-play-closed-testing.md#5-prześlij-wydanie-w-play-console)
