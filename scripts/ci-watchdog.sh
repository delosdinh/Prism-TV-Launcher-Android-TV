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
# HANG_STACKS: gdb watches the emulator from the start, for the stack it crashes with (its own crash reporter holds the
# process by the time anything else could look, and leaves no report).
_stacks() {
  local qemu
  command -v gdb >/dev/null || { sudo -n apt-get update -qq; sudo -n apt-get install -y -qq gdb; } >/dev/null 2>&1
  command -v gdb >/dev/null || { echo "::warning::no gdb, so no stacks"; return; }
  qemu="$(pgrep -f 'qemu-system' | head -n 1)"; [ -n "$qemu" ] || return
  sudo -n gdb -p "$qemu" -batch -nx -ex 'set pagination off' -ex 'handle all nostop noprint pass' \
    -ex 'handle SIGSEGV SIGBUS SIGILL SIGFPE SIGABRT stop print' -ex 'continue' -ex 'info program' \
    -ex 'bt 40' -ex 'info registers' -ex 'x/8i $pc' -ex 'info sharedlibrary' -ex 'thread apply all bt 10' -ex 'kill' \
    2>&1 | grep -vE '^\[(New|Thread .* exited|Switching)|^warning|Reading symbols|No debugging symbols' > "$_host.stacks"
}
_started=$(date +%s)
_host="$(mktemp)"
lscpu | grep -E 'Model name|^Flags' | sed -E 's/Flags:.*(avx512f).*/\1/; s/^Flags.*/no avx512/' | tee "$_host"
_watch &
_watcher=$!
_stacker=""
[ -z "${HANG_STACKS:-}" ] || { _stacks & _stacker=$!; }
trap 'kill "$_watcher" $_stacker 2>/dev/null; cp "$_host" "$OUT/host.txt"; [ ! -f "$_host.stacks" ] || cp "$_host.stacks" "$OUT/stacks.txt"' EXIT
