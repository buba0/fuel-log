<?php

declare(strict_types=1);

/** Common task names offered as suggestions in the task form. */
function maintenance_suggestions(): array
{
    return ['Oil change', 'Oil filter', 'Air filter', 'Cabin filter', 'Fuel filter', 'Spark plugs', 'Brake fluid', 'Brake pads',
        'Coolant', 'Timing belt', 'Tyre rotation', 'Seasonal tyre change', 'Chain lubrication', 'Technical inspection', 'Insurance renewal'];
}

function maintenance_status_label(string $status): string
{
    return t(match ($status) {
        'overdue' => 'Overdue',
        'soon' => 'Due soon',
        'ok' => 'OK',
        default => 'No reading yet',
    });
}

function maintenance_pill(string $status): string
{
    return '<span class="status-pill status-' . e($status) . '">' . e(maintenance_status_label($status)) . '</span>';
}

/** A distance for a form field in the account's unit, without float noise (84186.7, not 84186.699999999997). */
function maintenance_form_distance(array $units, float $km): string
{
    return rtrim(rtrim(sprintf('%.3F', fuel_from_metric($km, 'distance', $units['distance'])), '0'), '.');
}

function maintenance_distance(array $units, ?float $km): string
{
    return $km === null ? '—' : display_value($units, 'distance', $km, 0) . ' ' . unit_label($units['distance']);
}

/** "every 15,000 km or 12 months" */
function maintenance_interval_text(array $task, array $units): string
{
    $parts = [];
    if ($task['interval_km'] !== null) {
        $parts[] = maintenance_distance($units, (float) $task['interval_km']);
    }
    if ($task['interval_months'] !== null) {
        $months = (int) $task['interval_months'];
        $parts[] = t($months === 1 ? '{n} month' : '{n} months', ['n' => $months]);
    }
    return t('Every {interval}', ['interval' => implode(' ' . t('or') . ' ', $parts)]);
}

/** "1,200 km left · 45 days left", "300 km overdue", "due today" */
function maintenance_remaining_text(array $task, array $units): string
{
    $parts = [];
    if ($task['remaining_km'] !== null) {
        $km = (float) $task['remaining_km'];
        $parts[] = t($km > 0 ? '{distance} left' : '{distance} overdue', ['distance' => maintenance_distance($units, abs($km))]);
    }
    if ($task['remaining_days'] !== null) {
        $days = (int) $task['remaining_days'];
        $parts[] = $days === 0 ? t('due today') : t($days > 0 ? '{n} days left' : '{n} days overdue', ['n' => abs($days)]);
    }
    return $parts ? implode(' · ', $parts) : '—';
}

function maintenance_next_text(array $task, array $units): string
{
    $parts = [];
    if ($task['due_km'] !== null) {
        $parts[] = maintenance_distance($units, (float) $task['due_km']);
    }
    if ($task['due_date'] !== null) {
        $parts[] = localized_date($task['due_date']);
    }
    return $parts ? implode(' · ', $parts) : '—';
}

function maintenance_last_text(array $task, array $units): string
{
    if ($task['last_done_at'] === null) {
        return '—';
    }
    return localized_date($task['last_done_at']) . ($task['last_done_km'] !== null ? ' · ' . maintenance_distance($units, (float) $task['last_done_km']) : '');
}

function maintenance_page(array $tasks, array $user, array $cars): void
{
    $units = units_for($user);
    $add = $cars ? action_link('Add task', 'maintenance-task', style: 'primary', glyph: 'plus') : action_link('Add vehicle', 'car', style: 'primary', glyph: 'plus');
    page_heading('Maintenance', 'Service reminders by distance and time for each vehicle.', $add);
    $due = maintenance_due($tasks);
    ?>
<section class="panel">
    <?php if (!$tasks): ?>
        <?php empty_state('No maintenance tasks', $cars ? 'Add tasks such as an oil change or inspection to be reminded when they are due.' : 'Add a vehicle first.', $add, 'wrench'); ?>
    <?php else: ?>
        <p class="field-help"><?= e(t('{count} of {total} tasks are due soon or overdue.', ['count' => count($due), 'total' => count($tasks)])) ?> <?= e(t('Distances use each vehicle’s latest fill-up odometer reading.')) ?></p>
        <div class="table-wrap"><table><thead><tr>
            <th scope="col"><?= e(t('Task')) ?></th><th scope="col"><?= e(t('Status')) ?></th><th scope="col"><?= e(t('Last done')) ?></th>
            <th scope="col"><?= e(t('Next due')) ?></th><th scope="col"><?= e(t('Remaining')) ?></th><th scope="col"><?= e(t('Actions')) ?></th>
        </tr></thead><tbody>
        <?php foreach ($tasks as $task): ?>
        <tr>
            <th scope="row"><?= e($task['name']) ?><small class="vehicle-specs"><?= e($task['car_name'] . ' · ' . maintenance_interval_text($task, $units)) ?></small></th>
            <td><?= maintenance_pill($task['status']) ?></td>
            <td><?= e(maintenance_last_text($task, $units)) ?></td>
            <td><?= e(maintenance_next_text($task, $units)) ?></td>
            <td><?= e(maintenance_remaining_text($task, $units)) ?><?php if ($task['remaining_km'] !== null && $task['current_km_date'] !== null): ?><small class="vehicle-specs"><?= e(t('Odometer {distance} on {date}', ['distance' => maintenance_distance($units, $task['current_km']), 'date' => localized_date($task['current_km_date'])])) ?></small><?php endif ?></td>
            <td><div class="actions"><?= action_link('Mark done', 'maintenance-done', ['id' => $task['id']], 'secondary') ?><?= action_link('Edit', 'maintenance-task', ['id' => $task['id']], 'quiet') ?></div></td>
        </tr>
        <?php endforeach ?>
        </tbody></table></div>
    <?php endif ?>
</section>
<?php
}

