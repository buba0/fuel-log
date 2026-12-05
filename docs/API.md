# Fuel Log API and Grafana

## Create or revoke access

In **Preferences → API access**, choose **Create API token** and copy the token when it is shown. Personal tokens grant read access and permission to change data in the account (fill-ups, vehicles, stations, preferences, tokens and alerts). Grafana service tokens remain read-only. Fuel Log stores its SHA-256 hash. Give each token a name, such as a device or integration. Creating another token leaves existing tokens active. Revoke tokens individually using the button next to their name. Legacy tokens remain valid and appear as Existing API token.

Send the token in the `Authorization: Bearer` header. Keep it in a protected secret store or file. A deployment administrator can configure a separate Grafana service token so revoking or replacing a personal token leaves the monitoring connection intact.

## Read JSON or metrics

| Endpoint | Contents |
| --- | --- |
| `GET /?page=api&format=json` | Version, account and currency, unit labels, aggregate statistics, and individual fill-ups |
| `GET /?page=api&format=metrics` | Prometheus text format with aggregate and per-vehicle statistics, individual fill-ups, the last fill-up timestamp, and an anomaly count |

Either endpoint accepts optional `from` and `to` in inclusive `YYYY-MM-DD` format, and `car_id` for a specific vehicle owned by the account. Read the vehicle ID from `car_id` on a fill-up in the JSON response. With no filters, the response contains lifetime data. Interval measurements are attributed to the ending fill-up.

The JSON response (not the metrics) and the fill-up export also accept fill-up filters:

| Parameter | Meaning |
| --- | --- |
| `station_id` | One station owned by the account |
| `fuel_type` | The vehicle's fuel type: `petrol`, `diesel`, `lpg`, `hybrid`, `electric` or `other` |
| `flag` | `alert` (an open fuel economy alert), `estimated` (estimated tank level or odometer), `gifted` (zero price) or `paid` |
| `min_volume`, `max_volume` | Fuel added, inclusive |
| `min_price`, `max_price` | Price per unit, inclusive |
| `min_total`, `max_total` | Total paid in the account currency, inclusive |
| `range_units` | Units of the volume and price ranges: `metric` (litres, price per litre; default), `us` or `uk` (gallons, price per gallon) |

Ranges compare values rounded as the web history shows them: volume and total to 2 decimals, price to 3. A filtered-out fill-up still counts as its vehicle's previous reading, so the distance and economy of the remaining fill-ups do not change, and the statistics cover only the remaining fill-ups. The response's `filters` object echoes the filters the server applied; servers without filter support omit it and ignore the parameters. Invalid filters return HTTP 400 with an `error` message. The Prometheus metrics ignore these filters.

API units are kilometers, liters, liters per 100 kilometers, and days. Monetary amounts are in the account's currency, and unit prices are per liter. Display preferences affect the website and downloads. API values stay in these canonical units. JSON uses `null` for unavailable calculated measurements, and Prometheus omits those samples.

Example using Bash. The token is read without echoing it and provided to curl over stdin. Replace fuel.example.com with your deployment address.

```bash
read -r -s -p 'Fuel Log API token: ' FUEL_LOG_TOKEN
printf '\n'
curl --fail --silent --show-error --config - \
  'https://fuel.example.com/?page=api&format=json&from=2026-01-01&to=2026-01-31' <<EOF_HEADER
header = "Authorization: Bearer ${FUEL_LOG_TOKEN}"
EOF_HEADER
unset FUEL_LOG_TOKEN
```

An invalid or missing token returns `401`. An invalid date range or unsupported format returns `400`.

## Scrape from Prometheus

Create a separate token on the Prometheus host and store it in a protected file readable by the Prometheus service user. This example assumes the service group is `prometheus`.

```sh
sudo install -m 0640 -o root -g prometheus /dev/null /etc/prometheus/fuel-log.token
openssl rand -hex 32 | tr -d '\n' | sudo tee /etc/prometheus/fuel-log.token >/dev/null
sudo sha256sum /etc/prometheus/fuel-log.token
```

As a database administrator, save the hex hash for the account you want to monitor. To revoke the service token, set `grafana_token_hash` to `NULL` for that account.

```sql
UPDATE profiles
SET grafana_token_hash = 'HEX_HASH_FROM_SHA256SUM'
WHERE id = (SELECT id FROM auth.users WHERE username = 'MONITORED_USERNAME');
```

