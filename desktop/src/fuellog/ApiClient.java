package fuellog;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static fuellog.I18n.t;

/**
 * Talks to the Fuel Log JSON API with a personal bearer token.
 *
 * <p>Redirects are never followed so the token cannot be forwarded to another host, and requests are
 * never retried automatically (a repeated POST could create a duplicate fill-up).
 */
public final class ApiClient {
    /** Raised for any failure the user should see; the message is already localized. */
    public static final class ApiException extends Exception {
        public final int status;
        /** True when a write may have reached the server even though no response was received. */
        public final boolean uncertain;

        ApiException(String message, int status, boolean uncertain) {
            super(message);
            this.status = status;
            this.uncertain = uncertain;
        }
    }

    /** Data returned by {@code GET ?page=api&format=json}. */
    public static final class Snapshot {
        public final String user;
        public final String currency;
        public final Row statistics;
        public final List<Row> fillups;

        Snapshot(String user, String currency, Row statistics, List<Row> fillups) {
            this.user = user;
            this.currency = currency;
            this.statistics = statistics;
            this.fillups = fillups;
        }
    }

    /** Data returned by {@code GET ?page=api&resource=fill-form}. */
    public static final class FillForm {
        public final List<Row> cars;
        public final List<Row> stations;
        public final Row defaults;
        public final String currency;

        FillForm(List<Row> cars, List<Row> stations, Row defaults, String currency) {
            this.cars = cars;
            this.stations = stations;
            this.defaults = defaults;
            this.currency = currency;
        }
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final URI base;
    private final String token;
    private final HttpClient http;

    public ApiClient(String address, String token) throws ApiException {
        this.base = validateAddress(address);
        this.token = token;
        this.http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    }

    /**
     * Checks a server address. HTTPS is required except for private IPv4 addresses, {@code .local}
     * and {@code .home} names, and single-label hosts, matching the iOS companion.
     */
    public static URI validateAddress(String address) throws ApiException {
        URI uri;
        try {
            uri = new URI(address.trim());
        } catch (URISyntaxException ex) {
            throw new ApiException(t("Invalid server address."), 0, false);
        }
        String host = uri.getHost();
        if (host == null || uri.getScheme() == null || uri.getUserInfo() != null
            || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new ApiException(t("Enter a server URL without credentials or query parameters."), 0, false);
        }
        String scheme = uri.getScheme().toLowerCase();
        if (!scheme.equals("https") && !(scheme.equals("http") && isLocalHost(host))) {
            throw new ApiException(t("Use HTTPS for non-local servers."), 0, false);
        }
        return uri;
    }

