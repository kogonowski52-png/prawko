# Zdajko 1.8 · Nauka i wyjaśnienia

W zwykłej nauce, powtórkach i treningu PRO przycisk **Dlaczego taka odpowiedź?** pojawia się po sprawdzeniu odpowiedzi. Karta pokazuje zweryfikowane uzasadnienie, zasadę, podstawę prawną i ilustrację, jeśli została przypisana. Zgodność z pytaniem sprawdzamy po numerze i skrócie jego treści. Brak zgodnego, zweryfikowanego wpisu wyświetla komunikat o braku wyjaśnienia. Egzamin WORD korzysta z osobnego widoku pytań.

**Odczytaj pytanie** uruchamia polski lektor, który czyta pytanie i wszystkie dostępne odpowiedzi. W ustawieniach lektora można zmienić tempo i włączyć automatyczne czytanie następnego pytania. Preferencje obowiązują we wszystkich kategoriach. Aplikacja używa zainstalowanego polskiego głosu offline. Jeśli głosu brakuje, pobierz go w ustawieniach systemowej syntezy mowy, a następnie ponów odczyt.

**Zgłoś problem** otwiera formularz wyboru przyczyny. Systemowy panel udostępniania otrzymuje numer pytania, kategorię, wersję katalogu i wybraną przyczynę. Adresata oraz aplikację, na przykład pocztę, wybiera użytkownik.

## Kolejka redakcyjna

Na podstawie wcześniejszej zweryfikowanej kopii katalogu z 3084 pytaniami wybrano 100 pytań za 3 punkty. Lista obejmuje 30 pytań o pierwszeństwo, 25 o skrzyżowania, 30 o znaki i sygnalizację oraz 15 pozostałych. Dobór pomija powtórzenia tej samej sytuacji multimedialnej. CSV zawiera identyfikatory, skróty, kategorie oraz zakres potrzebnej kontroli. [Raport 100 pytań](zdajko-1.8-pytania-priorytetowe.csv)

Dodano jedno sprawdzone wyjaśnienie dla pytania **13623** o sygnałach przed przejazdem kolejowym. To pytanie nie wymaga głównego zdjęcia ani filmu. Podstawę sprawdzono w § 78 ust. 5 i § 98 ust. 5 tekstu jednolitego oraz w zmianach dostępnych w przekazanym pakiecie urzędowych PDF-ów. Walidator potwierdził skróty wszystkich pięciu dokumentów, zgodność pytania, przypisanie znaku G-3 oraz kompletność pakietu. W aplikacji jest dziewięć zweryfikowanych wyjaśnień, w tym osiem z pilotażu 1.7. [Rozporządzenie o znakach i sygnałach drogowych](https://eli.gov.pl/eli/DU/2019/2310/ogl)

Pozostałe 99 pytań z kolejki ma status `REVIEW_REQUIRED`. Spośród nich 43 wymagają filmu, 37 zdjęcia, a 19 nie ma głównego medium. Dwa materiały wymagają odszukania. Dostęp z chmury do ELI i `autofence.pl` zwracał HTTP 403. Przy dalszej recenzji sprawdź obowiązujący tekst aktu, poprawną odpowiedź i konkretny kadr lub nagranie, jeśli pytanie na nim polega. Wpisy do recenzji służą redakcji i pozostają poza pakietem wyjaśnień w aplikacji.

Raport i walidację można odtworzyć z prywatnych plików w PowerShell.

```powershell
$Catalog = 'C:\Prawko\prawko\local-data\zdajko-qa\questions.json'
$Legal = 'C:\Prawko\zrodla-prawne'
py -3 .\tools\theory_priority.py --questions $Catalog --report .\docs\zdajko-1.8-pytania-priorytetowe.csv
py -3 .\tools\theory_course.py validate --questions $Catalog --pdf-dir $Legal
```

## Aktualizacja Zdajko QA na Samsungu

Wariant `pl.prawko.app.qa` ma teraz `versionCode` **3**. Użyj tego samego komputera i klucza debug, którym podpisano zainstalowane QA. Kod możesz pobrać z gałęzi aktualizacji jako ZIP. Po rozpakowaniu uruchom PowerShell w folderze z `gradlew.bat`. Wymagania Android SDK i JDK opisuje instrukcja QA. [Kod aktualizacji](https://github.com/kogonowski52-png/prawko/archive/refs/heads/feature/zdajko-1-8-learning-quality.zip) · [Wymagania narzędzi](zdajko-qa-samsung.md)

```powershell
$CatalogDir = 'C:\Prawko\prawko\local-data\zdajko-qa'
& .\gradlew.bat '-PprawkoQa=true' "-PprawkoCatalogDir=$CatalogDir" ':app:assembleDebug'
if ($LASTEXITCODE -ne 0) { throw 'Kompilacja Zdajko QA nie powiodła się.' }
$Apk = Join-Path $CatalogDir 'Zdajko-QA-1.8.apk'
Copy-Item -LiteralPath '.\app\build\outputs\apk\debug\app-debug.apk' -Destination $Apk -Force
```

Otwórz `Zdajko-QA-1.8.apk` na telefonie i wybierz **Aktualizuj**. Przy włączonym debugowaniu USB możesz użyć `adb install -r $Apk`. APK zawiera lokalny katalog pytań i powstaje do prywatnych testów.

1. Po aktualizacji sprawdź historię WORD, ulubione i postęp w dotychczasowej kategorii.
2. Sprawdź odpowiedź w nauce. Otwórz kartę wyjaśnienia w pytaniu 13623 oraz komunikat w pytaniu z kolejki recenzji.
3. Na telefonie z polskim głosem offline włącz tryb samolotowy. Odczytaj pytanie, zatrzymaj odczyt, ustaw inne tempo i włącz odczyt kolejnego pytania. Po ponownym uruchomieniu sprawdź zapis ustawień.
4. Otwórz formularz zgłoszenia i wybierz przyczynę. Sprawdź podgląd tekstu w wybranej aplikacji do udostępniania.
5. Z włączonym TalkBack i większą czcionką przejdź przez odpowiedzi, pasek postępu oraz przyciski **Sprawdź odpowiedź** i **Następne pytanie**.

Zrzuty z emulatora pokazują pytania DEMO. [Ekran nauki](screenshots/zdajko-1-8/nauka.png) · [Karta wyjaśnienia](screenshots/zdajko-1-8/wyjasnienie.png) · [Ustawienia lektora](screenshots/zdajko-1-8/lektor.png) · [Formularz zgłoszenia](screenshots/zdajko-1-8/zgloszenie.png)
