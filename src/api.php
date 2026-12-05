<?php
declare(strict_types=1);

function api_response(PDO $pdo): never
{
    $auth = $_SERVER['HTTP_AUTHORIZATION'] ?? '';
    $hash = preg_match('/^Bearer ([a-f0-9]{64})$/D', $auth, $match) ? hash('sha256', $match[1]) : '';
    $personal = $hash ? query($pdo, 'SELECT user_id FROM api_tokens WHERE token_hash = ?', [$hash])->fetchColumn() : false;
    $user = $hash ? query($pdo, 'SELECT p.*, a.username FROM profiles p JOIN ' . auth_users() . ' a ON a.id = p.id WHERE p.api_token_hash = ? OR p.grafana_token_hash = ?', [$hash, $hash])->fetch() : false;
    if ($personal) { $user = query($pdo, 'SELECT p.*, a.username FROM profiles p JOIN ' . auth_users() . ' a ON a.id = p.id WHERE p.id = ?', [$personal])->fetch(); }
    if (!$user) {
        http_response_code(401);
        header('Content-Type: application/json');
        header('WWW-Authenticate: Bearer');
        echo json_encode(['error' => 'A valid API token is required.']);
        exit;
    }
    $method = $_SERVER['REQUEST_METHOD'];
    $resource = input($_GET, 'resource');
    if (in_array($method, ['POST', 'PUT', 'DELETE'], true)) {
        if (!$personal && (!$user['api_token_hash'] || !hash_equals($user['api_token_hash'], $hash))) {
            api_json(['error' => 'A personal API token is required to make changes.'], 403);
        }
        api_write($pdo, $user, $method, $resource, $hash);
    }
    if ($method !== 'GET') { header('Allow: GET, POST, PUT, DELETE'); api_json(['error' => 'Method not allowed.'], 405); }
    $userId = (int) $user['id'];
    if ($resource === 'fill-form') {
        $last = query($pdo, 'SELECT car_id, station_id, price_per_liter FROM fillups WHERE user_id = ? ORDER BY filled_at DESC, odometer_km DESC, id DESC LIMIT 1', [$userId])->fetch() ?: [];
        // Earlier odometer readings per vehicle, so clients can estimate the odometer like the web form does.
        $history = [];
        foreach (query($pdo, 'SELECT car_id, filled_at, odometer_km FROM fillups WHERE user_id = ? ORDER BY filled_at, odometer_km, id', [$userId])->fetchAll() as $row) {
            $history[(string) $row['car_id']][] = ['date' => $row['filled_at'], 'km' => (float) $row['odometer_km']];
        }
        api_json([
            'cars' => query($pdo, 'SELECT id, name, tank_capacity_liters, fuel_metering FROM cars WHERE user_id = ? ORDER BY name', [$userId])->fetchAll(),
            'stations' => query($pdo, 'SELECT id, name, location FROM stations WHERE user_id = ? ORDER BY name', [$userId])->fetchAll(),
            'defaults' => ['car_id' => $user['default_car_id'] ?: ($last['car_id'] ?? null), 'station_id' => $user['default_station_id'] ?: ($last['station_id'] ?? null), 'price' => $last['price_per_liter'] ?? null],
            'currency' => $user['currency'],
            'history' => (object) $history,
        ]);
    }
    if ($resource === 'cars') {
        api_json(['cars' => api_cars($pdo, $userId)]);
    }
    if ($resource === 'stations') {
        api_json(['stations' => api_stations($pdo, $userId)]);
    }
    if ($resource === 'settings') {
        api_json(api_settings($user));
    }
    if ($resource === 'tokens') {
        api_json(api_tokens($pdo, $user, $hash));
    }
    if ($resource === 'alerts') {
        api_json(['alerts' => api_alerts($pdo, $userId)]);
    }
    if ($resource === 'maintenance') {
        api_json(['tasks' => maintenance_overview($pdo, $userId), 'soon_km' => MAINTENANCE_SOON_KM, 'soon_days' => MAINTENANCE_SOON_DAYS]);
    }
    if ($resource === 'export') {
        $from = input($_GET, 'from');
        $to = input($_GET, 'to');
        if (($from && !valid_date($from)) || ($to && !valid_date($to)) || ($from && $to && $from > $to)) {
            api_json(['error' => 'Invalid ISO date range.'], 400);
        }
        $format = input($_GET, 'format', 'csv');
        if (!in_array($format, ['csv', 'xlsx', 'txt', 'docx', 'json'], true)) {
            api_json(['error' => 'Choose csv, xlsx, txt, docx or json.'], 400);
        }
        // Column headings follow the requested language, defaulting to the account's language.
        set_language(input($_GET, 'lang', $user['language'] ?? 'en'));
        // API ranges are metric (litres, price per litre) unless range_units names the us or uk preset.
        try {
            [$stats] = filtered_telemetry($pdo, $userId, $_GET, api_range_units($_GET), $from ?: null, $to ?: null);
        } catch (FilterError $ex) {
            api_json(['error' => $ex->getMessage()], 400);
        }
        $stats['in_range'] = sort_fillup_history($stats['in_range'], input($_GET, 'sort', 'date_desc'));
        // Tells clients that this server applied the fill-up filters (older servers ignore them).
        header('X-Fuel-Log-Filters: 1');
        export_fillups($stats, $user, $format);
    }
    if ($resource !== '') { api_json(['error' => 'Unknown resource.'], 404); }
    $from = input($_GET, 'from');
    $to = input($_GET, 'to');
    if (($from && !valid_date($from)) || ($to && !valid_date($to)) || ($from && $to && $from > $to)) {
        http_response_code(400);
        header('Content-Type: application/json');
        echo json_encode(['error' => 'Invalid ISO date range.']);
        exit;
    }
    $format = input($_GET, 'format', 'json');
    if ($format === 'json') {
        try {
            [$stats, $filters] = filtered_telemetry($pdo, (int) $user['id'], $_GET, api_range_units($_GET), $from ?: null, $to ?: null);
        } catch (FilterError $ex) {
            api_json(['error' => $ex->getMessage()], 400);
        }
        foreach ($stats['in_range'] as &$row) {
            unset($row['consumption_l_100km'], $row['user_id']);
        }
        unset($row);
        header('Content-Type: application/json');
        echo json_encode(['version' => 1, 'user' => $user['username'], 'currency' => $user['currency'],
            'units' => ['distance' => 'km', 'volume' => 'L', 'economy' => 'L/100 km'],
            'statistics' => array_diff_key($stats, ['in_range' => true]), 'fillups' => $stats['in_range'],
            'filters' => fillup_filter_summary($filters)],
            JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR);
        exit;
    }
    if ($format !== 'metrics') {
        http_response_code(400);
        header('Content-Type: application/json');
        echo '{"error":"Choose json or metrics."}';
        exit;
    }
    // Metrics ignore the fill-up filters so the Grafana series stay complete.
    $rows = fill_rows($pdo, (int) $user['id'], id_value($_GET, 'car_id'));
    $stats = fuel_telemetry($rows, $from ?: null, $to ?: null);
    header('Content-Type: text/plain; version=0.0.4; charset=utf-8');
    $base = ['user' => $user['username'], 'currency' => $user['currency']];
    emit_metrics($stats, $base + ['car_id' => 'all', 'car' => 'All vehicles']);
    $byCar = [];
    foreach ($rows as $row) {
        $byCar[$row['car_id']][] = $row;
    }
    foreach ($byCar as $carId => $carRows) {
        emit_metrics(fuel_telemetry($carRows, $from ?: null, $to ?: null), $base + ['car_id' => (string) $carId, 'car' => $carRows[0]['car_name']]);
    }
    $metricFields = ['liters', 'total_paid', 'price_per_liter', 'odometer_km', 'tank_before_liters', 'tank_before_percent',
        'calculated_distance_km', 'calculated_consumption_l_100km'];
    foreach ($stats['in_range'] as $row) {
        $labels = $base + ['car_id' => (string) $row['car_id'], 'car' => $row['car_name'], 'station' => $row['station_name'],
            'date' => $row['filled_at'], 'fill_id' => (string) $row['id']];
        foreach ($metricFields as $field) {
            emit_metric('fuel_log_fill_' . $field, $labels, $row[$field]);
        }
        emit_metric('fuel_log_fill_timestamp_seconds', $labels, strtotime($row['filled_at'] . ' UTC'));
    }
    $months = [];
    foreach ($stats['in_range'] as $row) {
        $months[substr($row['filled_at'], 0, 7)] = true;
    }
    foreach (array_keys($months) as $month) {
        $monthStats = fuel_telemetry($rows, $month . '-01', date('Y-m-t', strtotime($month . '-01')));
        foreach (['total_liters', 'total_paid', 'distance_km', 'avg_consumption', 'fill_count'] as $key) {
            emit_metric('fuel_log_month_' . $key, $base + ['month' => $month], $monthStats[$key]);
        }
    }
    $stations = [];
    foreach ($stats['in_range'] as $row) {
        $stations[$row['station_id']][] = $row;
    }
    foreach ($stations as $stationRows) {
        emit_metric('fuel_log_station_total_paid', $base + ['station' => $stationRows[0]['station_name']],
            array_sum(array_column($stationRows, 'total_paid')));
        emit_metric('fuel_log_station_total_liters', $base + ['station' => $stationRows[0]['station_name']],
            array_sum(array_column($stationRows, 'liters')));
    }
    $last = end($stats['in_range']);
    emit_metric('fuel_log_last_fill_timestamp_seconds', $base, $last ? strtotime($last['filled_at'] . ' UTC') : null);
    $rowsById = array_column($rows, null, 'id');
    emit_metric('fuel_log_anomaly_count', $base, count(array_filter(fuel_anomalies($rows),
        static fn(array $notice): bool => empty($rowsById[$notice['fill_id']]['anomaly_dismissed']))));
    // Maintenance: counts by status, and per task 0 = ok, 1 = due soon, 2 = overdue (unknown tasks are omitted).
    $tasks = maintenance_overview($pdo, (int) $user['id']);
    foreach (['ok', 'soon', 'overdue', 'unknown'] as $status) {
        emit_metric('fuel_log_maintenance_tasks', $base + ['status' => $status],
            count(array_filter($tasks, static fn(array $task): bool => $task['status'] === $status)));
    }
    foreach ($tasks as $task) {
        $labels = $base + ['car_id' => (string) $task['car_id'], 'car' => $task['car_name'], 'task_id' => (string) $task['id'], 'task' => $task['name']];
        emit_metric('fuel_log_maintenance_status', $labels, ['ok' => 0, 'soon' => 1, 'overdue' => 2][$task['status']] ?? null);
        emit_metric('fuel_log_maintenance_remaining_km', $labels, $task['remaining_km']);
        emit_metric('fuel_log_maintenance_remaining_days', $labels, $task['remaining_days']);
    }
    exit;
}

