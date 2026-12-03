package fuellog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import static fuellog.I18n.t;

/**
 * Finds a newer desktop release on GitHub, downloads its package for this platform, checks the
 * SHA-256 digest GitHub publishes for it, and installs it once the app has quit.
 *
 * <p>How an update is installed depends on how the app was installed, which the jpackage launcher
 * reports in the {@code jpackage.app-path} system property (see {@link Mode}). The installation runs
 * in a small script that waits for this process to exit, so no file is replaced while it is in use.
 *
 * <p>The package names must match what {@code packaging/package.sh} produces.
 */
final class Updater {
    /** The project's public releases; {@code FUEL_LOG_UPDATE_URL} overrides it (forks, tests). */
    static final String DEFAULT_RELEASES_URL = "https://api.github.com/repos/buba0/fuel-log/releases?per_page=30";
    static final String RELEASES_PAGE = "https://github.com/buba0/fuel-log/releases";
    static final String TAG_PREFIX = "desktop-v";
    static final String APP_NAME = "Fuel Log";
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private Updater() {
    }

    /** How this copy of the app can be updated. */
    enum Mode {
        /** Started with {@code java -jar}: only point to the download page. */
        JAR,
        /** Windows .msi install: run the newer .msi, which replaces the old version. */
        WINDOWS_MSI,
        /** macOS app bundle in a writable folder: replace the bundle from the .dmg. */
        MACOS,
        /** Linux app folder that is writable: replace the folder from the .tar.gz. */
        LINUX,
        /** Portable Windows zip, read-only or translocated app: download the package and show it. */
        MANUAL
    }

    record Asset(String name, URI url, long size, String sha256) {
    }

    record Release(String version, String tag, URI page, String notes, List<Asset> assets) {
        Asset asset(String name) {
            for (Asset a : assets) if (a.name().equals(name)) return a;
            return null;
        }
    }

    /** The update check was refused for now (GitHub rate limit); try again later without bothering the user. */
    static final class RateLimited extends IOException {
        private static final long serialVersionUID = 1L;

        RateLimited() {
            super(t("GitHub is limiting update checks. Try again in an hour."));
        }
    }

    static String releasesUrl() {
        String url = System.getenv("FUEL_LOG_UPDATE_URL");
        return url == null || url.isBlank() ? DEFAULT_RELEASES_URL : url.trim();
    }

