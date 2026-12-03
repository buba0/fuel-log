#!/bin/sh
# Builds build/fuel-log-desktop.jar with nothing but a JDK (17 or newer).
set -eu
cd "$(dirname "$0")"
rm -rf build/classes build/test-classes
mkdir -p build/classes
javac --release 17 -encoding UTF-8 -Xlint:all,-serial -Werror -d build/classes $(find src -name '*.java')
jar --create --file build/fuel-log-desktop.jar --main-class fuellog.FuelLogDesktop -C build/classes .
if [ "${1:-}" = "test" ]; then
    mkdir -p build/test-classes
    javac --release 17 -encoding UTF-8 -Xlint:all,-serial -Werror -cp build/classes -d build/test-classes $(find test -name '*.java')
    # Windows Java (also from Git Bash) separates class path entries with ";".
    case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; *) sep=":" ;; esac
    java -cp "build/classes${sep}build/test-classes" fuellog.Tests
fi
echo "Built $(pwd)/build/fuel-log-desktop.jar"
