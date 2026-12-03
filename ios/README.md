# Fuel Log for iOS

A native SwiftUI app for iPhone and iPad (iOS 17 or later) that connects to your Fuel Log server through its API. It covers everything the web and desktop apps do, with Swift Charts, fluid animations and haptics. No web views are used.

## Features

| Tab | What you can do |
| --- | --- |
| **Overview** | Total spent, fuel and distance at a glance for the chosen timeframe (lifetime, 30/90/365 days, this year or custom dates) and vehicle. Economy, monthly spending and price charts (tap a point to inspect it, tap again for details), eight statistics tiles, recent fill-ups, and shortcuts to alerts, due service and fuel prices. |
| **Fill-ups** | History grouped by month with monthly totals, search, the web's six sort orders, and filters: station, fuel type, kind of fill-up (alert, estimated, gifted, paid) and ranges for amount, price and total. Swipe to edit or delete, swipe right to show one vehicle, long-press for a preview. Export the current view as CSV, Excel, JSON, text or Word and share it. |
| **Add or edit a fill-up** | Defaults to the preferred or last vehicle, station and price. Live total, a drag-to-set tank gauge, the odometer estimate from driving history (as on the web), the previous reading, and the vehicle-reported economy for vehicles that report it. |
| **Fill-up details** | Every measurement, economy compared with the average and the vehicle-reported value, the alert for that fill-up, edit and delete. |
| **Garage** | Add and edit vehicles (type, fuel type, tank capacity, make, model, year, engine, registration, economy reporting) and stations. Set the default vehicle or station from the context menu. Like the web app, vehicles and stations cannot be deleted. |
| **Service** | Maintenance tasks by distance, time or both, with progress rings and overdue/due-soon/on-track status. Mark a task done (date, odometer, cost, notes), edit or delete tasks, and delete service records. |
| **Settings** | App language (System, English, Polski), account preferences (currency, account language, theme, unit presets or custom units, default vehicle and station), API tokens (create with one-time copy, revoke), fuel economy alerts (dismiss, apply the suggested tank level, recalculate), fuel prices, export, connection and disconnect. |

Values use the account's display units everywhere (km or mi, L or US/UK gal, L/100 km, mpg or km/L), converted with the server's exact factors. Animations follow **Reduce Motion**, text follows Dynamic Type, and the account theme (system, light or dark) also applies to the app.

**Explore the demo** on the welcome screen to try every feature with sample data that stays on the device. The UI tests and screenshots use the same demo.

## Install on your iPhone

1. Open `ios/FuelLog.xcodeproj` in Xcode 16 or later.
2. In Signing & Capabilities, choose your Personal Team and a unique bundle identifier.
3. Connect your iPhone, enable Developer Mode when prompted, select it and press Run.
4. In the web app, open Preferences → API access and create a personal API token. In the app, choose **Connect your server**, enter the server address and paste the token.

The app checks the address and token before saving them. The token is stored in a device-only Keychain item, never in preferences. Disconnecting removes it.

## Security

- HTTPS is required, except for local hostnames (`.local`, `.home`, names without dots) and private IPv4 addresses.
- Redirects are refused, so the token is never forwarded to another address. Certificate checks are never bypassed.
- Requests are not retried automatically. If the connection fails while saving, check the history before trying again to avoid a duplicate.

### HTTP servers on your local network

The default transport policy allows local networking without disabling App Transport Security globally. If iOS still blocks a local hostname, set up a private exception:

1. Copy `FuelLog/Info.plist` to the gitignored `FuelLog/Info.local.plist`.
2. Add only that hostname under `NSAppTransportSecurity → NSExceptionDomains`, with `NSExceptionAllowsInsecureHTTPLoads = YES`.
3. Create the gitignored `Local.xcconfig` containing `FUEL_LOG_INFO_PLIST = FuelLog/Info.local.plist`.
4. Rebuild.

Keep private hostnames in these ignored files.

## Languages

The app is in English and Polish. Choose the app language in Settings; it is separate from the account language, which the website and downloads use. Server messages are translated with the same tables as the web and desktop apps. To refresh the shared table after changing those apps, run:

```sh
php ios/tools/polish-strings.php
```

## Development

The project uses Xcode 16 folder-synchronized groups, so new Swift files in `FuelLog/`, `FuelLogTests/` and `FuelLogUITests/` are included without editing the project file.

| Folder | Contents |
| --- | --- |
| `FuelLog/Core` | Models, unit conversion, filters, API client, translations. Foundation only. |
| `FuelLog/Mock` | `DemoServer`, an in-memory implementation of the Fuel Log API used by the demo, tests and screenshots |
| `FuelLog/Model` | `AppModel`, the observable app state |
| `FuelLog/Views` | SwiftUI screens and shared components |
| `FuelLogTests` | Unit tests for decoding (captured server responses), units, filters, URLs and the demo server |
| `FuelLogUITests` | End-to-end flows: onboarding, add/edit/delete, filters and export, garage, service, alerts, tokens, units and Polish |

Launch arguments for testing:

| Argument | Effect |
| --- | --- |
| `-demo` | Start in the demo |
| `-fast` | Shorter demo network delay |
| `-reset` | Forget the saved server and view settings |
| `-appLanguage pl` | Interface language |

The **iOS** GitHub Actions workflow builds the app, runs the unit and UI tests on an iPhone simulator, and uploads the screenshots and a screen recording of the test run.
