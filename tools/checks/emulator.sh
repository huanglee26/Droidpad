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
# The welcome screen comes first, once. Its last button is further down on small screens.
node "Welcome to PadLink" >/dev/null && echo "ok   welcome screen opens by itself"
copies=$(adb shell dumpsys activity activities | grep -E "Hist +#[0-9]+: ActivityRecord.*WelcomeActivity" | sort -u | wc -l)
[ "$copies" = 1 ] || { echo "FAIL: $copies welcome screens on top of each other"; exit 1; }
adb exec-out screencap -p > welcome1.png
adb shell input swipe 500 1900 500 300 300; sleep 1
adb exec-out screencap -p > welcome2.png
read -r x y on <<<"$(node "Look around first")"
adb shell input tap "$x" "$y"; sleep 2
for name in PlayStation Switch Xbox; do
  read -r x y on <<<"$(node "$name")"
  [ "$on" = false ] || { echo "$name was already chosen"; exit 1; }
  tap "$x" "$y"
  read -r x y on <<<"$(node "$name")"
  [ "$on" = true ] || { echo "FAIL: the tap on $name did nothing"; exit 1; }
  echo "ok   tapped $name"
done
tap 15 400 15 900   # two fingers on the empty edge: only has to be accepted
echo "Screen taps work on Android $(adb shell getprop ro.build.version.release)"

# The Shizuku guide, on a phone without Shizuku
adb root >/dev/null; sleep 3; adb wait-for-device
adb shell am start -W -n io.github.padlink/.ShizukuGuideActivity >/dev/null
sleep 2
node "1. Install Shizuku" >/dev/null && node "Open the Play Store" >/dev/null && echo "ok   Shizuku guide opens"
if [ -n "${SHOTS:-}" ]; then
  pip install -q pillow
  shoot() { [ -f "$1.png" ] && cp "$1.png" shot.png || adb exec-out screencap -p > shot.png; python3 -c "
from PIL import Image; i = Image.open('shot.png').convert('RGB'); i.resize((540, 540 * i.height // i.width)).save('shot.jpg', quality=70)"; base64 -w 900 shot.jpg | sed "s/^/IMG $1 /"; }
  shoot welcome1; shoot welcome2
  shoot guide1; adb shell input swipe 500 1900 500 400 400; sleep 1; shoot guide2; adb shell input swipe 500 1900 500 400 400; sleep 1; shoot guide3
  # Scrolls the main screen until the text shows, then taps it.
  choose() { for _ in 1 2 3 4 5 6; do
    if at=$(node "$1" 2>/dev/null); then read -r x y on <<<"$at"; adb shell input tap "$x" "$y"; sleep 1; return; fi
    adb shell input swipe 500 1700 500 900 400; sleep 1; done; echo "FAIL: $1 not found"; exit 1; }
  adb shell input keyevent 4; sleep 2; shoot main1
  choose "Rhythm"; shoot rhythm; choose "This phone"; choose "Screen taps"; shoot main2
  adb shell input swipe 500 1700 500 700 400; sleep 1; shoot main3
  adb shell am start -W -n io.github.padlink/.KeyBindActivity >/dev/null; sleep 2; shoot keys1
fi
