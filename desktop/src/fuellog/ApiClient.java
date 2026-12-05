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

    /** One earlier odometer reading of a vehicle. */
    public static final class Reading {
        public final java.time.LocalDate date;
        public final double km;

        Reading(java.time.LocalDate date, double km) {
            this.date = date;
            this.km = km;
        }
    }

    /** Data returned by {@code GET ?page=api&resource=fill-form}. */
    public static final class FillForm {
        public final List<Row> cars;
        public final List<Row> stations;
        public final Row defaults;
        public final String currency;
        /** Odometer readings by vehicle ID, oldest first (empty for older servers). */
        public final Map<String, List<Reading>> history;

        FillForm(List<Row> cars, List<Row> stations, Row defaults, String currency, Map<String, List<Reading>> history) {
            this.cars = cars;
            this.stations = stations;
            this.defaults = defaults;
            this.currency = currency;
            this.history = history;
        }
    }

    /**
     * Estimates today's odometer like the web form: the average distance per day between the first and
     * last earlier reading, extended to {@code date}. Returns null with fewer than two readings on
     * different days before {@code date}.
     */
    public static Double estimateOdometer(List<Reading> readings, java.time.LocalDate date) {
        List<Reading> earlier = new ArrayList<>();
        if (readings != null) {
            for (Reading r : readings) if (r.date.isBefore(date)) earlier.add(r);
        }
        if (earlier.size() < 2) return null;
        Reading first = earlier.get(0);
        Reading last = earlier.get(earlier.size() - 1);
        long span = java.time.temporal.ChronoUnit.DAYS.between(first.date, last.date);
        if (span <= 0) return null;
        double daily = (last.km - first.km) / span;
        return last.km + daily * java.time.temporal.ChronoUnit.DAYS.between(last.date, date);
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
        return snapshot(from, null, carId);
    }

    /** Statistics and fill-ups limited to an inclusive date range (either end may be null) and one vehicle. */
    public Snapshot snapshot(String from, String to, String carId) throws ApiException {
        return snapshot(from, to, carId, FillupFilter.NONE);
    }

    /**
     * Statistics and fill-ups for a date range, vehicle and fill-up filters. A server that does not
     * report the filters back predates them, and is reported as outdated rather than showing
     * unfiltered data as filtered.
     */
    public Snapshot snapshot(String from, String to, String carId, FillupFilter filter) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("format", "json");
        if (from != null && !from.isEmpty()) query.put("from", from);
        if (to != null && !to.isEmpty()) query.put("to", to);
        if (carId != null && !carId.isEmpty()) query.put("car_id", carId);
        query.putAll(filter.query());
        Map<String, Object> object = send("GET", uri(false, query), null);
        if (filter.active() && !(object.get("filters") instanceof Map)) throw outdated();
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
        return new FillForm(rows((List<?>) cars), rows((List<?>) stations), Row.of(object.get("defaults")), Row.of(object).text("currency"),
            history(object.get("history")));
    }

    /** Odometer history per vehicle ID, oldest first; empty for servers that do not send it. */
    @SuppressWarnings("unchecked")
    private static Map<String, List<Reading>> history(Object value) {
        Map<String, List<Reading>> out = new LinkedHashMap<>();
        if (!(value instanceof Map)) return out;
        for (Map.Entry<String, Object> e : ((Map<String, Object>) value).entrySet()) {
            if (!(e.getValue() instanceof List)) continue;
            List<Reading> readings = new ArrayList<>();
            for (Object o : (List<?>) e.getValue()) {
                Row r = Row.of(o);
                java.time.LocalDate date;
                try {
                    date = java.time.LocalDate.parse(r.text("date"));
                } catch (java.time.format.DateTimeParseException ex) {
                    continue;
                }
                Double km = r.number("km");
                if (km != null) readings.add(new Reading(date, km));
            }
            out.put(e.getKey(), readings);
        }
        return out;
    }

    /** Updates an existing fill-up with the same fields as {@link #createFill}. */
    public void updateFill(String id, Map<String, String> body) throws ApiException {
        write("PUT", "fillups", id, body);
    }

    public List<Row> cars() throws ApiException {
        return list("cars");
    }

    public List<Row> stations() throws ApiException {
        return list("stations");
    }

    /** Creates (id null) or updates a vehicle. Capacity is in litres. Returns the vehicle ID. */
    public String saveCar(String id, Map<String, Object> body) throws ApiException {
        return Row.of(write(id == null ? "POST" : "PUT", "cars", id, body)).id();
    }

    /** Creates (id null) or updates a station. Returns the station ID. */
    public String saveStation(String id, Map<String, Object> body) throws ApiException {
        return Row.of(write(id == null ? "POST" : "PUT", "stations", id, body)).id();
    }

    /** Account preferences used by the web app (units, currency, defaults, language, theme). */
    public Row settings() throws ApiException {
        Map<String, Object> object = get("settings", Map.of());
        if (!object.containsKey("preset")) throw outdated();
        return Row.of(object);
    }

    /** Saves all preferences at once; returns the stored values. */
    public Row saveSettings(Map<String, Object> body) throws ApiException {
        return Row.of(write("PUT", "settings", null, body));
    }

    /**
     * Changes only the account language ("en" or "pl"), keeping every other preference. The server
     * saves all preferences together, so this reads them first.
     */
    public void saveLanguage(String language) throws ApiException {
        Row s = settings();
        Row units = Row.of(s.raw("units"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("default_car_id", s.text("default_car_id"));
        body.put("default_station_id", s.text("default_station_id"));
        body.put("language", language);
        body.put("theme", s.text("theme"));
        body.put("currency", s.text("currency"));
        body.put("preset", s.text("preset"));
        for (String dim : new String[] {"distance", "volume", "economy", "price"}) body.put(dim, units.text(dim));
        saveSettings(body);
    }

    /** Personal tokens ({@code tokens}), plus {@code legacy}/{@code legacy_current} for an old account token. */
    public Row tokens() throws ApiException {
        Map<String, Object> object = get("tokens", Map.of());
        if (!(object.get("tokens") instanceof List)) throw outdated();
        return Row.of(object);
    }

    /** Creates a personal token and returns it; it cannot be read again later. */
    public String createToken(String name) throws ApiException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        String token = Row.of(write("POST", "tokens", null, body)).text("token");
        if (token.isEmpty()) throw new ApiException(t("The server did not return Fuel Log API data."), 201, true);
        return token;
    }

    /** Revokes a token by ID, or the old account token with {@code "legacy"}. */
    public void revokeToken(String id) throws ApiException {
        write("DELETE", "tokens", id, null);
    }

    /** Active fuel-economy alerts. */
    public List<Row> alerts() throws ApiException {
        return list("alerts");
    }

    /** {@code action} is "dismiss" or "apply"; the fingerprint comes from {@link #alerts()}. */
    public void reviewAlert(String fillId, String action, String fingerprint) throws ApiException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("action", action);
        body.put("fingerprint", fingerprint);
        write("POST", "alerts", fillId, body);
    }

    /** Shows all dismissed alerts again. */
    public void recalculateAlerts() throws ApiException {
        write("POST", "recalculate", null, null);
    }

    /**
     * Maintenance tasks, most urgent first, each with its server-computed status ("overdue", "soon",
     * "ok" or "unknown"), due distance and date, what remains, and its service history ("history").
     */
    public List<Row> maintenance() throws ApiException {
        Object value;
        try {
            value = get("maintenance", Map.of()).get("tasks");
        } catch (ApiException ex) {
            // Servers from before maintenance reminders answer 404 "Unknown resource.".
            if (ex.status == 404 && ex.getMessage().equals(t("Unknown resource."))) throw outdated();
            throw ex;
        }
        if (!(value instanceof List)) throw outdated();
        return rows((List<?>) value);
    }

    /** The service history of a task row from {@link #maintenance()}, newest first. */
    public static List<Row> history(Row task) {
        Object value = task.raw("history");
        return value instanceof List ? rows((List<?>) value) : List.of();
    }

    /** Adds a task ({@code id} null) or updates one. Distances in km. Returns the task ID. */
    public String saveMaintenanceTask(String id, Map<String, ?> body) throws ApiException {
        return Row.of(write(id == null ? "POST" : "PUT", "maintenance", id, body)).text("id");
    }

    /** Deletes a task and its history. */
    public void deleteMaintenanceTask(String id) throws ApiException {
        write("DELETE", "maintenance", id, null);
    }

    /** Records that a task was done: done_at, odometer (km), cost and notes. */
    public void markMaintenanceDone(String taskId, Map<String, ?> body) throws ApiException {
        write("POST", "maintenance-done", taskId, body);
    }

    /** Deletes one service record. The server refuses to delete a task's only record (422). */
    public void deleteMaintenanceEntry(String id) throws ApiException {
        write("DELETE", "maintenance-log", id, null);
    }

    /** A downloaded export file. */
    public static final class Download {
        public final byte[] data;
        public final String filename;

        Download(byte[] data, String filename) {
            this.data = data;
            this.filename = filename;
        }
    }

    /**
     * Downloads fill-ups as csv, xlsx, txt, docx or json, in the account's display units, using the
     * same filters as the web history page. {@code lang} chooses the column headings (en or pl).
     */
    public Download export(String format, String from, String to, String carId, String sort, String lang) throws ApiException {
        return export(format, from, to, carId, sort, lang, FillupFilter.NONE);
    }

    /** Like {@link #export(String, String, String, String, String, String)}, also applying fill-up filters. */
    public Download export(String format, String from, String to, String carId, String sort, String lang, FillupFilter filter) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("resource", "export");
        query.put("format", format);
        if (from != null && !from.isEmpty()) query.put("from", from);
        if (to != null && !to.isEmpty()) query.put("to", to);
        if (carId != null && !carId.isEmpty()) query.put("car_id", carId);
        if (sort != null) query.put("sort", sort);
        if (lang != null) query.put("lang", lang);
        query.putAll(filter.query());
        HttpRequest request = HttpRequest.newBuilder(uri(false, query)).timeout(TIMEOUT)
            .header("Authorization", "Bearer " + token).GET().build();
        HttpResponse<byte[]> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException ex) {
            throw new ApiException(t("Could not reach the server: ") + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()), 0, false);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(t("The request was cancelled."), 0, false);
        }
        String type = response.headers().firstValue("Content-Type").orElse("");
        String disposition = response.headers().firstValue("Content-Disposition").orElse("");
        if (response.statusCode() == 200 && filter.active() && response.headers().firstValue("X-Fuel-Log-Filters").isEmpty()) {
            throw outdated(); // An older server ignored the filters.
        }
        if (response.statusCode() == 200 && disposition.contains("attachment")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("filename=\"([^\"/\\\\]+)\"").matcher(disposition);
            return new Download(response.body(), m.find() ? m.group(1) : "fuel-log-fillups." + format);
        }
        if (response.statusCode() == 200 && type.startsWith("application/json")) {
            throw outdated();
        }
        String body = new String(response.body(), StandardCharsets.UTF_8);
        // Older servers ignore resource=export and reject the format instead.
        if (response.statusCode() == 400 && body.contains("Choose json or metrics.")) throw outdated();
        // Errors come back as JSON; reuse the normal error mapping.
        handle(response.statusCode(), body);
        throw new ApiException(String.format(t("Server returned HTTP %d. Check the server address."), response.statusCode()), response.statusCode(), false);
    }

    /** True when {@code ex} means the server is too old for the request. */
    public static boolean isOutdated(ApiException ex) {
        return ex.getMessage().equals(outdated().getMessage());
    }

    private static ApiException outdated() {
        return new ApiException(t("This feature needs a newer Fuel Log server. Update the server and try again."), 200, false);
    }

    private Map<String, Object> get(String resource, Map<String, String> extra) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("resource", resource);
        query.putAll(extra);
        return send("GET", uri(false, query), null);
    }

    private List<Row> list(String resource) throws ApiException {
        Object value = get(resource, Map.of()).get(resource);
        if (!(value instanceof List)) throw outdated();
        return rows((List<?>) value);
    }

    /** POST, PUT or DELETE to a resource (with an optional {@code id}); targets index.php like DELETE always has. */
    private Map<String, Object> write(String method, String resource, String id, Map<String, ?> body) throws ApiException {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", "api");
        query.put("resource", resource);
        if (id != null) query.put("id", id);
        try {
            return send(method, uri(true, query), body == null ? (method.equals("DELETE") ? null : "{}") : Json.write(body));
        } catch (ApiException ex) {
            // Old servers answer unknown resources with 404 "Unknown write resource." and PUT with 405.
            if ((ex.status == 404 && ex.getMessage().equals(t("Unknown write resource."))) || ex.status == 405) throw outdated();
            throw ex;
        }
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
        handle(status, response.body());
        throw new ApiException(String.format(t("Server returned HTTP %d. Check the server address."), status), status, false);
    }

    /** Throws the user-facing error for a failed response. */
    @SuppressWarnings("unchecked")
    private static void handle(int status, String body) throws ApiException {
        Object parsed = null;
        try {
            parsed = Json.parse(body);
        } catch (IllegalArgumentException ignored) {
            // Non-JSON responses are reported by status below.
        }
        Map<String, Object> object = parsed instanceof Map ? (Map<String, Object>) parsed : null;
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
    }

    private static List<Row> rows(List<?> list) {
        List<Row> out = new ArrayList<>(list.size());
        for (Object o : list) out.add(Row.of(o));
        return out;
    }
}