Configure a job to scrape the metrics endpoint every 30 seconds.

```yaml
scrape_configs:
  - job_name: fuel-log
    scrape_interval: 30s
    metrics_path: /
    params:
      page: [api]
      format: [metrics]
    authorization:
      type: Bearer
      credentials_file: /etc/prometheus/fuel-log.token
    static_configs:
      - targets: [fuel.example.com:80]
```

Use the Prometheus data source in Grafana. Aggregate samples have `car_id="all"`. Use a numeric `car_id` label for one vehicle. The following queries can populate dashboard stat panels.

```promql
fuel_log_avg_distance_km{job="fuel-log", car_id="all"}
fuel_log_avg_days{job="fuel-log", car_id="all"}
fuel_log_avg_consumption{job="fuel-log", car_id="all"}
fuel_log_total_paid{job="fuel-log", car_id="all"}
```

The per-fill series use the `fuel_log_fill_` prefix and identify each fill-up by `fill_id`, vehicle, station, and date. `fuel_log_fill_timestamp_seconds` gives the actual fill-up date as a Unix timestamp. Scrape times reflect when Prometheus received the values.


## Metric catalog

Aggregate names below have the `fuel_log_` prefix. They are current snapshots (gauges), not monotonically increasing counters; do not apply `rate()` to spending or lifetime totals. Labels identify the user, currency and vehicle (`car_id="all"` for combined figures).

| Suffix | Meaning |
| --- | --- |
| fill_count | Number of selected fill-ups |
| total_liters | Fuel added, including gifts |
| total_paid | Sum of receipt totals |
| distance_km | Distance between recorded fill-ups |
| avg_distance_km | Average interval distance |
| avg_days | Average days between visits |
| avg_consumption | Distance-weighted litres/100 km |
| best_consumption / worst_consumption | Lowest/highest valid litres/100 km |
| avg_price_per_liter | Spending divided by paid litres; excludes zero-price litres |
| cost_per_km | Cost-per-distance estimate |

Per-fill metrics have prefix `fuel_log_fill_`, with suffixes `liters`, `total_paid`, `price_per_liter`, `odometer_km`, `tank_before_liters`, `tank_before_percent`, `calculated_distance_km`, `calculated_consumption_l_100km` and `timestamp_seconds`. Labels include `fill_id`, `date`, `car_id`, `car`, `station`, `user` and `currency`.

Monthly metrics have prefix `fuel_log_month_`: `total_liters`, `total_paid`, `distance_km`, `avg_consumption`, `fill_count`, with a `month` label. Station metrics are `fuel_log_station_total_paid` and `fuel_log_station_total_liters`. `fuel_log_last_fill_timestamp_seconds` reports the most recent selected fill-up. `fuel_log_anomaly_count` counts active undismissed notices.

Maintenance metrics: `fuel_log_maintenance_tasks` counts tasks by `status` (`ok`, `soon`, `overdue`, `unknown`). For each task, `fuel_log_maintenance_status` is 0 (ok), 1 (due soon) or 2 (overdue), and `fuel_log_maintenance_remaining_km` and `fuel_log_maintenance_remaining_days` report what is left (negative when overdue; omitted when the task has no distance or time interval). They carry `car_id`, `car`, `task_id` and `task` labels and ignore the date range. A Grafana alert rule such as `max(fuel_log_maintenance_status) >= 1` sends a notification when any task is due soon.

The monthly series cover complete months touched by the requested range, while aggregate and per-fill series follow the exact date range. Anomaly count uses full available vehicle history. Stations with identical names share the station label, so use distinct station names for unambiguous monitoring. Per-fill series grow with history size; size Prometheus retention accordingly.

The JSON object contains `version`, `user`, `currency`, `units`, `statistics`, and `fillups`. Each fill-up includes its identifiers, date, recorded canonical measurements and calculated interval fields. Personal tokens can also change data through the endpoints below. There is no pagination. Avoid placing bearer tokens in URLs. Responses are not cached by the app.

Import [grafana-dashboard.json](grafana-dashboard.json). Select your Prometheus data source and adjust the job/account selectors. Monetary panel labels must match the monitored account's currency. A different currency setting does not convert historical spending.

The example dashboard uses `MONITORED_USERNAME` as a placeholder. Replace it with the account to monitor before importing. Replace the example application URL as well.

