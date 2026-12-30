# shellcheck shell=bash
# Seams (2.14.1): what happens where two features meet, or when something interrupts one. The other
# suites test one feature at a time in a tidy order, and a code review found 16 bugs they had
# missed, all in places like these. Each check below failed on 2.14.0 first (run this suite with the
# workflow's app_ref set to an older version to see a check fail on it).
#
# Runs as root after setup, to read Settings Gate's own state and to interrupt it halfway.
LIMA=app.sgtest.lima; LIMB=app.sgtest.limb
vid() { local p="$1"; shift; sh_ am start -W -n "$p/app.sgtest.VidActivity" "$@" > /dev/null 2>&1; }
in_front() { focus | grep -q "^$1/"; }
expects() { pref expected | grep -qF "$1"; }
since_mark() { timeout 20 adb logcat -d -v epoch -s SettingsGate:* 2> /dev/null | awk -v m="$1" '$1 >= m'; }
mark() { sh_ date +%s; }
as_root
SELF_ITEM="unrestricted battery $PKG"

# ---- S1. the setup guide's order: exempt Settings Gate, set the password, then protect the blockers
say "S1: Settings Gate's own battery check survives saving the protected apps"
sleep 32   # it's looked at every 30 s
if expects "$SELF_ITEM"; then result seams-own-battery-kept PASS "still expected after saving the protected apps"
else result seams-own-battery-kept FAIL "Settings Gate is exempt, but losing that is no longer watched for"; fi
expect_lockdown seams-own-battery-lost "dumpsys deviceidle whitelist -$PKG" "dumpsys deviceidle whitelist +$PKG"

# ---- S2. something switched off again in the moment a restore session finishes
say "S2: an item that flickers while the restore session ends stays expected"
KEPT=0; LOST=""
for try in 1 2 3; do
  no_lockdown_yet seams-restore-race || break
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null
  wait_lockdown 25 || { LOST="no lockdown to restore from"; break; }
  open_app; tap_scroll id "$PKG:id/restore" > /dev/null; sleep 3
  UPR="$(uptime_s)"; ENGAGED=""
  timeout 60 adb shell "while true; do appops set $BLOCKER SYSTEM_ALERT_WINDOW allow; sleep 0.15; appops set $BLOCKER SYSTEM_ALERT_WINDOW deny; sleep 0.15; done" > /dev/null 2>&1 &
  FL=$!
  wait_restart "$UPR"; kill "$FL" 2> /dev/null; wait "$FL" 2> /dev/null
  [ "$REBOOTED" = 1 ] || { LOST="the session never ended (try $try)"; sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 3; wait_restart "$UPR"; }
  wait_boot; as_root
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 4
  if expects "display over other apps $BLOCKER"; then KEPT=$((KEPT + 1)); else LOST="gone from the expected list after try $try"; fi
  in_lockdown && release_lockdown
  [ -n "$LOST" ] && break
done
if [ -z "$LOST" ]; then result seams-restore-race PASS "still expected after $KEPT restore sessions that ended while it was flickering"
else result seams-restore-race FAIL "$LOST (kept $KEPT times before)"; fi
if ! expects "display over other apps $BLOCKER"; then   # put it back for the checks below
  say "ticking display over other apps again"
  enter_password "$PW" admin; for _ in $(seq 1 20); do focus | grep -q AdminActivity && break; sleep 0.5; done
  find_scroll_any text '(display over other apps.*)' > /dev/null; find_scroll "$PKG:id/saveExpected" > /dev/null; sleep 1.5; home
fi

