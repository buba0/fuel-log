<?php

declare(strict_types=1);

const FUEL_KM_PER_MILE = 1.609344;
const FUEL_LITERS_PER_US_GALLON = 3.785411784;
const FUEL_LITERS_PER_UK_GALLON = 4.54609;

function fuel_unit_definitions(): array
{
    return [
        'distance' => [
            'km' => ['km', 1.0],
            'mi' => ['mi', FUEL_KM_PER_MILE],
        ],
        'volume' => [
            'l' => ['L', 1.0],
            'us_gal' => ['US gal', FUEL_LITERS_PER_US_GALLON],
            'uk_gal' => ['UK gal', FUEL_LITERS_PER_UK_GALLON],
        ],
        'economy' => [
            'l_100km' => ['L/100 km', 1.0],
            'mpg_us' => ['mpg (US)', 100 * FUEL_LITERS_PER_US_GALLON / FUEL_KM_PER_MILE],
            'mpg_uk' => ['mpg (UK)', 100 * FUEL_LITERS_PER_UK_GALLON / FUEL_KM_PER_MILE],
            'km_l' => ['km/L', 100.0],
        ],
        'price' => [
            'l' => ['L', 1.0],
            'us_gal' => ['US gal', 1.0 / FUEL_LITERS_PER_US_GALLON],
            'uk_gal' => ['UK gal', 1.0 / FUEL_LITERS_PER_UK_GALLON],
        ],
    ];
}

function fuel_unit_options(): array
{
    $options = [];
    foreach (fuel_unit_definitions() as $dimension => $definitions) {
        foreach ($definitions as $unit => [$label]) {
            $options[$dimension][$unit] = $label;
        }
    }

    return $options;
}

function fuel_unit_presets(): array
{
    return [
        'metric' => ['distance' => 'km', 'volume' => 'l', 'economy' => 'l_100km', 'price' => 'l'],
        'us' => ['distance' => 'mi', 'volume' => 'us_gal', 'economy' => 'mpg_us', 'price' => 'us_gal'],
        'uk' => ['distance' => 'mi', 'volume' => 'uk_gal', 'economy' => 'mpg_uk', 'price' => 'uk_gal'],
    ];
}

function fuel_to_metric(float $value, string $dimension, string $unit): float
{
    return fuel_convert($value, $dimension, $unit, true);
}

function fuel_from_metric(float $value, string $dimension, string $unit): float
{
    return fuel_convert($value, $dimension, $unit, false);
}

function fuel_convert(float $value, string $dimension, string $unit, bool $toMetric): float
{
    $definition = fuel_unit_definitions()[$dimension][$unit] ?? null;
    if ($definition === null) {
        throw new InvalidArgumentException('Choose a supported unit.');
    }

    [, $factor] = $definition;
    if ($dimension === 'economy' && $unit !== 'l_100km') {
        if ($value <= 0) {
            throw new InvalidArgumentException('Fuel economy must be greater than zero.');
        }

        return $factor / $value;
    }

    return $toMetric ? $value * $factor : $value / $factor;
}

/**
 * Return statistics in canonical metric units. Dates are inclusive ISO calendar dates.
 * An interval's distance, duration and calculated economy belong to its later fill-up.
 */
function fuel_telemetry(array $rows, ?string $start = null, ?string $end = null, ?callable $include = null): array
{
    usort($rows, static function (array $left, array $right): int {
        return strcmp($left['filled_at'], $right['filled_at'])
            ?: (float) ($left['odometer_km'] ?? 0) <=> (float) ($right['odometer_km'] ?? 0)
            ?: (int) $left['id'] <=> (int) $right['id'];
    });

    $inRange = [];
    $previousByCar = [];
    $totalLiters = 0.0;
    $totalPaid = 0.0;
    $paidLiters = 0.0;
    $distanceKm = null;
    $distanceIntervalCount = 0;
    $intervalCount = 0;
    $totalDays = 0.0;
    $economies = [];
    $fuelUsedLiters = 0.0;
    $economyDistanceKm = 0.0;

    foreach ($rows as $row) {
        $date = substr($row['filled_at'], 0, 10);
        if ($end !== null && $date > $end) {
            break;
        }

        $carId = $row['car_id'];
        $previous = $previousByCar[$carId] ?? null;
        $previousByCar[$carId] = $row;
        if ($start !== null && $date < $start) {
            continue;
        }
        // A filtered-out fill-up still served as the previous reading above.
        if ($include !== null && !$include($row)) {
            continue;
        }

        $row['calculated_distance_km'] = null;
        $row['calculated_interval_days'] = null;
        $row['calculated_consumption_l_100km'] = null;
        $intervalIndex = count($inRange);
        $inRange[] = $row;
        $liters = (float) $row['liters'];
        $totalLiters += $liters;
        if ((float) $row['price_per_liter'] > 0) {
            $paidLiters += $liters;
        }
        $totalPaid += (float) ($row['total_paid'] ?? round($liters * (float) $row['price_per_liter'], 2));

        if ($previous === null) {
            continue;
        }

        $seconds = strtotime($row['filled_at'] . ' UTC') - strtotime($previous['filled_at'] . ' UTC');
        $days = $seconds / 86400;
        $inRange[$intervalIndex]['calculated_interval_days'] = $days;
        $totalDays += $days;
        $intervalCount++;
        if (!isset($row['odometer_km'], $previous['odometer_km'])) {
            continue;
        }

        $span = (float) $row['odometer_km'] - (float) $previous['odometer_km'];
        if ($span < 0) {
            continue;
        }

        $distanceKm = ($distanceKm ?? 0.0) + $span;
        $distanceIntervalCount++;
        $inRange[$intervalIndex]['calculated_distance_km'] = $span;
        if ($span === 0.0 || !isset($previous['tank_before_liters'], $row['tank_before_liters'])) {
            continue;
        }

        // Keep the stored volume precision so an exact zero stays zero after float arithmetic.
        $fuelUsed = round((float) $previous['tank_before_liters'] + (float) $previous['liters']
            - (float) $row['tank_before_liters'], 5);
        if ($fuelUsed <= 0) {
            continue;
        }

        $economy = 100 * $fuelUsed / $span;
        $inRange[$intervalIndex]['calculated_consumption_l_100km'] = $economy;
        $economies[] = $economy;
        $fuelUsedLiters += $fuelUsed;
        $economyDistanceKm += $span;
    }

    return [
        'fill_count' => count($inRange),
        'total_liters' => $totalLiters,
        'total_paid' => round($totalPaid, 2),
        'distance_km' => $distanceKm,
        'avg_distance_km' => $distanceIntervalCount > 0 ? $distanceKm / $distanceIntervalCount : null,
        'avg_days' => $intervalCount > 0 ? $totalDays / $intervalCount : null,
        'avg_consumption' => $economyDistanceKm > 0 ? 100 * $fuelUsedLiters / $economyDistanceKm : null,
        'best_consumption' => $economies !== [] ? min($economies) : null,
        'worst_consumption' => $economies !== [] ? max($economies) : null,
        'avg_price_per_liter' => $paidLiters > 0 ? $totalPaid / $paidLiters : null,
        'cost_per_km' => $distanceKm > 0 ? $totalPaid / $distanceKm : null,
        'in_range' => $inRange,
        'interval_count' => $intervalCount,
    ];
}
