# Menu languages: the newer features' screens in each language given, plus what's still English or cut short
# there. Sourced by ci-screenshots.sh, which defines shot, start, cap, key, B, DARK, OUT, PKG and ACT, and only run
# when the workflow is started by hand with "shots: languages" (about 5 minutes a language).
# Pictures go to i18n/<tag>/, the lists to i18n/<tag>.txt.
language_shots() { # tag…
  local HA=() KIDS=(--ez demoProfiles true --ez kidsHome true --es activeProfile p-kids) ha_pid="" tag f
  local usage; usage="$(adb shell appops get "$PKG" GET_USAGE_STATS | tr -d '\r')"
  if command -v python3 >/dev/null && adb reverse tcp:8123 tcp:8123 >/dev/null 2>&1; then
    python3 tools/ha-standin/ha_standin.py --port 8123 > "$OUT/ha-standin-i18n.txt" 2>&1 &
    ha_pid=$!
    sleep 2
    HA=(--es ha http://127.0.0.1:8123 --es haToken prism-standin-token)
  fi
  adb shell appops set "$PKG" GET_USAGE_STATS allow
  for tag in "$@"; do
    mkdir -p "$OUT/i18n/$tag"
    start "${B[@]}" "${DARK[@]}" --es screen home --ei col 0; sleep 2
    adb shell dumpsys activity "$ACT" i18n "$tag" >/dev/null 2>&1; sleep 1
    lang() { local name="$1"; shift; WAIT="${WAIT:-3}" shot "i18n/$tag/$name" "${B[@]}" "${DARK[@]}" "$@"; }
    page() { local name="$1" p="$2" focus="$3"; shift 3; lang "$name" --es screen settings --es page "$p" --ei focus "$focus" "$@"; }
    # Every row of Settings' first page, so each one's help is drawn (and checked for its length) too.
    page 01-settings Root 0
    for _ in $(seq 1 12); do key KEYCODE_DPAD_DOWN 0.4; done; sleep 1; cap "i18n/$tag/02-settings-middle"
    for _ in $(seq 1 11); do key KEYCODE_DPAD_DOWN 0.4; done; sleep 1; cap "i18n/$tag/03-settings-end"
    WAIT=6 page 04-storage Storage 1
    WAIT=5 page 05-storage-app StorageApp 1 --es pkg com.android.vending
    page 06-phone-companion PhoneCompanion 0
    page 07-media-servers MediaServers 0
    page 08-keyboard Keyboard 1
    page 09-screensaver Screensaver 5 --es aerial prism --es ssClock large
    page 10-home-app HomeApp 0
    page 11-software-update SoftwareUpdate 1
    page 12-home-screen HomeScreen 6
    page 13-access Access 0
    page 14-remote-buttons RemoteButtons 2 --ez demoRemote true
    page 15-backup Backup 0 --ez demoRemote false
    page 16-keyboard-languages KeyboardLanguages 0
    page 17-widgets Widgets 1
    page 18-screen-time ScreenTime 0 --ez demoProfiles true --es activeProfile p-kids --ei screenLimit 60 --es downtime 21:00-07:00 --ei usedMinutes 42
    page 19-about About 1
    for f in Welcome Home Power Access Look Restore Done; do lang "20-tour-$f" --es screen tour --es tourStep "$f"; done
    lang 20-tour-Pro --es screen tour --es tourStep Pro --ez tourPro true
    lang 30-kids-home "${KIDS[@]}" --es screen home --ei kidsFocus 1
    lang 31-kids-control-centre "${KIDS[@]}" --es screen controlcentre --ei focus 16
    lang 32-kids-passcode "${KIDS[@]}" --es screen grownups --ei entered 2 --ei focus 6
    page 33-profiles Profiles 10 "${KIDS[@]}"
    page 34-allowed-apps Restrictions 0 "${KIDS[@]}"
    lang 40-connection --es screen controlcentre --ei col 2 --ei focus 40 --es netCheck wifi
    lang 41-connection-testing --es screen controlcentre --ei col 2 --ei focus 40 --es netCheck testing
    lang 42-connection-weak --es screen controlcentre --ei col 2 --ei focus 41 --es netCheck weak
    if [ -n "$ha_pid" ]; then
      WAIT=8 lang 50-smart-home-control-centre "${HA[@]}" --es screen controlcentre --ei col 2 --ei focus 1000
      WAIT=5 page 51-smart-home SmartHome 0 "${HA[@]}"
      WAIT=5 page 52-smart-home-accessories SmartHomeTiles 2 "${HA[@]}"
      WAIT=5 page 53-smart-home-cameras SmartHomeCameras 0 "${HA[@]}"
      WAIT=6 page 54-smart-home-signed-out SmartHome 0 --es ha off
      WAIT=5 page 55-smart-home-sign-in SmartHomeSignIn 0
    fi
    lang 60-search --es screen search --es text s --ei focus 1
    WAIT=6 lang 61-screensaver --es aerial prism --es ssClock large --es nowPlaying "'Golden Hour'" --es screen aerial
    key KEYCODE_BACK 1.5
    adb shell dumpsys activity "$ACT" i18n 2>/dev/null | tr -d '\r' | sed -n '/language /,$p' > "$OUT/i18n/$tag.txt"
    head -1 "$OUT/i18n/$tag.txt"
  done
  unset -f lang page
  # Back to the TV's own language for whatever comes next.
  start "${B[@]}" "${DARK[@]}" --es screen home --ei col 0; sleep 2
  adb shell dumpsys activity "$ACT" i18n auto >/dev/null 2>&1
  case "$usage" in *allow*) ;; *) adb shell appops set "$PKG" GET_USAGE_STATS default ;; esac
  if [ -n "$ha_pid" ]; then kill "$ha_pid" 2>/dev/null; adb reverse --remove tcp:8123 >/dev/null 2>&1; fi
}
