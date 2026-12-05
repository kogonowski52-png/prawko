# Zdajko QA 1.9 na Samsungu

Zdajko QA ma pakiet `pl.prawko.app.qa`, wersję `1.9.0-QA` i kod **4**. Do aktualizacji użyj tego samego lokalnego klucza debug, którym podpisano zainstalowane Zdajko QA 1.8. APK zawiera lokalny katalog pytań i służy wyłącznie do prywatnych testów. [Wymagania JDK i Android SDK](zdajko-qa-samsung.md) · [Pobierz kod gałęzi](https://github.com/kogonowski52-png/prawko/archive/refs/heads/feature/zdajko-1-9-prepaid-premium.zip)

## Kompilacja w Windows PowerShell

Rozpakuj kod do osobnego folderu i otwórz PowerShell w katalogu zawierającym `gradlew.bat`. Katalog `questions.json` może pozostać w folderze poprzedniej wersji. Musi mieć źródło `VERIFIED_OFFICIAL` i sumę SHA-256 odpowiadającą zatwierdzonej wersji.

```powershell
$CatalogDir = 'C:\Prawko\prawko\local-data\zdajko-qa'
$Catalog = Join-Path $CatalogDir 'questions.json'
$ExpectedSha = 'da7d6eaf2a7628cc7e66f6f90d79f58985e1ebb66e2426f5ce86e0b115174aae'
$ActualSha = (Get-FileHash -LiteralPath $Catalog -Algorithm SHA256 -ErrorAction Stop).Hash.ToLowerInvariant()
if ($ActualSha -ne $ExpectedSha) { throw 'Suma SHA-256 katalogu różni się od zatwierdzonej.' }

& .\gradlew.bat '-PprawkoQa=true' "-PprawkoCatalogDir=$CatalogDir" "-PprawkoQaCatalogSha256=$ExpectedSha" ':app:assembleDebug'
if ($LASTEXITCODE -ne 0) { throw 'Kompilacja Zdajko QA nie powiodła się.' }
$Apk = Join-Path $CatalogDir 'Zdajko-QA-1.9.apk'
Copy-Item -LiteralPath '.\app\build\outputs\apk\debug\app-debug.apk' -Destination $Apk -Force
Get-FileHash -LiteralPath $Apk -Algorithm SHA256
```

Otwórz APK na Samsungu i wybierz **Aktualizuj**. Przy debugowaniu USB możesz użyć `adb install -r $Apk`. Jeśli instalator zgłosi różnicę w podpisie, zbuduj APK z użyciem poprzedniego klucza debug. Zachowaj dotychczasową instalację QA i jej dane.

## Przebieg testu

1. Po aktualizacji sprawdź aktywną kategorię, wynik poprzedniego egzaminu i ulubione po aktywacji Premium. Na już używanej instalacji licznik uwzględni historyczne egzaminy WORD z zapisaną odpowiedzią.
2. Jeśli masz niewykorzystaną darmową próbę, uruchom egzamin w jednej z dostępnych kategorii. Zatwierdź pierwszą odpowiedź i wznów próbę. Sprawdź licznik po powrocie na Start, zmianie kategorii i ponownym uruchomieniu aplikacji. Scenariusz dwóch prób od zera wykonaj na osobnej, czystej instalacji testowej, z zachowaniem obecnego QA.
3. Otwórz **Ustawienia → Zdajko Premium**. Sprawdź trzy ceny oznaczone jako testowe. Przewiń do **Symulator Premium QA → Otwórz panel testowy**.
4. Aktywuj kolejno tydzień, miesiąc i trzy miesiące. Sprawdź plan, datę i godzinę końca oraz dostęp do Nauki, Postępów, Kierowcy, Znaków drogowych i Kursu teorii.
5. Wybierz **Symuluj oczekującą płatność** przy wyłączonym Premium. Sprawdź komunikat i blokady. Następnie sprawdź anulowanie, wygaśnięcie oraz cofnięcie. Po ponownej aktywacji wróć do historii i ulubionych.
6. Z aktywnym QA Premium sprawdź też pytanie z JPG i pytanie z MP4, a następnie odczyt pytania i przycisk wyjaśnienia. Powtórz na dużej czcionce i z TalkBack.

Symulator sprawdza działanie aplikacji bez rozmowy z Google. Testy prawdziwego Billing na koncie licencyjnym mają osobną instrukcję. [Konfiguracja Google Play i hostingu](zdajko-premium-google-play.md)

## Zrzuty z emulatora

[Tryb Free po dwóch próbach](screenshots/zdajko-1-9/darmowe-proby.png) · [Pakiety i ceny testowe](screenshots/zdajko-1-9/pakiety.png) · [Korzyści i przywracanie zakupu](screenshots/zdajko-1-9/korzysci.png) · [Panel symulatora QA](screenshots/zdajko-1-9/symulator.png)
