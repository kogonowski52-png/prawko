package pl.prawko.app.domain.drivercenter

internal const val DriverGuidanceEdition = "4 grudnia 2026 r."

internal enum class DriverSection(val title: String, val description: String) {
    PKK("PKK", "Profil Kandydata na Kierowcę"),
    PKZ("PKZ", "Profil Kierowcy Zawodowego i kod 95"),
    BOOKING("Zapisz się na egzamin", "Rezerwacje i terminy w WORD"),
    DOCUMENT("Moje prawo jazdy", "Status dokumentu i uprawnienia"),
    EXAM("Mój egzamin", "Własny termin, przypomnienia i checklista"),
    GUIDE("Jak zdobyć prawo jazdy", "Przewodnik dla Twojej kategorii"),
}

internal data class DriverGuidanceBlock(val title: String, val text: String, val source: OfficialDriverSource)
internal data class DriverPortalAction(val label: String, val source: OfficialDriverSource)
internal data class DriverArticle(val intro: String, val action: DriverPortalAction, val blocks: List<DriverGuidanceBlock>)

internal fun DriverSection.article(): DriverArticle = when (this) {
    DriverSection.PKK -> DriverArticle(
        "PKK to elektroniczny profil używany przy ubieganiu się o uprawnienia do kierowania. Z jego numeru korzystają urząd, szkoła jazdy i WORD.",
        DriverPortalAction("Przejdź do spraw PKK", OfficialDriverSource.INFO_KIEROWCA),
        listOf(
            DriverGuidanceBlock("Kiedy potrzebujesz profilu", "Zwykle uzyskujesz PKK, gdy ubiegasz się o pierwsze prawo jazdy lub rozszerzasz uprawnienia o kategorię. Ustal w urzędzie, jaki profil jest potrzebny w Twojej sprawie.", OfficialDriverSource.GOV_GUIDE),
            DriverGuidanceBlock("Dokumenty i wniosek", "Urząd może poprosić o dokument tożsamości, zdjęcie i orzeczenie lekarskie. W zależności od sprawy mogą być potrzebne orzeczenie psychologiczne, zgoda opiekuna albo dotychczasowe prawo jazdy. Złóż wniosek w urzędzie właściwym dla miejsca zamieszkania i odbierz numer po utworzeniu profilu.", OfficialDriverSource.GOV_GUIDE),
            DriverGuidanceBlock("Sprawdź, kto obsługuje profil", "W sprawie profilu skorzystaj z Info‑Kierowcy lub skontaktuj się z urzędem. Jeśli szkoła jazdy albo WORD zgłasza blokadę, zacznij od instytucji, która ostatnio pracowała na profilu. Może sprawdzić, czy trzeba zakończyć obsługę lub wyjaśnić przyczynę z urzędem.", OfficialDriverSource.INFO_KIEROWCA),
        ),
    )
    DriverSection.PKZ -> DriverArticle(
        "PKZ służy do obsługi kwalifikacji kierowców wykonujących przewóz drogowy. PKK dotyczy uzyskania uprawnień do kierowania daną kategorią.",
        DriverPortalAction("Przejdź do spraw PKZ", OfficialDriverSource.INFO_KIEROWCA),
        listOf(
            DriverGuidanceBlock("Kiedy potrzebujesz PKZ", "Profil jest używany przy kwalifikacji i szkoleniu okresowym w przewozie rzeczy lub osób. Obowiązek zależy od rodzaju przewozu i zakresu zwolnień. O wydanie PKZ zapytaj w urzędzie właściwym dla sprawy. Przygotuj wymagane przez urząd dokumenty, które mogą obejmować zdjęcie, prawo jazdy oraz orzeczenia lekarskie i psychologiczne.", OfficialDriverSource.TRANSPORT_ACT),
            DriverGuidanceBlock("Kwalifikacja wstępna i przyspieszona", "Kwalifikacja wstępna przygotowuje do zawodowego przewozu drogowego. Wariant przyspieszony ma krótszy program. Wybór ścieżki zależy m.in. od wieku, kategorii i rodzaju przewozu. Ustal właściwy wariant ze szkołą i urzędem przed zapisaniem się na szkolenie.", OfficialDriverSource.QUALIFICATION_RULES),
            DriverGuidanceBlock("Szkolenie okresowe i kod 95", "Szkolenie okresowe służy odnawianiu kwalifikacji zawodowych. Kod 95 wraz z datą ważności potwierdza spełnienie wymagań zawodowych w danym zakresie. Wpis może znaleźć się w prawie jazdy albo na karcie kwalifikacji kierowcy, zależnie od sprawy.", OfficialDriverSource.TRANSPORT_ACT),
            DriverGuidanceBlock("Zapis na test kwalifikacyjny", "Upewnij się, że ośrodek szkolenia zakończył swój etap obsługi PKZ. Następnie zapytaj WORD o właściwy test, dostępny sposób rezerwacji i wymagane potwierdzenie. Dane profilu oraz opłatę obsługuje portal lub wybrany ośrodek.", OfficialDriverSource.QUALIFICATION_RULES),
        ),
    )
    DriverSection.BOOKING -> DriverArticle(
        "Rezerwację terminu i opłatę obsługuje wybrany WORD. Do spraw egzaminacyjnych przejdź przez Info‑Kierowcę.",
        DriverPortalAction("Otwórz rezerwacje w Info‑Kierowcy", OfficialDriverSource.INFO_KIEROWCA),
        listOf(
            DriverGuidanceBlock("Przygotuj właściwy profil", "Do spraw związanych z prawem jazdy przygotuj numer PKK. Jeśli zapisujesz się na test kwalifikacyjny kierowcy zawodowego, przygotuj PKZ i sprawdź sposób zapisów w wybranym WORD.", OfficialDriverSource.INFO_KIEROWCA),
            DriverGuidanceBlock("Wybierz rodzaj egzaminu", "Wybierz kategorię i część egzaminu zgodnie z uprawnieniami oraz ukończonym szkoleniem. Teoria sprawdza wiedzę, praktyka umiejętności kierowania. Zakres egzaminu przy rozszerzaniu uprawnień potwierdź w ośrodku.", OfficialDriverSource.EXAM_RULES),
            DriverGuidanceBlock("Potwierdź termin i opłatę", "Sprawdź w WORD, jak potwierdzić rezerwację, opłacić egzamin i odebrać potwierdzenie. Gdy masz już termin, możesz wpisać go ręcznie w sekcji Mój egzamin.", OfficialDriverSource.INFO_KIEROWCA),
        ),
    )
    DriverSection.DOCUMENT -> DriverArticle(
        "Status wydawania dokumentu sprawdzisz przez Info‑Kierowcę. Informacje o bieżących uprawnieniach udostępnia osobna usługa mObywatel.",
        DriverPortalAction("Sprawdź status sprawy", OfficialDriverSource.INFO_KIEROWCA),
        listOf(
            DriverGuidanceBlock("Po zdaniu egzaminu", "Po przekazaniu wyniku przez WORD urząd obsługuje wydanie prawa jazdy. Sprawdź instrukcje urzędu dotyczące opłaty i odbioru dokumentu. Jeśli sprawa wymaga uzupełnienia, urząd prowadzący wyjaśni, czego brakuje.", OfficialDriverSource.GOV_GUIDE),
            DriverGuidanceBlock("Sprawdź aktualne uprawnienia", "Usługa Uprawnienia kierowcy pozwala sprawdzić informacje o uprawnieniach do kierowania. Do ustalenia etapu produkcji lub odbioru dokumentu użyj usługi statusu sprawy.", OfficialDriverSource.DRIVER_RIGHTS),
            DriverGuidanceBlock("Przygotuj odbiór dokumentu", "Na gov.pl znajdziesz instrukcję dla swojej sprawy i informacje o odbiorze. Dodatkowe pytania skieruj do urzędu właściwego dla wniosku.", OfficialDriverSource.GOV_GUIDE),
        ),
    )
    DriverSection.EXAM, DriverSection.GUIDE -> error("This section uses a local interactive screen")
}

