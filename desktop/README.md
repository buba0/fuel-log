# Fuel Log Desktop (Java Swing)

A native desktop client for a Fuel Log server, written in plain Java with Swing and the **Nimbus** look and feel. It uses **no third-party libraries** and no build tool: a JDK is all you need to build and run it. It runs on Linux, Windows and macOS. GitHub Actions builds it and runs the unit tests on all three, including the Windows token-file access list check. The full end-to-end API tests and manual GUI testing have been done on Linux (OpenJDK 21).

Like the [iOS companion](../ios/README.md), it is a client for your existing server. It reads and writes your account through the [Fuel Log API](../docs/API.md) using a personal API token. It does not connect to MySQL directly.

It covers everything the web app does: fill-ups (add, edit, delete, export), vehicles, stations, fuel prices, fuel economy alerts, maintenance reminders (since 1.3.0), account preferences and API tokens. These features need a server that includes the matching API (the same release as this app). With an older server the dashboard, fill-up list, adding and deleting still work, and the newer features show *This feature needs a newer Fuel Log server*.

![Dashboard](docs/dashboard.png)

## Contents

- [Install](#install)
- [Updates](#updates)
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

## Install

Ready-made packages include their own Java runtime, so you do not need to install Java. They are built by the [Desktop packages](../.github/workflows/desktop.yml) workflow. Download them from the repository's **Releases** page (tags `desktop-v<version>`), or from the artifacts of a workflow run.

| Platform | File | Notes |
| --- | --- | --- |
| Windows 10/11 (x64) | `Fuel-Log-<version>.msi` | Installs for the current user only, so no administrator rights are needed. Adds a Start menu entry and, if you choose, a desktop shortcut. A newer `.msi` replaces the older version. |
| Windows (portable) | `Fuel-Log-<version>-windows.zip` | Unzip anywhere and run `Fuel Log\Fuel Log.exe`. |
| macOS 12+ on Apple silicon | `Fuel-Log-<version>-arm64.dmg` | Open the disk image and drag **Fuel Log** to Applications. If a release has no Apple silicon image, use the Intel one, which runs under Rosetta. |
| macOS 12+ on Intel | `Fuel-Log-<version>-x64.dmg` | Same as above. |
| Linux (x64) | `Fuel-Log-<version>-linux-x64.tar.gz` | Unpack and run `Fuel Log/bin/Fuel Log`. |

The packages are not signed with a paid code-signing certificate, so the first start shows a warning:

- **Windows:** SmartScreen says *Windows protected your PC*. Click **More info → Run anyway**. This is needed once per version.
- **macOS:** the app is signed ad hoc but not notarized, so Gatekeeper says the app *cannot be opened* or *cannot be verified*. In Finder, right-click (or Control-click) **Fuel Log** in Applications and choose **Open**, then **Open** again. On macOS 15 and newer, try to open it once, then go to **System Settings → Privacy & Security** and click **Open Anyway**. You can also run `xattr -dr com.apple.quarantine "/Applications/Fuel Log.app"` in Terminal.

To uninstall, use **Settings → Apps** on Windows, or move the app to the Bin on macOS. Your settings and token stay in the settings folder (see [Settings and token storage](#settings-and-token-storage)).

The plain `fuel-log-desktop.jar` still works everywhere with Java 17 or newer (see [Run](#run)).

## Updates

Since 1.4.0 the app checks for a newer desktop release when it starts, at most once a day. You can also check at any time with **Help → Check for updates…**. When a new version is available, it shows the release notes and offers three choices:

- **Install and restart**: downloads the package for your system, checks it, and closes the app. The new version is installed and the app starts again on its own.
- **Skip this version**: no more automatic reminders until a newer version comes out. A manual check still offers it.
- **Later**: asks again on the next automatic check, a day later.

How the update is installed depends on how you installed the app:

| Installed from | What the update does |
| --- | --- |
| Windows `.msi` | Runs the new `.msi` with a progress bar (no questions, no administrator rights). It replaces the old version in place. |
| macOS `.dmg`, app in Applications or another folder you can write to | Replaces `Fuel Log.app` with the one from the new disk image. The old copy is kept until the new one is in place, and restored if anything fails. |
| Linux `.tar.gz` in a folder you can write to | Replaces the `Fuel Log` folder the same way. |
| Portable Windows `.zip`, a read-only folder, or the app run straight from the disk image | Downloads the new package, checks it and shows it in its folder, so you can install it yourself. |
| `java -jar fuel-log-desktop.jar` | Opens the releases page. |

Every download is checked against the SHA-256 checksum that GitHub publishes for the release file. A file that does not match is deleted and nothing is installed. The download is kept in the `updates` subfolder of the settings folder, which only your user can write to, together with a short log (`update-log.txt`) of the last installation.

Turn off automatic checks with **Help → Check for updates automatically**. The automatic check sends one request to `api.github.com` with the app version in the `User-Agent` header and nothing else. Your server address, token and data are never sent. To check a fork's releases instead, set `FUEL_LOG_UPDATE_URL` to its releases API address, for example `https://api.github.com/repos/<owner>/<repo>/releases`.

Versions before 1.4.0 have no updater. Install 1.4.0 once by hand from the releases page; later versions arrive automatically.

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

### Native packages

`packaging/package.sh` builds the installer for the platform it runs on, because `jpackage` cannot cross-build. It needs JDK 21 or newer, and on Windows it runs from Git Bash and needs the [WiX Toolset 3](https://wixtoolset.org/) on `PATH`.

```sh
cd desktop
packaging/package.sh   # results in build/dist
```

The script builds the jar, draws the icons (`packaging/IconExport.java` writes `.png`, `.ico` and `.icns` files from `Icons.java`), and makes a trimmed Java runtime of about 45 MB with `jlink`. That runtime has only the modules the app needs: `java.desktop`, `java.net.http`, elliptic-curve TLS, locale data for Polish formats and accessibility. On Windows it then builds the `.msi` and `.zip`, on macOS an ad hoc signed `.app` inside a `.dmg`, and on Linux a `.tar.gz`. The GitHub Actions workflow runs the tests and this script on Windows, macOS (Intel) and Linux for every pull request that changes `desktop/`. A `desktop-v*` tag also tries an Apple silicon build and publishes the packages as a release. GitHub's Apple silicon runners are often unavailable, so that build never blocks a release: if it fails, the release goes out without the Apple silicon image, and Apple silicon copies of the app offer that version through the releases page instead of installing it.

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

### Filters

- **Period**: Lifetime, Last 30, 90 or 365 days, This year, or **Custom…**, which asks for a start and end date. This is sent to the server as `from` and `to` (`YYYY-MM-DD`), so all statistics are recalculated on the server exactly as on the web dashboard.
- **Vehicle**: All vehicles or one vehicle (`car_id`). The list comes from your account's vehicles.
- **Filters…**, next to the fill-up count on the Fill-ups tab (or Ctrl+Shift+F, or View → Filter fill-ups… from any tab): station, fuel type, kind of fill-up (with an alert, with estimated values, gifted fuel, paid fuel), and minimum and maximum fuel added, price per unit and total paid, in the display units. When filters are active the button reads **Filters (n)…** in bold and its tooltip lists them. **Clear filters** in the dialog, or View → Clear fill-up filters, removes them.

The filters apply to the Dashboard, Fill-ups and Fuel prices tabs and to exports. The server applies them, so the totals and averages cover only the matching fill-ups, while each fill-up's distance and economy are still measured from the vehicle's previous fill-up. The selected period, including a custom range, is remembered between runs. The fill-up filters are not: they reset when the app starts or connects to another account. Fill-up filters need a server from the same release; an older server shows *This feature needs a newer Fuel Log server* instead of unfiltered data.

### Fill-ups tab

- A sortable table: date, vehicle, station, fuel, price per unit, total, odometer, and calculated distance and economy. Click a column header to sort. Newest entries are first by default.
- **Search** filters by vehicle or station name as you type.
- **Details…** (or double-click, or Enter) opens the fill-up details: measurements, tank level before filling, vehicle-reported economy when recorded, and distance, economy and days since the previous fill-up.
- **Edit…** (or F2) opens the fill-up in the same form used to add one. Fields you do not touch are sent back exactly as stored, so switching display units cannot round them.
- From the details you can **Edit…**, **Delete fill-up…** or **Show only this vehicle**, which sets the vehicle filter.
- **Export…** (Ctrl+Shift+E) downloads the fill-ups shown now as CSV, Excel (.xlsx), Word (.docx), tab-separated text or JSON. The server builds the file, so it matches the web app's export, in the units and currency of your account preferences. Choose the order, then where to save it.
- **Delete…** (or the Delete key) asks for confirmation, then permanently deletes the record on the server and reloads the statistics.

### Add fill-up

![Add fill-up](docs/add-fill-up.png)

**Add fill-up…** (Ctrl+N) opens a form that loads your vehicles, stations and defaults from the server: your preferred or latest vehicle and station, and the latest price.

- Fields: vehicle, station, date, fuel added, price per unit, odometer, fuel level before filling (0–100% slider), and vehicle-reported economy. The economy field appears only for vehicles that have fuel metering enabled.
- **Estimate** fills in the odometer from the vehicle's earlier readings, using the same calculation as the web form, and marks the reading as estimated. Typing a reading yourself clears the mark.
- The total is calculated as you type. The litres remaining before filling are shown from the vehicle's tank capacity.
- Decimal commas and points are both accepted (`40,5` or `40.5`).
- Enter a price of zero for gifted fuel.
- Values are converted from your display units to km, litres and L/100 km before they are sent. The server recalculates the total and checks the odometer against your other fill-ups for that vehicle. If it rejects the entry, for example because of an odometer conflict, its message appears in the form and nothing is saved.
- The request is **never retried automatically**. If the connection drops after sending, the app warns that the fill-up may or may not have been saved. Refresh before you try again, so you do not create a duplicate.

### Vehicles and Stations tabs

- Sortable lists of your vehicles (name, type, fuel, tank capacity, make and model, year, registration, metering, number of fill-ups) and stations (name, location).
- **Add vehicle…** / **Add station…** (also in the File menu) and **Edit…** (Enter or double-click) open forms with the same fields and limits as the web app.
- Vehicles and stations cannot be deleted, as in the web app, because fill-ups refer to them.

### Fuel prices tab

Average, lowest, highest and latest price per unit, then average prices by station and by month, for the period and vehicle chosen in the toolbar. Gifted fuel (price zero) is left out, as on the web Prices page.

### Alerts tab

Lists the fuel economy alerts the server raised, for example a fill-up whose economy is far from the vehicle's usual range, with an explanation of each. The tab title shows how many are open.

- **Edit fill-up…** opens the fill-up so you can correct it.
- **Apply estimate** sets the tank level before filling to the value the server suggests (only when it has a suggestion), and **Dismiss** hides the alert. If the fill-up changed since the alert was raised, the server refuses and the list reloads.
- **Recalculate** (also Account → Recalculate alerts) checks all fill-ups again.

### Maintenance tab

Service reminders per vehicle, the same as the web Maintenance page: for example an oil change every 15,000 km or 12 months. The server calculates each task's status from the vehicle's latest fill-up odometer reading and today's date, so the app and the website always agree.

- Columns: status (**Overdue**, **Due soon**, **OK**), vehicle, task, interval, last done, next due distance and date, and what remains. The most urgent tasks are first. The panel below shows the selected task's notes and latest service records.
- The tab title shows how many tasks are due, for example **Maintenance (2)**, and the Dashboard shows a reminder at the top. Click it to open the tab.
- **Add task…** (also File → Add maintenance task…) asks for the vehicle, task name (with suggestions such as oil change or technical inspection), a distance interval, a time interval or both, and when it was last done. The odometer is pre-filled from the vehicle's latest fill-up.
- **Mark done…** records a service: date, odometer, optional cost and notes. **History…** lists all records and deletes mistaken ones (Delete key); the task then falls back to the previous record. A task always keeps at least one record.
- **Edit…** (Enter or double-click) changes the name, vehicle, intervals or notes. **Delete…** (Delete key) removes the task and its history after asking.
- A task is due soon within 1,000 km or 30 days (10% of the interval for short intervals), and overdue once the distance or date is reached.

### Account menu

- **Preferences…**: the account preferences stored on the server, the same as the web Preferences page: unit preset (or custom units), currency, language, default vehicle and station. These control exports and the web app. The language is also this app's language; the desktop's own display units are under View → Units.
- **API tokens…**: list your tokens, create a new one (it is shown once, with a Copy button), and revoke tokens (Delete key). If you revoke the token this app uses, it disconnects.

### Units and language

- **View → Units**: Metric (km, L, L/100 km), US (mi, US gal, mpg US) or UK (mi, UK gal, mpg UK). This is a display setting only: the server always stores metric values. Changing it updates the screen immediately.
- **Language**: English or Polski. There is one language setting, your account's, shared with the web app. Choosing it under **View → Language** or **Account → Preferences** saves it to your account. If you change it in the web app, this app switches the next time it refreshes (F5). The window reopens in the new language. Numbers and dates follow the language's conventions. Error messages from the server are translated too when a translation is known.
- The last language is also kept in `settings.properties`, so the app starts in it before it connects. Before you connect for the first time it follows the system language. With a server older than 1.2.0 (no preferences API), View → Language changes only this app.
- The display units are separate from your account's units (Account → Preferences), which the web app and downloads use.

![Polish with US units](docs/dashboard-pl-us.png)

## Keyboard shortcuts

Press **F1** (Help → Keyboard shortcuts) for this list inside the app. On macOS, use ⌘ wherever this table says Ctrl.

**Main window**

| Keys | Action |
| --- | --- |
| Ctrl+N | Add fill-up |
| F5 or Ctrl+R | Refresh |
| Ctrl+1 … Ctrl+7 (or Alt+1 … Alt+7) | Dashboard, Fill-ups, Vehicles, Stations, Fuel prices, Alerts, Maintenance tab |
| Ctrl+Shift+E | Export fill-ups |
| Ctrl+F | Fill-ups tab with the cursor in the search field |
| Ctrl+Shift+F | Filter fill-ups (station, fuel type, kind, ranges) |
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
| F2 | Edit the selected fill-up |
| Delete or Backspace | Delete the selected fill-up (asks first) |
| Ctrl+C | Copy the selected row (tab-separated) |
| Esc in search | Clear the search; press again to move to the table |
| ↓ or Enter in search | Move to the table |

**Vehicles, Stations, Alerts and Maintenance tabs**

| Keys | Action |
| --- | --- |
| Enter or double-click | Edit the selected row (for alerts: edit its fill-up) |
| Delete | Maintenance tab: delete the selected task. History dialog: delete the selected record. API tokens dialog: revoke the selected token. All ask first. |

**Dialogs**

| Keys | Action |
| --- | --- |
| Enter, Ctrl+Enter or Ctrl+S | Save (every edit form and Connection settings) |
| Esc | Cancel or close |
| Delete or Backspace | Delete this fill-up (Details dialog, asks first) |
| F2 | Edit this fill-up (Details dialog) |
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

- `settings.properties`: server address, units, the last known account language, selected period, window position and the update settings (`update_auto`, `update_last_check`, `update_skipped`). It contains no secrets.
- `updates/`: the last downloaded update and its installation log (see [Updates](#updates)).
- `token`: the API token on its own. On Linux and macOS the folder is created with mode `0700` and the file with `0600`, so only your user can read them. On Windows the file's access list is reduced to a single full-control entry for your account. The token is written to a temporary file and moved into place, so an interrupted save cannot leave a half-written token.

**Why not the system keychain?** Java has no built-in, cross-platform keychain API, and using one would need native code or a third-party library. The token is therefore protected by file permissions, which is the same approach SSH keys and most CLI tools use. Anyone with administrator access, or with access to your user account or its backups, can read it. If that is a concern, revoke the token in the web app (Preferences → API access), or use **File → Disconnect** when you are done.

## Security notes

- The token is sent only in the `Authorization: Bearer` header, never in URLs, and only to the configured server.
- **Redirects are never followed.** A redirect, such as http→https or a missing trailing slash, is reported as an error, so the token is never sent to another address. Fix the address instead.
- TLS certificates are validated by the Java runtime. There is no option to skip validation. For a private CA, import its certificate into the Java trust store, or run Java with `-Djavax.net.ssl.trustStore=…`.
- The token field masks its input, and the token is never written to logs or to `settings.properties`.
- Update checks talk only to GitHub (or `FUEL_LOG_UPDATE_URL`) over HTTPS, never send the token, and install only files whose SHA-256 checksum matches the one GitHub publishes. A release without a published checksum is not installed.
- Requests time out after 20 seconds, and connecting times out after 10 seconds.
- Responses from an older request are discarded if a newer one has started, so quickly changing filters can never show stale data.

## Limitations

- No offline mode: data is kept in memory only, and nothing is cached on disk.
- Vehicles and stations cannot be deleted (the web app cannot delete them either).
- Account registration, login and password changes stay in the web app; the desktop app uses an API token instead.
- The new features need an up-to-date server. See the note at the top.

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
- the Polish translation table, including matching `%d`/`%s` placeholders, and a check that every UI string has a translation
- the odometer estimate and price statistics
- fill-up filters: the query sent to the server, validation, and range conversion when the display units change
- the updater: version ordering, picking the newest published desktop release, package names per platform, how each kind of installation is updated, quoting of paths with spaces and apostrophes in the install scripts, verified, cancelled and rejected downloads from a local server, and the Linux folder swap run for real.

`packaging/update-test.sh` goes further, and the Desktop packages workflow runs it on Windows, macOS and Linux. It packages the same sources as version 1.0.0 and installs that package the way a user would (with `msiexec` on Windows, by copying the app out of the disk image on macOS, by unpacking on Linux). Then it lets the installed copy update itself to the current package with its own updater, and checks that the new version is installed and started again. The script calls the app's `--install-update <file> --restart` option, which exists for this test.

**End-to-end API tests** run against a real server when you set two environment variables. Use a **disposable test account**: the tests create, edit and delete a fill-up, check that the server rejects an odometer conflict (422), and check the 404 and 401 responses. They also create and rename a vehicle and a station (these cannot be deleted, so they stay in the account), change and restore the preferences, create and revoke a token, check the alerts, download CSV and Excel exports, check that station, range and kind filters reach the statistics, list and export, and create, complete, edit and delete a maintenance task on the first vehicle (the task is deleted again). The Excel export needs PHP's `zip` extension on the server.

```sh
FUEL_LOG_TEST_URL=http://127.0.0.1:8080/ FUEL_LOG_TEST_TOKEN=… ./build.sh test
```

To set up a throwaway server, follow the [deployment guide](../docs/DEPLOYMENT.md) or the development instructions in the [main README](../README.md). Then create a user with one vehicle and one station, and a personal token.

## Source layout

All sources are in `src/fuellog/` (one package, about 6,700 lines):

| File | Purpose |
| --- | --- |
| `FuelLogDesktop.java` | Entry point: command-line options, Nimbus setup, global error handler |
| `MainWindow.java` | Frame, menus, toolbar filters, tabs, status bar, background refresh and delete |
| `DashboardPanel.java` | Statistic cards and chart container |
| `EconomyChart.java` | Java2D economy chart with tooltips, legend and click-to-open |
| `FillupsPanel.java` | Table model, sorting, search, keyboard actions |
| `DetailsDialog.java` | Read-only fill-up details |
| `AddFillDialog.java` | Add and edit fill-up form, odometer estimate, validation and unit conversion |
| `RecordsPanel.java` | Generic sortable list with action buttons (Vehicles, Stations, Alerts tabs) |
| `AlertsPanel.java` | Fuel economy alerts list and explanation |
| `PricesPanel.java` | Fuel price cards and by-station and monthly tables |
| `EditDialog.java` | Shared shell for edit forms: validation, Save/Cancel keys, background save |
| `DirectoryDialogs.java` | Vehicle and station forms |
| `AccountDialogs.java` | Account preferences and API tokens dialogs |
| `FilterDialogs.java` | Custom period, fill-up filter and export dialogs |
| `FillupFilter.java` | Station, fuel type, kind and range filters sent to the server |
| `MaintenancePanel.java` | Maintenance tab: task list, status colours, details |
| `MaintenanceDialogs.java` | Add/edit task, mark done and service history dialogs |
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
| `Updater.java` | Update check against GitHub releases, package choice, verified download, install scripts per platform |
| `UpdateDialogs.java` | Help → Check for updates, the daily check, the update prompt and download progress |
| `Icons.java` | App icon drawn in code (no image resources) |
| `I18n.java` | English strings with a Polish translation table |

`packaging/package.sh` and `packaging/IconExport.java` build the native packages, and `packaging/update-test.sh` tests updating an installed package (see [Native packages](#native-packages)).

Network calls run on `SwingWorker` background threads. The UI is only touched on the event dispatch thread.

To add a translation, add a `Map.entry("English text", "Polish text")` line to `I18n.java`. The tests check that `%d` and `%s` placeholders match.

## How it talks to the server

| Action | Request |
| --- | --- |
| Load dashboard and table | `GET /?page=api&format=json[&from=YYYY-MM-DD][&car_id=N]` |
| Load the vehicle list and the add-form defaults; test the connection | `GET /?page=api&resource=fill-form` |
| Add a fill-up | `POST /index.php?page=api&resource=fillups` with `Content-Type: application/json` and a body of `car_id`, `station_id`, `filled_at`, `volume` (L), `price` (per L), `odometer` (km), `tank_level` (%) and optional `reported_consumption` (L/100 km) and `estimated_odometer` |
| Edit a fill-up | `PUT /index.php?page=api&resource=fillups&id=N` with the same body |
| Delete a fill-up | `DELETE /index.php?page=api&resource=fillups&id=N` |
| List, add, edit vehicles | `GET`, `POST`, `PUT …&resource=cars[&id=N]` |
| List, add, edit stations | `GET`, `POST`, `PUT …&resource=stations[&id=N]` |
| Account preferences | `GET` / `PUT …&resource=settings` |
| API tokens | `GET`, `POST`, `DELETE …&resource=tokens[&id=N]` |
| Alerts | `GET …&resource=alerts`; `POST …&resource=alerts&id=N` with `action` and `fingerprint`; `POST …&resource=recalculate` |
| Maintenance | `GET …&resource=maintenance`; `POST`, `PUT`, `DELETE …&resource=maintenance[&id=N]`; `POST …&resource=maintenance-done&id=N`; `DELETE …&resource=maintenance-log&id=N` |
| Export | `GET /?page=api&resource=export&format=F` (`csv`, `xlsx`, `docx`, `txt` or `json`) with the current filters, `sort` and `lang` |

Write requests target `index.php` explicitly, as the iOS app does, so web servers that only route GET to the directory index still reach the app. Writes need a personal API token. Field definitions and status codes are in [API.md](../docs/API.md).

## Troubleshooting

| Message | What to check |
| --- | --- |
| Can't paste the token | Use right-click → **Paste**, or Ctrl+V (⌘V on macOS). Versions before 1.0.1 had no right-click menu and ignored ⌘V on macOS. |
| *Your API token was rejected* | The token was revoked or mistyped. Create a new token in the web app and paste it in Connection settings. |
| *The server tried to redirect the request* | Use the final address, for example `https://` instead of `http://`, or add a trailing `/` or the sub-path. |
| *Use HTTPS for non-local servers* | Plain HTTP is accepted only for LAN addresses. Use HTTPS, or a local name such as `*.home` or `*.local`. |
| *Server returned HTTP 404/500…* | The address does not point at Fuel Log, or the server has an error. Open the same address in a browser. |
| *Update the server to support native fill-up entry* | Deploy a server release that includes the native fill-up API, and apply its migrations. |
| *This feature needs a newer Fuel Log server* | The server predates the API for that feature (vehicles, stations, preferences, tokens, alerts and export since 1.2.0; maintenance since 1.3.0). Deploy the current server release and apply its migrations. |
| *GitHub is limiting update checks* | GitHub allows 60 update checks an hour from one internet address. Wait an hour, or turn off automatic checks on shared networks. |
| The update did not install | The reason is in `updates/update-log.txt` in the settings folder. Download the package from the releases page and install it by hand. |
| *This copy of the app cannot replace itself* | The app runs from a portable copy, a read-only folder or the disk image (macOS). Move the app to Applications, or install the downloaded package yourself. |
| *Could not reach the server* | DNS, firewall, VPN or a certificate problem. The detail after the colon comes from Java. |
| The window is tiny or blurry on a HiDPI screen | Run with `-Dsun.java2d.uiScale=2` (Linux) or set the display scaling for `java.exe` (Windows). |
