#!/usr/bin/env bash
# Checks on a running emulator that Android accepts our screen taps from the shell user, which is what Shizuku gives us.
# Usage: emulator.sh PadLink.apk
set -euo pipefail
adb install -r "$1" >/dev/null
adb shell pm grant io.github.padlink android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell am start -W -n io.github.padlink/.MainActivity >/dev/null
sleep 5
apk=$(adb shell pm path io.github.padlink | head -1 | tr -d '\r' | sed 's/^package://')
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml; }
node() { screen | python3 -c '
import re, sys
want = sys.argv[1]
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if f"text=\"{want}\"" in n:
        x1, y1, x2, y2 = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2, re.search(r"selected=\"(\w+)\"", n).group(1)); break
else: sys.exit(f"{want} is not on the screen")
' "$1"; }
tap() { adb shell "CLASSPATH=$apk app_process / io.github.padlink.TouchInjector $*"; }
for name in PlayStation Switch Xbox; do
  read -r x y on <<<"$(node "$name")"
  [ "$on" = false ] || { echo "$name was already chosen"; exit 1; }
  tap "$x" "$y"
  read -r x y on <<<"$(node "$name")"
  [ "$on" = true ] || { echo "FAIL: the tap on $name did nothing"; exit 1; }
  echo "ok   tapped $name"
done
tap 100 400 300 900   # two fingers: only has to be accepted
echo "Screen taps work on Android $(adb shell getprop ro.build.version.release)"
