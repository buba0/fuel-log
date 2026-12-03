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
        updater();
        fillupFilters();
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
        } else if (Files.getFileStore(dir).supportsFileAttributeView("acl")) {
            // Windows: the token file's ACL must hold a single entry, for its owner.
            java.nio.file.attribute.AclFileAttributeView acl = Files.getFileAttributeView(dir.resolve("token"), java.nio.file.attribute.AclFileAttributeView.class);
            check("token owner-only ACL", acl.getAcl().size() == 1 && acl.getAcl().get(0).principal().equals(acl.getOwner()));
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
        apiParity(url, token);
        apiFilters(url, token);
        apiMaintenance(url, token);
        apiLanguage(url, token);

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

    /** Update checks: release selection, asset names, install modes, verified downloads and the Linux swap script. */
    static void updater() throws Exception {
        check("version order", Updater.compare("1.10.0", "1.9.2") > 0 && Updater.compare("1.4", "1.4.0") == 0 && Updater.compare("1.3.2", "1.4.0") < 0);
        String json = "[{\"tag_name\":\"v9.0.0\",\"draft\":false,\"prerelease\":false,\"assets\":[]},"
            + "{\"tag_name\":\"desktop-v9.1.0\",\"draft\":true,\"prerelease\":false,\"assets\":[]},"
            + "{\"tag_name\":\"desktop-v9.2.0\",\"draft\":false,\"prerelease\":true,\"assets\":[]},"
            + "{\"tag_name\":\"desktop-v1.9.0\",\"draft\":false,\"prerelease\":false,\"html_url\":\"https://example.com/r/1.9\",\"body\":\"Old\",\"assets\":[]},"
            + "{\"tag_name\":\"desktop-v1.10.0\",\"draft\":false,\"prerelease\":false,\"html_url\":\"https://example.com/r/1.10\",\"body\":\"Notes\","
            + "\"assets\":[{\"name\":\"Fuel-Log-1.10.0.msi\",\"size\":5,\"digest\":\"sha256:ABCDEF\",\"browser_download_url\":\"https://example.com/a.msi\"}]}]";
        Updater.Release r = Updater.newest(Json.parse(json), "1.4.0");
        check("newest desktop release", r != null && r.version().equals("1.10.0") && r.notes().equals("Notes") && r.page().toString().equals("https://example.com/r/1.10"));
        check("asset parsed", r != null && r.asset("Fuel-Log-1.10.0.msi") != null && r.asset("Fuel-Log-1.10.0.msi").sha256().equals("abcdef")
            && r.asset("Fuel-Log-1.10.0.msi").size() == 5);
        check("no update when current", Updater.newest(Json.parse(json), "1.10.0") == null && Updater.newest(Json.parse("[]"), "1.0") == null);
        throwsError("releases must be a list", () -> Updater.newest(Json.parse("{}"), "1.0"));

        java.util.List<String> roots = java.util.List.of("C:\\Users\\Ann O'Neil\\AppData\\Local", "C:\\Program Files", "");
        check("mode jar", Updater.mode(null, "Linux", "amd64", roots, true) == Updater.Mode.JAR);
        check("mode msi", Updater.mode("C:\\Users\\Ann O'Neil\\AppData\\Local\\Fuel Log\\Fuel Log.exe", "Windows 11", "amd64", roots, true) == Updater.Mode.WINDOWS_MSI);
        check("mode msi machine-wide", Updater.mode("c:/program files/Fuel Log/Fuel Log.exe", "Windows 11", "amd64", roots, true) == Updater.Mode.WINDOWS_MSI);
        check("mode windows portable", Updater.mode("D:\\Tools\\Fuel Log\\Fuel Log.exe", "Windows 11", "amd64", roots, true) == Updater.Mode.MANUAL);
        check("mode no prefix match", Updater.mode("C:\\Program Files2\\Fuel Log\\Fuel Log.exe", "Windows 11", "amd64", roots, true) == Updater.Mode.MANUAL);
        check("mode mac", Updater.mode("/Applications/Fuel Log.app/Contents/MacOS/Fuel Log", "Mac OS X", "aarch64", roots, true) == Updater.Mode.MACOS);
        check("mode mac translocated", Updater.mode("/private/var/folders/x/AppTranslocation/1/d/Fuel Log.app/Contents/MacOS/Fuel Log", "Mac OS X", "aarch64", roots, true) == Updater.Mode.MANUAL);
        check("mode mac from disk image", Updater.mode("/Volumes/Fuel Log/Fuel Log.app/Contents/MacOS/Fuel Log", "Mac OS X", "x86_64", roots, true) == Updater.Mode.MANUAL);
        check("mode linux", Updater.mode("/opt/Fuel Log/bin/Fuel Log", "Linux", "amd64", roots, true) == Updater.Mode.LINUX
            && Updater.mode("/opt/Fuel Log/bin/Fuel Log", "Linux", "amd64", roots, false) == Updater.Mode.MANUAL);
        check("app root", Updater.appRoot(java.nio.file.Path.of("/Applications/Fuel Log.app/Contents/MacOS/Fuel Log"), "Mac OS X").endsWith("Fuel Log.app")
            && Updater.appRoot(java.nio.file.Path.of("/opt/Fuel Log/bin/Fuel Log"), "Linux").endsWith("Fuel Log"));
        check("asset names", Updater.assetName(Updater.Mode.WINDOWS_MSI, "Windows 11", "amd64", "1.4.0").equals("Fuel-Log-1.4.0.msi")
            && Updater.assetName(Updater.Mode.MANUAL, "Windows 11", "amd64", "1.4.0").equals("Fuel-Log-1.4.0-windows.zip")
            && Updater.assetName(Updater.Mode.MACOS, "Mac OS X", "aarch64", "1.4.0").equals("Fuel-Log-1.4.0-arm64.dmg")
            && Updater.assetName(Updater.Mode.MACOS, "Mac OS X", "x86_64", "1.4.0").equals("Fuel-Log-1.4.0-x64.dmg")
            && Updater.assetName(Updater.Mode.LINUX, "Linux", "amd64", "1.4.0").equals("Fuel-Log-1.4.0-linux-x64.tar.gz"));
        check("update addresses", Updater.allowed(java.net.URI.create("https://api.github.com/x")) && Updater.allowed(java.net.URI.create("http://127.0.0.1:9/x"))
            && !Updater.allowed(java.net.URI.create("http://example.com/x")) && !Updater.allowed(java.net.URI.create("ftp://example.com/x")));
        check("shell quoting", Updater.sh("it's here").equals("'it'\\''s here'") && Updater.ps("Ann O'Neil").equals("'Ann O''Neil'"));
        String win = Updater.windowsScript(42, java.nio.file.Path.of("C:\\Users\\Ann O'Neil\\u\\Fuel-Log-1.4.0.msi"),
            java.nio.file.Path.of("C:\\Users\\Ann O'Neil\\AppData\\Local\\Fuel Log\\Fuel Log.exe"), java.nio.file.Path.of("C:\\u\\log.txt"), true);
        check("windows script", win.contains("Wait-Process -Id 42") && win.contains("'C:\\Users\\Ann O''Neil\\u\\Fuel-Log-1.4.0.msi'")
            && win.contains("Start-Process -FilePath 'C:\\Users\\Ann O''Neil\\AppData\\Local\\Fuel Log\\Fuel Log.exe'"));
        check("windows script without restart", !Updater.windowsScript(1, java.nio.file.Path.of("a.msi"), java.nio.file.Path.of("b.exe"), java.nio.file.Path.of("l"), false).contains("b.exe"));

        java.nio.file.Path appRoot = java.nio.file.Path.of("/opt/Fuel Log"); // rendered with \\ on Windows
        String appLibs = appRoot.resolve("lib").resolve("app").toString();
        java.util.Map<String, String> env = new java.util.HashMap<>(java.util.Map.of("_JPACKAGE_LAUNCHER", "0",
            "LD_LIBRARY_PATH", ":" + appLibs + ":/usr/lib/extra", "HOME", "/home/a"));
        Updater.cleanEnvironment(env, appRoot);
        check("launcher environment cleaned", !env.containsKey("_JPACKAGE_LAUNCHER") && "/usr/lib/extra".equals(env.get("LD_LIBRARY_PATH")) && env.get("HOME").equals("/home/a"));
        java.util.Map<String, String> env2 = new java.util.HashMap<>(java.util.Map.of("LD_LIBRARY_PATH", ":" + appLibs));
        Updater.cleanEnvironment(env2, appRoot);
        check("launcher library path removed", !env2.containsKey("LD_LIBRARY_PATH"));

        // Verified download from a local server.
        byte[] data = "package bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String sha = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pkg", ex -> {
            ex.sendResponseHeaders(200, data.length);
            ex.getResponseBody().write(data);
            ex.close();
        });
        server.createContext("/moved", ex -> {
            ex.getResponseHeaders().add("Location", "/pkg");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("fuel-log-update");
            long[] seen = {0};
            java.nio.file.Path got = Updater.download(new Updater.Asset("Fuel-Log-9.msi", java.net.URI.create(base + "/moved"), data.length, sha), dir, n -> seen[0] = n, () -> false);
            check("download verified", got != null && java.util.Arrays.equals(java.nio.file.Files.readAllBytes(got), data) && seen[0] == data.length
                && !java.nio.file.Files.exists(dir.resolve("Fuel-Log-9.msi.part")));
            check("download cancelled", Updater.download(new Updater.Asset("c.msi", java.net.URI.create(base + "/pkg"), data.length, sha), dir, n -> { }, () -> true) == null
                && !java.nio.file.Files.exists(dir.resolve("c.msi")) && !java.nio.file.Files.exists(dir.resolve("c.msi.part")));
            boolean rejected;
            try {
                Updater.download(new Updater.Asset("bad.msi", java.net.URI.create(base + "/pkg"), data.length, "0".repeat(64)), dir, n -> { }, () -> false);
                rejected = false;
            } catch (java.io.IOException ex) {
                rejected = !java.nio.file.Files.exists(dir.resolve("bad.msi")) && !java.nio.file.Files.exists(dir.resolve("bad.msi.part"));
            }
            check("checksum mismatch rejected", rejected);
            try {
                Updater.download(new Updater.Asset("nodigest.msi", java.net.URI.create(base + "/pkg"), data.length, ""), dir, n -> { }, () -> false);
                rejected = false;
            } catch (java.io.IOException ex) {
                rejected = !java.nio.file.Files.exists(dir.resolve("nodigest.msi"));
            }
            check("missing checksum rejected", rejected);
        } finally {
            server.stop(0);
        }

        // The Linux swap script, run for real where there is a POSIX shell and tar.
        if (!System.getProperty("os.name", "").startsWith("Windows")) {
            java.nio.file.Path base = java.nio.file.Files.createTempDirectory("fuel log's update");
            java.nio.file.Path app = base.resolve("apps").resolve("Fuel Log");
            java.nio.file.Files.createDirectories(app.resolve("bin"));
            java.nio.file.Files.writeString(app.resolve("bin").resolve("Fuel Log"), "old");
            java.nio.file.Path src = base.resolve("src").resolve("Fuel Log").resolve("bin");
            java.nio.file.Files.createDirectories(src);
            java.nio.file.Files.writeString(src.resolve("Fuel Log"), "#!/bin/sh\necho new\n");
            check("test launcher executable", src.resolve("Fuel Log").toFile().setExecutable(true));
            java.nio.file.Path archive = base.resolve("Fuel-Log-9.tar.gz");
            Process tar = new ProcessBuilder("tar", "-czf", archive.toString(), "-C", base.resolve("src").toString(), "Fuel Log").inheritIO().start();
            check("test archive built", tar.waitFor() == 0);
            Process done = new ProcessBuilder("true").start();
            done.waitFor();
            java.nio.file.Path script = base.resolve("update.sh");
            java.nio.file.Files.writeString(script, Updater.linuxScript(done.pid(), archive, app, base.resolve("log.txt"), false));
            Process run = new ProcessBuilder("/bin/sh", script.toString()).start();
            check("swap script ran", run.waitFor() == 0);
            check("app folder replaced", java.nio.file.Files.readString(app.resolve("bin").resolve("Fuel Log")).contains("echo new")
                && !java.nio.file.Files.exists(app.resolveSibling("Fuel Log.old")) && !java.nio.file.Files.exists(archive));
            check("swap script logged", java.nio.file.Files.readString(base.resolve("log.txt")).contains("Updated"));
        }
    }

    /** Fill-up filters: the query sent to the server, validation and unit changes. */
    static void fillupFilters() {
        check("no filter", !FillupFilter.NONE.active() && FillupFilter.NONE.query().isEmpty());
        FillupFilter f = new FillupFilter("7", "Shell", "diesel", "paid", new Double[] {20.0, 40.5, null, null, null, 300.0}, Units.US);
        check("filter count", f.count() == 5);
        Map<String, String> q = f.query();
        check("filter query", "7".equals(q.get("station_id")) && "diesel".equals(q.get("fuel_type")) && "paid".equals(q.get("flag"))
            && "20".equals(q.get("min_volume")) && "40.5".equals(q.get("max_volume")) && "300".equals(q.get("max_total"))
            && "us".equals(q.get("range_units")) && !q.containsKey("min_price"));
        check("no range units without ranges", !new FillupFilter("7", "S", "", "", new Double[6], Units.UK).query().containsKey("range_units"));
        FillupFilter metric = f.in(Units.METRIC);
        check("ranges follow display units", Math.abs(metric.min(0) - Units.US.volumeToLiters(20)) < 1e-9 && metric.max(2) == 300.0 && metric.units == Units.METRIC);
        check("same units unchanged", f.in(Units.US) == f);
        boolean rejected;
        try {
            new FillupFilter("", "", "", "", new Double[] {5.0, 4.0, null, null, null, null}, Units.METRIC);
            rejected = false;
        } catch (IllegalArgumentException ex) {
            rejected = true;
        }
        check("min above max rejected", rejected);
        try {
            new FillupFilter("", "", "", "", new Double[] {null, null, -1.0, null, null, null}, Units.METRIC);
            rejected = false;
        } catch (IllegalArgumentException ex) {
            rejected = true;
        }
        check("negative bound rejected", rejected);
        check("filter description", f.describe("PLN").startsWith("Shell · ") && f.describe("PLN").contains("PLN"));
    }

    /** The server applies fill-up filters to statistics, lists and exports, and rejects bad ones. */
    static void apiFilters(String url, String token) throws Exception {
        ApiClient api = new ApiClient(url, token);
        ApiClient.Snapshot all = api.snapshot(null, null, null);
        String station = all.fillups.get(0).text("station_id");
        FillupFilter byStation = new FillupFilter(station, all.fillups.get(0).text("station_name"), "", "", new Double[6], Units.METRIC);
        ApiClient.Snapshot one = api.snapshot(null, null, null, byStation);
        boolean onlyThat = !one.fillups.isEmpty();
        long expected = 0;
        for (Row r : all.fillups) if (r.text("station_id").equals(station)) expected++;
        for (Row r : one.fillups) onlyThat &= r.text("station_id").equals(station);
        check("api station filter", onlyThat && one.fillups.size() == expected);
        check("api filtered statistics", one.statistics.number("fill_count").intValue() == expected
            && (expected == all.fillups.size() || one.statistics.number("total_paid") < all.statistics.number("total_paid")));
        // A filter keeps each fill-up's distance: compare with the unfiltered list.
        boolean distances = true;
        for (Row r : one.fillups) {
            for (Row a : all.fillups) {
                if (a.id().equals(r.id())) distances &= java.util.Objects.equals(a.number("calculated_distance_km"), r.number("calculated_distance_km"));
            }
        }
        check("api filter keeps distances", distances);
        double minLiters = Double.MAX_VALUE;
        for (Row r : all.fillups) minLiters = Math.min(minLiters, r.number("liters"));
        double bound = Units.US.volume(minLiters);
        FillupFilter small = new FillupFilter("", "", "", "", new Double[] {null, Math.round(bound * 100) / 100.0, null, null, null, null}, Units.US);
        ApiClient.Snapshot smallest = api.snapshot(null, null, null, small);
        check("api range in US gallons", !smallest.fillups.isEmpty() && smallest.fillups.size() < all.fillups.size());
        ApiClient.Download csv = api.export("csv", null, null, null, "date_desc", "en", byStation);
        long lines = new String(csv.data, java.nio.charset.StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).count();
        check("api filtered export", lines == expected + 1);
        check("api gifted filter", api.snapshot(null, null, null, new FillupFilter("", "", "", "gifted", new Double[6], Units.METRIC)).fillups.stream()
            .allMatch(r -> r.number("price_per_liter") == 0));
        apiError("api invalid station filter", 400, () -> api.snapshot(null, null, null, new FillupFilter("x", "", "", "", new Double[6], Units.METRIC)));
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

    /** End-to-end checks of the vehicles, stations, settings, tokens, alerts and export resources. */
    /** View → Language saves only the language; every other preference must survive. */
    static void apiLanguage(String url, String token) throws Exception {
        ApiClient api = new ApiClient(url, token);
        Row before = api.settings();
        List<Row> cars = api.cars();
        Map<String, Object> custom = new LinkedHashMap<>();
        custom.put("default_car_id", cars.isEmpty() ? "" : cars.get(0).id());
        custom.put("default_station_id", before.text("default_station_id"));
        custom.put("language", "en");
        custom.put("theme", "dark");
        custom.put("currency", "EUR");
        custom.put("preset", "custom");
        custom.put("distance", "mi");
        custom.put("volume", "l");
        custom.put("economy", "km_l");
        custom.put("price", "us_gal");
        api.saveSettings(custom);
        api.saveLanguage("pl");
        Row after = api.settings();
        Row units = Row.of(after.raw("units"));
        check("api language saved", after.text("language").equals("pl"));
        check("api language keeps other preferences", after.text("theme").equals("dark") && after.text("currency").equals("EUR")
            && after.text("preset").equals("custom") && units.text("distance").equals("mi") && units.text("economy").equals("km_l")
            && units.text("price").equals("us_gal") && after.text("default_car_id").equals(custom.get("default_car_id")));
        // Restore the account as it was.
        Row old = Row.of(before.raw("units"));
        Map<String, Object> restore = new LinkedHashMap<>();
        restore.put("default_car_id", before.text("default_car_id"));
        restore.put("default_station_id", before.text("default_station_id"));
        restore.put("language", before.text("language"));
        restore.put("theme", before.text("theme"));
        restore.put("currency", before.text("currency"));
        restore.put("preset", before.text("preset"));
        for (String dim : new String[] {"distance", "volume", "economy", "price"}) restore.put(dim, old.text(dim));
        api.saveSettings(restore);
        check("api language restored", api.settings().text("language").equals(before.text("language")));
    }

    static void apiMaintenance(String url, String token) throws Exception {
        ApiClient api = new ApiClient(url, token);
        List<Row> cars = api.cars();
        if (cars.isEmpty()) {
            check("api maintenance needs a vehicle", false);
            return;
        }
        String carId = cars.get(0).id();
        java.time.LocalDate today = java.time.LocalDate.now();
        Map<String, Object> task = new LinkedHashMap<>();
        task.put("car_id", carId);
        task.put("name", "Test oil change");
        task.put("interval_distance", "15000");
        task.put("interval_months", 12);
        task.put("last_done_at", today.minusMonths(2).toString());
        task.put("odometer", "1000");
        String id = api.saveMaintenanceTask(null, task);
        Row t = find(api.maintenance(), id);
        check("api maintenance create", t != null && t.text("name").equals("Test oil change") && t.number("interval_km") == 15000
            && t.number("interval_months") == 12 && t.number("last_done_km") == 1000 && t.number("due_km") == 16000
            && t.text("due_date").equals(today.minusMonths(2).plusMonths(12).toString()) && ApiClient.history(t).size() == 1);
        check("api maintenance status", t != null && java.util.Set.of("ok", "soon", "overdue").contains(t.text("status")));

        Map<String, Object> done = new LinkedHashMap<>();
        done.put("done_at", today.toString());
        apiError("api maintenance done needs odometer", 422, () -> api.markMaintenanceDone(id, done));
        done.put("odometer", "999999");
        done.put("cost", "120.5");
        done.put("notes", "5W-30");
        api.markMaintenanceDone(id, done);
        t = find(api.maintenance(), id);
        List<Row> history = t == null ? List.of() : ApiClient.history(t);
        check("api maintenance done", history.size() == 2 && history.get(0).text("done_at").equals(today.toString())
            && history.get(0).number("cost") == 120.5 && t.number("last_done_km") == 999999 && t.text("status").equals("ok")
            && t.number("remaining_days") > 300);
        Map<String, Object> future = new LinkedHashMap<>(done);
        future.put("done_at", today.plusDays(2).toString());
        apiError("api maintenance rejects future date", 422, () -> api.markMaintenanceDone(id, future));

        api.deleteMaintenanceEntry(history.get(0).id());
        t = find(api.maintenance(), id);
        check("api maintenance delete record restores baseline", t != null && ApiClient.history(t).size() == 1 && t.number("last_done_km") == 1000);
        String only = ApiClient.history(t).get(0).id();
        apiError("api maintenance keeps the last record", 422, () -> api.deleteMaintenanceEntry(only));

        Map<String, Object> edit = new LinkedHashMap<>();
        edit.put("car_id", carId);
        edit.put("name", "Test inspection");
        edit.put("interval_months", 1);
        api.saveMaintenanceTask(id, edit);
        t = find(api.maintenance(), id);
        check("api maintenance update", t != null && t.text("name").equals("Test inspection") && t.number("interval_km") == null
            && t.text("status").equals("overdue") && t.number("remaining_days") < 0);
        edit.remove("interval_months");
        apiError("api maintenance needs an interval", 422, () -> api.saveMaintenanceTask(id, edit));

        api.deleteMaintenanceTask(id);
        check("api maintenance delete task", find(api.maintenance(), id) == null);
        apiError("api maintenance delete missing", 404, () -> api.deleteMaintenanceTask(id));
        apiError("api maintenance done missing", 404, () -> api.markMaintenanceDone(id, done));
    }

    private interface ApiCall {
        void run() throws ApiClient.ApiException;
    }

    private static void apiError(String name, int status, ApiCall call) {
        try {
            call.run();
            check(name + " (expected HTTP " + status + ")", false);
        } catch (ApiClient.ApiException ex) {
            check(name + " (got " + ex.status + ": " + ex.getMessage() + ")", ex.status == status);
        }
    }

    static void apiParity(String url, String token) throws Exception {
        ApiClient api = new ApiClient(url, token);
        String suffix = Long.toString(System.nanoTime() % 100000);
        Map<String, Object> car = new LinkedHashMap<>();
        car.put("name", "Test car " + suffix);
        car.put("capacity", "55.5");
        car.put("vehicle_type", "van");
        car.put("fuel_type", "diesel");
        car.put("make", "Make");
        car.put("model", "Model");
        car.put("model_year", "2019");
        car.put("engine", "2.0");
        car.put("registration", "AB 123");
        car.put("fuel_metering", true);
        String carId = api.saveCar(null, car);
        Row saved = find(api.cars(), carId);
        check("api create car", saved != null && saved.text("name").equals("Test car " + suffix) && saved.number("tank_capacity_liters") == 55.5
            && saved.text("vehicle_type").equals("van") && saved.text("fuel_metering").equals("1") && saved.text("model_year").equals("2019"));
        car.put("name", "Test car " + suffix + " edited");
        car.put("fuel_metering", false);
        check("api update car keeps id", api.saveCar(carId, car).equals(carId));
        saved = find(api.cars(), carId);
        check("api update car", saved != null && saved.text("name").endsWith("edited") && saved.text("fuel_metering").equals("0"));
        car.put("name", "");
        try {
            api.saveCar(carId, car);
            check("api car validation", false);
        } catch (ApiClient.ApiException ex) {
            check("api car validation 422", ex.status == 422);
        }
        try {
            api.saveCar("99999999", Map.of("name", "x", "capacity", "1"));
            check("api missing car", false);
        } catch (ApiClient.ApiException ex) {
            check("api missing car 404", ex.status == 404);
        }

        Map<String, Object> station = new LinkedHashMap<>();
        station.put("name", "Test station " + suffix);
        station.put("location", "Somewhere");
        String stationId = api.saveStation(null, station);
        station.put("location", "Elsewhere");
        api.saveStation(stationId, station);
        Row st = find(api.stations(), stationId);
        check("api station create/update", st != null && st.text("location").equals("Elsewhere") && st.number("fill_count") == 0);

        // Create, edit and estimate with a fill-up on the new vehicle.
        Map<String, String> fill = new LinkedHashMap<>();
        fill.put("car_id", carId);
        fill.put("station_id", stationId);
        fill.put("filled_at", "2020-01-01");
        fill.put("volume", "40");
        fill.put("price", "5");
        fill.put("odometer", "1000");
        fill.put("tank_level", "10");
        String fillId = api.createFill(fill);
        fill.put("volume", "41.5");
        fill.put("estimated_odometer", "1");
        api.updateFill(fillId, fill);
        Row edited = find(api.snapshot(null, null, carId).fillups, fillId);
        check("api update fill", edited != null && edited.number("liters") == 41.5 && edited.number("total_paid") == 207.5
            && edited.text("estimated_odometer").equals("1"));
        fill.put("filled_at", "2020-01-11");
        fill.put("odometer", "1500");
        fill.remove("estimated_odometer");
        String second = api.createFill(fill);
        ApiClient.FillForm form = api.fillForm();
        Double estimate = ApiClient.estimateOdometer(form.history.get(carId), java.time.LocalDate.parse("2020-01-21"));
        check("api history and odometer estimate", estimate != null && Math.abs(estimate - 2000) < 1e-6);
        try {
            api.updateFill("99999999", fill);
            check("api update missing fill", false);
        } catch (ApiClient.ApiException ex) {
            check("api update missing fill 404", ex.status == 404);
        }

        // Settings round trip (restored afterwards).
        Row before = api.settings();
        Map<String, Object> prefs = new LinkedHashMap<>();
        prefs.put("currency", "eur");
        prefs.put("language", before.text("language"));
        prefs.put("theme", "dark");
        prefs.put("preset", "custom");
        prefs.put("distance", "km");
        prefs.put("volume", "l");
        prefs.put("economy", "km_l");
        prefs.put("price", "l");
        prefs.put("default_car_id", carId);
        prefs.put("default_station_id", "");
        Row after = api.saveSettings(prefs);
        check("api save settings", after.text("currency").equals("EUR") && after.text("theme").equals("dark")
            && Row.of(after.raw("units")).text("economy").equals("km_l") && after.text("default_car_id").equals(carId));
        prefs.put("preset", "bogus");
        try {
            api.saveSettings(prefs);
            check("api settings validation", false);
        } catch (ApiClient.ApiException ex) {
            check("api settings validation 422", ex.status == 422);
        }
        Map<String, Object> restore = new LinkedHashMap<>();
        restore.put("currency", before.text("currency"));
        restore.put("language", before.text("language"));
        restore.put("theme", before.text("theme"));
        restore.put("preset", before.text("preset"));
        for (String dim : new String[] {"distance", "volume", "economy", "price"}) restore.put(dim, Row.of(before.raw("units")).text(dim));
        restore.put("default_car_id", before.text("default_car_id"));
        restore.put("default_station_id", before.text("default_station_id"));
        check("api restore settings", api.saveSettings(restore).text("currency").equals(before.text("currency")));

        // Tokens: create, list, use, revoke.
        String newToken = api.createToken("test " + suffix);
        check("api create token", newToken.matches("[0-9a-f]{64}"));
        Row tokens = api.tokens();
        String newId = null;
        boolean currentMarked = false;
        for (Object o : (List<?>) tokens.raw("tokens")) {
            Row t = Row.of(o);
            if (t.text("name").equals("test " + suffix)) newId = t.id();
            if (t.text("current").equals("true")) currentMarked = true;
        }
        check("api list tokens", newId != null && (currentMarked || tokens.text("legacy_current").equals("true")));
        check("api new token works", new ApiClient(url, newToken).cars().size() == api.cars().size());
        api.revokeToken(newId);
        try {
            new ApiClient(url, newToken).cars();
            check("api revoked token rejected", false);
        } catch (ApiClient.ApiException ex) {
            check("api revoked token rejected 401", ex.status == 401);
        }
        try {
            api.revokeToken(newId);
            check("api revoke twice", false);
        } catch (ApiClient.ApiException ex) {
            check("api revoke twice 404", ex.status == 404);
        }

        // Alerts and recalculation (data dependent: only check the shapes).
        List<Row> alerts = api.alerts();
        check("api alerts list", alerts != null);
        for (Row a : alerts) check("api alert has fingerprint", a.text("fingerprint").matches("[0-9a-f]{64}"));
        api.recalculateAlerts();
        if (!alerts.isEmpty()) {
            try {
                api.reviewAlert(alerts.get(0).text("fill_id"), "dismiss", "0".repeat(64));
                check("api stale fingerprint", false);
            } catch (ApiClient.ApiException ex) {
                check("api stale fingerprint 422", ex.status == 422);
            }
        }

        // Export.
        ApiClient.Download csv = api.export("csv", "2020-01-01", "2020-12-31", carId, "date_asc", "en");
        String text = new String(csv.data, java.nio.charset.StandardCharsets.UTF_8);
        check("api export csv", csv.filename.endsWith(".csv") && text.contains("Date,Vehicle") && text.indexOf("2020-01-01") < text.indexOf("2020-01-11"));
        ApiClient.Download xlsx = api.export("xlsx", null, null, carId, null, "pl");
        check("api export xlsx", xlsx.data.length > 4 && xlsx.data[0] == 'P' && xlsx.data[1] == 'K');
        try {
            api.export("pdf", null, null, null, null, null);
            check("api export bad format", false);
        } catch (ApiClient.ApiException ex) {
            check("api export bad format 400", ex.status == 400);
        }

        // Clean up the fill-ups (vehicles and stations cannot be deleted, as in the web app).
        api.deleteFill(second);
        api.deleteFill(fillId);
        check("api parity cleanup", find(api.snapshot(null, null, carId).fillups, fillId) == null);
    }

    private static Row find(List<Row> rows, String id) {
        for (Row r : rows) if (r.id().equals(id)) return r;
        return null;
    }
}