## Native fill-up entry

`GET /?page=api&resource=fill-form` returns owned cars (including capacity/metering), stations, currency and defaults (preferred or latest vehicle/station and latest price).

`POST /?page=api&resource=fillups` accepts a personal bearer token and `Content-Type: application/json`. Send `car_id`, `station_id`, `filled_at` (YYYY-MM-DD), `volume` (litres), `price` (currency/litre), `odometer` (km), and `tank_level` (percent before filling, defaults to zero). Optional `reported_consumption` uses L/100 km for supported vehicles. The server calculates total paid and tank volume and checks ownership and odometer chronology. Success returns HTTP 201 with `id`; validation errors return 422, invalid JSON 400, wrong content type 415, and service-token writes 403. Requests are not automatically retried; after an uncertain network failure check history before resubmitting.

### Delete a fill-up

`DELETE /index.php?page=api&resource=fillups&id=123` requires a personal bearer token. No request body is needed. Only records belonging to that account can be deleted. Success returns HTTP 200 with `{"deleted":123}`. Invalid IDs return 400; missing or other-account records return 404; service tokens return 403. Deletion is permanent. Subsequent statistics are calculated from the remaining records.

### Edit a fill-up

`PUT /index.php?page=api&resource=fillups&id=123` takes the same JSON body as `POST`, in the same canonical units, and replaces the stored values. Send every field, including `tank_level`; optional `estimated_odometer` (`1` or `0`, default `0`) marks an estimated odometer reading. Success returns HTTP 200 with `id`. Validation errors, including odometer readings that conflict with the vehicle's other fill-ups, return 422; missing or other-account records return 404.

`GET /?page=api&resource=fill-form` also returns `history`: an object keyed by vehicle ID with each earlier fill-up's `date` and odometer `km`, oldest first, so clients can estimate the odometer from the average distance per day as the web form does.

## Vehicles and stations

| Request | Result |
| --- | --- |
| `GET /?page=api&resource=cars` | `{"cars": [...]}` with `id`, `name`, `tank_capacity_liters`, `vehicle_type`, `fuel_type`, `make`, `model`, `model_year`, `engine`, `registration`, `fuel_metering` and `fill_count` |
| `POST /index.php?page=api&resource=cars` | Creates a vehicle; HTTP 201 with `id` |
| `PUT /index.php?page=api&resource=cars&id=7` | Replaces a vehicle; HTTP 200 with `id` |
| `GET /?page=api&resource=stations` | `{"stations": [...]}` with `id`, `name`, `location` and `fill_count` |
| `POST /index.php?page=api&resource=stations` | Creates a station; HTTP 201 with `id` |
| `PUT /index.php?page=api&resource=stations&id=3` | Replaces a station; HTTP 200 with `id` |

Vehicle bodies use the web form's fields: `name` (required, up to 100 characters), `capacity` (litres, required), `vehicle_type` (`car`, `moped`, `motorcycle`, `truck`, `van` or `other`), `fuel_type` (`petrol`, `diesel`, `lpg`, `hybrid`, `electric` or `other`), optional `make`, `model`, `model_year`, `engine` and `registration`, and `fuel_metering` (`true` when the vehicle reports its own economy). Station bodies take `name` (required) and optional `location`. `PUT` replaces every field, so send the complete record; omitted text fields become empty. As in the web app, vehicles and stations cannot be deleted.

## Preferences

`GET /?page=api&resource=settings` returns `currency`, `language`, `theme`, `preset`, `units` (`distance`, `volume`, `economy`, `price` codes), `default_car_id`, `default_station_id`, and the available `presets` and `unit_options`.

`PUT /index.php?page=api&resource=settings` saves all preferences at once and returns the stored values. Send `currency` (three letters), `language` (`en` or `pl`), `theme` (`system`, `light` or `dark`), `preset` (`metric`, `us`, `uk` or `custom`), the four unit codes when `preset` is `custom`, and `default_car_id` and `default_station_id` (empty for "use last fill-up"). These preferences affect the website and downloads; API values stay in canonical units.

## Tokens

