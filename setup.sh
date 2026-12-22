#!/bin/sh
# Installs Museum Mode on a TV and makes it the screensaver. Writes down the old settings first, for undo.sh.
# Usage: sh setup.sh <tv address> [--home] [--now-playing]
#   --home         also use it as the TV's home screen
#   --now-playing  let it see which song is playing (AirPlay, music apps), to show it and quiet the radio
set -e
cd "$(dirname "$0")"; TV="$1"; [ -n "$TV" ] || { sed -n 2,6p "$0"; exit 1; }; shift
APK=dist/museum-mode.apk; [ -f "$APK" ] || { echo "Put museum-mode.apk in dist/ (from the Releases page), or run: sh scripts/build-apk.sh"; exit 1; }
[ -f config.json ] || { echo "First: cp config.example.json config.json, then put your town in it."; exit 1; }
export ANDROID_SERIAL="$TV:5555"; A=app.anytvart; D=/sdcard/Android/data/$A/files; B="data/before-$TV.txt"
adb connect "$ANDROID_SERIAL"; adb shell true || { echo "Choose Allow on the TV, then run this again."; exit 1; }
mkdir -p data
if [ ! -f "$B" ]; then
  for k in "secure screensaver_components" "secure screensaver_enabled" "system screen_off_timeout" "secure sleep_timeout"; do
    echo "$k $(adb shell settings get $k </dev/null | tr -d '\r')"; done > "$B.part"
  echo "home $(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME </dev/null | tail -1 | tr -d '\r')" >> "$B.part"
  mv "$B.part" "$B"
fi
adb install -r "$APK"
adb shell mkdir -p "$D"; adb push config.json "$D/config.json"; adb push art/catalogue.json "$D/catalogue.json"
adb shell settings put secure screensaver_components $A/.ArtDream
adb shell settings put secure screensaver_enabled 1
adb shell settings put system screen_off_timeout 600000     # art after 10 idle minutes
adb shell settings put secure sleep_timeout 7200000         # TV off 2 hours after the last button press
for o in "$@"; do case "$o" in
  --home) adb shell cmd package set-home-activity $A/.GalleryHome ;;
  --now-playing) adb shell cmd notification allow_listener $A/$A.MediaListener; adb shell appops set $A SYSTEM_ALERT_WINDOW allow ;;
  *) echo "Unknown option $o" ;; esac; done
echo "Installed. Next: sh push.sh $TV"
