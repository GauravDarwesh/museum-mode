#!/bin/sh
# Puts the TV back as setup.sh found it and removes the app with its paintings.
# Usage: sh undo.sh <tv address>
cd "$(dirname "$0")"; B="data/before-$1.txt"; [ -f "$B" ] || { echo "No notes for $1 in data/, so there is nothing to put back."; exit 1; }
export ANDROID_SERIAL="$1:5555"; adb connect "$ANDROID_SERIAL"; adb shell true || exit 1
while read -r a b c; do
  case "$a" in
    home) case "$b" in */*) adb shell cmd package set-home-activity "$b" </dev/null ;; esac ;;
    *) if [ -z "$c" ] || [ "$c" = null ]; then adb shell settings delete "$a" "$b" </dev/null; else adb shell settings put "$a" "$b" "$c" </dev/null; fi ;;
  esac
done < "$B"
adb uninstall app.anytvart && mv "$B" "$B.undone"
