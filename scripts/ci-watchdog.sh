# Sourced by the emulator scripts, after $OUT and $PKG are set. A stalled emulator (or app) left `adb shell` waiting
# for ever, until the job's time limit: nothing said where it had stopped. After six minutes with nothing new in $OUT
# (the longest quiet step takes about one) this writes what the app and the emulator were doing to $OUT/stalled.txt
# and ends the script, so what was captured is still published.
STALL_AFTER="${STALL_AFTER:-360}"
_main=$$
_descendants() { local c; for c in $(pgrep -P "$1"); do [ "$c" = "${2:-}" ] || { _descendants "$c" "${2:-}"; echo "$c"; }; done; }
_watch() {
  local newest quiet pid self=$BASHPID
  while kill -0 "$_main" 2>/dev/null; do
    sleep 20
    newest="$(find "$OUT" -type f -printf '%T@\n' 2>/dev/null | sort -n | tail -n 1 | cut -d. -f1)"
    quiet=$(( $(date +%s) - ${newest:-$_started} ))
    [ "$quiet" -ge "$STALL_AFTER" ] || continue
    echo "::warning::the emulator stopped answering: nothing new for ${quiet} s; ending the run"
    {
      echo "last file: $(ls -t "$OUT" | head -n 1)"
      echo "waiting on:"; ps -eo pid,etimes,args | grep -E '[a]db ' | cut -c1-220
      echo "== uptime"; timeout 20 adb shell uptime
      echo "== top"; timeout 30 adb shell top -b -n 1 -m 12
      pid="$(timeout 20 adb shell pidof "$PKG" | tr -d '\r')"
      echo "== $PKG pid ${pid:-none}"
      if [ -n "$pid" ]; then timeout 20 adb root; sleep 3; timeout 60 adb shell debuggerd -b "$pid"; fi
      echo "== logcat"; timeout 60 adb logcat -d -t 1500
    } > "$OUT/stalled.txt" 2>&1
    grep -A40 -E '"(main|RenderThread)"|name: (RenderThread|.*prismtv.*)' "$OUT/stalled.txt" | head -n 120
    # The script itself first, so that it doesn't go on to its next step when the step it waits on ends.
    kill -STOP "$_main"; kill $(_descendants "$_main" "$self") 2>/dev/null
    kill -TERM "$_main"; kill -CONT "$_main"
    return
  done
}
_started=$(date +%s)
_watch &
_watcher=$!
trap 'kill "$_watcher" 2>/dev/null' EXIT
