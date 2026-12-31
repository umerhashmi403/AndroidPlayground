# shellcheck shell=bash
# Helpers that more than one suite uses. Sourced by e2e.sh.

unlock_settings() { enter_password "$PW" d30 > /dev/null; tap_node id "$PKG:id/unlockSettings" > /dev/null; sleep 3; home; }
unlock_apps() { unlock_apps_wait; home; }
quick_rebooted() { local u; u="$(timeout 5 adb shell cut -d. -f1 /proc/uptime 2> /dev/null | tr -d '\r')"; [ -z "$u" ] || [ "$u" -lt "$1" ] 2> /dev/null; }
find_scroll_any() { # selector... -> taps it, scrolling in the top half (clear of the keyboard)
  for _ in $(seq 1 12); do tap_node "$@" && return 0; up_swipe; done
  for _ in $(seq 1 8); do down_swipe; tap_node "$@" && return 0; done
  return 1
}
# open_page user|admin <its button on the main screen> <its button in Admin options> <its activity>.
# Again if a tap got lost. A page that didn't open used to go unnoticed: the taps that followed went
# nowhere, and the check blamed Settings Gate.
open_page() {
  for _ in 1 2 3; do
    if [ "$1" = admin ]; then open_admin && tap_scroll id "$PKG:id/$3" > /dev/null
    else open_app; tap_scroll id "$PKG:id/$2" > /dev/null; fi
    for _ in $(seq 1 12); do focus | grep -q "$4" && return 0; sleep 0.5; done
    say "$4 didn't open ($(focus)); trying again"; calm
  done
  return 1
}
open_limits() { open_page "$1" limits adminLimits LimitsActivity; } # admin|user
open_sites() { open_page "$1" sites adminSites SitesActivity; }
add_site() { open_sites user
  tap_node id "$PKG:id/sitesNew" > /dev/null; sh_ "input text '$1'" > /dev/null; sleep 0.5; hide_ime
  tap_node id "$PKG:id/sitesAdd" > /dev/null; sleep 1.5; tap_node any '(block|only this page)' --clickable > /dev/null; sleep 2; home; }
open_media() { open_page "$1" media adminMedia MediaActivity; }
open_video() { open_page "$1" video adminVideo VideoActivity; }
limit_note() { # pkg -> title of Settings Gate's daily-limit notification for it (empty if none)
  sh_ dumpsys notification --noredact | awk -v t="tag=limit:$1 " '
    index($0, "NotificationRecord(") { on = index($0, t) > 0; if (on) seen = 1 }
    on && /android\.title=/ { sub(/.*android\.title=[A-Za-z.]+ \(/, ""); sub(/\)[[:space:]]*$/, ""); print; done = 1; exit }
    END { if (seen && !done) print "(showing; title not readable)" }'
}
field_of() { # pkg -> its limit field's text on the open Limits screen (empty = no limit)
  local n="" t
  for _ in $(seq 1 8); do n="$(node_attr desc "limit $1")" && break; up_swipe; done
  [ -n "$n" ] || for _ in $(seq 1 8); do down_swipe; n="$(node_attr desc "limit $1")" && break; done
  [ -n "$n" ] || { echo "no-field"; return 1; }
  t="$(echo "$n" | grep -o "text='[^']*'" | sed "s/^text='//; s/'$//")"
  case "$t" in "no limit") echo "" ;; *) echo "$t" ;; esac
}
set_limits() { # admin|user "pkg=minutes ..." (nothing after = = no limit) -> "pkg=value" for each, read back after reopening
  local kv p v
  open_limits "$1" || { echo "not-opened"; return 1; }
  for kv in $2; do
    p="${kv%%=*}"; v="${kv#*=}"
    find_scroll_any desc "limit $p" > /dev/null || continue
    sh_ input keyevent KEYCODE_MOVE_END $(printf 'KEYCODE_DEL %.0s' $(seq 1 6)) > /dev/null
    [ -n "$v" ] && sh_ input text "$v" > /dev/null
    sleep 0.5; hide_ime
  done
  find_scroll_any any '(save limits)' --clickable > /dev/null; sleep 1.5
  tap_node any '(save)' --clickable > /dev/null && sleep 1.5
  home; open_limits user > /dev/null
  for kv in $2; do p="${kv%%=*}"; echo "$p=$(field_of "$p")"; done
  home
}
lim_of() { echo "$1" | tr ' ' '\n' | grep "^$2=" | head -1 | cut -d= -f2-; }   # set_limits output, pkg
wait_paused() { # pkg max-seconds -> seconds until paused (0 = not within the time)
  local t0; t0=$(date +%s)
  while [ $(( $(date +%s) - t0 )) -lt "$2" ]; do
    [ "$(suspended_state "$1")" = true ] && { echo $(( $(date +%s) - t0 )); return 0; }
    sleep 2
  done
  echo 0
}
open_status() {
  open_app; tap_scroll id "$PKG:id/blockerStatus" > /dev/null
  for _ in $(seq 1 10); do focus | grep -q StatusActivity && { sleep 3; return 0; }; sleep 0.5; done
  return 1
}
# Admin options; again if a tap got lost, as happens on a phone that has just restarted.
open_admin() {
  for _ in 1 2 3; do
    enter_password "$PW" admin
    for _ in $(seq 1 12); do focus | grep -q AdminActivity && return 0; sleep 0.5; done
    say "Admin options didn't open ($(focus)); trying again"; calm
  done
  return 1
}
tick_running() {
  open_admin || return 1
  find_scroll_any text '(running: accessibility service.*)' || return 1
  sleep 0.5; dump && find_node text '(running: accessibility service.*)' | grep -q "checked=True\|checked=true" || return 1
  find_scroll "$PKG:id/saveExpected" || return 1
  sleep 1.5; tap_node any '(save anyway)' --clickable > /dev/null; sleep 1
  for _ in $(seq 1 6); do node_attr id "$PKG:id/protectedStatus" | grep -q "running $BLOCKER_A11Y" && return 0; down_swipe; done
  return 1
}

CHROME=com.android.chrome
chrome_ready() {
  # Chrome's first-run screens would cover the page: skip them (debuggable emulator only).
  sh_ "echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line" > /dev/null
  sh_ am set-debug-app --persistent "$CHROME" > /dev/null 2>&1
  sh_ pm grant "$CHROME" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1   # no notification prompt
  sh_ am force-stop "$CHROME" > /dev/null
}
chrome_page() { # url name -> blocked | open | other: <focus>
  sh_ am start -W -a android.intent.action.VIEW -d "$1" -p "$CHROME" > /dev/null 2>&1; sleep 7
  # Chrome's own first-use prompts (notifications, sign-in) sit over the page: dismiss them.
  for _ in 1 2 3; do
    dump > /dev/null
    tap_node any '(no thanks|not now|skip|use without an account|got it)' --clickable > /dev/null || break
    sleep 2
  done
  dump > /dev/null; cp "$DUMP" "$OUT/sites-$2.xml"; shot "sites-$2"
  if grep -qiE "BLOCKED_BY_ADMINISTRATOR|is blocked|blocked by your|doesn.t allow you to view" "$DUMP"; then echo blocked
  elif focus | grep -q "$CHROME"; then echo open
  else echo "other: $(focus)"; fi
}