/** Warning shown on the dashboard when tasks are due soon or overdue. */
function maintenance_banner(array $due, array $user): void
{
    if (!$due) {
        return;
    }
    $units = units_for($user);
    $items = array_map(static fn(array $task): string => t('{task} ({vehicle}): {remaining}', [
        'task' => $task['name'], 'vehicle' => $task['car_name'], 'remaining' => maintenance_remaining_text($task, $units)]), array_slice($due, 0, 3));
    $more = count($due) > 3 ? ' ' . t('and {n} more', ['n' => count($due) - 3]) : '';
    ?>
<div class="notice notice-warning" role="status"><strong><?= e(t('Maintenance due')) ?>:</strong> <?= e(implode('; ', $items) . $more) ?> · <a href="<?= e(url('maintenance')) ?>"><?= e(t('View maintenance')) ?></a></div>
<?php
}

function maintenance_task_form(array|false $task, array $user, array $cars, array $readings): void
{
    $units = units_for($user);
    $distanceUnit = unit_label($units['distance']);
    $args = $task ? ['id' => $task['id']] : [];
    page_heading($task ? 'Edit maintenance task' : 'Add maintenance task');
    if (!$cars) {
        ?><section class="panel"><?php empty_state('Add a vehicle first', 'Maintenance tasks belong to a vehicle.', action_link('Add vehicle', 'car', style: 'primary', glyph: 'plus'), 'car'); ?></section><?php
        return;
    }
    $readingHelp = static fn(array $reading): string => t('Latest fill-up reading: {distance} on {date}.',
        ['distance' => maintenance_distance($units, $reading['km']), 'date' => localized_date($reading['date'])]);
    // Each vehicle option carries its latest reading so app.js can refill the odometer when the vehicle changes.
    $carOptions = ['' => t('Select a vehicle')];
    foreach ($cars as $car) {
        $carReading = $readings[(int) $car['id']] ?? null;
        $carOptions[$car['id']] = [$car['name'], $carReading ? ['data-reading' => maintenance_form_distance($units, $carReading['km']),
            'data-reading-help' => $readingHelp($carReading)] : []];
    }
    $carId = posted('car_id', (string) ($task['car_id'] ?? $user['default_car_id'] ?? (count($cars) === 1 ? $cars[0]['id'] : '')));
    $reading = $readings[(int) $carId] ?? null;
    ?>
<form class="panel form-panel" method="post" action="<?= e(url('maintenance-task', $args)) ?>" data-maintenance-form data-default-help="<?= e(t('Required when the task is due by distance.')) ?>">
    <?= csrf() ?>
    <div class="form-grid">
        <?php select_field('car_id', 'Vehicle', $carId, $carOptions, ['required' => true]); ?>
        <?php field('name', 'Task', posted('name', $task['name'] ?? ''), ['maxlength' => '100', 'required' => true, 'list' => 'maintenance-names'], 'For example, oil change or technical inspection.'); ?>
        <datalist id="maintenance-names"><?php foreach (maintenance_suggestions() as $name): ?><option value="<?= e(t($name)) ?>"></option><?php endforeach ?></datalist>
        <?php field('interval_distance', t('Every … ({unit})', ['unit' => $distanceUnit]), posted('interval_distance', $task && $task['interval_km'] !== null ? form_number($units, 'distance', $task, 'interval_km') : ''), ['type' => 'number', 'min' => '1', 'step' => 'any'], 'Leave empty if the task is due by time only.'); ?>
        <?php field('interval_months', 'Every … (months)', posted('interval_months', (string) ($task['interval_months'] ?? '')), ['type' => 'number', 'min' => '1', 'max' => '600', 'step' => '1'], 'Leave empty if the task is due by distance only. With both, whichever comes first.'); ?>
        <?php if (!$task): ?>
            <?php field('last_done_at', 'Last done on', posted('last_done_at', date('Y-m-d')), ['type' => 'date', 'max' => date('Y-m-d'), 'required' => true]); ?>
            <?php field('odometer', t('Odometer when last done ({unit})', ['unit' => $distanceUnit]), posted('odometer', $reading ? maintenance_form_distance($units, $reading['km']) : ''), ['type' => 'number', 'min' => '0', 'step' => 'any'],
                $reading ? $readingHelp($reading) : 'Required when the task is due by distance.'); ?>
        <?php endif ?>
        <?php field('notes', 'Notes (optional)', posted('notes', $task['notes'] ?? ''), ['maxlength' => '500'], 'For example, the oil grade or part number.'); ?>
    </div>
    <div class="form-actions"><button class="button button-primary" type="submit"><?= e(t('Save task')) ?></button><?= action_link('Cancel', 'maintenance') ?><?php if ($task): ?><?= action_link('Delete task', 'delete-maintenance-task', $args, 'danger') ?><?php endif ?></div>
</form>
<?php if ($task): ?>
<section class="panel">
    <div class="panel-header"><h2><?= e(t('Service history')) ?></h2><?= action_link('Mark done', 'maintenance-done', $args, 'secondary') ?></div>
    <div class="table-wrap"><table><thead><tr><th scope="col"><?= e(t('Date')) ?></th><th scope="col"><?= e(t('Odometer')) ?></th><th scope="col"><?= e(t('Cost')) ?></th><th scope="col"><?= e(t('Notes')) ?></th><th scope="col"><?= e(t('Actions')) ?></th></tr></thead><tbody>
    <?php foreach ($task['history'] as $entry): ?>
        <tr><th scope="row"><?= e(localized_date($entry['done_at'])) ?></th><td><?= e(maintenance_distance($units, $entry['odometer_km'] === null ? null : (float) $entry['odometer_km'])) ?></td>
            <td><?= e($entry['cost'] === null ? '—' : localized_decimal((float) $entry['cost']) . ' ' . $user['currency']) ?></td><td><?= e($entry['notes'] ?: '—') ?></td>
            <td><?php if (count($task['history']) > 1): ?><?= action_link('Delete', 'delete-maintenance-entry', ['id' => $entry['id']], 'quiet') ?><?php endif ?></td></tr>
    <?php endforeach ?>
    </tbody></table></div>
</section>
<?php endif;
}

