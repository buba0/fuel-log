#!/bin/sh
# End-to-end test of the self-updater, run after package.sh on each platform (see the Desktop
# packages workflow). It builds the same sources as version 1.0.0, installs that package the way a
# user would, then lets the installed app replace itself with the current package through its own
# update code (--install-update) and checks that the new version is installed and was started again.
# Needs a display (xvfb-run on Linux CI) for the restarted app.
set -eu
cd "$(dirname "$0")/.."

VERSION=$(sed -n 's/.*VERSION = "\([0-9.]*\)".*/\1/p' src/fuellog/FuelLogDesktop.java)
# macOS app versions cannot start with 0.
OLD=1.0.0
T=$(pwd)/build/update-test
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) OS=windows ;;
    Darwin) OS=macos ;;
    *) OS=linux ;;
esac
case "$(uname -m)" in
    arm64|aarch64) ARCH=arm64 ;;
    *) ARCH=x64 ;;
esac

rm -rf "$T"
mkdir -p "$T/new" "$T/old" "$T/apps"
cp build/dist/* "$T/new/"

# Package the same sources as version $OLD.
cp src/fuellog/FuelLogDesktop.java "$T/FuelLogDesktop.java.orig"
restore() {
    cp "$T/FuelLogDesktop.java.orig" src/fuellog/FuelLogDesktop.java
}
trap restore EXIT
sed "s/VERSION = \"$VERSION\"/VERSION = \"$OLD\"/" "$T/FuelLogDesktop.java.orig" > src/fuellog/FuelLogDesktop.java
packaging/package.sh >/dev/null
cp build/dist/* "$T/old/"
restore
# Put the current packages back for the workflow's upload step.
rm -rf build/dist
mkdir -p build/dist
cp "$T/new/"* build/dist/

# Prints the version of the app jar inside an installed copy.
installed() {
    java -cp "$1" fuellog.FuelLogDesktop --version 2>/dev/null || echo "none"
}

# Checks that the restarted app is running, then stops it. $1: a pattern for pgrep -f.
check_restarted() {
    n=0
    until pgrep -f "$1" >/dev/null 2>&1; do
        n=$((n + 1))
        if [ $n -gt 30 ]; then
            echo "The app did not start again after the update"
            exit 1
        fi
        sleep 2
    done
    # A launcher that fails exits at once; the app must still be running.
    sleep 5
    if ! pgrep -f "$1" >/dev/null 2>&1; then
        echo "The app started again but exited"
        exit 1
    fi
    echo "The updated app started again"
    pkill -f "$1" || true
}

# Waits up to three minutes for the installed jar to report the new version.
wait_for_update() {
    n=0
    while [ "$(installed "$1")" != "Fuel Log Desktop $VERSION" ]; do
        n=$((n + 1))
        if [ $n -gt 90 ]; then
            echo "The update was not installed. Installed: $(installed "$1")"
            for f in "$2"/update-log.txt "$2"/update-output.txt "$2"/update-log.txt.msi.txt; do
                [ -f "$f" ] && { echo "== $f"; cat "$f"; }
            done
            exit 1
        fi
        sleep 2
    done
}

case "$OS" in
linux)
    tar -xzf "$T/old/Fuel-Log-$OLD-linux-$ARCH.tar.gz" -C "$T/apps"
    launcher="$T/apps/Fuel Log/bin/Fuel Log"
    jar="$T/apps/Fuel Log/lib/app/fuel-log-desktop.jar"
    "$launcher" --version
    "$launcher" --install-update "$T/new/Fuel-Log-$VERSION-linux-$ARCH.tar.gz" --restart
    wait_for_update "$jar" "$T/new"
    check_restarted "$T/apps/Fuel Log/bin/Fuel Log"
    "$launcher" --version
    ;;
macos)
    mnt=$(mktemp -d)
    hdiutil attach -nobrowse -readonly -noautoopen -mountpoint "$mnt" "$T/old/Fuel-Log-$OLD-$ARCH.dmg" >/dev/null
    ditto "$mnt/Fuel Log.app" "$T/apps/Fuel Log.app"
    hdiutil detach "$mnt" -quiet
    launcher="$T/apps/Fuel Log.app/Contents/MacOS/Fuel Log"
    jar="$T/apps/Fuel Log.app/Contents/app/fuel-log-desktop.jar"
    "$launcher" --version
    "$launcher" --install-update "$T/new/Fuel-Log-$VERSION-$ARCH.dmg" --restart
    wait_for_update "$jar" "$T/new"
    check_restarted "$T/apps/Fuel Log.app/Contents/MacOS/Fuel Log"
    "$launcher" --version
    codesign --verify --deep "$T/apps/Fuel Log.app"
    echo "Signature still valid"
    ;;
windows)
    old_msi=$(cygpath -w "$T/old/Fuel-Log-$OLD.msi")
    log=$(cygpath -w "$T/old-install.txt")
    powershell -NoProfile -Command "\$p = Start-Process msiexec.exe -Wait -PassThru -ArgumentList '/i','\"$old_msi\"','/qn','/l*v','\"$log\"'; exit \$p.ExitCode"
    exe=$(find "$(cygpath -u "$LOCALAPPDATA")" "$(cygpath -u "$PROGRAMFILES")" -maxdepth 3 -name "Fuel Log.exe" 2>/dev/null | head -1)
    if [ -z "$exe" ]; then
        echo "The old version did not install"
        exit 1
    fi
    echo "Installed at $exe"
    jar="$(dirname "$exe")/app/fuel-log-desktop.jar"
    installed "$jar"
    "$exe" --install-update "$(cygpath -w "$T/new/Fuel-Log-$VERSION.msi")" --restart
    wait_for_update "$jar" "$T/new"
    installed "$jar"
    n=0
    until tasklist //FI "IMAGENAME eq Fuel Log.exe" | grep -q "Fuel Log.exe"; do
        n=$((n + 1))
        if [ $n -gt 30 ]; then
            echo "The app did not start again after the update"
            exit 1
        fi
        sleep 2
    done
    sleep 5
    if ! tasklist //FI "IMAGENAME eq Fuel Log.exe" | grep -q "Fuel Log.exe"; then
        echo "The app started again but exited"
        exit 1
    fi
    echo "The updated app started again"
    taskkill //F //IM "Fuel Log.exe" >/dev/null || true
    ;;
esac
echo "Update test passed: $OLD -> $VERSION"
