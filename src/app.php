<?php

declare(strict_types=1);

require_once __DIR__ . '/domain.php';
require_once __DIR__ . '/i18n.php';
require_once __DIR__ . '/anomalies.php';
require_once __DIR__ . '/maintenance.php';
require_once __DIR__ . '/filters.php';

final class FormError extends RuntimeException {}

function db(array $config): PDO
{
    return new PDO($config['dsn'], $config['username'], $config['password'], [
        PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
        PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
        PDO::ATTR_EMULATE_PREPARES => false,
    ]);
}

/**
 * Accounts (id, username, password_hash) live in a schema shared with other apps, not in
 * Fuel Log's own schema. Fuel Log keeps only a per-account profile (`profiles.id` = shared id).
 * The schema name comes from the optional `auth_database` config key.
 */
function auth_users(?array $config = null): string
{
    static $table = null;
    if ($config !== null) {
        $schema = (string) ($config['auth_database'] ?? 'auth');
        if (!preg_match('/^[A-Za-z0-9_]{1,64}$/D', $schema)) {
            throw new RuntimeException('auth_database must be a plain schema name.');
        }
        $table = "`$schema`.users";
    }
    return $table ?? throw new LogicException('Accounts schema is not configured.');
}

function query(PDO $pdo, string $sql, array $args = []): PDOStatement
{
    $statement = $pdo->prepare($sql);
    $statement->execute($args);
    return $statement;
}

