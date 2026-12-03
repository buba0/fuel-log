package fuellog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Local settings and the API token.
 *
 * <p>Settings live in {@code settings.properties}; the token is kept in a separate {@code token}
 * file that only the current user may read (POSIX mode 0600, or an owner-only ACL on Windows).
 * Java has no portable keychain API, so file permissions are the protection here.
 */
public final class Config {
    public static final Pattern TOKEN_PATTERN = Pattern.compile("^[a-f0-9]{64}$");

    private final Path dir;
    private final Properties props = new Properties();

    public Config(Path dir) {
        this.dir = dir;
        Path file = dir.resolve("settings.properties");
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                props.load(in);
            } catch (IOException ex) {
                System.err.println("Could not read " + file + ": " + ex.getMessage());
            }
        }
    }

    /**
     * Default directory: {@code FUEL_LOG_DESKTOP_HOME} if set, otherwise {@code %APPDATA%\FuelLogDesktop}
     * on Windows, {@code ~/Library/Application Support/FuelLogDesktop} on macOS, and
     * {@code $XDG_CONFIG_HOME/fuel-log-desktop} (default {@code ~/.config}) elsewhere.
     */
    public static Path defaultDirectory() {
        String override = System.getenv("FUEL_LOG_DESKTOP_HOME");
        if (override != null && !override.isBlank()) return Paths.get(override);
        String os = System.getProperty("os.name", "").toLowerCase();
        String home = System.getProperty("user.home");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return Paths.get(appData != null ? appData : home, "FuelLogDesktop");
        }
        if (os.contains("mac")) {
            return Paths.get(home, "Library", "Application Support", "FuelLogDesktop");
        }
        String xdg = System.getenv("XDG_CONFIG_HOME");
        return Paths.get(xdg != null && !xdg.isBlank() ? xdg : home + "/.config", "fuel-log-desktop");
    }

    public Path directory() {
        return dir;
    }

    public String get(String key, String fallback) {
        return props.getProperty(key, fallback);
    }

    public void put(String key, String value) {
        if (value == null) props.remove(key); else props.setProperty(key, value);
        save();
    }

    public String server() {
        return get("server", "");
    }

    public Units units() {
        return Units.parse(get("units", "metric"));
    }

    public String language() {
        return get("language", "system");
    }

    private void save() {
        try {
            ensureDirectory();
            Path tmp = dir.resolve("settings.properties.tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                props.store(out, "Fuel Log desktop settings");
            }
            move(tmp, dir.resolve("settings.properties"));
        } catch (IOException ex) {
            System.err.println("Could not save settings: " + ex.getMessage());
        }
    }

    public String token() {
        Path file = dir.resolve("token");
        try {
            if (!Files.isRegularFile(file)) return "";
            String token = Files.readString(file, StandardCharsets.US_ASCII).trim();
            return TOKEN_PATTERN.matcher(token).matches() ? token : "";
        } catch (IOException ex) {
            return "";
        }
    }

    /** Writes the token to an owner-only file, replacing any previous token atomically. */
    public void saveToken(String token) throws IOException {
        if (!TOKEN_PATTERN.matcher(token).matches()) {
            throw new IllegalArgumentException("Invalid token format");
        }
        ensureDirectory();
        Path tmp = dir.resolve("token.tmp");
        Files.deleteIfExists(tmp);
        if (isPosix()) {
            Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } else {
            Files.createFile(tmp);
            restrictToOwner(tmp);
        }
        Files.writeString(tmp, token, StandardCharsets.US_ASCII);
        move(tmp, dir.resolve("token"));
    }

    public void deleteToken() {
        try {
            Files.deleteIfExists(dir.resolve("token"));
        } catch (IOException ex) {
            System.err.println("Could not delete token: " + ex.getMessage());
        }
    }

    private void ensureDirectory() throws IOException {
        if (Files.isDirectory(dir)) return;
        if (isPosix()) {
            Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(dir);
        }
    }

    private static boolean isPosix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }

    /** Best effort on Windows: replace the file's ACL with a single full-control entry for the owner. */
    private static void restrictToOwner(Path file) {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) return;
        try {
            UserPrincipal owner = view.getOwner();
            AclEntry entry = AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(owner)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .build();
            view.setAcl(List.of(entry));
        } catch (IOException ex) {
            System.err.println("Could not restrict token file permissions: " + ex.getMessage());
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
