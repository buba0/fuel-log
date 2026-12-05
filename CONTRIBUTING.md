# Contributing to Fuel Log

Thanks for helping. Bug reports, translations, documentation fixes and code are all welcome.

## Reporting bugs and asking for features

Open an issue with the steps to reproduce, what you expected and what happened. Include the PHP, MySQL or Java version for server or desktop problems. Leave out real hostnames, tokens and personal data.

Report security problems privately as described in [SECURITY.md](SECURITY.md), not in a public issue.

## Development setup

- **Web app and API:** PHP 8.2+ with PDO MySQL and MySQL 8. See [Development](README.md#development) and the [deployment guide](docs/DEPLOYMENT.md) to create a database from `database/schema.sql`.
- **Desktop client:** JDK 17+ (JDK 21 to build installers). See [desktop/README.md](desktop/README.md).
- **iOS companion:** Xcode. See [ios/README.md](ios/README.md).

## Before you open a pull request

```sh
find public src tests -name '*.php' -exec php -l {} \;
php tests/domain.php
desktop/build.sh test
```

- Keep the project dependency-free: plain PHP, plain JavaScript and CSS, and the Java standard library only.
- Schema changes go in a new numbered file in `database/migrations/` and in `database/schema.sql`.
- New user-visible text needs a Polish translation (`src/i18n.php` for the web app, `desktop/src/fuellog/I18n.java` for the desktop client). The desktop tests fail when a translation is missing.
- Update the documentation in `docs/` or the component README when behaviour changes.
- Use example values such as `fuel.example.com`, `192.0.2.10` and `demo` in documentation, tests and screenshots, never details of a real installation.

By contributing you agree that your contribution is licensed under the [MIT License](LICENSE).
