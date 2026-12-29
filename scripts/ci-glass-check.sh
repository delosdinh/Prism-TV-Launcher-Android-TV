#!/usr/bin/env bash
# Control Centre's glass only, in about ten minutes on one emulator (Android CI's "emulators" input, part "glass"):
# the shots of ci-screenshots.sh's 08i-08m, and frame timings of the same walk around Control Centre in Liquid and in
# Frosted, with one shared blur and with a blur for every tile (PerfSwitches.frostShared).
set -uo pipefail
APK="${1:-app/build/outputs/apk/github/debug/app-github-debug.apk}"
OUT="${2:-shots}"
PKG=com.prismtv.launcher
ACT="$PKG/.MainActivity"
mkdir -p "$OUT"
STALL_AFTER="${STALL_AFTER:-180}"
. "$(dirname "$0")/ci-watchdog.sh"

adb wait-for-device
for _ in $(seq 1 150); do
  [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break
  sleep 2
done
sleep 8
adb shell getprop ro.build.version.sdk | tee "$OUT/device.txt"
adb install -r -g "$APK"
adb shell input keyevent KEYCODE_WAKEUP || true

say() { echo "$(date +%T) $*" | tee -a "$OUT/frames.txt"; }
start() { timeout 120 adb shell am start -W -n "$ACT" "$@" >/dev/null 2>&1; }
shot() { local name="$1"; shift; start "$@"; sleep 5; timeout 120 adb exec-out screencap -p > "$OUT/$name.png"; say "captured $name"; }
perf() { timeout 60 adb shell dumpsys activity "$ACT" perf "$@" >/dev/null 2>&1 || true; }
B=(--ez demo true --ez autorotate false --es clock "9:41" --ez bannersOver false --ez dnd false --ez sounds true --es net wifi3 --es invite ok --es appearance dark)
CC_CARD=(--es topShelf spotlight --es wallpaper prism-dusk --es screen controlcentre --ei col 2)
start "${B[@]}" --es glass liquid --es screen home --ei col 0; sleep 6

shot 08i-cc-clear-beside-card   "${B[@]}" --es glass clear "${CC_CARD[@]}" --ei focus 14
shot 08j-cc-clear-banner        "${B[@]}" --es glass clear "${CC_CARD[@]}" --ei focus 7 --es banner "'Your TV will sleep in 15 minutes.'"
shot 08k-cc-frosted-beside-card "${B[@]}" --es glass frosted "${CC_CARD[@]}" --ei focus 14
shot 08l-cc-liquid-beside-card  "${B[@]}" --es glass liquid "${CC_CARD[@]}" --ei focus 14

walk() { # label, extra args
  local label="$1"; shift
  start "${B[@]}" "$@" --es screen home --ei col 0; sleep 5
  adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
  adb shell input keyevent KEYCODE_MENU; sleep 1.2
  for k in RIGHT DOWN DOWN LEFT DOWN RIGHT DOWN DOWN UP UP LEFT UP; do adb shell input keyevent "KEYCODE_DPAD_$k"; sleep 0.35; done
  adb shell input keyevent KEYCODE_BACK; sleep 1.2
  say "$label: $(adb shell dumpsys gfxinfo "$PKG" | tr -d '\r' | sed -nE 's/^ *(Total frames rendered|50th percentile|90th percentile|99th percentile): /\1 /p' | tr '\n' ',')"
}
for n in 1 2 3; do
  walk "liquid-shared-$n" --es glass liquid
  walk "frosted-shared-$n" --es glass frosted
  perf frostShared off
  walk "frosted-own-blurs-$n" --es glass frosted
  walk "liquid-own-blurs-$n" --es glass liquid
  perf frostShared on
done
perf frostShared off
shot 08m-cc-frosted-own-blurs "${B[@]}" --es glass frosted "${CC_CARD[@]}" --ei focus 14
perf frostShared on
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1 || true