const API_UNITS = ['distance' => 'km', 'volume' => 'l', 'price' => 'l', 'economy' => 'l_100km'];

/** Handles POST, PUT and DELETE requests from a personal token. Always ends the request. */
function api_write(PDO $pdo, array $user, string $method, string $resource, string $hash): never
{
    $userId = (int) $user['id'];
    $id = filter_var($_GET['id'] ?? '', FILTER_VALIDATE_INT, ['options' => ['min_range' => 1]]) ?: 0;
    $routes = [
        'fillups' => ['POST', 'PUT', 'DELETE'],
        'cars' => ['POST', 'PUT'],
        'stations' => ['POST', 'PUT'],
        'settings' => ['PUT'],
        'tokens' => ['POST', 'DELETE'],
        'alerts' => ['POST'],
        'recalculate' => ['POST'],
        'maintenance' => ['POST', 'PUT', 'DELETE'],
        'maintenance-done' => ['POST'],
        'maintenance-log' => ['DELETE'],
    ];
    if (!isset($routes[$resource])) { api_json(['error' => 'Unknown write resource.'], 404); }
    if (!in_array($method, $routes[$resource], true)) {
        header('Allow: ' . implode(', ', $routes[$resource]));
        api_json(['error' => 'Method not allowed.'], 405);
    }
    $needsId = ($method === 'PUT' && $resource !== 'settings') || ($method === 'DELETE' && $resource !== 'tokens')
        || in_array($resource, ['alerts', 'maintenance-done'], true);
    if ($needsId && !$id) {
        api_json(['error' => $resource === 'fillups' ? 'A valid fill-up ID is required.' : 'A valid ID is required.'], 400);
    }
    try {
        if ($method === 'DELETE' && $resource === 'fillups') {
            $deleted = query($pdo, 'DELETE FROM fillups WHERE id = ? AND user_id = ?', [$id, $userId]);
            if (!$deleted->rowCount()) { api_json(['error' => 'Fill-up not found.'], 404); }
            api_json(['deleted' => $id]);
        }
        if ($method === 'DELETE' && $resource === 'tokens') {
            $tokenId = input($_GET, 'id');
            if (!revoke_api_token($pdo, $userId, $tokenId)) { api_json(['error' => 'Token not found.'], 404); }
            api_json(['revoked' => $tokenId]);
        }
        if ($method === 'DELETE' && $resource === 'maintenance') {
            $deleted = query($pdo, 'DELETE FROM maintenance_tasks WHERE id = ? AND user_id = ?', [$id, $userId]);
            if (!$deleted->rowCount()) { api_json(['error' => 'Maintenance task not found.'], 404); }
            api_json(['deleted' => $id]);
        }
        if ($method === 'DELETE' && $resource === 'maintenance-log') {
            $entry = my_record($pdo, 'maintenance-entry', $userId, $id);
            if (!$entry) { api_json(['error' => 'Service record not found.'], 404); }
            delete_maintenance_entry($pdo, $userId, $entry);
            api_json(['deleted' => $id]);
        }
        if ($resource === 'recalculate') {
            query($pdo, 'UPDATE fillups SET anomaly_dismissed = 0 WHERE user_id = ?', [$userId]);
            api_json(['recalculated' => true]);
        }
        $_POST = api_body();
        switch ($resource) {
            case 'fillups':
                $record = $id ? my_record($pdo, 'fill', $userId, $id) : false;
                if ($id && !$record) { api_json(['error' => 'Fill-up not found.'], 404); }
                $saved = persist_fill($pdo, $userId, API_UNITS, $record);
                api_json(['id' => $saved], $record ? 200 : 201);
            case 'cars':
                $record = $id ? my_record($pdo, 'car', $userId, $id) : false;
                if ($id && !$record) { api_json(['error' => 'Vehicle not found.'], 404); }
                if (in_array($_POST['fuel_metering'] ?? '', ['', '0', 'false'], true)) { unset($_POST['fuel_metering']); }
                $saved = persist_car($pdo, $userId, API_UNITS, $record);
                api_json(['id' => $saved], $record ? 200 : 201);
            case 'stations':
                $record = $id ? my_record($pdo, 'station', $userId, $id) : false;
                if ($id && !$record) { api_json(['error' => 'Station not found.'], 404); }
                $saved = persist_station($pdo, $userId, $record);
                api_json(['id' => $saved], $record ? 200 : 201);
            case 'settings':
                persist_settings($pdo, $userId);
                api_json(api_settings(query($pdo, 'SELECT p.*, a.username FROM profiles p JOIN ' . auth_users() . ' a ON a.id = p.id WHERE p.id = ?', [$userId])->fetch()));
            case 'tokens':
                $token = create_api_token($pdo, $userId, input($_POST, 'name'));
                api_json(['id' => (int) $pdo->lastInsertId(), 'token' => $token], 201);
            case 'maintenance':
                $record = $id ? my_record($pdo, 'maintenance-task', $userId, $id) : false;
                if ($id && !$record) { api_json(['error' => 'Maintenance task not found.'], 404); }
                $saved = persist_maintenance_task($pdo, $userId, API_UNITS, $record);
                api_json(['id' => $saved], $record ? 200 : 201);
            case 'maintenance-done':
                $task = my_record($pdo, 'maintenance-task', $userId, $id);
                if (!$task) { api_json(['error' => 'Maintenance task not found.'], 404); }
                api_json(['id' => persist_maintenance_done($pdo, $userId, API_UNITS, $task)], 201);
            case 'alerts':
                $action = input($_POST, 'action');
                review_anomaly($pdo, $userId, $id, $action, input($_POST, 'fingerprint'));
                api_json(['id' => $id, 'action' => $action]);
        }
    } catch (FormError $exception) {
        api_json(['error' => $exception->getMessage()], 422);
    }
    api_json(['error' => 'Unknown write resource.'], 404);
}