    /** Compares dotted version numbers numerically: 1.10.0 is newer than 1.9.2. */
    static int compare(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? part(x[i]) : 0;
            int q = i < y.length ? part(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int part(String s) {
        int n = 0;
        for (int i = 0; i < s.length() && Character.isDigit(s.charAt(i)) && n < 100_000_000; i++) n = n * 10 + (s.charAt(i) - '0');
        return n;
    }

    /** The newest published desktop release in a GitHub releases list, if it is newer than {@code current}. */
    static Release newest(Object releasesJson, String current) {
        if (!(releasesJson instanceof List)) throw new IllegalArgumentException("Expected a list of releases");
        Release best = null;
        for (Object item : (List<?>) releasesJson) {
            Row r = Row.of(item);
            String tag = r.text("tag_name");
            if (!tag.startsWith(TAG_PREFIX) || Boolean.TRUE.equals(r.raw("draft")) || Boolean.TRUE.equals(r.raw("prerelease"))) continue;
            String version = tag.substring(TAG_PREFIX.length());
            if (!version.matches("\\d+(\\.\\d+){0,3}")) continue;
            if (best != null && compare(version, best.version()) <= 0) continue;
            List<Asset> assets = new ArrayList<>();
            if (r.raw("assets") instanceof List) {
                for (Object a : (List<?>) r.raw("assets")) {
                    Row asset = Row.of(a);
                    String digest = asset.text("digest");
                    Double size = asset.number("size");
                    try {
                        assets.add(new Asset(asset.text("name"), new URI(asset.text("browser_download_url")),
                            size == null ? -1 : size.longValue(),
                            digest.startsWith("sha256:") ? digest.substring(7).toLowerCase(Locale.ROOT) : ""));
                    } catch (java.net.URISyntaxException ex) {
                        // Skip an asset with a malformed address.
                    }
                }
            }
            URI page;
            try {
                page = new URI(r.text("html_url"));
            } catch (java.net.URISyntaxException ex) {
                page = URI.create(RELEASES_PAGE);
            }
            best = new Release(version, tag, page, r.text("body"), assets);
        }
        return best != null && compare(best.version(), current) > 0 ? best : null;
    }

    /** Decides how to update from the launcher path ({@code jpackage.app-path}), the OS and the folders involved. */
    static Mode mode(String appPath, String os, String arch, List<String> installRoots, boolean writable) {
        if (appPath == null || appPath.isBlank()) return Mode.JAR;
        String o = os.toLowerCase(Locale.ROOT);
        if (o.startsWith("windows")) {
            String p = appPath.toLowerCase(Locale.ROOT).replace('/', '\\');
            for (String root : installRoots) {
                if (root == null || root.isBlank()) continue;
                String r = root.toLowerCase(Locale.ROOT).replace('/', '\\');
                if (!r.endsWith("\\")) r += "\\";
                if (p.startsWith(r)) return Mode.WINDOWS_MSI;
            }
            return Mode.MANUAL;
        }
        if (o.contains("mac")) {
            return writable && !appPath.contains("/AppTranslocation/") && !appPath.startsWith("/Volumes/") ? Mode.MACOS : Mode.MANUAL;
        }
        return writable ? Mode.LINUX : Mode.MANUAL;
    }

    /** The folder or bundle that an update replaces: {@code <dir>} on Windows and Linux, {@code X.app} on macOS. */
    static Path appRoot(Path appPath, String os) {
        String o = os.toLowerCase(Locale.ROOT);
        if (o.startsWith("windows")) return appPath.getParent(); // <dir>\Fuel Log.exe
        if (o.contains("mac")) return appPath.getParent().getParent().getParent(); // X.app/Contents/MacOS/Fuel Log
        return appPath.getParent().getParent(); // <dir>/bin/Fuel Log
    }

    /** The package file name for this platform, as built by packaging/package.sh. */
    static String assetName(Mode mode, String os, String arch, String version) {
        String o = os.toLowerCase(Locale.ROOT);
        String a = arch.equals("aarch64") || arch.equals("arm64") ? "arm64" : "x64";
        if (o.startsWith("windows")) {
            return mode == Mode.WINDOWS_MSI ? "Fuel-Log-" + version + ".msi" : "Fuel-Log-" + version + "-windows.zip";
        }
        if (o.contains("mac")) return "Fuel-Log-" + version + "-" + a + ".dmg";
        return "Fuel-Log-" + version + "-linux-" + a + ".tar.gz";
    }

    /** The mode of the running app. */
    static Mode currentMode() {
        String appPath = System.getProperty("jpackage.app-path");
        String os = System.getProperty("os.name", "");
        boolean writable = false;
        if (appPath != null && !appPath.isBlank()) {
            Path root = appRoot(Path.of(appPath), os);
            writable = root.getParent() != null && Files.isWritable(root.getParent()) && Files.isWritable(root);
        }
        return mode(appPath, os, System.getProperty("os.arch", ""),
            List.of(nonNull(System.getenv("LOCALAPPDATA")), nonNull(System.getenv("ProgramFiles")), nonNull(System.getenv("ProgramFiles(x86)"))),
            writable);
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    /** Addresses the updater may contact: HTTPS anywhere, plain HTTP only on this computer (for tests). */
    static boolean allowed(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        return scheme.equals("https") && !host.isEmpty()
            || scheme.equals("http") && (host.equals("127.0.0.1") || host.equals("localhost") || host.equals("[::1]"));
    }

    private static HttpClient client() {
        // Release downloads redirect to GitHub's file host; NORMAL never follows HTTPS to HTTP.
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
    }

    private static HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(TIMEOUT)
            .header("User-Agent", "FuelLogDesktop/" + FuelLogDesktop.VERSION)
            .header("Accept", "application/vnd.github+json");
    }

    /** Asks GitHub for the newest desktop release; null when this version is current. */
    static Release check() throws IOException, InterruptedException {
        URI uri = URI.create(releasesUrl());
        if (!allowed(uri)) throw new IOException(t("The update address must use HTTPS."));
        HttpResponse<String> response = client().send(request(uri).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 403 || response.statusCode() == 429) throw new RateLimited();
        if (response.statusCode() != 200) throw new IOException(String.format(t("The update server returned HTTP %d."), response.statusCode()));
        try {
            return newest(Json.parse(response.body()), FuelLogDesktop.VERSION);
        } catch (IllegalArgumentException ex) {
            throw new IOException(t("The update server sent an unexpected response."), ex);
        }
    }

    /**
     * Downloads an asset into {@code dir} and checks its size and SHA-256 digest. Returns the file, or
     * null when cancelled. A package without a published digest is refused.
     */
    static Path download(Asset asset, Path dir, LongConsumer progress, BooleanSupplier cancelled) throws IOException, InterruptedException {
        if (asset.sha256().length() != 64) throw new IOException(t("The release does not publish a checksum for this package, so it cannot be verified."));
        if (!allowed(asset.url())) throw new IOException(t("The update address must use HTTPS."));
        if (!asset.name().matches("[A-Za-z0-9._-]+")) throw new IOException(t("The update server sent an unexpected response."));
        Files.createDirectories(dir);
        Path part = dir.resolve(asset.name() + ".part");
        Path file = dir.resolve(asset.name());
        Files.deleteIfExists(part);
        HttpResponse<InputStream> response = client().send(request(asset.url()).header("Accept", "application/octet-stream").GET().build(),
            HttpResponse.BodyHandlers.ofInputStream());
        URI finalUri = response.uri();
        if (!allowed(finalUri)) {
            response.body().close();
            throw new IOException(t("The update address must use HTTPS."));
        }
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException(String.format(t("The update server returned HTTP %d."), response.statusCode()));
        }
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException(ex);
        }
        long total = 0;
        boolean stopped = false;
        try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(part)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                if (cancelled.getAsBoolean()) {
                    stopped = true;
                    break;
                }
                out.write(buffer, 0, n);
                sha.update(buffer, 0, n);
                total += n;
                progress.accept(total);
            }
        }
        if (stopped) {
            Files.deleteIfExists(part);
            return null;
        }
        String actual = HexFormat.of().formatHex(sha.digest());
        if (asset.size() >= 0 && total != asset.size() || !actual.equals(asset.sha256())) {
            Files.deleteIfExists(part);
            throw new IOException(t("The downloaded file does not match the published checksum. It was deleted."));
        }
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return file;
    }

    /** Quotes a value for a POSIX shell. */
    static String sh(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Quotes a value for PowerShell. */
    static String ps(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    /** The Windows script: wait for the app to quit, run the .msi, then start the app again. */
    static String windowsScript(long pid, Path msi, Path exe, Path log, boolean relaunch) {
        return "$ErrorActionPreference = 'Stop'\r\n"
            + "try {\r\n"
            + "    Wait-Process -Id " + pid + " -Timeout 120 -ErrorAction SilentlyContinue\r\n"
            + "    $msi = " + ps(msi.toString()) + "\r\n"
            + "    $p = Start-Process -FilePath 'msiexec.exe' -Wait -PassThru -ArgumentList @('/i', ('\"' + $msi + '\"'), '/passive', '/norestart', '/l*v', ('\"' + "
            + ps(log + ".msi.txt") + " + '\"'))\r\n"
            + "    if ($p.ExitCode -ne 0 -and $p.ExitCode -ne 3010) { throw \"msiexec exit code $($p.ExitCode)\" }\r\n"
            + "    Remove-Item -LiteralPath $msi -ErrorAction SilentlyContinue\r\n"
            + "    'Updated' | Out-File -FilePath " + ps(log.toString()) + " -Append\r\n"
            + "} catch {\r\n"
            + "    $_ | Out-File -FilePath " + ps(log.toString()) + " -Append\r\n"
            + "}\r\n"
            + (relaunch ? "Start-Process -FilePath " + ps(exe.toString()) + "\r\n" : "");
    }

    /** The macOS script: wait for the app to quit, replace the bundle from the disk image, then open it. */
    static String macScript(long pid, Path dmg, Path app, Path log, boolean relaunch) {
        return "#!/bin/sh\n"
            + "exec >>" + sh(log.toString()) + " 2>&1\n"
            + "dmg=" + sh(dmg.toString()) + "\n"
            + "app=" + sh(app.toString()) + "\n"
            + "n=0; while kill -0 " + pid + " 2>/dev/null && [ $n -lt 120 ]; do sleep 1; n=$((n+1)); done\n"
            + "mnt=$(mktemp -d \"${TMPDIR:-/tmp}/fuel-log-update.XXXXXX\") || exit 1\n"
            + "ok=0\n"
            + "if hdiutil attach -nobrowse -readonly -noautoopen -mountpoint \"$mnt\" \"$dmg\"; then\n"
            + "    new=\"$mnt/" + APP_NAME + ".app\"\n"
            + "    if [ -d \"$new\" ]; then\n"
            + "        rm -rf \"$app.old\"\n"
            + "        if mv \"$app\" \"$app.old\"; then\n"
            + "            if ditto \"$new\" \"$app\"; then ok=1; else rm -rf \"$app\"; mv \"$app.old\" \"$app\"; fi\n"
            + "        fi\n"
            + "    fi\n"
            + "    hdiutil detach \"$mnt\" -quiet || hdiutil detach \"$mnt\" -force -quiet\n"
            + "fi\n"
            + "rmdir \"$mnt\" 2>/dev/null\n"
            + "if [ $ok = 1 ]; then rm -rf \"$app.old\"; rm -f \"$dmg\"; echo Updated; else echo 'Update failed'; fi\n"
            + (relaunch ? "open \"$app\"\n" : "");
    }

    /** The Linux script: wait for the app to quit, replace its folder from the archive, then start it. */
    static String linuxScript(long pid, Path archive, Path dir, Path log, boolean relaunch) {
        return "#!/bin/sh\n"
            + "exec >>" + sh(log.toString()) + " 2>&1\n"
            + "archive=" + sh(archive.toString()) + "\n"
            + "dir=" + sh(dir.toString()) + "\n"
            + "n=0; while kill -0 " + pid + " 2>/dev/null && [ $n -lt 120 ]; do sleep 1; n=$((n+1)); done\n"
            + "tmp=$(mktemp -d \"$(dirname \"$dir\")/.fuel-log-update.XXXXXX\") || exit 1\n"
            + "ok=0\n"
            + "if tar -xzf \"$archive\" -C \"$tmp\" && [ -x \"$tmp/" + APP_NAME + "/bin/" + APP_NAME + "\" ]; then\n"
            + "    rm -rf \"$dir.old\"\n"
            + "    if mv \"$dir\" \"$dir.old\"; then\n"
            + "        if mv \"$tmp/" + APP_NAME + "\" \"$dir\"; then ok=1; else mv \"$dir.old\" \"$dir\"; fi\n"
            + "    fi\n"
            + "fi\n"
            + "rm -rf \"$tmp\"\n"
            + "if [ $ok = 1 ]; then rm -rf \"$dir.old\"; rm -f \"$archive\"; echo Updated; else echo 'Update failed'; fi\n"
            + (relaunch ? "nohup \"$dir/bin/" + APP_NAME + "\" </dev/null >>" + sh(log + ".app.txt") + " 2>&1 &\n" : "");
    }

    /**
     * Starts the script that installs {@code file} once this process has exited. The caller must exit
     * the app right after this returns.
     */
    static void install(Mode mode, Path file, boolean relaunch) throws IOException {
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath == null || mode == Mode.JAR || mode == Mode.MANUAL) throw new IOException(t("This copy of the app cannot update itself."));
        String os = System.getProperty("os.name", "");
        Path launcher = Path.of(appPath);
        Path root = appRoot(launcher, os);
        Path dir = file.toAbsolutePath().getParent();
        Path log = dir.resolve("update-log.txt");
        long pid = ProcessHandle.current().pid();
        ProcessBuilder pb;
        switch (mode) {
            case WINDOWS_MSI: {
                Path script = dir.resolve("update.ps1");
                Files.writeString(script, windowsScript(pid, file.toAbsolutePath(), launcher, log, relaunch), StandardCharsets.UTF_8);
                pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-WindowStyle", "Hidden", "-File", script.toString());
                break;
            }
            case MACOS: {
                Path script = dir.resolve("update.sh");
                Files.writeString(script, macScript(pid, file.toAbsolutePath(), root, log, relaunch), StandardCharsets.UTF_8);
                pb = new ProcessBuilder("/usr/bin/nohup", "/bin/sh", script.toString());
                break;
            }
            default: {
                Path script = dir.resolve("update.sh");
                Files.writeString(script, linuxScript(pid, file.toAbsolutePath(), root, log, relaunch), StandardCharsets.UTF_8);
                pb = new ProcessBuilder("nohup", "/bin/sh", script.toString());
                break;
            }
        }
        cleanEnvironment(pb.environment(), root);
        pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(dir.resolve("update-output.txt").toFile()))
            .redirectInput(ProcessBuilder.Redirect.from(new java.io.File(os.toLowerCase(Locale.ROOT).startsWith("windows") ? "NUL" : "/dev/null")));
        pb.start();
    }

    /**
     * Removes what the jpackage launcher sets for its own start-up from the helper's environment. A
     * launcher that inherits {@code _JPACKAGE_LAUNCHER} behaves like the plain {@code java} command, so
     * the restarted app would not open.
     */
    static void cleanEnvironment(java.util.Map<String, String> env, Path root) {
        env.keySet().removeIf(k -> k.startsWith("_JPACKAGE"));
        String libs = env.get("LD_LIBRARY_PATH");
        if (libs != null) {
            List<String> keep = new ArrayList<>();
            for (String entry : libs.split(":")) if (!entry.isEmpty() && !entry.startsWith(root.toString())) keep.add(entry);
            if (keep.isEmpty()) env.remove("LD_LIBRARY_PATH"); else env.put("LD_LIBRARY_PATH", String.join(":", keep));
        }
    }

    /** Where downloaded updates are kept: a folder only this user can write to. */
    static Path downloadDirectory(Config config) {
        return config.directory().resolve("updates");
    }
}