| Request | Result |
| --- | --- |
| `GET /?page=api&resource=tokens` | `tokens` (each with `id`, `name`, `created_at` and `current`, true for the token making the request), plus `legacy` and `legacy_current` for an older account-level token |
| `POST /index.php?page=api&resource=tokens` | Body `{"name": "Laptop"}`; HTTP 201 with `id` and the new `token`, which is shown only in this response |
| `DELETE /index.php?page=api&resource=tokens&id=5` | Revokes a token (`id=legacy` revokes the older account token); 404 when it does not exist |

A client can revoke the token it is using; later requests then return 401.

## Fuel economy alerts

`GET /?page=api&resource=alerts` returns the active (not dismissed) alerts shown in the web history: `fill_id`, `car_id`, `car_name`, `station_name`, `filled_at`, `previous_fill_id`, `current_economy` and `avg_economy` (L/100 km), `interval_days` and `avg_days`, `suspected_missing`, `suggested_percent` and `suggested_liters` (null when no tank level can be suggested), and a `fingerprint` of the vehicle's history.

`POST /index.php?page=api&resource=alerts&id=FILL_ID` with `{"action": "dismiss" | "apply", "fingerprint": "..."}` dismisses the alert or applies the suggested tank level. If the vehicle's history changed since the alerts were read, the fingerprint no longer matches and the request returns 422; read the alerts again. `POST /index.php?page=api&resource=recalculate` (no body) shows all dismissed alerts again.

## Maintenance

`GET /?page=api&resource=maintenance` returns `tasks`, most urgent first, plus the due-soon leads `soon_km` and `soon_days`. Each task has `id`, `car_id`, `car_name`, `name`, `interval_km` and `interval_months` (either may be null), `notes`, and the values the server calculates: `last_done_at`, `last_done_km`, `current_km` and `current_km_date` (the vehicle's latest fill-up reading, or the last service reading if higher), `due_km`, `remaining_km`, `due_date`, `remaining_days` and `status` (`overdue`, `soon`, `ok` or `unknown`). `history` lists the service records, newest first: `id`, `done_at`, `odometer_km`, `cost` and `notes`. The newest record is the "last done" baseline.

A task is **overdue** once the due distance or date is reached, and **due soon** within the smaller of 1,000 km and 10% of the distance interval, or the smaller of 30 days and 10% of the time interval (at least one day). Months are added by calendar, clamped to the end of shorter months (31 January + 1 month = 28 or 29 February).

| Request | Body | Result |
| --- | --- | --- |
| `POST /index.php?page=api&resource=maintenance` | `car_id`, `name` (up to 100 characters), `interval_distance` (km) and/or `interval_months` (1–600), optional `notes`, `last_done_at` (YYYY-MM-DD, not in the future) and `odometer` (km; required with a distance interval) | 201 with `id`. Also records the first service record. |
| `PUT /index.php?page=api&resource=maintenance&id=ID` | `car_id`, `name`, intervals and `notes` (history is unchanged) | 200 with `id` |
| `DELETE /index.php?page=api&resource=maintenance&id=ID` | none | 200; deletes the task and its history |
| `POST /index.php?page=api&resource=maintenance-done&id=ID` | `done_at`, `odometer` (km; required with a distance interval), optional `cost` (account currency) and `notes` | 201 with the record `id` |
| `DELETE /index.php?page=api&resource=maintenance-log&id=RECORD_ID` | none | 200. A task's only record cannot be deleted (422). |

Missing or other-account tasks and records return 404.

## Download fill-ups

`GET /?page=api&resource=export&format=csv` returns the same file as the web history's download menu. `format` is `csv`, `xlsx`, `txt`, `docx` or `json`. Optional `from`, `to`, `car_id` and `sort` (`date_desc`, `date_asc`, `distance_desc`, `economy_asc`, `economy_desc` or `paid_desc`) filter and order the rows, the fill-up filters above (`station_id`, `fuel_type`, `flag`, the ranges and `range_units`) narrow them, and `lang` (`en` or `pl`) chooses the column headings (default: the account language). Values use the account's display units and currency. Invalid formats, dates or filters return 400. Servers that apply the fill-up filters send the response header `X-Fuel-Log-Filters: 1`.

## Errors

Write requests need a personal token (service tokens get 403) and, except `DELETE` and `recalculate`, a JSON object body with `Content-Type: application/json` (415 otherwise, 400 for invalid JSON). Unknown resources return 404 and unsupported methods 405 with an `Allow` header. Validation errors return 422 with an `error` message in English. Requests are never retried automatically by the bundled clients.