/** Reads a JSON object body into form-style string fields (true becomes "1"; false and null are omitted). */
function api_body(): array
{
    if (strtolower(trim(explode(';', $_SERVER['CONTENT_TYPE'] ?? '')[0])) !== 'application/json') {
        api_json(['error' => 'Use application/json.'], 415);
    }
    try {
        $body = json_decode(file_get_contents('php://input'), true, 16, JSON_THROW_ON_ERROR);
    } catch (JsonException $exception) {
        api_json(['error' => 'Invalid JSON.'], 400);
    }
    if (!is_array($body) || ($body !== [] && array_is_list($body))) { api_json(['error' => 'Expected a JSON object.'], 400); }
    $fields = [];
    foreach ($body as $key => $value) {
        if ($value === true) { $fields[$key] = '1'; }
        elseif (is_string($value) || is_int($value) || is_float($value)) { $fields[$key] = (string) $value; }
    }
    return $fields;
}

function api_cars(PDO $pdo, int $userId): array
{
    return query($pdo, 'SELECT c.id, c.name, c.tank_capacity_liters, c.vehicle_type, c.fuel_type, c.make, c.model, c.model_year,
        c.engine, c.registration, c.fuel_metering, COUNT(f.id) AS fill_count
        FROM cars c LEFT JOIN fillups f ON f.car_id = c.id AND f.user_id = c.user_id
        WHERE c.user_id = ? GROUP BY c.id ORDER BY c.name', [$userId])->fetchAll();
}

function api_stations(PDO $pdo, int $userId): array
{
    return query($pdo, 'SELECT s.id, s.name, s.location, COUNT(f.id) AS fill_count
        FROM stations s LEFT JOIN fillups f ON f.station_id = s.id AND f.user_id = s.user_id
        WHERE s.user_id = ? GROUP BY s.id ORDER BY s.name', [$userId])->fetchAll();
}

function api_settings(array $user): array
{
    return [
        'currency' => $user['currency'],
        'language' => $user['language'] ?? 'en',
        'theme' => $user['theme'] ?? 'system',
        'preset' => $user['unit_preset'],
        'units' => units_for($user),
        'default_car_id' => $user['default_car_id'],
        'default_station_id' => $user['default_station_id'],
        'presets' => fuel_unit_presets(),
        'unit_options' => fuel_unit_options(),
    ];
}

function api_tokens(PDO $pdo, array $user, string $hash): array
{
    $tokens = query($pdo, 'SELECT id, name, created_at, token_hash FROM api_tokens WHERE user_id = ? ORDER BY created_at DESC, id DESC', [$user['id']])->fetchAll();
    foreach ($tokens as &$token) {
        $token['current'] = hash_equals($token['token_hash'], $hash);
        unset($token['token_hash']);
    }
    unset($token);
    $legacy = is_string($user['api_token_hash'] ?? null) && $user['api_token_hash'] !== '';
    return ['tokens' => $tokens, 'legacy' => $legacy, 'legacy_current' => $legacy && hash_equals($user['api_token_hash'], $hash)];
}

/** Active (not dismissed) fuel-economy alerts with what a client needs to show and resolve them. */
function api_alerts(PDO $pdo, int $userId): array
{
    $rows = fill_rows($pdo, $userId);
    $byId = array_column($rows, null, 'id');
    $alerts = [];
    foreach (fuel_anomalies($rows) as $id => $notice) {
        $row = $byId[$id] ?? null;
        if (!$row || !empty($row['anomaly_dismissed'])) {
            continue;
        }
        $alerts[] = $notice + [
            'car_name' => $row['car_name'],
            'station_name' => $row['station_name'],
            'fingerprint' => anomaly_fingerprint($rows, (int) $notice['car_id']),
        ];
    }
    return $alerts;
}

function emit_metrics(array $stats, array $labels): void
{
    foreach (['fill_count','total_liters','total_paid','distance_km','avg_distance_km','avg_days',
        'avg_consumption','best_consumption','worst_consumption','avg_price_per_liter','cost_per_km'] as $key) {
        emit_metric('fuel_log_' . $key, $labels, $stats[$key]);
    }
}

function emit_metric(string $name, array $labels, mixed $value): void
{
    if ($value === null) {
        return;
    }
    $parts = [];
    foreach ($labels as $key => $label) {
        $escaped = str_replace(["\\", "\n", '"'], ["\\\\", "\\n", '\\"'], (string) $label);
        $parts[] = $key . '="' . $escaped . '"';
    }
    echo $name . '{' . implode(',', $parts) . '} ' . sprintf('%.10g', (float) $value) . "\n";
}

function api_json(array $data, int $status = 200): never
{
    http_response_code($status);
    header('Content-Type: application/json');
    echo json_encode($data, JSON_THROW_ON_ERROR | JSON_UNESCAPED_UNICODE);
    exit;
}
