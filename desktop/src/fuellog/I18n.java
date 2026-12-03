package fuellog;

import java.util.Locale;
import java.util.Map;

/** English source strings with a Polish translation table. Missing entries fall back to English. */
public final class I18n {
    private static Locale locale = Locale.getDefault();
    private static boolean polish = "pl".equals(locale.getLanguage());

    private I18n() {
    }

    /** {@code system}, {@code en} or {@code pl}. */
    public static void setLanguage(String language) {
        if ("en".equals(language)) {
            locale = Locale.ENGLISH;
        } else if ("pl".equals(language)) {
            locale = Locale.forLanguageTag("pl-PL");
        } else {
            locale = Locale.getDefault();
        }
        polish = "pl".equals(locale.getLanguage());
        Locale.setDefault(Locale.Category.FORMAT, locale);
        javax.swing.JComponent.setDefaultLocale(locale);
    }

    public static Locale locale() {
        return locale;
    }

    public static String t(String english) {
        if (!polish) return english;
        return PL.getOrDefault(english, english);
    }

    static Map<String, String> polishTable() {
        return PL;
    }

    private static final Map<String, String> PL = Map.ofEntries(
        Map.entry("1 day", "1 dzie\u0144"),
        Map.entry("About Fuel Log Desktop", "O programie Fuel Log Desktop"),
        Map.entry("Add a vehicle and a fuel station in the web app first, then reopen this form.", "Najpierw dodaj pojazd i stacj\u0119 paliw w aplikacji webowej, a potem otw\u00f3rz ten formularz ponownie."),
        Map.entry("Add fill-up\u2026", "Dodaj tankowanie\u2026"),
        Map.entry("Address:", "Adres:"),
        Map.entry("All vehicles", "Wszystkie pojazdy"),
        Map.entry("Amount paid", "Zap\u0142acono"),
        Map.entry("A native Java Swing client for a Fuel Log server.", "Natywny klient Java Swing dla serwera Fuel Log."),
        Map.entry("API token", "Token API"),
        Map.entry("A token is already saved for this address. Leave this empty to keep it, or paste a new one to replace it. Changing the address requires pasting a token again.", "Token dla tego adresu jest ju\u017c zapisany. Zostaw to pole puste, aby go zachowa\u0107, albo wklej nowy, aby go zast\u0105pi\u0107. Po zmianie adresu trzeba ponownie wklei\u0107 token."),
        Map.entry("Average distance", "\u015aredni dystans"),
        Map.entry("Average economy", "\u015arednie spalanie"),
        Map.entry("Average interval", "\u015aredni odst\u0119p"),
        Map.entry("Average price", "\u015arednia cena"),
        Map.entry("Best economy", "Najlepsze spalanie"),
        Map.entry("better", "lepiej"),
        Map.entry("Between fill-ups", "Mi\u0119dzy tankowaniami"),
        Map.entry("Cancel", "Anuluj"),
        Map.entry("Choose a vehicle and a station.", "Wybierz pojazd i stacj\u0119."),
        Map.entry("Close", "Zamknij"),
        Map.entry("Cut", "Wytnij"),
        Map.entry("Search fill-ups", "Szukaj tankowa\u0144"),
        Map.entry("Focus chart", "Przejd\u017a do wykresu"),
        Map.entry("Choose period", "Wybierz okres"),
        Map.entry("Choose vehicle", "Wybierz pojazd"),
        Map.entry("Show all vehicles", "Poka\u017c wszystkie pojazdy"),
        Map.entry("Keyboard shortcuts", "Skr\u00f3ty klawiszowe"),
        Map.entry("Anywhere in the main window", "W ca\u0142ym oknie g\u0142\u00f3wnym"),
        Map.entry("Add fill-up", "Dodaj tankowanie"),
        Map.entry("Dashboard / Fill-ups tab", "Karta Pulpit / Tankowania"),
        Map.entry("Connection settings", "Ustawienia po\u0142\u0105czenia"),
        Map.entry("underlined letter", "podkre\u015blona litera"),
        Map.entry("Open a menu, press a button or jump to a field", "Otw\u00f3rz menu, naci\u015bnij przycisk lub przejd\u017a do pola"),
        Map.entry("Chart", "Wykres"),
        Map.entry("Previous / next point", "Poprzedni / nast\u0119pny punkt"),
        Map.entry("First / last point", "Pierwszy / ostatni punkt"),
        Map.entry("Open the fill-up", "Otw\u00f3rz tankowanie"),
        Map.entry("Hide the point details", "Ukryj szczeg\u00f3\u0142y punktu"),
        Map.entry("Fill-ups table", "Tabela tankowa\u0144"),
        Map.entry("Open details", "Otw\u00f3rz szczeg\u00f3\u0142y"),
        Map.entry("Delete fill-up (asks first)", "Usu\u0144 tankowanie (z potwierdzeniem)"),
        Map.entry("Copy selected row", "Kopiuj zaznaczony wiersz"),
        Map.entry("(in search)", "(w wyszukiwarce)"),
        Map.entry("Clear the search", "Wyczy\u015b\u0107 wyszukiwanie"),
        Map.entry("Move to the table", "Przejd\u017a do tabeli"),
        Map.entry("Dialogs", "Okna dialogowe"),
        Map.entry("Cancel or close", "Anuluj lub zamknij"),
        Map.entry("Delete fill-up (in details)", "Usu\u0144 tankowanie (w szczeg\u00f3\u0142ach)"),
        Map.entry("Copy, cut, paste, select all", "Kopiuj, wytnij, wklej, zaznacz wszystko"),
        Map.entry("Right-click", "Prawy przycisk myszy"),
        Map.entry("Cut, copy and paste menu in text fields", "Menu wytnij/kopiuj/wklej w polach tekstowych"),
        Map.entry("Hover a point for details; click it to open the fill-up. Keyboard: Tab to the chart, \u2190 \u2192 to move, Enter to open.", "Najed\u017a na punkt, aby zobaczy\u0107 szczeg\u00f3\u0142y; kliknij, aby otworzy\u0107 tankowanie. Klawiatura: Tab do wykresu, \u2190 \u2192 aby si\u0119 przesuwa\u0107, Enter aby otworzy\u0107."),
        Map.entry("Copy", "Kopiuj"),
        Map.entry("Paste", "Wklej"),
        Map.entry("Select All", "Zaznacz wszystko"),
        Map.entry("Connect account", "Po\u0142\u0105cz konto"),
        Map.entry("Connect account\u2026", "Po\u0142\u0105cz konto\u2026"),
        Map.entry("Connection settings\u2026", "Ustawienia po\u0142\u0105czenia\u2026"),
        Map.entry("Connect your account to view your fuel history and statistics.", "Po\u0142\u0105cz konto, aby zobaczy\u0107 histori\u0119 tankowa\u0144 i statystyki."),
        Map.entry("Cost per distance", "Koszt na dystans"),
        Map.entry("Could not delete the fill-up. Refresh history and try again.", "Nie uda\u0142o si\u0119 usun\u0105\u0107 tankowania. Od\u015bwie\u017c histori\u0119 i spr\u00f3buj ponownie."),
        Map.entry("Could not reach the server: ", "Brak po\u0142\u0105czenia z serwerem: "),
        Map.entry("Could not save the token: ", "Nie uda\u0142o si\u0119 zapisa\u0107 tokena: "),
        Map.entry("Create a personal API token in the web app under Preferences \u2192 API access and paste it here.", "Utw\u00f3rz osobisty token API w aplikacji webowej (Preferencje \u2192 Dost\u0119p API) i wklej go tutaj."),
        Map.entry("Dashboard", "Pulpit"),
        Map.entry("Date", "Data"),
        Map.entry("Date:", "Data:"),
        Map.entry("days", "dni"),
        Map.entry("Days since previous", "Dni od poprzedniego"),
        Map.entry("%d days", "%d dni"),
        Map.entry("Delete\u2026", "Usu\u0144\u2026"),
        Map.entry("Delete fill-up", "Usu\u0144 tankowanie"),
        Map.entry("Delete fill-up\u2026", "Usu\u0144 tankowanie\u2026"),
        Map.entry("Delete this fill-up?", "Usun\u0105\u0107 to tankowanie?"),
        Map.entry("Deleting\u2026", "Usuwanie\u2026"),
        Map.entry("Details\u2026", "Szczeg\u00f3\u0142y\u2026"),
        Map.entry("%d fill-ups", "Tankowania: %d"),
        Map.entry("Disconnect", "Roz\u0142\u0105cz"),
        Map.entry("Disconnect and delete the saved API token from this computer?", "Roz\u0142\u0105czy\u0107 i usun\u0105\u0107 zapisany token API z tego komputera?"),
        Map.entry("Distance", "Dystans"),
        Map.entry("%d of %d fill-ups", "Tankowania: %d z %d"),
        Map.entry("Economy", "Spalanie"),
        Map.entry("Enter a positive vehicle-reported economy or leave it empty.", "Wpisz dodatnie spalanie z komputera pojazdu albo zostaw puste pole."),
        Map.entry("Enter a server URL without credentials or query parameters.", "Wpisz adres serwera bez danych logowania i parametr\u00f3w zapytania."),
        Map.entry("Enter the 64-character personal API token.", "Wpisz 64-znakowy osobisty token API."),
        Map.entry("Enter the amount of fuel added (greater than zero).", "Wpisz ilo\u015b\u0107 zatankowanego paliwa (wi\u0119ksz\u0105 od zera)."),
        Map.entry("Enter the odometer reading.", "Wpisz stan licznika."),
        Map.entry("Enter the price per unit (zero or more).", "Wpisz cen\u0119 za jednostk\u0119 (zero lub wi\u0119cej)."),
        Map.entry("Enter zero price for gifted fuel. Fuel economy is calculated from consecutive fill-ups.", "Dla paliwa otrzymanego za darmo wpisz cen\u0119 zero. Spalanie jest liczone z kolejnych tankowa\u0144."),
        Map.entry("Exit", "Zako\u0144cz"),
        Map.entry("File", "Plik"),
        Map.entry("Fill-up details", "Szczeg\u00f3\u0142y tankowania"),
        Map.entry("Fill-ups", "Tankowania"),
        Map.entry("For example https://fuel.example.com/ \u2014 HTTPS is required except for local hostnames (.local, .home, no dots) and private IPv4 addresses. Redirects are not followed.", "Na przyk\u0142ad https://fuel.example.com/ \u2014 HTTPS jest wymagany, z wyj\u0105tkiem nazw lokalnych (.local, .home, bez kropek) i prywatnych adres\u00f3w IPv4. Przekierowania nie s\u0105 obs\u0142ugiwane."),
        Map.entry("Fuel", "Paliwo"),
        Map.entry("Fuel added", "Zatankowano"),
        Map.entry("Fuel and cost", "Paliwo i koszt"),
        Map.entry("Fuel before filling", "Paliwo przed tankowaniem"),
        Map.entry("Fuel before filling:", "Paliwo przed tankowaniem:"),
        Map.entry("Fuel economy", "Spalanie"),
        Map.entry("Fuel economy chart", "Wykres spalania"),
        Map.entry("Help", "Pomoc"),
        Map.entry("Invalid server address.", "Nieprawid\u0142owy adres serwera."),
        Map.entry("Language", "J\u0119zyk"),
        Map.entry("Last 30 days", "Ostatnie 30 dni"),
        Map.entry("Last 365 days", "Ostatnie 365 dni"),
        Map.entry("Last 90 days", "Ostatnie 90 dni"),
        Map.entry("Lifetime", "Ca\u0142y okres"),
        Map.entry("Loading vehicles and stations\u2026", "Wczytywanie pojazd\u00f3w i stacji\u2026"),
        Map.entry("Measurements", "Pomiary"),
        Map.entry("Metric (km, L, L/100 km)", "Metryczne (km, L, L/100 km)"),
        Map.entry("New fill-up", "Nowe tankowanie"),
        Map.entry("Not connected.", "Brak po\u0142\u0105czenia."),
        Map.entry("Odometer", "Licznik"),
        Map.entry("Odometer and tank", "Licznik i zbiornik"),
        Map.entry("Overview", "Podsumowanie"),
        Map.entry("Period:", "Okres:"),
        Map.entry("Personal token:", "Osobisty token:"),
        Map.entry("Previously loaded values may be outdated.", "Wcze\u015bniej wczytane warto\u015bci mog\u0105 by\u0107 nieaktualne."),
        Map.entry("Price", "Cena"),
        Map.entry("Price per unit", "Cena za jednostk\u0119"),
        Map.entry("Refresh", "Od\u015bwie\u017c"),
        Map.entry("remaining before filling", "w zbiorniku przed tankowaniem"),
        Map.entry("Save", "Zapisz"),
        Map.entry("Saving\u2026", "Zapisywanie\u2026"),
        Map.entry("Search:", "Szukaj:"),
        Map.entry("Server", "Serwer"),
        Map.entry("Server returned HTTP %d. Check the server address.", "Serwer zwr\u00f3ci\u0142 HTTP %d. Sprawd\u017a adres serwera."),
        Map.entry("Settings folder:", "Folder ustawie\u0144:"),
        Map.entry("Show only this vehicle", "Poka\u017c tylko ten pojazd"),
        Map.entry("Signed in as %s \u00b7 %s \u00b7 updated %s", "Zalogowano jako %s \u00b7 %s \u00b7 zaktualizowano %s"),
        Map.entry("Since last fill-up", "Od ostatniego tankowania"),
        Map.entry("Since previous fill-up", "Od poprzedniego tankowania"),
        Map.entry("Some values of this fill-up were estimated.", "Niekt\u00f3re warto\u015bci tego tankowania s\u0105 szacunkowe."),
        Map.entry("Station", "Stacja"),
        Map.entry("Station:", "Stacja:"),
        Map.entry("System", "Systemowy"),
        Map.entry("Test and save", "Sprawd\u017a i zapisz"),
        Map.entry("Testing connection\u2026", "Sprawdzanie po\u0142\u0105czenia\u2026"),
        Map.entry("The change may or may not have been saved. Refresh history before trying again.", "Zmiana mog\u0142a zosta\u0107 zapisana lub nie. Od\u015bwie\u017c histori\u0119 przed ponown\u0105 pr\u00f3b\u0105."),
        Map.entry("The request was cancelled.", "\u017b\u0105danie zosta\u0142o anulowane."),
        Map.entry("The server did not confirm the new fill-up. Refresh history before trying again.", "Serwer nie potwierdzi\u0142 nowego tankowania. Od\u015bwie\u017c histori\u0119 przed ponown\u0105 pr\u00f3b\u0105."),
        Map.entry("The server did not return Fuel Log API data.", "Serwer nie zwr\u00f3ci\u0142 danych API Fuel Log."),
        Map.entry("The server tried to redirect the request. Check the server address (http vs https, trailing path).", "Serwer pr\u00f3bowa\u0142 przekierowa\u0107 \u017c\u0105danie. Sprawd\u017a adres serwera (http czy https, \u015bcie\u017cka)."),
        Map.entry("The token is stored in %s and readable only by your user account.", "Token jest przechowywany w %s i mo\u017ce go odczyta\u0107 tylko Twoje konto u\u017cytkownika."),
        Map.entry("This permanently deletes the fill-up and recalculates your statistics. This cannot be undone.", "Tankowanie zostanie trwale usuni\u0119te, a statystyki przeliczone. Tej operacji nie mo\u017cna cofn\u0105\u0107."),
        Map.entry("Today", "Dzisiaj"),
        Map.entry("Total", "Razem"),
        Map.entry("Total paid:", "Do zap\u0142aty:"),
        Map.entry("Total spent", "Wydano \u0142\u0105cznie"),
        Map.entry("Two usable fill-ups are needed to calculate fuel economy.", "Do obliczenia spalania potrzebne s\u0105 dwa u\u017cyteczne tankowania."),
        Map.entry("UK (mi, UK gal, mpg)", "Brytyjskie (mi, UK gal, mpg)"),
        Map.entry("Units", "Jednostki"),
        Map.entry("Update the server to support native fill-up entry.", "Zaktualizuj serwer, aby dodawa\u0107 tankowania z aplikacji."),
        Map.entry("Updating\u2026", "Aktualizowanie\u2026"),
        Map.entry("Use HTTPS for non-local servers.", "Dla serwer\u00f3w nielokalnych u\u017cyj HTTPS."),
        Map.entry("US (mi, US gal, mpg)", "Ameryka\u0144skie (mi, US gal, mpg)"),
        Map.entry("Vehicle", "Pojazd"),
        Map.entry("Vehicle:", "Pojazd:"),
        Map.entry("Vehicle or station", "Pojazd lub stacja"),
        Map.entry("Vehicle-reported economy", "Spalanie z komputera pojazdu"),
        Map.entry("View", "Widok"),
        Map.entry("Visit", "Wizyta"),
        Map.entry("Worst economy", "Najgorsze spalanie"),
        Map.entry("Your API token was rejected. Update it in Connection settings.", "Token API zosta\u0142 odrzucony. Zaktualizuj go w ustawieniach po\u0142\u0105czenia."),
        Map.entry("A valid API token is required.", "Wymagany jest prawid\u0142owy token API."),
        Map.entry("A personal API token is required to modify fill-ups.", "Do zmiany tankowa\u0144 wymagany jest osobisty token API."),
        Map.entry("Fill-up not found.", "Nie znaleziono tankowania."),
        Map.entry("A valid fill-up ID is required.", "Wymagany jest prawid\u0142owy identyfikator tankowania."),
        Map.entry("Invalid JSON.", "Nieprawid\u0142owy JSON."),
        Map.entry("Choose a vehicle, station and valid fill-up date.", "Wybierz pojazd, stacj\u0119 i poprawn\u0105 dat\u0119 tankowania."),
        Map.entry("The odometer reading conflicts with another fill-up for this vehicle. Check the date and reading.", "Stan licznika jest niezgodny z innym tankowaniem tego pojazdu. Sprawd\u017a dat\u0119 i stan licznika.")
    );
}
