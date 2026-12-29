# Sourced by the emulator scripts, after $OUT and $PKG are set. When the emulator died or stalled, `adb` waited for
# ever, until the job's time limit, and nothing said where it had stopped. Once the emulator's process is gone, or
# after six minutes with nothing new in $OUT (the longest quiet step takes about one), this writes what is known to
# $OUT/stalled.txt and ends the script, so what was captured is still published. $OUT/host.txt has the emulator's
# memory over the run.
STALL_AFTER="${STALL_AFTER:-360}"
_main=$$
_descendants() { local c; for c in $(pgrep -P "$1"); do [ "$c" = "${2:-}" ] || { _descendants "$c" "${2:-}"; echo "$c"; }; done; }
_watch() {
  local newest quiet pid qemu why seen=0 self=$BASHPID
  while kill -0 "$_main" 2>/dev/null; do
    sleep 20
    newest="$(find "$OUT" -type f -printf '%T@\n' 2>/dev/null | sort -n | tail -n 1 | cut -d. -f1)"
    quiet=$(( $(date +%s) - ${newest:-$_started} ))
    qemu="$(pgrep -f 'qemu-system' | head -n 1)"
    [ -z "$qemu" ] || seen=1
    # (Outside $OUT until the end, where it would count as something new.)
    echo "$(date +%T) emulator ${qemu:-gone} $(ps -o rss=,nlwp= -p "${qemu:-1}" 2>/dev/null | tr -s ' ') free $(free -m | awk '/^Mem/ {print $7}') MB, $(ls -t "$OUT" | head -n 1)" >> "$_host"
    if [ -z "$qemu" ] && [ "$seen" = 1 ]; then why="the emulator's process is gone"
    elif [ "$quiet" -ge "$STALL_AFTER" ]; then why="nothing new for ${quiet} s"
    else continue; fi
    echo "::warning::emulator run ended early: $why, after $(ls -t "$OUT" | head -n 1)"
    {
      echo "$why"
      echo "last file: $(ls -t "$OUT" | head -n 1)"
      echo "waiting on:"; ps -eo pid,etimes,args | grep -E '[a]db ' | cut -c1-220
      echo "== kernel"; sudo -n dmesg 2>/dev/null | grep -iE 'oom|killed|segfault|traps:|general protection' | tail -n 20
      echo "== crash reports"; find /tmp -maxdepth 4 -path '*emu-crash*' -type f 2>/dev/null | head
      echo "== host memory"; tail -n 30 "$_host"
      echo "== uptime"; timeout 20 adb shell uptime
      echo "== top"; timeout 30 adb shell top -b -n 1 -m 12
      pid="$(timeout 20 adb shell pidof "$PKG" | tr -d '\r')"
      echo "== $PKG pid ${pid:-none}"
      if [ -n "$pid" ]; then timeout 20 adb root; sleep 3; timeout 60 adb shell debuggerd -b "$pid"; fi
      echo "== logcat"; timeout 60 adb logcat -d -t 1500
    } > "$OUT/stalled.txt" 2>&1
    head -n 60 "$OUT/stalled.txt"
    grep -A40 -E '"(main|RenderThread)"|name: (RenderThread|.*prismtv.*)' "$OUT/stalled.txt" | head -n 120
    # The script itself first, so that it doesn't go on to its next step when the step it waits on ends.
    kill -STOP "$_main"; kill $(_descendants "$_main" "$self") 2>/dev/null
    kill -TERM "$_main"; kill -CONT "$_main"
    return
  done
}
# HANG_STACKS: when a launch or a screenshot has waited for more than 9 s, what each side is doing: the app's threads,
# and the emulator's (gdb), twice, so that a thread that spins can be told from one that waits. At most four times.
_stacks() {
  local n=0 qemu pid
  command -v gdb >/dev/null || sudo -n apt-get install -y -qq gdb >/dev/null 2>&1
  while kill -0 "$_main" 2>/dev/null && [ "$n" -lt 4 ]; do
    sleep 2
    ps -eo etimes,args | awk '$1 > 9 && /[a]db .*(screencap|am start)/ {f=1} END {exit !f}' || continue
    qemu="$(pgrep -f 'qemu-system' | head -n 1)"; [ -n "$qemu" ] || return
    n=$((n + 1))
    {
      echo "##### $(date +%T) slow step $n, after $(ls -t "$OUT" | head -n 1)"
      ps -eo etimes,args | grep -E '[a]db .*shell|[a]db .*exec-out' | cut -c1-200
      for _ in 1 2; do
        echo "== busiest emulator threads"; top -H -b -n 1 -d 1 -p "$qemu" | sed -n '7,17p'
        sudo -n timeout 40 gdb -p "$qemu" -batch -nx -ex 'set pagination off' -ex 'thread apply all bt 14' 2>/dev/null | grep -E '^(Thread|#)' | cut -c1-200
      done
      pid="$(timeout 5 adb shell pidof "$PKG" | tr -d '\r')"
      echo "== $PKG ${pid:-not answering}"
      [ -z "$pid" ] || timeout 20 adb shell "su 0 debuggerd -b $pid" | grep -A28 -E '"(main|RenderThread|hwuiTask.*)"|name: RenderThread|ncer\.' | head -n 90
      timeout 10 adb logcat -d -t 60
    } >> "$_host.stacks" 2>&1
    sleep 6
  done
}
_started=$(date +%s)
_host="$(mktemp)"
lscpu | grep -E 'Model name|^Flags' | sed -E 's/Flags:.*(avx512f).*/\1/; s/^Flags.*/no avx512/' | tee "$_host"
_watch &
_watcher=$!
_stacker=""
[ -z "${HANG_STACKS:-}" ] || { _stacks & _stacker=$!; }
trap 'kill "$_watcher" $_stacker 2>/dev/null; cp "$_host" "$OUT/host.txt"; [ ! -f "$_host.stacks" ] || cp "$_host.stacks" "$OUT/stacks.txt"' EXIT