# ---- S11. in the restore session, one item is fixed while another goes off
say "S11: the restore list follows what's off now"
if no_lockdown_yet seams-restore-list; then
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null; wait_lockdown 25
  open_app; tap_scroll id "$PKG:id/restore" > /dev/null; sleep 3
  L1="$(node_attr any '(switch on: .*)' | grep -o "text='[^']*'")"
  sh_ "appops set $BLOCKER GET_USAGE_STATS deny; appops set $BLOCKER SYSTEM_ALERT_WINDOW allow" > /dev/null; sleep 4
  L2="$(node_attr any '(switch on: .*)' | grep -o "text='[^']*'")"; shot restore-list
  if echo "$L1" | grep -qi "display over" && echo "$L2" | grep -qi "usage access"; then result seams-restore-list PASS "$L1, then $L2"
  else result seams-restore-list FAIL "display over other apps came back as usage access went off, but the list says $L2 (before: $L1)"; fi
  UPR="$(uptime_s)"; ENGAGED=""; sh_ appops set "$BLOCKER" GET_USAGE_STATS allow > /dev/null; wait_restart "$UPR"; wait_boot; as_root
fi

# ---- S10. Settings Gate dies partway through releasing a lockdown
say "S10: a release that was cut short is finished"
if no_lockdown_yet seams-release-interrupted; then
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null
  wait_lockdown 25; LK=no; eff_has no_outgoing_calls && LK=yes
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 3
  # The state on disk just after the lockdown's record is removed and before its pauses are lifted.
  G="/data/user_de/0/$PKG/shared_prefs/gate.xml"
  SGP="$(sh_ pidof "$PKG")"; sh_ kill -STOP "$SGP" > /dev/null   # so it can't write its own copy meanwhile
  pref lockdown > /dev/null
  python3 - "$OUT/state.xml" "$OUT/state-cut.xml" <<'PY'
import re, sys
s = open(sys.argv[1], encoding="utf-8").read()
open(sys.argv[2], "w", encoding="utf-8").write(re.sub(r'\s*<string name="lockdown">.*?</string>', "", s, flags=re.S))
PY
  adb push "$OUT/state-cut.xml" /data/local/tmp/g.xml > /dev/null 2>&1
  sh_ "cat /data/local/tmp/g.xml > $G; rm -f $G.bak; kill -9 $SGP" > /dev/null
  sleep 2; REC="$(pref lockdown | head -1)"
  OK=""; T0=$(date +%s)
  for _ in $(seq 1 45); do
    [ "$(suspended_state "$LD_APP")" != true ] && ! eff_has no_outgoing_calls && { OK=$(( $(date +%s) - T0 )); break; }
    sleep 2
  done
  if [ "$LK" != yes ] || [ -n "$REC" ]; then result seams-release-interrupted INFO "couldn't stage it (calls blocked before: $LK, record left: ${REC:-none})"
  elif [ -n "$OK" ]; then result seams-release-interrupted PASS "apps unpaused and calls allowed again ~${OK} s after it came back"
  else result seams-release-interrupted FAIL "90 s later $LD_APP suspended=$(suspended_state "$LD_APP"), calls blocked=$(eff_has no_outgoing_calls && echo yes || echo no), and no lockdown showing"; fi
  if [ -z "$OK" ]; then expect_lockdown seams-recover "appops set $BLOCKER SYSTEM_ALERT_WINDOW deny" "appops set $BLOCKER SYSTEM_ALERT_WINDOW allow"; fi
fi

# ---- S3. a blocker's service that crashed: switched on in Settings, but Android no longer runs it
say "S3: one reconnect brings a crashed service back"
bound() { sh_ dumpsys accessibility | tr -d '\n' | grep -oE 'Bound services:\{.*Enabled services' | grep -q "SG test blocker"; }
if tick_running; then
  home; sleep 3
  if ! bound; then result seams-reconnect INFO "the blocker's service wasn't running to begin with"
  else
    M="$(mark)"; sh_ "kill -9 \$(pidof $BLOCKER)" > /dev/null; sleep 4
    if bound; then result seams-reconnect INFO "Android restarted the crashed service itself on this image"
    else
      BACK=""; for _ in $(seq 1 60); do bound && { BACK=yes; break; }; sleep 1; done
      LOGR="$(since_mark "$M" | grep -oE 'not running, reconnecting it|re-enabled accessibility services|reconnected [^ ]+' | tr '\n' ';')"
      N="$(echo "$LOGR" | grep -o 'reconnected ' | wc -l)"
      if [ -n "$BACK" ] && [ "$N" = 1 ] && ! echo "$LOGR" | grep -q 're-enabled'; then result seams-reconnect PASS "running again after one reconnect, which nothing undid ($LOGR)"
      else result seams-reconnect FAIL "running again=${BACK:-no}, reconnects: $N ($LOGR)"; fi
    fi
  fi
  wait_lockdown 5 && release_lockdown
