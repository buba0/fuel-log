#!/bin/sh
# Builds a native package with a bundled Java runtime, using the JDK's jpackage (JDK 21 or newer).
# Run it on the platform you are packaging for; jpackage cannot cross-build.
#
#   Windows (Git Bash): Fuel-Log-<version>.msi and a portable Fuel-Log-<version>-windows.zip
#   macOS:              Fuel-Log-<version>-<arch>.dmg (ad-hoc signed, not notarized)
#   Linux:              a portable Fuel-Log-<version>-linux-<arch>.tar.gz
#
# Output goes to build/dist. The Windows .msi needs the WiX Toolset 3.x on PATH.
set -eu
cd "$(dirname "$0")/.."

VERSION=$(sed -n 's/.*VERSION = "\([0-9.]*\)".*/\1/p' src/fuellog/FuelLogDesktop.java)
NAME="Fuel Log"
# The bundled runtime: what the app uses (jdeps) plus TLS elliptic curves, locale data for Polish
# number and date formats, and screen-reader support.
MODULES=java.base,java.desktop,java.net.http,jdk.crypto.ec,jdk.localedata,jdk.accessibility
# Keeps the same MSI upgrade code across versions so a new installer replaces the old one.
WIN_UPGRADE_UUID=6f2b8a3e-5d41-4c7e-9a0b-3f1e2d4c5b6a

case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) OS=windows ;;
    Darwin) OS=macos ;;
    *) OS=linux ;;
esac
case "$(uname -m)" in
    arm64|aarch64) ARCH=arm64 ;;
    *) ARCH=x64 ;;
esac

./build.sh
rm -rf build/package build/dist
mkdir -p build/package/input build/dist
cp build/fuel-log-desktop.jar build/package/input/
java -Djava.awt.headless=true -cp build/classes packaging/IconExport.java build/package/icons

image() {
    # $1: icon file. Extra arguments are passed to jpackage.
    icon=$1
    shift
    jpackage --type app-image --dest build/package/image --input build/package/input \
        --main-jar fuel-log-desktop.jar --main-class fuellog.FuelLogDesktop \
        --add-modules "$MODULES" --jlink-options "--strip-debug --no-man-pages --no-header-files --compress=zip-6" \
        --name "$NAME" --app-version "$VERSION" --vendor "Fuel Log" \
        --description "Desktop client for a Fuel Log server" --copyright "Fuel Log contributors" \
        --icon "$icon" "$@"
}

case "$OS" in
windows)
    image build/package/icons/fuel-log.ico
    # Windows' own bsdtar writes standard zip paths; PowerShell 5's Compress-Archive writes backslashes.
    (cd build/package/image && "$(cygpath -u "$SYSTEMROOT")/System32/tar.exe" -a -c -f "../../dist/Fuel-Log-$VERSION-windows.zip" "$NAME")
    jpackage --type msi --dest build/dist --app-image "build/package/image/$NAME" \
        --name "$NAME" --app-version "$VERSION" --vendor "Fuel Log" \
        --description "Desktop client for a Fuel Log server" --copyright "Fuel Log contributors" \
        --win-per-user-install --win-menu --win-menu-group "$NAME" --win-shortcut --win-shortcut-prompt \
        --win-upgrade-uuid "$WIN_UPGRADE_UUID"
    mv "build/dist/$NAME-$VERSION.msi" "build/dist/Fuel-Log-$VERSION.msi"
    ;;
macos)
    image build/package/icons/fuel-log.icns --mac-package-name "$NAME" --mac-package-identifier org.fuellog.desktop
    # Apple silicon refuses to run unsigned code; an ad-hoc signature is enough for a local app.
    codesign --force --deep --sign - "build/package/image/$NAME.app"
    jpackage --type dmg --dest build/dist --app-image "build/package/image/$NAME.app" \
        --name "$NAME" --app-version "$VERSION" --vendor "Fuel Log" --mac-package-identifier org.fuellog.desktop
    mv "build/dist/$NAME-$VERSION.dmg" "build/dist/Fuel-Log-$VERSION-$ARCH.dmg"
    ;;
linux)
    image build/package/icons/fuel-log.png
    tar -czf "build/dist/Fuel-Log-$VERSION-linux-$ARCH.tar.gz" -C build/package/image "$NAME"
    ;;
esac

echo "Packages in $(pwd)/build/dist:"
ls -l build/dist
