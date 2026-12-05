# Fuel Log

Fuel Log tracks vehicle fuel purchases, odometer readings, and fuel economy. Each account has its own vehicles, stations, fill-ups, maintenance reminders, units, language, theme, and API access.

- [User guide](docs/USER-GUIDE.md) covers fill-ups, estimates, anomaly review, maintenance reminders, filters, and exports.
- [Deployment guide](docs/DEPLOYMENT.md) covers a fresh Ubuntu install, MySQL migrations, and web-server configuration.
- [API and Grafana](docs/API.md) covers bearer tokens, JSON, Prometheus metrics, and dashboard setup.

After installation, create an account and add a vehicle and fuel station to record your first fill-up. The dashboard summarizes spending, distance and fuel economy. English and Polish are available in Preferences.

## Development

The app runs on PHP 8.2+ with PDO MySQL. The PHP ZIP extension enables XLSX and DOCX downloads. Initialize a MySQL database using the deployment guide, then start the development server:

```sh
FUEL_LOG_CONFIG=/absolute/path/to/config.php php -S 127.0.0.1:8080 -t public
```

```sh
find public src tests -name '*.php' -exec php -l {} \;
php tests/domain.php
```

## Documentation

- [User guide](docs/USER-GUIDE.md)
- [Technical reference](docs/ARCHITECTURE.md)
- [API and integrations](docs/API.md)
- [Deployment and database creation](docs/DEPLOYMENT.md)
- [iOS companion](ios/README.md)
- [Desktop companion (Java)](desktop/README.md)

## One-command Ubuntu setup

On a fresh Ubuntu 24.04 host with curl available, run

    curl -fsSLo /tmp/fuel-log-install.sh https://raw.githubusercontent.com/buba0/fuel-log/main/scripts/install-ubuntu.sh && sudo bash /tmp/fuel-log-install.sh

This creates a local MySQL database and serves Fuel Log on port 8080. Validated on a fresh Ubuntu 24.04 container, including registration and login. See the deployment guide for upgrades and manual configuration.

## iOS companion

The [iOS app](ios/README.md) provides an iPhone/iPad companion for your existing server. Open `ios/FuelLog.xcodeproj` in Xcode for personal device installation.

## Desktop companion

The [desktop app](desktop/README.md) is a native Java Swing client (Nimbus look and feel) for Linux, Windows and macOS. Download a Windows installer (`.msi`) or a macOS app (`.dmg`) with a bundled Java runtime from the Releases page, or build the jar with only a JDK 17+ and no third-party libraries. Since 1.4.0 the installed app updates itself from the Releases page. It covers everything the web app does through the API with a personal token: dashboard and economy chart, adding, editing, deleting and exporting fill-ups, vehicles, stations, fuel prices, economy alerts, maintenance reminders, account preferences and API tokens. The vehicle, station, preferences, token, alert and export features need a server from the same release.

```sh
cd desktop && ./build.sh && java -jar build/fuel-log-desktop.jar
```

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for the development setup and checks, and [SECURITY.md](SECURITY.md) to report a vulnerability privately.

## License

Fuel Log is released under the [MIT License](LICENSE). The bundled IBM Plex fonts are licensed under the [SIL Open Font License 1.1](public/assets/fonts/OFL.txt).