else result seams-reconnect FAIL "couldn't tick Running ($(focus))"; fi
home

# ---- S13. raising a limit after its warning
say "S13: a raised limit warns again"
V="$(set_limits user "$LIMA=6")"
if [ "$(lim_of "$V" "$LIMA")" != 6 ]; then result seams-second-warning FAIL "couldn't set the limit: $V"
else
  note_wait() { local t0; t0=$(date +%s); while [ $(( $(date +%s) - t0 )) -lt "$1" ]; do limit_note "$LIMA" | grep -qi "5 minutes left" && { echo $(( $(date +%s) - t0 )); return 0; }; sleep 3; done; return 1; }
  vid "$LIMA" --es mode still; W1="$(note_wait 100)"; home
  V="$(set_limits admin "$LIMA=8")"
  # Android keeps the first notice up, so the second is read from Settings Gate's list of apps warned today.
  vid "$LIMA" --es mode still; T0=$(date +%s); W2=""
  while [ $(( $(date +%s) - T0 )) -lt 170 ]; do pref limit_warned | grep -q "$LIMA" && [ $(( $(date +%s) - T0 )) -gt 20 ] && { W2=$(( $(date +%s) - T0 )); break; }; sleep 4; done
  home
  if [ -z "$W1" ]; then result seams-second-warning INFO "the first warning didn't come"
  elif [ -n "$W2" ] && [ "$W2" -ge 60 ]; then result seams-second-warning PASS "warned after ~${W1} s of 6 minutes, and again ~${W2} s after it was raised to 8"
  else result seams-second-warning FAIL "the app stayed marked as already warned after its limit was raised (first warning ~${W1} s; $(lim_of "$V" "$LIMA") min)"; fi
fi
set_limits admin "$LIMA=" > /dev/null

# ---- S7. turning the phone sideways on the password versions of the screens
say "S7: rotation keeps the password screens open"
rotate() { sh_ settings put system accelerometer_rotation 0 > /dev/null; sh_ settings put system user_rotation "$1" > /dev/null; sleep 3; }
CLOSED=""; OPENED=""
for pair in adminLimits:LimitsActivity adminSites:SitesActivity adminMedia:MediaActivity adminVideo:VideoActivity; do
  enter_password "$PW" admin; for _ in $(seq 1 20); do focus | grep -q AdminActivity && break; sleep 0.5; done
  tap_scroll id "$PKG:id/${pair%%:*}" > /dev/null; for _ in $(seq 1 10); do focus | grep -q "${pair#*:}" && break; sleep 0.5; done
  focus | grep -q "${pair#*:}" || { CLOSED="$CLOSED ${pair#*:}(never opened: $(focus))"; home; continue; }
  OPENED="$OPENED ${pair#*:}"; rotate 1; focus | grep -q "${pair#*:}" || CLOSED="$CLOSED ${pair#*:}"; rotate 0; home
done
if [ -z "$CLOSED" ]; then result seams-rotation PASS "stayed open sideways:$OPENED"; else result seams-rotation FAIL "closed by turning the phone:$CLOSED"; fi

