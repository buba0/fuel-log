<?php

declare(strict_types=1);

/*
 * Maintenance reminders: pure calculations with no database access, so they can be tested directly.
 *
 * A task is due every interval_km kilometres and/or every interval_months months after it was last
 * done. "Last done" is the newest entry in the task's service history. The current distance is the
 * vehicle's latest fill-up odometer reading (or the last service reading, if that is higher).
 *
 * Status rules:
 *   overdue  the due distance or due date has been reached;
 *   soon     within the lead of either: the smaller of 1,000 km and 10% of the distance interval,
 *            or the smaller of 30 days and 10% of the time interval (at least 1 day);
 *   ok       neither is near;
 *   unknown  nothing can be calculated (for example a distance-only task without any reading).
 */

const MAINTENANCE_SOON_KM = 1000.0;
const MAINTENANCE_SOON_DAYS = 30;
const MAINTENANCE_STATUS_RANK = ['overdue' => 0, 'soon' => 1, 'ok' => 2, 'unknown' => 3];

/** Adds whole months to a YYYY-MM-DD date, clamping to the end of shorter months (31 Jan + 1 month = 28/29 Feb). */
function maintenance_add_months(string $date, int $months): string
{
    [$year, $month, $day] = array_map('intval', explode('-', $date));
    $index = $year * 12 + ($month - 1) + $months;
    $year = intdiv($index, 12);
    $month = $index % 12 + 1;
    $last = maintenance_days_in_month($year, $month);
    return sprintf('%04d-%02d-%02d', $year, $month, min($day, $last));
}

function maintenance_days_in_month(int $year, int $month): int
{
    return (int) (new DateTimeImmutable(sprintf('%04d-%02d-01', $year, $month)))->format('t');
}

/** Whole days from $from to $to (negative when $to is earlier). */
function maintenance_days_between(string $from, string $to): int
{
    return (int) (new DateTimeImmutable($from))->diff(new DateTimeImmutable($to))->format('%r%a');
}

/**
 * Calculates when a task is next due.
 *
 * @param array      $task    interval_km (km or null) and interval_months (or null)
 * @param array|null $last    newest history entry: done_at, odometer_km (or null)
 * @param array|null $reading latest odometer reading of the vehicle: km, date
 * @param string     $today   YYYY-MM-DD
 */
function maintenance_status(array $task, ?array $last, ?array $reading, string $today): array
{
    $intervalKm = isset($task['interval_km']) && $task['interval_km'] !== null && (float) $task['interval_km'] > 0 ? (float) $task['interval_km'] : null;
    $intervalMonths = isset($task['interval_months']) && $task['interval_months'] !== null && (int) $task['interval_months'] > 0 ? (int) $task['interval_months'] : null;
    $lastKm = $last !== null && $last['odometer_km'] !== null ? (float) $last['odometer_km'] : null;
    $currentKm = $reading !== null ? (float) $reading['km'] : null;
    $currentDate = $reading['date'] ?? null;
    if ($lastKm !== null && ($currentKm === null || $lastKm > $currentKm)) {
        $currentKm = $lastKm;
        $currentDate = $last['done_at'];
    }
    $result = [
        'last_done_at' => $last['done_at'] ?? null,
        'last_done_km' => $lastKm,
        'current_km' => $currentKm,
        'current_km_date' => $currentDate,
        'due_km' => null,
        'remaining_km' => null,
        'due_date' => null,
        'remaining_days' => null,
        'status' => 'unknown',
    ];
    $states = [];
    if ($intervalKm !== null && $lastKm !== null) {
        $result['due_km'] = round($lastKm + $intervalKm, 3);
        if ($currentKm !== null) {
            $remaining = round($result['due_km'] - $currentKm, 3);
            $result['remaining_km'] = $remaining;
            $lead = min(MAINTENANCE_SOON_KM, $intervalKm * 0.1);
            $states[] = $remaining <= 0 ? 'overdue' : ($remaining <= $lead ? 'soon' : 'ok');
        }
    }
    if ($intervalMonths !== null && $last !== null) {
        $due = maintenance_add_months($last['done_at'], $intervalMonths);
        $result['due_date'] = $due;
        $remaining = maintenance_days_between($today, $due);
        $result['remaining_days'] = $remaining;
        $lead = max(1, min(MAINTENANCE_SOON_DAYS, (int) round(maintenance_days_between($last['done_at'], $due) * 0.1)));
        $states[] = $remaining <= 0 ? 'overdue' : ($remaining <= $lead ? 'soon' : 'ok');
    }
    if ($states) {
        usort($states, static fn(string $a, string $b): int => MAINTENANCE_STATUS_RANK[$a] <=> MAINTENANCE_STATUS_RANK[$b]);
        $result['status'] = $states[0];
    }
    return $result;
}

/** Sorts tasks most urgent first: status, then the nearest due date or distance, then name. */
function maintenance_sort(array $tasks): array
{
    usort($tasks, static function (array $a, array $b): int {
        $rank = MAINTENANCE_STATUS_RANK[$a['status']] <=> MAINTENANCE_STATUS_RANK[$b['status']];
        if ($rank !== 0) {
            return $rank;
        }
        return [$a['remaining_days'] ?? PHP_INT_MAX, $a['remaining_km'] ?? PHP_FLOAT_MAX, $a['car_name'] ?? '', $a['name'] ?? '']
            <=> [$b['remaining_days'] ?? PHP_INT_MAX, $b['remaining_km'] ?? PHP_FLOAT_MAX, $b['car_name'] ?? '', $b['name'] ?? ''];
    });
    return $tasks;
}