function e(string|int|float|null $value): string
{
    return htmlspecialchars((string) $value, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

function url(string $page, array $args = []): string
{
    return '?' . http_build_query(['page' => $page] + $args);
}

function go(string $page, array $args = [], ?string $notice = null): never
{
    if ($notice !== null) {
        $_SESSION['notice'] = $notice;
    }
    header('Location: ' . url($page, $args), true, 303);
    exit;
}

function input(array $source, string $key, string $default = ''): string
{
    return is_string($source[$key] ?? null) ? $source[$key] : $default;
}

function id_value(array $source, string $key): int
{
    return filter_var(input($source, $key), FILTER_VALIDATE_INT, ['options' => ['min_range' => 1]]) ?: 0;
}

function csrf(): string
{
    return '<input type="hidden" name="csrf" value="' . e($_SESSION['csrf']) . '">';
}

function required_text(string $field, string $label, int $maximum, bool $optional = false): string
{
    $value = trim(input($_POST, $field));
    $length = preg_match_all('/./us', $value);
    if ($length === false || $length > $maximum || (!$optional && $value === '')) {
        throw new FormError(t($optional ? '{field} can have up to {max} characters.'
            : 'Enter {field} using up to {max} characters.', ['field' => t($label), 'max' => $maximum]));
    }
    return $value;
}

function number_input(string $field, string $label, float $min, float $max, ?float $default = null): float
{
    $raw = str_replace(',', '.', trim(input($_POST, $field)));
    if ($raw === '' && $default !== null) {
        return $default;
    }
    if (!is_numeric($raw) || !is_finite((float) $raw) || (float) $raw < $min || (float) $raw > $max) {
        throw new FormError(t('Check the value entered for {field}.', ['field' => t($label)]));
    }
    return (float) $raw;
}

function valid_date(string $date): bool
{
    if (!preg_match('/^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}$/D', $date)) {
        return false;
    }
    [$year, $month, $day] = array_map('intval', explode('-', $date));
    return checkdate($month, $day, $year);
}

function units_for(array $user): array
{
    return [
        'distance' => $user['unit_distance'],
        'volume' => $user['unit_volume'],
        'economy' => $user['unit_economy'],
        'price' => $user['unit_price'],
    ];
}

function unit_symbol(string $code): string
{
    return match ($code) {
        'km' => 'km',
        'mi' => 'mi',
        'l' => 'L',
        'us_gal' => 'US gal',
        'uk_gal' => 'UK gal',
        'l_100km' => 'L/100 km',
        'mpg_us' => 'mpg (US)',
        'mpg_uk' => 'mpg (UK)',
        'km_l' => 'km/L',
    };
}

function metric_field(array $units, string $dimension, string $field, string $label, float $min, float $max, int $scale): float
{
    $value = round(fuel_to_metric(number_input($field, $label, $min === 0.0 ? 0.0 : 0.000001, 1000000000), $dimension, $units[$dimension]), $scale);
    if (!is_finite($value) || $value < $min || $value > $max) {
        throw new FormError(t('Check the value entered for {field}.', ['field' => t($label)]));
    }
    return $value;
}

function my_record(PDO $pdo, string $type, int $userId, int $id): array|false
{
    $table = match ($type) {
        'car' => 'cars',
        'station' => 'stations',
        'fill' => 'fillups',
        'maintenance-task' => 'maintenance_tasks',
        'maintenance-entry' => 'maintenance_log',
    };
    return query($pdo, "SELECT * FROM $table WHERE id = ? AND user_id = ?", [$id, $userId])->fetch();
}

function authenticate(PDO $pdo, string $page): never
{
    $username = trim(input($_POST, 'username'));
    $password = input($_POST, 'password');
    if ($page === 'register') {
        if (!preg_match('/^[a-zA-Z0-9_.-]{3,48}$/D', $username)) {
            throw new FormError(t('Use 3–48 letters, numbers, dots, underscores or hyphens for your username.'));
        }
        if (strlen($password) < 10 || strlen($password) > 72 || str_contains($password, "\0")) {
            throw new FormError(t('Use a password between 10 and 72 bytes.'));
        }
        $hash = password_hash($password, PASSWORD_BCRYPT);
        $pdo->beginTransaction();
        try {
            query($pdo, 'INSERT INTO ' . auth_users() . ' (username, password_hash) VALUES (?, ?)', [$username, $hash]);
            $userId = (int) $pdo->lastInsertId();
            query($pdo, 'INSERT INTO profiles (id, language) VALUES (?, ?)', [$userId, language()]);
            $pdo->commit();
        } catch (PDOException $exception) {
            $pdo->rollBack();
            if ((int) ($exception->errorInfo[1] ?? 0) === 1062) {
                throw new FormError(t('That username is already in use.'));
            }
            throw $exception;
        }
    } else {
        $account = query($pdo, 'SELECT id, password_hash FROM ' . auth_users() . ' WHERE username = ?', [$username])->fetch();
        $hash = $account['password_hash'] ?? '$2y$10$Ojn/jbkxTufGKBo/eN9oCerF4kQUGkKsXPRPz6WZIJN9PJjKAvsWO';
        $valid = strlen($password) <= 72 && !str_contains($password, "\0") && password_verify($password, $hash);
        if (!$valid || !$account) {
            throw new FormError(t('The username or password is incorrect.'));
        }
        $userId = (int) $account['id'];
        if (password_needs_rehash($hash, PASSWORD_DEFAULT)) {
            query($pdo, 'UPDATE ' . auth_users() . ' SET password_hash = ? WHERE id = ?', [password_hash($password, PASSWORD_DEFAULT), $userId]);
        }
        // Accounts created in another app have no Fuel Log profile yet.
        query($pdo, 'INSERT IGNORE INTO profiles (id, language) VALUES (?, ?)', [$userId, language()]);
    }
    session_regenerate_id(true);
    $_SESSION = ['user_id' => $userId, 'csrf' => bin2hex(random_bytes(32)), 'language' => language()];
    go('dashboard');
}

function save_car(PDO $pdo, int $userId, array $units, array|false $record): never
{
    persist_car($pdo, $userId, $units, $record);
    go('cars', notice: 'Vehicle saved.');
}

/** Validates the posted vehicle and inserts or updates it. Returns its ID. */
function persist_car(PDO $pdo, int $userId, array $units, array|false $record): int
{
    $name = required_text('name', 'a vehicle name', 100);
    $capacity = metric_field($units, 'volume', 'capacity', 'tank capacity', 0.01, 99999, 5);
    $vehicleType = input($_POST, 'vehicle_type', $record['vehicle_type'] ?? 'car');
    $fuelType = input($_POST, 'fuel_type', $record['fuel_type'] ?? 'other');
    if (!in_array($vehicleType, ['car','moped','motorcycle','truck','van','other'], true)
        || !in_array($fuelType, ['petrol','diesel','lpg','hybrid','electric','other'], true)) {
        throw new FormError(t('Choose a valid vehicle and fuel type.'));
    }
    $make = required_text('make', 'Make', 60, true);
    $model = required_text('model', 'Model', 60, true);
    $engine = required_text('engine', 'Engine', 100, true);
    $registration = required_text('registration', 'Registration', 30, true);
    $year = input($_POST, 'model_year') === '' ? null : number_input('model_year', 'Model year', 1886, (int) date('Y') + 2);
    if ($year !== null && floor($year) !== $year) {
        throw new FormError(t('Enter a whole year.'));
    }
    $details = [$vehicleType, $fuelType, $make, $model, $year, $engine, $registration];
    if ($record) {
        query($pdo, 'UPDATE cars SET name = ?, tank_capacity_liters = ?, vehicle_type = ?, fuel_type = ?, make = ?, model = ?, model_year = ?, engine = ?, registration = ?, fuel_metering = ? WHERE id = ? AND user_id = ?',
            [$name, $capacity, ...$details, isset($_POST['fuel_metering']) ? 1 : 0, $record['id'], $userId]);
    } else {
        query($pdo, 'INSERT INTO cars (name, tank_capacity_liters, vehicle_type, fuel_type, make, model, model_year, engine, registration, fuel_metering, user_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)', [$name, $capacity, ...$details, isset($_POST['fuel_metering']) ? 1 : 0, $userId]);
    }
    return $record ? (int) $record['id'] : (int) $pdo->lastInsertId();
}

function save_station(PDO $pdo, int $userId, array|false $record): never
{
    persist_station($pdo, $userId, $record);
    go('stations', notice: 'Station saved.');
}

/** Validates the posted station and inserts or updates it. Returns its ID. */
function persist_station(PDO $pdo, int $userId, array|false $record): int
{
    $name = required_text('name', 'a station name', 100);
    $location = required_text('location', 'Location', 150, true);
    if ($record) {
        query($pdo, 'UPDATE stations SET name = ?, location = ? WHERE id = ? AND user_id = ?',
            [$name, $location, $record['id'], $userId]);
    } else {
        query($pdo, 'INSERT INTO stations (name, location, user_id) VALUES (?, ?, ?)', [$name, $location, $userId]);
    }
    return $record ? (int) $record['id'] : (int) $pdo->lastInsertId();
}

function save_fill(PDO $pdo, int $userId, array $units, array|false $record): never
{
    persist_fill($pdo, $userId, $units, $record);
    go('history', notice: 'Fill-up saved.');
}

function persist_fill(PDO $pdo, int $userId, array $units, array|false $record): int
{
    $car = my_record($pdo, 'car', $userId, id_value($_POST, 'car_id'));
    $station = my_record($pdo, 'station', $userId, id_value($_POST, 'station_id'));
    $date = input($_POST, 'filled_at');
    if (!$car || !$station || !valid_date($date)) {
        throw new FormError(t('Choose a vehicle, station and valid fill-up date.'));
    }
    $liters = metric_field($units, 'volume', 'volume', 'fuel added', 0.00001, 99999, 5);
    $price = metric_field($units, 'price', 'price', 'price per unit', 0.0, 999999, 7);
    $odometer = metric_field($units, 'distance', 'odometer', 'odometer', 0.0, 999999999, 5);
    $percent = round(number_input('tank_level', 'tank level before filling', 0, 100, 0), 2);
    $capacity = (float) ($record && $record['car_id'] == $car['id']
        ? $record['tank_capacity_liters'] : $car['tank_capacity_liters']);
    $paid = round($liters * $price, 2);
    $before = round($capacity * $percent / 100, 5);
    $data = [$car['id'], $station['id'], $date, $liters, $price, $paid, $odometer, $percent, $capacity, $before];
    $reported = !empty($car['fuel_metering']) && input($_POST, 'reported_consumption') !== ''
        ? metric_field($units, 'economy', 'reported_consumption', 'Fuel economy', 0.000001, 99999, 6) : null;
    $pdo->beginTransaction();
    try {
        query($pdo, 'SELECT id FROM cars WHERE id = ? AND user_id = ? FOR UPDATE', [$car['id'], $userId]);
        $exclude = (int) ($record['id'] ?? 0);
        $outOfOrder = query($pdo, 'SELECT id FROM fillups WHERE user_id = ? AND car_id = ? AND id <> ?
            AND ((filled_at < ? AND odometer_km > ?) OR (filled_at > ? AND odometer_km < ?)) LIMIT 1',
            [$userId, $car['id'], $exclude, $date, $odometer, $date, $odometer])->fetchColumn();
        if ($outOfOrder) {
            throw new FormError(t('The odometer reading conflicts with another fill-up for this vehicle. Check the date and reading.'));
        }
        if ($record) {
            query($pdo, 'UPDATE fillups SET car_id = ?, station_id = ?, filled_at = ?, liters = ?,
                price_per_liter = ?, total_paid = ?, odometer_km = ?,
                tank_before_percent = ?, tank_capacity_liters = ?, tank_before_liters = ?, anomaly_dismissed = 0 WHERE id = ? AND user_id = ?',
                [...$data, $record['id'], $userId]);
        } else {
            // Satisfy the original schema's required column. Reports derive economy from the fill-up history.
            query($pdo, 'INSERT INTO fillups (car_id, station_id, filled_at, liters, price_per_liter, total_paid,
                odometer_km, consumption_l_100km, tank_before_percent, tank_capacity_liters, tank_before_liters, user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?)', [...$data, $userId]);
        }
        $savedId = $record['id'] ?? (int) $pdo->lastInsertId();
        query($pdo, 'UPDATE fillups SET reported_consumption = ?, estimated_odometer = ? WHERE id = ? AND user_id = ?',
            [$reported, input($_POST, 'estimated_odometer') === '1' ? 1 : 0, $savedId, $userId]);
        $pdo->commit();
    } catch (Throwable $exception) {
        $pdo->rollBack();
        throw $exception;
    }
    return (int) $savedId;
}

function save_settings(PDO $pdo, int $userId): never
{
    persist_settings($pdo, $userId);
    go('settings', notice: 'Preferences saved.');
}

/** Validates and stores the posted preferences. */
function persist_settings(PDO $pdo, int $userId): void
{
    $presets = fuel_unit_presets();
    $preset = input($_POST, 'preset');
    $currency = strtoupper(trim(input($_POST, 'currency')));
    $locale = input($_POST, 'language', language());
    $theme = input($_POST, 'theme', 'system');
    if (!in_array($theme, ['system', 'light', 'dark'], true)) {
        throw new FormError(t('Choose a valid theme.'));
    }
    if (!in_array($locale, ['en', 'pl'], true)) {
        throw new FormError(t('Choose English or Polish.'));
    }
    if (!preg_match('/^[A-Z]{3}$/D', $currency) || ($preset !== 'custom' && !isset($presets[$preset]))) {
        throw new FormError(t('Choose a unit preset and enter a three-letter currency code.'));
    }
    $units = $presets[$preset] ?? [];
    if ($preset === 'custom') {
        foreach (fuel_unit_options() as $dimension => $options) {
            $unit = input($_POST, $dimension);
            if (!isset($options[$unit])) {
                throw new FormError(t('Choose a valid unit for each measurement.'));
            }
            $units[$dimension] = $unit;
        }
    }
    $defaultCar = id_value($_POST, 'default_car_id');
    $defaultStation = id_value($_POST, 'default_station_id');
    if (($defaultCar && !my_record($pdo, 'car', $userId, $defaultCar)) || ($defaultStation && !my_record($pdo, 'station', $userId, $defaultStation))) {
        throw new FormError(t('Choose a vehicle, station and valid fill-up date.'));
    }
    query($pdo, 'UPDATE profiles SET default_car_id = ?, default_station_id = ? WHERE id = ?', [$defaultCar ?: null, $defaultStation ?: null, $userId]);
    query($pdo, 'UPDATE profiles SET currency = ?, unit_preset = ?, unit_distance = ?, unit_volume = ?,
        unit_economy = ?, unit_price = ?, language = ?, theme = ? WHERE id = ?', [$currency, $preset, ...array_values($units), $locale, $theme, $userId]);
}

/** Creates a personal API token and returns it (only its hash is stored). */
function create_api_token(PDO $pdo, int $userId, string $name): string
{
    $name = trim($name) ?: t('API token');
    if (preg_match_all('/./us', $name) > 80 || !preg_match('//u', $name)) {
        throw new FormError(t('Token name must be at most 80 characters.'));
    }
    $token = bin2hex(random_bytes(32));
    query($pdo, 'INSERT INTO api_tokens (user_id, name, token_hash) VALUES (?, ?, ?)', [$userId, $name, hash('sha256', $token)]);
    return $token;
}

/** Revokes one personal token, or the legacy account token when $tokenId is 'legacy'. Returns whether one was removed. */
function revoke_api_token(PDO $pdo, int $userId, string $tokenId): bool
{
    if ($tokenId === 'legacy') {
        return query($pdo, 'UPDATE profiles SET api_token_hash = NULL WHERE id = ? AND api_token_hash IS NOT NULL', [$userId])->rowCount() > 0;
    }
    $id = filter_var($tokenId, FILTER_VALIDATE_INT, ['options' => ['min_range' => 1]]);
    if (!$id) {
        throw new FormError(t('Choose a valid action.'));
    }
    return query($pdo, 'DELETE FROM api_tokens WHERE id = ? AND user_id = ?', [$id, $userId])->rowCount() > 0;
}

function fill_rows(PDO $pdo, int $userId, int $carId = 0): array
{
    return query($pdo, 'SELECT f.*, c.name AS car_name, c.fuel_type, s.name AS station_name
        FROM fillups f JOIN cars c ON c.id = f.car_id JOIN stations s ON s.id = f.station_id
        WHERE f.user_id = ?' . ($carId ? ' AND f.car_id = ?' : '') . ' ORDER BY f.filled_at, f.odometer_km, f.id',
        $carId ? [$userId, $carId] : [$userId])->fetchAll();
}

/** API range units: metric by default, or the us/uk preset named by range_units. Throws FilterError. */
function api_range_units(array $source): array
{
    $preset = input($source, 'range_units', 'metric');
    if (!in_array($preset, ['metric', 'us', 'uk'], true)) {
        throw new FilterError('Choose metric, us or uk range units.');
    }
    return fuel_unit_presets()[$preset];
}

/**
 * Statistics for the vehicle (car_id), dates and fill-up filters in $source. Ranges are read in
 * $units. Returns [statistics, filters]; throws FilterError for invalid filters.
 */
function filtered_telemetry(PDO $pdo, int $userId, array $source, array $units, ?string $from, ?string $to): array
{
    $filters = fillup_filters($source, $units);
    $rows = fill_rows($pdo, $userId, id_value($source, 'car_id'));
    $alerts = $filters['flag'] === 'alert' ? fillup_alert_ids($rows) : [];
    return [fuel_telemetry($rows, $from, $to, fillup_filter_predicate($filters, $alerts)), $filters];
}

/** Latest odometer reading per vehicle: car_id => ['km' => float, 'date' => 'YYYY-MM-DD']. */
function latest_odometer_readings(PDO $pdo, int $userId): array
{
    $readings = [];
    foreach (query($pdo, 'SELECT car_id, filled_at, odometer_km FROM fillups WHERE user_id = ? ORDER BY filled_at, odometer_km, id', [$userId])->fetchAll() as $row) {
        $readings[(int) $row['car_id']] = ['km' => (float) $row['odometer_km'], 'date' => $row['filled_at']];
    }
    return $readings;
}

/**
 * Every maintenance task of the account with its due status and service history (newest first),
 * most urgent first. Pass $taskId to load one task.
 */
function maintenance_overview(PDO $pdo, int $userId, int $taskId = 0, ?string $today = null): array
{
    $today ??= date('Y-m-d');
    $tasks = query($pdo, 'SELECT t.id, t.car_id, c.name AS car_name, t.name, t.interval_km, t.interval_months, t.notes, t.created_at
        FROM maintenance_tasks t JOIN cars c ON c.id = t.car_id AND c.user_id = t.user_id
        WHERE t.user_id = ?' . ($taskId ? ' AND t.id = ?' : ''), $taskId ? [$userId, $taskId] : [$userId])->fetchAll();
    if (!$tasks) {
        return [];
    }
    $history = [];
    foreach (query($pdo, 'SELECT id, task_id, done_at, odometer_km, cost, notes FROM maintenance_log WHERE user_id = ?'
        . ($taskId ? ' AND task_id = ?' : '') . ' ORDER BY done_at DESC, id DESC', $taskId ? [$userId, $taskId] : [$userId])->fetchAll() as $entry) {
        $history[(int) $entry['task_id']][] = $entry;
    }
    $readings = latest_odometer_readings($pdo, $userId);
    foreach ($tasks as &$task) {
        $entries = $history[(int) $task['id']] ?? [];
        $task += maintenance_status($task, $entries[0] ?? null, $readings[(int) $task['car_id']] ?? null, $today);
        $task['history'] = $entries;
    }
    unset($task);
    return maintenance_sort($tasks);
}

/** Tasks that are due soon or overdue. */
function maintenance_due(array $tasks): array
{
    return array_values(array_filter($tasks, static fn(array $task): bool => in_array($task['status'], ['soon', 'overdue'], true)));
}

/** Reads an optional positive distance (in the account's unit) and returns kilometres, or null when empty. */
function optional_distance(array $units, string $field, string $label): ?float
{
    if (trim(input($_POST, $field)) === '') {
        return null;
    }
    return metric_field($units, 'distance', $field, $label, 0.0, 999999999, 5);
}

function maintenance_date(string $field): string
{
    $date = input($_POST, $field);
    if (!valid_date($date) || $date > date('Y-m-d')) {
        throw new FormError(t('Enter the service date (today or earlier).'));
    }
    return $date;
}

function maintenance_odometer(array $units, ?float $intervalKm): ?float
{
    $odometer = optional_distance($units, 'odometer', 'odometer');
    if ($odometer === null && $intervalKm !== null) {
        throw new FormError(t('Enter the odometer reading. This task is due by distance.'));
    }
    return $odometer;
}

/** Validates the posted task and inserts or updates it. A new task also records when it was last done. Returns its ID. */
function persist_maintenance_task(PDO $pdo, int $userId, array $units, array|false $record): int
{
    $car = my_record($pdo, 'car', $userId, id_value($_POST, 'car_id'));
    if (!$car) {
        throw new FormError(t('Choose a vehicle.'));
    }
    $name = required_text('name', 'a task name', 100);
    $intervalKm = optional_distance($units, 'interval_distance', 'distance interval');
    if ($intervalKm !== null) {
        $intervalKm = round($intervalKm, 3);
        if ($intervalKm < 1 || $intervalKm > 10000000) {
            throw new FormError(t('Check the value entered for {field}.', ['field' => t('distance interval')]));
        }
    }
    $months = input($_POST, 'interval_months') === '' ? null : number_input('interval_months', 'time interval', 1, 600);
    if ($months !== null && floor($months) !== $months) {
        throw new FormError(t('Enter the time interval in whole months.'));
    }
    if ($intervalKm === null && $months === null) {
        throw new FormError(t('Enter a distance interval, a time interval, or both.'));
    }
    $notes = required_text('notes', 'Notes', 500, true);
    $values = [$car['id'], $name, $intervalKm, $months === null ? null : (int) $months, $notes];
    if ($record) {
        query($pdo, 'UPDATE maintenance_tasks SET car_id = ?, name = ?, interval_km = ?, interval_months = ?, notes = ? WHERE id = ? AND user_id = ?',
            [...$values, $record['id'], $userId]);
        return (int) $record['id'];
    }
    $doneAt = maintenance_date('last_done_at');
    $odometer = maintenance_odometer($units, $intervalKm);
    $pdo->beginTransaction();
    try {
        query($pdo, 'INSERT INTO maintenance_tasks (car_id, name, interval_km, interval_months, notes, user_id) VALUES (?, ?, ?, ?, ?, ?)', [...$values, $userId]);
        $id = (int) $pdo->lastInsertId();
        query($pdo, 'INSERT INTO maintenance_log (user_id, task_id, done_at, odometer_km) VALUES (?, ?, ?, ?)', [$userId, $id, $doneAt, $odometer]);
        $pdo->commit();
    } catch (Throwable $exception) {
        $pdo->rollBack();
        throw $exception;
    }
    return $id;
}

/** Records that a task was done. Returns the history entry's ID. */
function persist_maintenance_done(PDO $pdo, int $userId, array $units, array $task): int
{
    $doneAt = maintenance_date('done_at');
    $odometer = maintenance_odometer($units, $task['interval_km'] === null ? null : (float) $task['interval_km']);
    $cost = input($_POST, 'cost') === '' ? null : round(number_input('cost', 'cost', 0, 9999999999999), 2);
    $notes = required_text('notes', 'Notes', 500, true);
    query($pdo, 'INSERT INTO maintenance_log (user_id, task_id, done_at, odometer_km, cost, notes) VALUES (?, ?, ?, ?, ?, ?)',
        [$userId, $task['id'], $doneAt, $odometer, $cost, $notes]);
    return (int) $pdo->lastInsertId();
}

/** Deletes one history entry. The task's only entry cannot be deleted: it is the baseline for the next due date. */
function delete_maintenance_entry(PDO $pdo, int $userId, array $entry): void
{
    $pdo->beginTransaction();
    try {
        query($pdo, 'SELECT id FROM maintenance_tasks WHERE id = ? AND user_id = ? FOR UPDATE', [$entry['task_id'], $userId]);
        $count = (int) query($pdo, 'SELECT COUNT(*) FROM maintenance_log WHERE task_id = ? AND user_id = ?', [$entry['task_id'], $userId])->fetchColumn();
        if ($count <= 1) {
            throw new FormError(t('A task needs at least one service record. Record the correct service first, or delete the task.'));
        }
        query($pdo, 'DELETE FROM maintenance_log WHERE id = ? AND user_id = ?', [$entry['id'], $userId]);
        $pdo->commit();
    } catch (Throwable $exception) {
        $pdo->rollBack();
        throw $exception;
    }
}
