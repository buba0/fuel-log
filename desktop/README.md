# Fuel Log Desktop (Java Swing)

A native desktop client for a Fuel Log server, written in plain Java with Swing and the **Nimbus** look and feel. It uses **no third-party libraries** and no build tool: a JDK is all you need to build and run it. It is written to run on Linux, Windows and macOS. So far it has been built and tested on Linux (OpenJDK 21) only. The Windows and macOS code paths, such as the Windows token-file access list, have not been run yet.

Like the [iOS companion](../ios/README.md), it is a client for your existing server. It reads and writes your account through the [Fuel Log API](../docs/API.md) using a personal API token. It does not connect to MySQL directly.

![Dashboard](docs/dashboard.png)

## Contents

- [Requirements](#requirements)
- [Build](#build)
- [Run](#run)
- [Connect to your server](#connect-to-your-server)
- [Features](#features)
- [Keyboard shortcuts](#keyboard-shortcuts)
- [Settings and token storage](#settings-and-token-storage)
- [Security notes](#security-notes)
- [Limitations](#limitations)
- [Tests](#tests)
- [Source layout](#source-layout)
- [How it talks to the server](#how-it-talks-to-the-server)
- [Troubleshooting](#troubleshooting)

## Requirements

- **JDK 17 or newer** to build. Any Java 17+ runtime can run the jar. Tested with OpenJDK 21.
- A Fuel Log server whose release includes the native fill-up API (`resource=fill-form` and `resource=fillups`). This is the same server version the iOS app needs. With an older server you can still view data, but you cannot add fill-ups.
- A personal API token from the web app (**Preferences → API access → Create API token**). Grafana service tokens are read-only and cannot add or delete fill-ups.

## Build

Linux and macOS:

```sh
cd desktop
./build.sh            # produces build/fuel-log-desktop.jar
./build.sh test       # builds and runs the unit tests
```

Windows (cmd.exe, not PowerShell), from the `desktop` folder:

```bat
mkdir build\classes
dir /s /b src\*.java > build\sources.txt
javac --release 17 -encoding UTF-8 -d build\classes @build\sources.txt
jar --create --file build\fuel-log-desktop.jar --main-class fuellog.FuelLogDesktop -C build\classes .
```

On Windows, use a checkout path without spaces, because `javac` reads the argument file literally. The script compiles with `-Xlint:all -Werror`, so any compiler warning fails the build. Only Swing's `serial` lint is excluded. The output folder `desktop/build/` is ignored by Git.

## Run

```sh
java -jar desktop/build/fuel-log-desktop.jar
```

Options:

| Option | Effect |
| --- | --- |
| `--version` | Print the version and exit |
| `--help` | Print usage and the settings folder location |

The `FUEL_LOG_DESKTOP_HOME` environment variable overrides the settings folder. Use it to keep several profiles or a portable install, for example `FUEL_LOG_DESKTOP_HOME=./profile java -jar fuel-log-desktop.jar`.

To create a desktop shortcut, point it at `java -jar /path/to/fuel-log-desktop.jar`. On Windows you can use `javaw` instead of `java` so that no console window opens.

## Connect to your server

On first start the **Connect account** dialog opens automatically. You can reopen it later from **File → Connection settings…**.

1. **Address**: the URL you use for the web app, for example `https://fuel.example.com/`. If the app is served under a sub-path, include it (`https://example.com/fuel/`). Leave out any `?page=…` part.
2. **Personal token**: paste the 64-character token from the web app's Preferences.
3. Choose **Test and save**. The app makes one test request first. It saves the address and token only if the server accepts the token.

Address rules (the same as the iOS app):

- **HTTPS** is required for public hosts.
- Plain **HTTP** is accepted only for local hosts: private IPv4 ranges (`10/8`, `172.16/12`, `192.168/16`), `localhost`, names ending in `.local` or `.home`, and single-label names such as `http://fuelserver/`.
- Addresses containing a user name, password, query string or fragment are rejected.

To replace a saved token, paste a new one in the same dialog. Leave the field empty to keep the current token. This works only while the address is unchanged: if you change the address, you must paste a token again, so a saved token is never sent to a different server. **File → Disconnect** deletes the saved token from this computer.

## Features

### Dashboard

- **Overview cards**: fuel added, total spent, distance, distance-weighted average economy, number of fill-ups, average price per unit (paid fuel only), cost per distance, and time since the last fill-up.
- **Between fill-ups**: average distance and interval in days, plus best and worst economy.
- **Fuel economy chart**: one coloured series per vehicle, with a legend. Hover over a point to see the vehicle, date, economy and station. Click a point to open that fill-up. The axis title shows which direction is better (lower L/100 km, higher mpg).

### Filters (toolbar)

- **Period**: Lifetime, Last 30, 90 or 365 days. This is sent to the server as `from=YYYY-MM-DD`, so all statistics are recalculated on the server exactly as on the web dashboard.
- **Vehicle**: All vehicles or one vehicle (`car_id`). The list comes from your account's vehicles.

Both filters apply to the Dashboard and Fill-ups tabs. The selected period is remembered between runs.

### Fill-ups tab

- A sortable table: date, vehicle, station, fuel, price per unit, total, odometer, and calculated distance and economy. Click a column header to sort. Newest entries are first by default.
- **Search** filters by vehicle or station name as you type.
- **Details…** (or double-click, or Enter) opens the fill-up details: measurements, tank level before filling, vehicle-reported economy when recorded, and distance, economy and days since the previous fill-up.
- From the details you can **Delete fill-up…** or **Show only this vehicle**, which sets the vehicle filter.
- **Delete…** (or the Delete key) asks for confirmation, then permanently deletes the record on the server and reloads the statistics.

### Add fill-up

![Add fill-up](docs/add-fill-up.png)

**Add fill-up…** (Ctrl+N) opens a form that loads your vehicles, stations and defaults from the server: your preferred or latest vehicle and station, and the latest price.

- Fields: vehicle, station, date, fuel added, price per unit, odometer, fuel level before filling (0–100% slider), and vehicle-reported economy. The economy field appears only for vehicles that have fuel metering enabled.
- The total is calculated as you type. The litres remaining before filling are shown from the vehicle's tank capacity.
- Decimal commas and points are both accepted (`40,5` or `40.5`).
- Enter a price of zero for gifted fuel.
- Values are converted from your display units to km, litres and L/100 km before they are sent. The server recalculates the total and checks the odometer against your other fill-ups for that vehicle. If it rejects the entry, for example because of an odometer conflict, its message appears in the form and nothing is saved.
- The request is **never retried automatically**. If the connection drops after sending, the app warns that the fill-up may or may not have been saved. Refresh before you try again, so you do not create a duplicate.

### Units and language

- **View → Units**: Metric (km, L, L/100 km), US (mi, US gal, mpg US) or UK (mi, UK gal, mpg UK). This is a display setting only: the server always stores metric values. Changing it updates the screen immediately.
- **View → Language**: System, English or Polski. The window reopens in the chosen language. Numbers and dates follow the language's conventions. Error messages from the server are translated too when a translation is known.
- The app's settings are separate from your web account preferences.

![Polish with US units](docs/dashboard-pl-us.png)

## Keyboard shortcuts

Press **F1** (Help → Keyboard shortcuts) for this list inside the app. On macOS, use ⌘ wherever this table says Ctrl.

**Main window**

| Keys | Action |
| --- | --- |
| Ctrl+N | Add fill-up |
| F5 or Ctrl+R | Refresh |
| Ctrl+1 / Ctrl+2 | Dashboard / Fill-ups tab |
| Ctrl+F | Fill-ups tab with the cursor in the search field |
| Ctrl+G | Move keyboard focus to the chart |
| Ctrl+P | Open the Period list (arrow keys, then Enter) |
| Ctrl+E | Open the Vehicle list |
| Ctrl+0 | Show all vehicles |
| Ctrl+, | Connection settings |
| F1 | Keyboard shortcuts |
| Ctrl+Q | Exit |
| Alt+underlined letter | Open a menu, press a button or jump to a form field |

Every menu, menu item, button and form label has an underlined letter. These are assigned automatically (`Mnemonics.java`) so they stay unique in every language.

**Chart** (click it, press Tab until it has a blue frame, or use Ctrl+G)

| Keys | Action |
| --- | --- |
| ← → or ↑ ↓ | Previous / next point; its details appear next to it |
| Home / End | First / last point |
| Enter or Space | Open that fill-up |
| Esc | Hide the point details |

**Fill-ups table and search**

| Keys | Action |
| --- | --- |
| Enter | Open details |
| Delete or Backspace | Delete the selected fill-up (asks first) |
| Ctrl+C | Copy the selected row (tab-separated) |
| Esc in search | Clear the search; press again to move to the table |
| ↓ or Enter in search | Move to the table |

**Dialogs**

| Keys | Action |
| --- | --- |
| Enter, Ctrl+Enter or Ctrl+S | Save (Add fill-up, Connection settings) |
| Esc | Cancel or close |
| Delete or Backspace | Delete this fill-up (Details dialog, asks first) |
| Ctrl+C / Ctrl+X / Ctrl+V / Ctrl+A | Copy, cut, paste, select all in any text field |

Every text field also has a right-click menu with **Cut**, **Copy**, **Paste** and **Select All**. In the token field, Copy and Cut are always disabled so the token cannot be copied back out.

Nimbus binds its keys to Ctrl only, so on macOS ⌘ shortcuts would otherwise do nothing in text fields and tables. At startup the app adds a ⌘ copy of every Ctrl key binding (`TextEditing.java`).

## Settings and token storage

Settings are stored in a per-user folder:

| OS | Folder |
| --- | --- |
| Linux and other Unix | `$XDG_CONFIG_HOME/fuel-log-desktop`, normally `~/.config/fuel-log-desktop` |
| macOS | `~/Library/Application Support/FuelLogDesktop` |
| Windows | `%APPDATA%\FuelLogDesktop` |
| Any | `$FUEL_LOG_DESKTOP_HOME` if set |

Files:

- `settings.properties`: server address, units, language, selected period and window position. It contains no secrets.
- `token`: the API token on its own. On Linux and macOS the folder is created with mode `0700` and the file with `0600`, so only your user can read them. On Windows the file's access list is reduced to a single full-control entry for your account. The token is written to a temporary file and moved into place, so an interrupted save cannot leave a half-written token.

**Why not the system keychain?** Java has no built-in, cross-platform keychain API, and using one would need native code or a third-party library. The token is therefore protected by file permissions, which is the same approach SSH keys and most CLI tools use. Anyone with administrator access, or with access to your user account or its backups, can read it. If that is a concern, revoke the token in the web app (Preferences → API access), or use **File → Disconnect** when you are done.

## Security notes

- The token is sent only in the `Authorization: Bearer` header, never in URLs, and only to the configured server.
- **Redirects are never followed.** A redirect, such as http→https or a missing trailing slash, is reported as an error, so the token is never sent to another address. Fix the address instead.
- TLS certificates are validated by the Java runtime. There is no option to skip validation. For a private CA, import its certificate into the Java trust store, or run Java with `-Djavax.net.ssl.trustStore=…`.
- The token field masks its input, and the token is never written to logs or to `settings.properties`.
- Requests time out after 20 seconds, and connecting times out after 10 seconds.
- Responses from an older request are discarded if a newer one has started, so quickly changing filters can never show stale data.

## Limitations

This version does not:

- edit existing fill-ups, or manage vehicles, stations, preferences or API tokens
- review anomaly alerts
- export files
- work offline: data is kept in memory only, and nothing is cached on disk.

Use the web app for these.

## Tests

```sh
cd desktop
./build.sh test
```

The test runner (`test/fuellog/Tests.java`) uses no libraries and covers:

- the JSON parser and writer: escapes, surrogate pairs, malformed input, depth limit, round trip
- reading API rows, including PDO's numbers-as-strings
- decimal input parsing with commas and points
- unit conversions and their round trips for metric, US and UK
- server address validation (local versus public, HTTP versus HTTPS, credentials and query strings)
- settings and token persistence, file permissions and token format checks
- the Polish translation table, including matching `%d`/`%s` placeholders.

**End-to-end API tests** run against a real server when you set two environment variables. Use a **disposable test account**: the tests create a fill-up, check that the server rejects an odometer conflict (422), delete the fill-up, and check the 404 and 401 responses.

```sh
FUEL_LOG_TEST_URL=http://127.0.0.1:8080/ FUEL_LOG_TEST_TOKEN=… ./build.sh test
```

To set up a throwaway server, follow the [deployment guide](../docs/DEPLOYMENT.md) or the development instructions in the [main README](../README.md). Then create a user with one vehicle and one station, and a personal token.

## Source layout

All sources are in `src/fuellog/` (one package, about 3,000 lines):

| File | Purpose |
| --- | --- |
| `FuelLogDesktop.java` | Entry point: command-line options, Nimbus setup, global error handler |
| `MainWindow.java` | Frame, menus, toolbar filters, tabs, status bar, background refresh and delete |
| `DashboardPanel.java` | Statistic cards and chart container |
| `EconomyChart.java` | Java2D economy chart with tooltips, legend and click-to-open |
| `FillupsPanel.java` | Table model, sorting, search, keyboard actions |
| `DetailsDialog.java` | Read-only fill-up details |
| `AddFillDialog.java` | New fill-up form, validation and unit conversion |
| `ConnectionDialog.java` | Server and token entry with a connection test |
| `ApiClient.java` | HTTP client (`java.net.http`), URL building, error mapping, address rules |
| `Json.java` | Small RFC 8259 JSON parser and writer |
| `Row.java` | Typed access to API objects (numbers may arrive as strings) |
| `Units.java` | Metric, US and UK conversions |
| `Config.java` | Settings file and owner-only token file |
| `Fmt.java` | Locale-aware formatting and lenient decimal parsing |
| `Form.java` | Two-column dialog layout helper |
| `Mnemonics.java` | Automatic, unique Alt+letter mnemonics for menus, buttons and form labels |
| `Shortcuts.java` | Help → Keyboard shortcuts (F1) reference |
| `TextEditing.java` | ⌘ clipboard shortcuts on macOS and the right-click Cut/Copy/Paste menu |
| `Icons.java` | App icon drawn in code (no image resources) |
| `I18n.java` | English strings with a Polish translation table |

Network calls run on `SwingWorker` background threads. The UI is only touched on the event dispatch thread.

To add a translation, add a `Map.entry("English text", "Polish text")` line to `I18n.java`. The tests check that `%d` and `%s` placeholders match.

## How it talks to the server

| Action | Request |
| --- | --- |
| Load dashboard and table | `GET /?page=api&format=json[&from=YYYY-MM-DD][&car_id=N]` |
| Load the vehicle list and the add-form defaults; test the connection | `GET /?page=api&resource=fill-form` |
| Add a fill-up | `POST /?page=api&resource=fillups` with `Content-Type: application/json` and a body of `car_id`, `station_id`, `filled_at`, `volume` (L), `price` (per L), `odometer` (km), `tank_level` (%) and optional `reported_consumption` (L/100 km) |
| Delete a fill-up | `DELETE /index.php?page=api&resource=fillups&id=N` |

The delete request targets `index.php` explicitly, as the iOS app does, so web servers that only route GET and POST to the directory index still reach the app. Field definitions and status codes are in [API.md](../docs/API.md).

## Troubleshooting

| Message | What to check |
| --- | --- |
| Can't paste the token | Use right-click → **Paste**, or Ctrl+V (⌘V on macOS). Versions before 1.0.1 had no right-click menu and ignored ⌘V on macOS. |
| *Your API token was rejected* | The token was revoked or mistyped. Create a new token in the web app and paste it in Connection settings. |
| *The server tried to redirect the request* | Use the final address, for example `https://` instead of `http://`, or add a trailing `/` or the sub-path. |
| *Use HTTPS for non-local servers* | Plain HTTP is accepted only for LAN addresses. Use HTTPS, or a local name such as `*.home` or `*.local`. |
| *Server returned HTTP 404/500…* | The address does not point at Fuel Log, or the server has an error. Open the same address in a browser. |
| *Update the server to support native fill-up entry* | Deploy a server release that includes the native fill-up API, and apply its migrations. |
| *Could not reach the server* | DNS, firewall, VPN or a certificate problem. The detail after the colon comes from Java. |
| The window is tiny or blurry on a HiDPI screen | Run with `-Dsun.java2d.uiScale=2` (Linux) or set the display scaling for `java.exe` (Windows). |
