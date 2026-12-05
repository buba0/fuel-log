<?php

declare(strict_types=1);

require_once __DIR__ . '/domain.php';
require_once __DIR__ . '/anomalies.php';

/**
 * Fill-up filters beyond vehicle and dates: station, fuel type, kind of fill-up and ranges for the
 * amount, price per unit and total paid. The web pages, the exports and the API share them.
 *
 * Excluded fill-ups still count as the previous reading of their vehicle (see fuel_telemetry), so
 * a fill-up's distance and economy do not change when a filter hides its neighbour.
 */

const FILLUP_FUEL_TYPES = ['petrol' => 'Petrol', 'diesel' => 'Diesel', 'lpg' => 'LPG', 'hybrid' => 'Hybrid', 'electric' => 'Electric', 'other' => 'Other'];
const FILLUP_FLAGS = ['alert' => 'With an alert', 'estimated' => 'With estimated values', 'gifted' => 'Gifted fuel (zero price)', 'paid' => 'Paid fuel'];
/** Range name => [metric row field, unit dimension (null: currency), decimals shown in the history]. */
const FILLUP_RANGES = ['volume' => ['liters', 'volume', 2], 'price' => ['price_per_liter', 'price', 3], 'total' => ['total_paid', null, 2]];

final class FilterError extends InvalidArgumentException {}

/**
 * Reads the filters from request parameters: station_id, fuel_type, flag, and min_/max_ volume, price
 * and total. Range values are in $units, the account's display units on the web and metric units in
 * the API. Throws FilterError with an English message for invalid input.
 */
function fillup_filters(array $source, array $units): array
{
    $filters = ['station_id' => 0, 'fuel_type' => '', 'flag' => '', 'units' => $units];
    $station = trim((string) ($source['station_id'] ?? ''));
    if ($station !== '') {
        if (!ctype_digit($station) || (int) $station < 1) {
            throw new FilterError('Choose a valid station.');
        }
        $filters['station_id'] = (int) $station;
    }
    $fuelType = trim((string) ($source['fuel_type'] ?? ''));
    if ($fuelType !== '' && !isset(FILLUP_FUEL_TYPES[$fuelType])) {
        throw new FilterError('Choose a valid fuel type.');
    }
    $filters['fuel_type'] = $fuelType;
    $flag = trim((string) ($source['flag'] ?? ''));
    if ($flag !== '' && !isset(FILLUP_FLAGS[$flag])) {
        throw new FilterError('Choose a valid kind of fill-up.');
    }
    $filters['flag'] = $flag;
    foreach (array_keys(FILLUP_RANGES) as $name) {
        foreach (['min', 'max'] as $end) {
            $raw = str_replace(',', '.', trim((string) ($source[$end . '_' . $name] ?? '')));
            if ($raw === '') {
                $filters[$end . '_' . $name] = null;
                continue;
            }
            if (!is_numeric($raw) || !is_finite((float) $raw) || (float) $raw < 0) {
                throw new FilterError('Enter zero or a positive number for each range.');
            }
            $filters[$end . '_' . $name] = (float) $raw;
        }
        if ($filters['min_' . $name] !== null && $filters['max_' . $name] !== null && $filters['min_' . $name] > $filters['max_' . $name]) {
            throw new FilterError('Enter each range with the minimum at or below the maximum.');
        }
    }
    return $filters;
}

/** Filters that pass every fill-up. */
function fillup_no_filters(array $units): array
{
    return fillup_filters([], $units);
}

/** The number of active criteria; a range counts once. */
function fillup_filter_count(array $filters): int
{
    $count = ($filters['station_id'] ? 1 : 0) + ($filters['fuel_type'] !== '' ? 1 : 0) + ($filters['flag'] !== '' ? 1 : 0);
    foreach (array_keys(FILLUP_RANGES) as $name) {
        if ($filters['min_' . $name] !== null || $filters['max_' . $name] !== null) {
            $count++;
        }
    }
    return $count;
}

/** Request parameters that reproduce the filters, for links and forms. */
function fillup_filter_query(array $filters): array
{
    $query = [];
    if ($filters['station_id']) {
        $query['station_id'] = $filters['station_id'];
    }
    if ($filters['fuel_type'] !== '') {
        $query['fuel_type'] = $filters['fuel_type'];
    }
    if ($filters['flag'] !== '') {
        $query['flag'] = $filters['flag'];
    }
    foreach (array_keys(FILLUP_RANGES) as $name) {
        foreach (['min', 'max'] as $end) {
            $value = $filters[$end . '_' . $name];
            if ($value !== null) {
                $query[$end . '_' . $name] = rtrim(rtrim(sprintf('%.6F', $value), '0'), '.');
            }
        }
    }
    return $query;
}

/** The filters as the API reports them back, so clients can tell that the server applied them. */
function fillup_filter_summary(array $filters): array
{
    $summary = ['station_id' => $filters['station_id'] ?: null, 'fuel_type' => $filters['fuel_type'] ?: null, 'flag' => $filters['flag'] ?: null];
    foreach (array_keys(FILLUP_RANGES) as $name) {
        $summary['min_' . $name] = $filters['min_' . $name];
        $summary['max_' . $name] = $filters['max_' . $name];
    }
    return $summary;
}

/** IDs of fill-ups with an open (not dismissed) fuel economy alert, as keys. */
function fillup_alert_ids(array $rows): array
{
    $dismissed = [];
    foreach ($rows as $row) {
        if (!empty($row['anomaly_dismissed'])) {
            $dismissed[(int) $row['id']] = true;
        }
    }
    $ids = [];
    foreach (array_keys(fuel_anomalies($rows)) as $id) {
        if (!isset($dismissed[(int) $id])) {
            $ids[(int) $id] = true;
        }
    }
    return $ids;
}

/**
 * The test fuel_telemetry() applies to each fill-up, or null when no filter is set. Ranges compare the
 * value rounded as the history shows it, so a fill-up shown as 10.50 matches "at most 10.5".
 */
function fillup_filter_predicate(array $filters, array $alertIds = []): ?callable
{
    if (fillup_filter_count($filters) === 0) {
        return null;
    }
    return static function (array $row) use ($filters, $alertIds): bool {
        if ($filters['station_id'] && (int) $row['station_id'] !== $filters['station_id']) {
            return false;
        }
        if ($filters['fuel_type'] !== '' && ($row['fuel_type'] ?? 'other') !== $filters['fuel_type']) {
            return false;
        }
        $price = (float) $row['price_per_liter'];
        $matches = match ($filters['flag']) {
            'alert' => isset($alertIds[(int) $row['id']]),
            'estimated' => !empty($row['estimated_tank']) || !empty($row['estimated_odometer']),
            'gifted' => $price == 0.0,
            'paid' => $price > 0,
            default => true,
        };
        if (!$matches) {
            return false;
        }
        foreach (FILLUP_RANGES as $name => [$field, $dimension, $places]) {
            $min = $filters['min_' . $name];
            $max = $filters['max_' . $name];
            if ($min === null && $max === null) {
                continue;
            }
            $value = $field === 'total_paid'
                ? (float) ($row['total_paid'] ?? round((float) $row['liters'] * $price, 2))
                : (float) $row[$field];
            if ($dimension !== null) {
                $value = fuel_from_metric($value, $dimension, $filters['units'][$dimension]);
            }
            $value = round($value, $places);
            if ($min !== null && $value < $min || $max !== null && $value > $max) {
                return false;
            }
        }
        return true;
    };
}
