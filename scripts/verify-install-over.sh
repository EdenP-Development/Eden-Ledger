#!/usr/bin/env bash
# Disposable GitHub-hosted emulator only. Never run against an owner device.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
package=com.edenpractical.ledger.debug
activity="$package/com.edenpractical.ledger.MainActivity"
old="${1:?baseline APK required}"
new="${2:?candidate APK required}"
aapt="$ANDROID_HOME/build-tools/35.0.0/aapt"
signer="$ANDROID_HOME/build-tools/35.0.0/apksigner"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
if adb shell pm path "$package" | grep -q '^package:'; then
    echo "Refusing to seed an existing install" >&2; exit 1
fi
for apk in "$old" "$new"; do
    meta=$("$aapt" dump badging "$apk")
    grep -F "package: name='$package'" <<< "$meta"
    "$signer" verify --print-certs "$apk"
    sha256sum "$apk"
done
cert() { "$signer" verify --print-certs "$1" | grep -F 'Signer #1 certificate SHA-256 digest:'; }
version() { "$aapt" dump badging "$1" | sed -n "s/^package: name='$package' versionCode='\([0-9][0-9]*\)'.*/\1/p"; }
old_version=$(version "$old")
new_version=$(version "$new")
[[ -n "$old_version" && -n "$new_version" && "$new_version" -gt "$old_version" ]]
old_cert=$(cert "$old")
new_cert=$(cert "$new")
[[ -n "$old_cert" && "$old_cert" == "$new_cert" ]]
echo "Verified matching disposable signer and versionCode $old_version -> $new_version"
adb install "$old"
adb shell am force-stop "$package"
day=$(adb shell date +%Y-%m-01 | tr -d '\r')
python - "$work" "$day" <<'PY'
import json, sys
from pathlib import Path
from datetime import date
root=Path(sys.argv[1])
day=str(date.fromisoformat(sys.argv[2]))
bill={"id":"upgrade-utility","name":"Upgrade sample bill","date":day,"cents":10000,"direction":"EXPENSE","repeat":"MONTHLY","estimated":True}
income={"id":"upgrade-income","name":"Upgrade sample income","date":day,"cents":40000,"direction":"INCOME","repeat":"WEEKLY","estimated":False}
paid={"entryId":bill["id"],"originalDate":day,"date":day,"cents":12345,"estimated":False,"settled":True}
for filename, plan in (
    ("ledger.record",{"openingDate":day,"openingCents":80000,"entries":[bill,income],"adjustments":[paid]}),
    ("ledger.before-restore.record",{"openingDate":day,"openingCents":None,"entries":[income],"adjustments":[]}),
):
    (root/filename).write_bytes(("eden-local\n1\n"+json.dumps(plan,separators=(",",":"))).encode("utf-8"))
PY
adb shell "run-as $package mkdir -p files"
for filename in ledger.record ledger.before-restore.record; do
    adb shell "run-as $package sh -c 'cat > files/$filename'" < "$work/$filename"
done
assert_records() {
    for filename in ledger.record ledger.before-restore.record; do
        adb exec-out run-as "$package" cat "files/$filename" > "$work/read-$filename"
        cmp "$work/$filename" "$work/read-$filename"
        sha256sum "$work/read-$filename"
    done
}
assert_installed() {
    local info
    info=$(adb shell dumpsys package "$package" | tr -d '\r')
    grep -F "versionCode=$1 " <<< "$info"
}
first_install() {
    adb shell dumpsys package "$package" | tr -d '\r' | sed -n 's/^[[:space:]]*firstInstallTime=//p' | head -n 1
}
assert_visible() {
    adb shell input keyevent 82
    adb shell am start -W -n "$activity"
    for attempt in 1 2 3 4 5 6; do
        if timeout 15s adb shell uiautomator dump /sdcard/ledger-upgrade-window.xml >/dev/null 2>&1 &&
            adb exec-out cat /sdcard/ledger-upgrade-window.xml > "$work/window.xml" &&
            grep -Fq 'Upgrade sample bill' "$work/window.xml" &&
            grep -Fq 'Paid' "$work/window.xml" &&
            grep -Fq '123.45' "$work/window.xml"; then
            echo "Rendered paid bill and actual amount in app"
            return 0
        fi
        sleep 2
    done
    echo "Rendered upgrade fixture not found" >&2
    return 1
}
assert_installed "$old_version"
original_install=$(first_install)
[[ -n "$original_install" ]]
assert_records
assert_visible
adb shell am force-stop "$package"
# Install over the existing app. No uninstall, clear-data, or downgrade flags here.
adb install -r "$new"
assert_installed "$new_version"
[[ "$(first_install)" == "$original_install" ]]
assert_records
assert_visible
adb shell am force-stop "$package"
assert_records
echo "PASS: actual install-over preserved both records and rendered paid history"
# Only after successful proof, remove the disposable test fixture for unrelated fresh-install tests.
adb uninstall "$package"
adb shell rm -f /sdcard/ledger-upgrade-window.xml