function maintenance_done_form(array $task, array $user, array $readings): void
{
    $units = units_for($user);
    $reading = $readings[(int) $task['car_id']] ?? null;
    page_heading('Mark maintenance done', $task['name'] . ' · ' . $task['car_name']);
    ?>
<form class="panel form-panel" method="post" action="<?= e(url('maintenance-done', ['id' => $task['id']])) ?>">
    <?= csrf() ?>
    <div class="form-grid">
        <?php field('done_at', 'Done on', posted('done_at', date('Y-m-d')), ['type' => 'date', 'max' => date('Y-m-d'), 'required' => true]); ?>
        <?php field('odometer', t('Odometer ({unit})', ['unit' => unit_label($units['distance'])]), posted('odometer', $reading ? maintenance_form_distance($units, $reading['km']) : ''),
            ['type' => 'number', 'min' => '0', 'step' => 'any'] + ($task['interval_km'] !== null ? ['required' => true] : []),
            $reading ? t('Latest fill-up reading: {distance} on {date}.', ['distance' => maintenance_distance($units, $reading['km']), 'date' => localized_date($reading['date'])]) : ''); ?>
        <?php field('cost', t('Cost ({unit})', ['unit' => $user['currency']]), posted('cost'), ['type' => 'number', 'min' => '0', 'step' => '0.01'], 'Optional.'); ?>
        <?php field('notes', 'Notes (optional)', posted('notes'), ['maxlength' => '500'], 'For example, the workshop or parts used.'); ?>
    </div>
    <div class="form-actions"><button class="button button-primary" type="submit"><?= e(t('Save service record')) ?></button><?= action_link('Cancel', 'maintenance') ?></div>
</form>
<?php
}

function maintenance_delete_form(string $page, array $record, array $user): void
{
    $task = $page === 'delete-maintenance-task';
    page_heading($task ? 'Delete maintenance task' : 'Delete service record');
    ?>
<form class="panel form-panel" method="post" action="<?= e(url($page, ['id' => $record['id']])) ?>">
    <?= csrf() ?>
    <p><?= e($task ? t('Delete “{task}” and its service history?', ['task' => $record['name']])
        : t('Delete the service record from {date}?', ['date' => localized_date($record['done_at'])])) ?></p>
    <div class="form-actions"><button class="button button-danger" type="submit"><?= e(t('Delete')) ?></button><?= action_link('Cancel', 'maintenance-task', ['id' => $task ? $record['id'] : $record['task_id']]) ?></div>
</form>
<?php
}
