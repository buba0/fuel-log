package fuellog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dependency-free test runner: {@code ./build.sh test}.
 *
 * <p>Set {@code FUEL_LOG_TEST_URL} and {@code FUEL_LOG_TEST_TOKEN} to also run the end-to-end API tests
 * against a <b>disposable</b> server; they create and delete a fill-up.
 */
public final class Tests {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        json();
        rows();
        parsing();
        units();
        addresses();
        config();
        polish();
        shortcuts();
        mnemonics();
        translationsComplete();
        String url = System.getenv("FUEL_LOG_TEST_URL");
        String token = System.getenv("FUEL_LOG_TEST_TOKEN");
        if (url != null && token != null) {
            api(url, token);
        } else {
            System.out.println("(skipping API tests; set FUEL_LOG_TEST_URL and FUEL_LOG_TEST_TOKEN to run them)");
        }
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }

    private static void throwsError(String name, Runnable r) {
        try {
            r.run();
            check(name + " (expected an error)", false);
        } catch (IllegalArgumentException ex) {
            check(name, true);
        }
    }

    @SuppressWarnings("unchecked")
    static void json() {
        Object v = Json.parse(" {\"a\": [1, 2.5, -3e2, true, false, null], \"s\": \"x\\\"y\\n\\u0105\\ud83d\\ude00\", \"o\": {}} ");
        Map<String, Object> m = (Map<String, Object>) v;
        List<Object> a = (List<Object>) m.get("a");
        check("json array numbers", a.get(0).equals(1.0) && a.get(1).equals(2.5) && a.get(2).equals(-300.0));
        check("json literals", a.get(3).equals(true) && a.get(4).equals(false) && a.get(5) == null);
        check("json escapes and surrogates", m.get("s").equals("x\"y\ną😀"));
        check("json empty object", ((Map<?, ?>) m.get("o")).isEmpty());
        throwsError("json trailing comma", () -> Json.parse("[1,]"));
        throwsError("json trailing data", () -> Json.parse("{} x"));
        throwsError("json unterminated string", () -> Json.parse("\"abc"));
        throwsError("json leading zero", () -> Json.parse("01"));
        throwsError("json bare word", () -> Json.parse("nul"));
        throwsError("json raw control char", () -> Json.parse("\"a\nb\""));
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 100; i++) deep.append('[');
        throwsError("json depth limit", () -> Json.parse(deep.toString()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("car_id", "3");
        out.put("n", 2.0);
        out.put("f", 1.25);
        out.put("q", "a\"b\\c\u0001");
        out.put("l", List.of(true, "x"));
        out.put("z", null);
        String written = Json.write(out);
        check("json write", written.equals("{\"car_id\":\"3\",\"n\":2,\"f\":1.25,\"q\":\"a\\\"b\\\\c\\u0001\",\"l\":[true,\"x\"],\"z\":null}"));
        check("json round trip", Json.parse(written) instanceof Map && ((Map<?, ?>) Json.parse(written)).get("q").equals("a\"b\\c\u0001"));
    }

    static void rows() {
        Row r = Row.of(Json.parse("{\"id\":24,\"liters\":\"34.39000\",\"x\":null,\"bad\":\"abc\",\"filled_at\":\"2026-08-10\",\"name\":\"Ab\"}"));
        check("row id from number", r.id().equals("24"));
        check("row decimal string", r.number("liters") == 34.39);
        check("row null number", r.number("x") == null && r.number("missing") == null && r.number("bad") == null);
        check("row date", r.date() != null && r.date().toString().equals("2026-08-10"));
        check("row text", r.text("name").equals("Ab") && r.text("missing").isEmpty());
        check("row bad date", Row.of(Json.parse("{\"filled_at\":\"x\"}")).date() == null);
    }

    static void parsing() {
        check("parse dot", Fmt.parse("12.5") == 12.5);
        check("parse comma", Fmt.parse("12,5") == 12.5);
        check("parse spaces", Fmt.parse(" 1 234,5 ") == 1234.5);
        check("parse grouped dot", Fmt.parse("1,234.5") == 1234.5);
        check("parse grouped comma", Fmt.parse("1.234,5") == 1234.5);
        check("parse empty", Fmt.parse("") == null && Fmt.parse(null) == null);
        check("parse junk", Fmt.parse("12a") == null && Fmt.parse("NaN") == null && Fmt.parse("1e400") == null);
        check("api format", Fmt.api(37.854117840).equals("37.8541178") && Fmt.api(1234567.0).equals("1234567"));
    }

    static void units() {
        check("metric identity", Units.METRIC.volume(10.0) == 10.0 && Units.METRIC.economy(6.5) == 6.5);
        check("us volume", Math.abs(Units.US.volume(3.785411784) - 1) < 1e-12);
        check("us distance", Math.abs(Units.US.distance(1.609344) - 1) < 1e-12);
        check("us mpg", Math.abs(Units.US.economy(235.214583) - 1) < 1e-6);
        check("uk mpg", Math.abs(Units.UK.economy(282.480936) - 1) < 1e-6);
        check("economy null for zero", Units.US.economy(0.0) == null && Units.METRIC.economy(null) == null);
        for (Units u : Units.values()) {
            check(u + " volume round trip", Math.abs(u.volumeToLiters(u.volume(42.0)) - 42.0) < 1e-9);
            check(u + " distance round trip", Math.abs(u.distanceToKm(u.distance(1234.5)) - 1234.5) < 1e-9);
            check(u + " price round trip", Math.abs(u.priceToPerLiter(u.price(6.19)) - 6.19) < 1e-9);
            check(u + " economy round trip", Math.abs(u.economyToLitersPer100Km(u.economy(7.2)) - 7.2) < 1e-9);
        }
        check("parse units", Units.parse("us") == Units.US && Units.parse("nonsense") == Units.METRIC);
    }

    static void addresses() {
        check("local private 10/8", ApiClient.isLocalHost("10.1.2.3"));
        check("local private 172.16/12", ApiClient.isLocalHost("172.20.0.1") && !ApiClient.isLocalHost("172.32.0.1"));
        check("local private 192.168/16", ApiClient.isLocalHost("192.168.1.1"));
        check("local names", ApiClient.isLocalHost("server.home") && ApiClient.isLocalHost("nas.local") && ApiClient.isLocalHost("server"));
        check("public names", !ApiClient.isLocalHost("fuel.example.com") && !ApiClient.isLocalHost("8.8.8.8"));
        check("invalid ip octet", !ApiClient.isLocalHost("10.0.0.256"));
        check("https ok", accepts("https://fuel.example.com/"));
        check("http local ok", accepts("http://server.home/") && accepts("http://10.0.0.5:8080"));
        check("http public rejected", !accepts("http://fuel.example.com/"));
        check("credentials rejected", !accepts("https://user:pw@fuel.example.com/"));
        check("query rejected", !accepts("https://fuel.example.com/?page=api"));
        check("no scheme rejected", !accepts("fuel.example.com"));
    }

    private static boolean accepts(String address) {
        try {
            ApiClient.validateAddress(address);
            return true;
        } catch (ApiClient.ApiException ex) {
            return false;
        }
    }

    static void config() throws Exception {
        Path dir = Files.createTempDirectory("fuel-log-test").resolve("cfg");
        Config c = new Config(dir);
        check("config empty", c.server().isEmpty() && c.token().isEmpty() && c.units() == Units.METRIC);
        c.put("server", "https://fuel.example.com/");
        c.put("units", "UK");
        String token = "ab".repeat(32);
        c.saveToken(token);
        Config reloaded = new Config(dir);
        check("config persisted", reloaded.server().equals("https://fuel.example.com/") && reloaded.units() == Units.UK);
        check("token persisted", reloaded.token().equals(token));
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            check("token mode 0600", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("token"))).equals("rw-------"));
            check("dir mode 0700", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir)).equals("rwx------"));
        }
        throwsError("token format enforced", () -> {
            try {
                c.saveToken("not-a-token");
            } catch (java.io.IOException ex) {
                throw new RuntimeException(ex);
            }
        });
        reloaded.deleteToken();
        check("token deleted", new Config(dir).token().isEmpty());
    }

    static void polish() {
        I18n.setLanguage("pl");
        check("polish lookup", I18n.t("Refresh").equals("Odśwież"));
        check("polish fallback", I18n.t("untranslated text").equals("untranslated text"));
        for (Map.Entry<String, String> e : I18n.polishTable().entrySet()) {
            int src = e.getKey().split("%[ds]", -1).length;
            int dst = e.getValue().split("%[ds]", -1).length;
            check("polish placeholders: " + e.getKey(), src == dst);
        }
        I18n.setLanguage("en");
        check("english", I18n.t("Refresh").equals("Refresh"));
    }

    static void api(String url, String token) throws Exception {
        ApiClient api = new ApiClient(url, token);
        ApiClient.FillForm form = api.fillForm();
        check("api fill-form has cars and stations", !form.cars.isEmpty() && !form.stations.isEmpty());
        ApiClient.Snapshot before = api.snapshot(null, null);
        check("api snapshot", before.statistics.number("fill_count") != null && before.fillups.size() == before.statistics.number("fill_count").intValue());

        String car = form.cars.get(0).id();
        double maxOdometer = 0;
        String lastDate = "2000-01-01";
        for (Row f : before.fillups) {
            if (f.text("car_id").equals(car)) {
                maxOdometer = Math.max(maxOdometer, f.number("odometer_km"));
                if (f.text("filled_at").compareTo(lastDate) > 0) lastDate = f.text("filled_at");
            }
        }
        String date = java.time.LocalDate.parse(lastDate).plusDays(1).toString();
        Map<String, String> body = new LinkedHashMap<>();
        body.put("car_id", car);
        body.put("station_id", form.stations.get(0).id());
        body.put("filled_at", date);
        body.put("volume", Fmt.api(Units.US.volumeToLiters(10)));
        body.put("price", "6.19");
        body.put("odometer", Fmt.api(maxOdometer + 500));
        body.put("tank_level", "10");
        String id = api.createFill(body);
        ApiClient.Snapshot after = api.snapshot(null, car);
        Row created = null;
        for (Row f : after.fillups) if (f.id().equals(id)) created = f;
        check("api created fill visible", created != null);
        check("api created canonical litres", created != null && Math.abs(created.number("liters") - 37.85412) < 1e-4);
        check("api vehicle filter", after.fillups.stream().allMatch(f -> f.text("car_id").equals(car)));
        ApiClient.Snapshot recent = api.snapshot(date, null);
        check("api from filter", recent.fillups.stream().allMatch(f -> f.text("filled_at").compareTo(date) >= 0));

        Map<String, String> conflict = new LinkedHashMap<>(body);
        conflict.put("filled_at", java.time.LocalDate.parse(date).plusDays(1).toString());
        conflict.put("odometer", Fmt.api(maxOdometer + 100));
        try {
            api.createFill(conflict);
            check("api odometer conflict rejected", false);
        } catch (ApiClient.ApiException ex) {
            check("api odometer conflict 422", ex.status == 422 && !ex.uncertain && ex.getMessage().toLowerCase().contains("odometer"));
        }

        api.deleteFill(id);
        check("api deleted", api.snapshot(null, null).fillups.stream().noneMatch(f -> f.id().equals(id)));
        try {
            api.deleteFill(id);
            check("api delete missing rejected", false);
        } catch (ApiClient.ApiException ex) {
            check("api delete missing 404", ex.status == 404);
        }
        try {
            new ApiClient(url, "0".repeat(64)).snapshot(null, null);
            check("api bad token rejected", false);
        } catch (ApiClient.ApiException ex) {
            check("api bad token 401", ex.status == 401);
        }
    }

    private static void shortcuts() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            FuelLogDesktop.applyNimbus();
            javax.swing.InputMap map = (javax.swing.InputMap) javax.swing.UIManager.get("PasswordField.focusInputMap");
            int meta = java.awt.event.InputEvent.META_DOWN_MASK;
            javax.swing.KeyStroke cmdV = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_V, meta);
            check("Nimbus has ctrl V paste", "paste-from-clipboard".equals(map.get(javax.swing.KeyStroke.getKeyStroke("ctrl V"))));
            check("cmd V unbound before", map.get(cmdV) == null);
            int added = TextEditing.addPlatformShortcuts(map, meta);
            check("shortcuts added", added > 0);
            check("cmd V pastes", "paste-from-clipboard".equals(map.get(cmdV)));
            check("cmd A selects all", "select-all".equals(map.get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_A, meta))));
            check("ctrl V kept", "paste-from-clipboard".equals(map.get(javax.swing.KeyStroke.getKeyStroke("ctrl V"))));
            check("idempotent", TextEditing.addPlatformShortcuts(map, meta) == 0);
            check("no-op when shortcut is ctrl", TextEditing.addPlatformShortcuts(map, java.awt.event.InputEvent.CTRL_DOWN_MASK) == 0);
        });
    }

    private static void mnemonics() {
        check("mnemonic word start", Mnemonics.pick("Add fill-up", new java.util.HashSet<>()) == 0);
        check("mnemonic next word", Mnemonics.pick("Add fill-up", new java.util.HashSet<>(java.util.Set.of('A'))) == 4);
        check("mnemonic any letter", Mnemonics.pick("Ab", new java.util.HashSet<>(java.util.Set.of('A'))) == 1);
        check("mnemonic skips non-ascii", Mnemonics.pick("Łódź", new java.util.HashSet<>()) == 2);
        check("mnemonic none left", Mnemonics.pick("AB", new java.util.HashSet<>(java.util.Set.of('A', 'B'))) == -1);
        javax.swing.JMenuBar bar = new javax.swing.JMenuBar();
        javax.swing.JMenu file = new javax.swing.JMenu("File");
        javax.swing.JMenu fill = new javax.swing.JMenu("Fill");
        file.add(new javax.swing.JMenuItem("Save"));
        file.add(new javax.swing.JMenuItem("Search"));
        bar.add(file);
        bar.add(fill);
        Mnemonics.assign(bar);
        check("menu mnemonics unique", file.getMnemonic() == 'F' && fill.getMnemonic() == 'I');
        check("menu item mnemonics unique", file.getItem(0).getMnemonic() == 'S' && file.getItem(1).getMnemonic() == 'E');
    }

    /** Every t("...") literal in the sources has a Polish translation. */
    private static void translationsComplete() throws Exception {
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("\\bt\\(\"((?:[^\"\\\\]|\\\\.)*)\"\\)");
        Map<String, String> table = I18n.polishTable();
        java.nio.file.Path src = java.nio.file.Path.of("src", "fuellog");
        int found = 0;
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(src)) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) files::iterator) {
                java.util.regex.Matcher m = p.matcher(java.nio.file.Files.readString(f));
                while (m.find()) {
                    found++;
                    String key = m.group(1).replace("\\\"", "\"");
                    if (!table.containsKey(key)) check("polish translation for: " + key + " (" + f.getFileName() + ")", false);
                }
            }
        }
        check("translation scan found strings (" + found + ")", found > 100);
    }
}