    static boolean isLocalHost(String host) {
        String h = host.toLowerCase();
        if (h.equals("localhost") || h.equals("127.0.0.1") || h.endsWith(".local") || h.endsWith(".home") || !h.contains(".")) {
            return true;
        }
        String[] parts = h.split("\\.");
        if (parts.length != 4) return false;
        int[] o = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("\\d{1,3}")) return false;
            o[i] = Integer.parseInt(parts[i]);
            if (o[i] > 255) return false;
        }
        return o[0] == 10 || (o[0] == 192 && o[1] == 168) || (o[0] == 172 && o[1] >= 16 && o[1] <= 31);
    }

    /** Statistics and fill-ups, optionally limited to {@code from} (YYYY-MM-DD) and one vehicle. */
    public Snapshot snapshot(String from, String carId) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("format", "json");
        if (from != null && !from.isEmpty()) query.put("from", from);
        if (carId != null && !carId.isEmpty()) query.put("car_id", carId);
        Map<String, Object> object = send("GET", uri(false, query), null);
        Object rows = object.get("fillups");
        Object stats = object.get("statistics");
        if (!(rows instanceof List) || !(stats instanceof Map)) {
            throw new ApiException(t("The server did not return Fuel Log API data."), 200, false);
        }
        return new Snapshot(Row.of(object).text("user"), Row.of(object).text("currency"), Row.of(stats), rows((List<?>) rows));
    }

    public FillForm fillForm() throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("resource", "fill-form");
        Map<String, Object> object = send("GET", uri(false, query), null);
        Object cars = object.get("cars");
        Object stations = object.get("stations");
        if (!(cars instanceof List) || !(stations instanceof List)) {
            throw new ApiException(t("Update the server to support native fill-up entry."), 200, false);
        }
        return new FillForm(rows((List<?>) cars), rows((List<?>) stations), Row.of(object.get("defaults")), Row.of(object).text("currency"));
    }

    /** Creates a fill-up from canonical values (km, litres, price per litre) and returns its ID. */
    public String createFill(Map<String, String> body) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("resource", "fillups");
        Map<String, Object> object = send("POST", uri(false, query), Json.write(body));
        String id = Row.of(object).text("id");
        if (id.isEmpty()) throw new ApiException(t("The server did not confirm the new fill-up. Refresh history before trying again."), 201, true);
        return id;
    }

    public void deleteFill(String id) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("resource", "fillups");
        query.put("id", id);
        Map<String, Object> object = send("DELETE", uri(true, query), null);
        if (!id.equals(Row.of(object).text("deleted"))) {
            throw new ApiException(t("Could not delete the fill-up. Refresh history and try again."), 200, true);
        }
    }

    /**
     * Builds a request URI. DELETE requests target {@code index.php} explicitly, as the iOS app does,
     * so web servers that only route GET/POST for the directory index still reach the app.
     */
    private URI uri(boolean indexPhp, Map<String, String> query) throws ApiException {
        String path = base.getRawPath() == null || base.getRawPath().isEmpty() ? "/" : base.getRawPath();
        if (indexPhp && !path.endsWith(".php")) {
            path = (path.endsWith("/") ? path : path + "/") + "index.php";
        }
        StringBuilder q = new StringBuilder();
        for (Map.Entry<String, String> e : query.entrySet()) {
            if (q.length() > 0) q.append('&');
            q.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
                .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        String authority = base.getRawAuthority();
        try {
            return new URI(base.getScheme() + "://" + authority + path + "?" + q);
        } catch (URISyntaxException ex) {
            throw new ApiException(t("Invalid server address."), 0, false);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> send(String method, URI uri, String json) throws ApiException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
            .timeout(TIMEOUT)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token);
        if (json != null) {
            builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        boolean write = !method.equals("GET");
        HttpResponse<String> response;
        try {
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            String detail = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            String message = t("Could not reach the server: ") + detail;
            if (write) message += "\n" + t("The change may or may not have been saved. Refresh history before trying again.");
            throw new ApiException(message, 0, write);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(t("The request was cancelled."), 0, write);
        }
        int status = response.statusCode();
        Object parsed = null;
        try {
            parsed = Json.parse(response.body());
        } catch (IllegalArgumentException ignored) {
            // Non-JSON responses are reported by status below.
        }
        Map<String, Object> object = parsed instanceof Map ? (Map<String, Object>) parsed : null;
        if (status >= 200 && status < 300 && object != null) {
            return object;
        }
        if (status == 401) {
            throw new ApiException(t("Your API token was rejected. Update it in Connection settings."), status, false);
        }
        if (status >= 300 && status < 400) {
            throw new ApiException(t("The server tried to redirect the request. Check the server address (http vs https, trailing path)."), status, false);
        }
        String serverError = object != null ? Row.of(object).text("error") : "";
        if (!serverError.isEmpty()) {
            throw new ApiException(t(serverError), status, false);
        }
        if (status >= 200 && status < 300) {
            throw new ApiException(t("The server did not return Fuel Log API data."), status, false);
        }
        throw new ApiException(String.format(t("Server returned HTTP %d. Check the server address."), status), status, false);
    }

    private static List<Row> rows(List<?> list) {
        List<Row> out = new ArrayList<>(list.size());
        for (Object o : list) out.add(Row.of(o));
        return out;
    }
}
