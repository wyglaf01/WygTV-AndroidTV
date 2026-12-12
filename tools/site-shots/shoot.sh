#!/usr/bin/env bash
# Takes the website screenshots on an Android TV emulator (run by .github/workflows/site-shots.yml).
#   shoot.sh <apk> <shotsDir> <providerUrl as seen from the emulator>
# Each scene starts the app fresh with prepared settings, then drives it with remote-control keys.
set -u
APK=$1; OUT=$2; HOST=$3
PKG=com.wygtv.tv
mkdir -p "$OUT/raw" "$OUT/ui"
adb install -r -g "$APK" >/dev/null
adb shell settings put system screen_off_timeout 2147483647
adb shell svc power stayon true
adb shell setprop persist.sys.timezone America/Chicago 2>/dev/null || true

prefs() { # prefs <start_screen> <theme> -> writes the app's settings file
  python3 - "$HOST" "$1" "$2" > /tmp/wygtv.xml <<'PY'
import json, sys
from xml.sax.saxutils import escape
host, start, theme = sys.argv[1:4]
p = [{"id": "demo-1", "type": "xtream", "title": "Home media server", "host": host, "user": "demo", "pass": "demo", "expiry": "", "epg": "", "added": 1764000000000},
     {"id": "demo-2", "type": "m3u", "title": "Demo playlist", "url": "https://wyglaf01.github.io/WygTV-AndroidTV/demo.m3u", "epg": "", "added": 1764000000001}]
s = {"playlists": json.dumps(p), "active_playlist": "demo-1", "type": "xtream", "title": "Home media server", "host": host,
     "user": "demo", "pass": "demo", "expiry": "", "m3u_url": "", "epg_url": "", "start_screen": start, "theme": theme}
b = {"update_check_startup": False, "storage_permission_asked": True, "favorites_migrated": True, "vod_favorites_to_mylist": True}
print("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>")
for k, v in s.items(): print(f'    <string name="{k}">{escape(v, {chr(34): "&quot;"})}</string>')
for k, v in b.items(): print(f'    <boolean name="{k}" value="{str(v).lower()}" />')
print("</map>")
PY
  adb shell am force-stop $PKG
  adb push /tmp/wygtv.xml /data/local/tmp/wygtv.xml >/dev/null
  adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/wygtv.xml shared_prefs/wygtv.xml'"
}
launch() { adb shell monkey -p $PKG -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1 || adb shell monkey -p $PKG 1 >/dev/null; sleep "${1:-12}"; }
k() { for key in "$@"; do adb shell input keyevent "KEYCODE_$key"; sleep 1.2; done; }
hold_ok() { adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2; }
n=0
s() { # s <name>: screenshot + what has focus
  n=$((n + 1)); local f; f=$(printf '%02d-%s' $n "$1")
  sleep "${2:-2}"
  adb exec-out screencap -p > "$OUT/raw/$f.png"
  timeout 20 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb pull /sdcard/ui.xml "$OUT/ui/$f.xml" >/dev/null 2>&1
  echo "shot $f"
}

# ---- Live TV
prefs live midnight; launch 15
s live-start
k DPAD_DOWN; s live-d1
k DPAD_DOWN DPAD_DOWN; s live-d3
k DPAD_RIGHT; s live-r1 4
k DPAD_DOWN; s live-r1d1 6
k DPAD_RIGHT; s live-r2 6
k DPAD_CENTER; s live-play 10
k DPAD_CENTER; s live-bar 2
k BACK; s live-back1
k BACK; s live-back2

# ---- TV Guide
prefs guide midnight; launch 15
s guide-start 4
k DPAD_DOWN; s guide-d1 3

# ---- Side menu, Movies, Settings
prefs home midnight; launch 15
s home
k BACK; s home-rail
k DPAD_DOWN; s rail-d1
k DPAD_DOWN; s rail-d2
k DPAD_DOWN; s rail-d3
k DPAD_DOWN; s rail-d4
k DPAD_CENTER; s rail-open 8
k DPAD_RIGHT; s rail-open-r 6
k DPAD_CENTER; s poster-ok 6
k DPAD_CENTER; s movie-play 10
k DPAD_CENTER; s movie-bar 2
k BACK BACK BACK; s after-movie
k BACK; s after-movie-rail
for i in 1 2 3 4 5 6 7 8; do k DPAD_DOWN; done; s rail-bottom
k DPAD_CENTER; s rail-bottom-open 5

# ---- Themes (Live TV screen)
for t in midnight gold steampunk cyan brown contrast amber; do prefs live $t; launch 12; k DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_RIGHT; s "theme-$t" 4; done
adb shell am force-stop $PKG
echo done