# ---- S6, S8, S9, calls: video blocking next to other windows, frozen apps and calls
say "S6: a video with a second window of the same app over it"
plan_user() { # allowed-s closed-min
  open_app; tap_scroll id "$PKG:id/video" > /dev/null; sleep 2
  for kv in videoStartIn:0 videoLasts:60 "videoAllowed:$1" "videoClosedFor:$2"; do
    tap_node id "$PKG:id/${kv%%:*}" > /dev/null; sh_ input keyevent KEYCODE_MOVE_END $(printf 'KEYCODE_DEL %.0s' $(seq 1 12)) > /dev/null
    sh_ input text "${kv#*:}" > /dev/null; sleep 0.4; hide_ime; sleep 0.4
  done
  for _ in $(seq 1 26); do tap_node desc "block video $LIMA" && break; sh_ input swipe $((SW / 2)) $((SH * 7 / 10)) $((SW / 2)) $((SH * 3 / 10)) 600 > /dev/null; sleep 0.6; done
  for _ in $(seq 1 14); do sh_ input swipe $((SW / 2)) $((SH / 4)) $((SW / 2)) $((SH * 8 / 10)) 120 > /dev/null; done; sleep 1
  tap_node id "$PKG:id/videoSave" > /dev/null; sleep 1; tap_node id 'android:id/button1' > /dev/null; sleep 2; home
  pref video_plan | grep -q "$LIMA"
}
closes() { # max-s -> seconds until lima left the front; "never-opened" if it never came up
  local t0 i; for i in $(seq 1 16); do in_front "$LIMA" && break; sleep 0.5; done
  in_front "$LIMA" || { echo never-opened; return 1; }
  t0=$(date +%s); while [ $(( $(date +%s) - t0 )) -lt "$1" ]; do in_front "$LIMA" || { echo $(( $(date +%s) - t0 )); return 0; }; sleep 0.5; done; return 1
}
if ! plan_user 8 3; then result seams-video-plan FAIL "couldn't start a video plan ($(pref video_plan | tr '\n' ' '))"
else
  vid "$LIMA" --es mode video --es view surface --es clip sound --es size full --ez popup true
  T="$(closes 40)"; home
  if [ -n "$T" ] && [ "$T" != never-opened ]; then result seams-two-windows PASS "closed after ~${T} s with a small second window over the video"
  else result seams-two-windows FAIL "${T:-not closed within 40 s} (a small second window of the same app was open over the video)"
    vid "$LIMA" --es mode video --es view surface --es clip sound --es size full; closes 30 > /dev/null; home; fi

  say "S8: a closed app's bubble over another app"
  sh_ appops set "$LIMA" SYSTEM_ALERT_WINDOW allow > /dev/null
  vid "$LIMB" --es mode still; sleep 2; M="$(mark)"
  if ! in_front "$LIMB"; then result seams-background-window INFO "the other app didn't come to the front ($(focus))"
  else
    sh_ am broadcast -n "$LIMA/app.sgtest.PopReceiver" > /dev/null 2>&1; sleep 5; F="$(focus)"
    SHOWN="$(timeout 20 adb logcat -d -s SGTest:I 2> /dev/null | grep -c 'bubble shown')"
    if [ "$SHOWN" = 0 ]; then result seams-background-window INFO "the bubble didn't show"
    elif echo "$F" | grep -q "^$LIMB/"; then result seams-background-window PASS "the app in front stayed open"
    else result seams-background-window FAIL "Back was pressed in the app in front: now $F ($(since_mark "$M" | grep -c 'watchdog closed') closes logged)"; fi
  fi
  home

  say "calls: a closed app's call screen"
  vid "$LIMA" --es mode call; sleep 3; F="$(focus)"
  vid "$LIMA" --es mode hangup; sleep 5; F2="$(focus)"
  if ! echo "$F" | grep -q "^$LIMA/"; then result seams-call-screen FAIL "a call screen of an app closed for video was closed too ($F)"
  elif echo "$F2" | grep -q "^$LIMA/"; then result seams-call-screen FAIL "the app stayed open after the call"
  else result seams-call-screen PASS "the call screen stayed open; closed again after hanging up"; fi
  home
fi

say "S9: a frozen app in front"
WORST=0; TIMES=""
for _ in 1 2 3; do
  no_lockdown_yet seams-frozen-app || break
  vid "$LIMB" --es mode freeze; sleep 5
  sh_ settings put secure enabled_accessibility_services "$(a11y | tr ':' '\n' | grep -v "$BLOCKER" | paste -sd: -)" > /dev/null
  MS="$(wait_a11y "$BLOCKER_A11Y" 20)"; TIMES="$TIMES ${MS} ms"; [ "$MS" = -1 ] && MS=20000; [ "$MS" -gt "$WORST" ] && WORST="$MS"
  sleep 22; home; sleep 3; in_lockdown && release_lockdown