internal fun DriverGuideStep.instructions(category: DriverCategory): DriverGuidanceBlock {
    val source = when (this) {
        DriverGuideStep.THEORY_EXAM, DriverGuideStep.PRACTICE -> OfficialDriverSource.EXAM_RULES
        DriverGuideStep.THEORY_STUDY -> OfficialDriverSource.DRIVER_ACT
        else -> OfficialDriverSource.GOV_GUIDE
    }
    val text = when (this) {
        DriverGuideStep.PROFILE -> "Sprawdź wymagane dokumenty dla kategorii ${category.label} i złóż wniosek o PKK. Urząd potwierdzi, które warunki dotyczą Twojej sprawy."
        DriverGuideStep.SCHOOL -> if (category.learningCategory == null) {
            "Sprawdź wymagane uprawnienia wyjściowe i wybierz szkołę prowadzącą szkolenie na kategorię ${category.label}."
        } else {
            "Wybierz szkołę szkolącą w kategorii ${category.label}. Jeśli chcesz uczyć się teorii samodzielnie przed szkoleniem praktycznym, potwierdź sposób postępowania z urzędem lub WORD."
        }
        DriverGuideStep.THEORY_STUDY -> "Przygotuj się z przepisów i zasad bezpiecznej jazdy. Ustal zakres własnego szkolenia oraz możliwość zwolnienia, jeśli rozszerzasz posiadane uprawnienia."
        DriverGuideStep.THEORY_EXAM -> "Jeżeli teoria jest wymagana, wybierz tę część przy rezerwacji WORD. Kolejność względem kursu zależy od wybranej ścieżki."
        DriverGuideStep.PRACTICE -> "Ustal wymagany zakres szkolenia i zapisz się na egzamin praktyczny kategorii ${category.label}. Potwierdź wymagania i miejsce zbiórki w WORD."
        DriverGuideStep.DOCUMENT -> "Po zakończeniu egzaminu sprawdź w urzędzie wymagania dotyczące wydania dokumentu. Status możesz później sprawdzić przez Info‑Kierowcę."
    }
    return DriverGuidanceBlock(title, text, source)
}
