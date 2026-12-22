#!/bin/sh
# Copies the clips in art/tv/ to the TV, then swaps them in together. Can be stopped and run again.
# Usage: sh push.sh <tv address> [seconds to pause between clips, if somebody is watching]
cd "$(dirname "$0")/art/tv" 2>/dev/null || { echo "Run art/fetch.py and art/render.py first."; exit 1; }
export ANDROID_SERIAL="$1:5555"; D=/sdcard/Android/data/app.anytvart/files; N=$D/new; bad=0
size() { stat -c %s "$1" 2>/dev/null || stat -f %z "$1"; }
adb connect "$ANDROID_SERIAL" >/dev/null; adb shell "mkdir -p $N/videos $N/home" || exit 1
for d in videos home; do
  have=$(adb shell "cd $N/$d && stat -c '%s %n' *.mp4 2>/dev/null" | tr -d '\r')
  for f in "$d"/*.mp4; do n=$(basename "$f")
    echo "$have" | grep -qxF "$(size "$f") $n" && continue
    adb push "$f" "$N/$d/" </dev/null >/dev/null 2>&1 || { adb connect "$ANDROID_SERIAL" >/dev/null; sleep 5; adb push "$f" "$N/$d/" </dev/null >/dev/null 2>&1 || bad=$((bad+1)); }
    [ $bad -gt 5 ] && { echo "The TV went away. Run this again to carry on."; exit 2; }
    sleep "${2:-0}"
  done
  adb push "$d"/*.json "$N/$d/" >/dev/null || bad=$((bad+1))
done
[ $bad -gt 0 ] && { echo "$bad files did not copy. Run this again to carry on."; exit 2; }
adb push ../catalogue.json "$D/" >/dev/null && adb shell "cd $D && rm -rf videos home && mv new/videos new/home . && rmdir new && ls videos/*.mp4 | wc -l"
echo "Done. Press Home on the remote."