done
if [ "$WORST" -gt 0 ] && [ "$WORST" -le 2000 ]; then result seams-frozen-app PASS "a blocker's service was switched back on at once behind a frozen app:$TIMES"
else result seams-frozen-app FAIL "switching a blocker's service back on waited for the frozen app:$TIMES"; fi

# ---- S4. addresses with capitals, and links to one page
say "S4: blocked pages with capitals and with a query"
add_site() { open_app; tap_scroll id "$PKG:id/sites" > /dev/null; for _ in $(seq 1 20); do focus | grep -q SitesActivity && break; sleep 0.5; done
  tap_node id "$PKG:id/sitesNew" > /dev/null; sh_ "input text '$1'" > /dev/null; sleep 0.5; hide_ime
  tap_node id "$PKG:id/sitesAdd" > /dev/null; sleep 1.5; tap_node any '(block)' --clickable > /dev/null; sleep 2; home; }
if ! installed "$CHROME"; then result seams-page-capitals INFO "no Chrome on this image"
else
  chrome_ready
  add_site 'https://www.example.com/Some/Page'; add_site 'https://www.example.com/watch?v=AbC'
  LIST="$(pref blocked_sites | tr '\n' ' ')"; sleep 3
  C1="$(chrome_page 'https://www.example.com/Some/Page' capitals)"; home
  C2="$(chrome_page 'https://www.example.com/watch?v=AbC' one-page)"; home
  C3="$(chrome_page 'https://www.example.com/watch?v=Other' another-page)"; home
  if [ "$C1" = blocked ]; then result seams-page-capitals PASS "www.example.com/Some/Page is blocked (saved: $LIST)"; else result seams-page-capitals FAIL "www.example.com/Some/Page: $C1 (saved: $LIST)"; fi
  if [ "$C2" = blocked ] && [ "$C3" = open ]; then result seams-one-page PASS "watch?v=AbC is blocked and watch?v=Other isn't"
  else result seams-one-page FAIL "watch?v=AbC: $C2; watch?v=Other: $C3 (saved: $LIST)"; fi
fi

# ---- S5. removing device owner leaves nothing behind
say "S5: nothing is left behind when device owner is removed"
add_site example.org
BRO=""; for _ in $(seq 1 15); do [ "$(suspended_state app.sgtest.browser)" = true ] && { BRO=yes; break; }; sleep 2; done
sh_ pm install /data/local/tmp/sideload.apk > /dev/null
HID=""; for _ in $(seq 1 15); do sh_ dumpsys package "$SIDELOAD" | grep -q "hidden=true" && { HID=yes; break; }; sleep 1; done
VPN="$(sh_ settings get secure always_on_vpn_app)"
enter_password "$PW" admin; for _ in $(seq 1 30); do focus | grep -q AdminActivity && break; sleep 0.5; done
tap_scroll any '(remove device owner)' --clickable > /dev/null; sleep 1.5; tap_node any '(remove)' --clickable > /dev/null; sleep 5
tap_node any '(ok)' --clickable > /dev/null; sleep 2
LEFT=""
[ "$(suspended_state app.sgtest.browser)" = true ] && LEFT="$LEFT [the other browser is still paused]"
sh_ dumpsys package "$SIDELOAD" | grep -q "hidden=true" && LEFT="$LEFT [the new app is still hidden]"
[ "$(sh_ settings get secure always_on_vpn_app)" = "$PKG" ] && LEFT="$LEFT [the site filter is still the always-on VPN]"
if sh_ dpm list-owners | grep -q "$PKG"; then result seams-removal FAIL "device owner wasn't removed ($(focus))"
elif [ -z "$BRO" ] || [ -z "$HID" ] || [ "$VPN" != "$PKG" ]; then result seams-removal FAIL "couldn't stage it: browser paused=${BRO:-no}, new app hidden=${HID:-no}, VPN=$VPN"
elif [ -n "$LEFT" ]; then result seams-removal FAIL "left behind:$LEFT"
else result seams-removal PASS "the browser is unpaused, the new app shows, and the VPN is gone"; fi
home
