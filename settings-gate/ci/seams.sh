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

# ONLY="S2 S3" runs just those (the "only" key of a run started by hand); empty runs them all.
want() { [ -z "${ONLY:-}" ] || echo " $ONLY " | grep -q " $1 "; }

# ---- S1. the setup guide's order: exempt Settings Gate, set the password, then protect the blockers
if want S1; then
say "S1: Settings Gate's own battery check survives saving the protected apps"
sleep 32   # it's looked at every 30 s
if expects "$SELF_ITEM"; then result seams-own-battery-kept PASS "still expected after saving the protected apps"
else result seams-own-battery-kept FAIL "Settings Gate is exempt, but losing that is no longer watched for"; fi
expect_lockdown seams-own-battery-lost "dumpsys deviceidle whitelist -$PKG" "dumpsys deviceidle whitelist +$PKG"
fi

# open_restore: the restore session, from the main screen. The first tap can be lost under a notification.
open_restore() {
  for _ in 1 2 3; do
    open_app; tap_scroll id "$PKG:id/restore" > /dev/null
    for _ in $(seq 1 10); do focus | grep -q RestoreActivity && return 0; sleep 0.5; done
  done
  say "the restore session didn't open ($(focus))"; return 1
}

# put_back "<item>": ticks an item in Admin options that a check (or a bug) took off the expected list.
put_back() {
  expects "$1 $BLOCKER" && return
  say "ticking $1 again"
  open_admin
  find_scroll_any text "($1.*)" > /dev/null; find_scroll "$PKG:id/saveExpected" > /dev/null; sleep 1.5; home
}

# ---- S2. something switched off again in the moment a restore session finishes
if want S2; then
say "S2: an item that flickers while the restore session ends stays expected"
KEPT=0; LOST=""
for try in 1 2 3; do
  no_lockdown_yet seams-restore-race || break
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null
  wait_lockdown 25 || { LOST="no lockdown to restore from"; break; }
  open_restore || { shot restore-not-open; LOST="the restore session didn't open"; break; }
  UPR="$(uptime_s)"; ENGAGED=""
  F0="$(focus)"
  # Runs on the phone, so it goes on right up to the restart. Its count shows that it ran.
  sh_ "echo 'n=0; while [ \$n -lt 400 ]; do cmd appops set $BLOCKER SYSTEM_ALERT_WINDOW allow; sleep 0.12; cmd appops set $BLOCKER SYSTEM_ALERT_WINDOW deny; sleep 0.12; n=\$((n+1)); echo \$n > /data/local/tmp/flickers; done' > /data/local/tmp/flicker.sh; rm -f /data/local/tmp/flickers; nohup sh /data/local/tmp/flicker.sh > /dev/null 2>&1 &" > /dev/null
  wait_restart "$UPR"
  [ "$REBOOTED" = 1 ] || { LOST="the session never ended (try $try, opened: $F0, flickers: $(sh_ cat /data/local/tmp/flickers))"; sh_ pkill -f flicker.sh > /dev/null; sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 3; wait_restart "$UPR"; }
  wait_boot; as_root
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 4; calm
  if expects "display over other apps $BLOCKER"; then KEPT=$((KEPT + 1)); else LOST="gone from the expected list after try $try"; fi
  in_lockdown && release_lockdown
  [ -n "$LOST" ] && break
done
if [ -z "$LOST" ]; then result seams-restore-race PASS "still expected after $KEPT restore sessions that ended while it was flickering"
else result seams-restore-race FAIL "$LOST (kept $KEPT times before)"; fi
put_back "display over other apps"
fi

# ---- S12. "Release anyway" gives up what its question listed, and nothing that went off after it was asked
if want S12; then
say "S12: releasing anyway drops only what the question listed"
if no_lockdown_yet seams-release-anyway; then
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null; wait_lockdown 25
  open_app; type_secret password "$PW"; hide_ime; tap_scroll id "$PKG:id/releaseLockdown" > /dev/null; sleep 3
  dump; ASKED="$(find_node any '(release anyway)' --clickable > /dev/null && echo yes)"
  sh_ appops set "$BLOCKER" GET_USAGE_STATS deny > /dev/null; sleep 1
  tap_node any '(release anyway)' --clickable > /dev/null; sleep 3
  A=""; B=""; expects "display over other apps $BLOCKER" && A=yes; expects "usage access $BLOCKER" && B=yes
  if [ "$ASKED" != yes ]; then result seams-release-anyway INFO "the question didn't come up ($(focus))"
  elif [ -z "$B" ]; then result seams-release-anyway FAIL "usage access went off after the question came up, and was dropped too without being mentioned"
  elif [ -n "$A" ]; then result seams-release-anyway FAIL "display over other apps, which the question listed, is still expected"
  elif wait_lockdown 25; then result seams-release-anyway PASS "only the listed item was given up; usage access, off since, started the lockdown again"
  else result seams-release-anyway FAIL "usage access is off and expected, but there's no lockdown"; fi
  sh_ "appops set $BLOCKER GET_USAGE_STATS allow; appops set $BLOCKER SYSTEM_ALERT_WINDOW allow" > /dev/null; sleep 4
  in_lockdown && release_lockdown
  put_back "display over other apps"; put_back "usage access"
fi
fi

# ---- S11. in the restore session, one item is fixed while another goes off
if want S11; then
say "S11: the restore list follows what's off now"
if no_lockdown_yet seams-restore-list; then
  sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null; wait_lockdown 25
  open_restore; sleep 2
  L1="$(node_attr any '(switch on: .*)' | grep -o "text='[^']*'")"
  sh_ "appops set $BLOCKER GET_USAGE_STATS deny; appops set $BLOCKER SYSTEM_ALERT_WINDOW allow" > /dev/null; sleep 4
  L2="$(node_attr any '(switch on: .*)' | grep -o "text='[^']*'")"; shot restore-list
  if echo "$L1" | grep -qi "display over" && echo "$L2" | grep -qi "usage access"; then result seams-restore-list PASS "$L1, then $L2"
  else result seams-restore-list FAIL "display over other apps came back as usage access went off, but the list says $L2 (before: $L1)"; fi
  UPR="$(uptime_s)"; ENGAGED=""; sh_ appops set "$BLOCKER" GET_USAGE_STATS allow > /dev/null; wait_restart "$UPR"; wait_boot; as_root; calm
fi
fi

# ---- S3. a blocker's service that crashed: switched on in Settings, but Android no longer runs it
if want S3; then
say "S3: one reconnect brings a crashed service back"
bound() { sh_ dumpsys accessibility | tr -d '\n' | grep -oE 'Bound services:\{.*Enabled services' | grep -q "SG test blocker"; }
if tick_running; then
  home; sleep 3
  if ! bound; then result seams-reconnect INFO "the blocker's service wasn't running to begin with"
  else
    # Android restarts a crashed service itself, a little later each time: 1, 4, 16, 64 s. After four
    # crashes in a row it's switched on but not running for a minute, which is what Running is for.
    M="$(mark)"
    for _ in 1 2 3 4; do
      for _ in $(seq 1 60); do BP="$(sh_ pidof "$BLOCKER")"; [ -n "$BP" ] && bound && break; sleep 0.4; done
      sh_ kill -9 "$BP" > /dev/null; sleep 0.5
    done
    T0=$(date +%s); BACK=""; for _ in $(seq 1 55); do bound && { BACK=$(( $(date +%s) - T0 )); break; }; sleep 1; done
    LOGR="$(since_mark "$M" | grep -oE 'not running, reconnecting it|re-enabled accessibility services|reconnected [^ ]+' | tr '\n' ';')"
    if ! echo "$LOGR" | grep -q 'reconnecting it'; then result seams-reconnect INFO "it was back before a reconnect was due (after ${BACK:-?} s; $LOGR)"
    elif echo "$LOGR" | grep -q 're-enabled'; then result seams-reconnect FAIL "the watchdog switched the service back on in the middle of its own reconnect (running again after ${BACK:-more than 55} s; $LOGR)"
    elif [ -n "$BACK" ]; then result seams-reconnect PASS "running again ~${BACK} s after its fourth crash in a row, by a reconnect nothing undid ($LOGR)"
    else result seams-reconnect FAIL "still not running 55 s after the crash ($LOGR)"; fi
  fi
  wait_lockdown 5 && release_lockdown
else result seams-reconnect FAIL "couldn't tick Running ($(focus))"; fi
home
fi

# ---- S13. raising a limit after its warning
if want S13; then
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
fi

# ---- S7. turning the phone sideways on the password versions of the screens
if want S7; then
say "S7: rotation keeps the password screens open"
rotate() { sh_ settings put system accelerometer_rotation 0 > /dev/null; sh_ settings put system user_rotation "$1" > /dev/null; sleep 3; }
CLOSED=""; OPENED=""
for pair in adminLimits:LimitsActivity adminSites:SitesActivity adminMedia:MediaActivity adminVideo:VideoActivity; do
  open_admin
  tap_scroll id "$PKG:id/${pair%%:*}" > /dev/null; for _ in $(seq 1 10); do focus | grep -q "${pair#*:}" && break; sleep 0.5; done
  focus | grep -q "${pair#*:}" || { CLOSED="$CLOSED ${pair#*:}(never opened: $(focus))"; home; continue; }
  OPENED="$OPENED ${pair#*:}"; rotate 1; focus | grep -q "${pair#*:}" || CLOSED="$CLOSED ${pair#*:}"; rotate 0; home
done
if [ -z "$CLOSED" ]; then result seams-rotation PASS "stayed open sideways:$OPENED"; else result seams-rotation FAIL "closed by turning the phone:$CLOSED"; fi
fi

# ---- S6, S8, S9, calls: video blocking next to other windows, frozen apps and calls
if want S6; then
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
fi

# ---- S4. addresses with capitals, and links to one page
if want S4; then
say "S4: blocked pages with capitals and with a query"
if ! installed "$CHROME"; then result seams-page-capitals INFO "no Chrome on this image"
else
  chrome_ready
  add_site 'https://www.example.com/Some/Page'; add_site 'https://www.example.com/watch?v=AbC'
  LIST="$(pref blocked_sites | tr '\n' ' ')"; sleep 3
  # Chrome started from nothing by a link to a page that was blocked while it was closed: does it
  # have its list in time? Then the same after one more start, and with a page added since.
  K1="$(chrome_page 'https://www.example.com/Some/Page' cold-1)"; home
  sh_ am force-stop "$CHROME" > /dev/null; sleep 2
  K2="$(chrome_page 'https://www.example.com/Some/Page' cold-2)"; home
  sh_ am force-stop "$CHROME" > /dev/null; add_site 'https://www.example.com/later'; sleep 3
  K3="$(chrome_page 'https://www.example.com/later' cold-3)"; home
  K4="$(chrome_page 'https://www.example.com/later' cold-4)"; home
  result seams-cold-chrome INFO "blocked while Chrome was closed, then opened as its first page: $K1; after another start: $K2; a second page added while closed: $K3, then $K4"
  C0="$(chrome_page 'https://www.example.org/' open-page)"; home; say "a page that isn't blocked: $C0"
  C1="$(chrome_page 'https://www.example.com/Some/Page' capitals)"; home
  C2="$(chrome_page 'https://www.example.com/watch?v=AbC' one-page)"; home
  C3="$(chrome_page 'https://www.example.com/watch?v=Other' another-page)"; home
  if [ "$C1" = blocked ]; then result seams-page-capitals PASS "www.example.com/Some/Page is blocked (saved: $LIST)"; else result seams-page-capitals FAIL "www.example.com/Some/Page: $C1 (saved: $LIST)"; fi
  if [ "$C2" = blocked ] && [ "$C3" = open ]; then result seams-one-page PASS "watch?v=AbC is blocked and watch?v=Other isn't"
  else result seams-one-page FAIL "watch?v=AbC: $C2; watch?v=Other: $C3 (saved: $LIST)"; fi
fi
fi

# ---- S10. Settings Gate dies partway through releasing a lockdown
if want S10; then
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
  if [ -z "$OK" ]; then   # an ordinary lockdown and release clears it up for the check below
    sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null; sleep 15; sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 4; release_lockdown
  fi
fi
fi

# ---- S14. Android closes the watchdog (as uiautomator does each time) while the screen keeps changing
if want S14; then
say "S14: the watchdog closed with news still on its way to it"
crashes() { sh_ dumpsys dropbox --print data_app_crash | grep -cE "^Process: $PKG\$"; }
C0="$(crashes)"; M="$(mark)"
sh_ "echo 'n=0; while [ \$n -lt 1500 ]; do cmd statusbar expand-notifications; cmd statusbar collapse; n=\$((n+1)); done' > /data/local/tmp/shade.sh; nohup sh /data/local/tmp/shade.sh > /dev/null 2>&1 &" > /dev/null
for _ in $(seq 1 50); do sh_ uiautomator dump /data/local/tmp/s14.xml > /dev/null; done
sh_ pkill -f shade.sh > /dev/null; sleep 2; sh_ cmd statusbar collapse > /dev/null; sleep 6
C1="$(crashes)"; N="$(since_mark "$M" | grep -c 'watchdog connected')"
if [ "$N" -lt 25 ]; then result seams-watchdog-closed FAIL "couldn't stage it: the watchdog came back only $N times"
elif [ "$C1" = "$C0" ] && [ -n "$(guard_caps)" ]; then result seams-watchdog-closed PASS "closed and back $N times with the shade opening and closing: no crash, and it's running"
else result seams-watchdog-closed FAIL "$((C1 - C0)) crashes in $N times; running afterwards: $([ -n "$(guard_caps)" ] && echo yes || echo no)"; fi
home
fi

# ---- S5. removing device owner leaves nothing behind
if want S5; then
say "S5: nothing is left behind when device owner is removed"
big_lookup() { # -> "<bytes>" or "failed: ..."
  sh_ logcat -c > /dev/null 2>&1; vid "$LIMB" --es mode dns; local l
  for _ in $(seq 1 25); do l="$(timeout 20 adb logcat -d -s SGTest:I 2> /dev/null | grep -oE 'dns (answer: [0-9]+ bytes|failed: .*)' | tail -1)"; [ -n "$l" ] && break; sleep 1; done
  home; case "$l" in *answer*) echo "$l" | grep -oE '[0-9]+' | head -1 ;; *) echo "${l:-no reply within 25 s}" ;; esac
}
D0="$(big_lookup)"
add_site example.org
BRO=""; for _ in $(seq 1 15); do [ "$(suspended_state app.sgtest.browser)" = true ] && { BRO=yes; break; }; sleep 2; done
sh_ pm install /data/local/tmp/sideload.apk > /dev/null
HID=""; for _ in $(seq 1 15); do sh_ dumpsys package "$SIDELOAD" | grep -q "hidden=true" && { HID=yes; break; }; sleep 1; done
VPN="$(sh_ settings get secure always_on_vpn_app)"
# With the site filter on, an answer too big for one packet has to get through too.
sleep 3; D1="$(big_lookup)"
if ! [ "$D0" -gt 512 ] 2> /dev/null; then result seams-big-dns-answer INFO "no big answer to test with here, even without the filter ($D0)"
elif [ "$VPN" != "$PKG" ]; then result seams-big-dns-answer INFO "the site filter wasn't on"
elif [ "$D1" -gt 512 ] 2> /dev/null; then result seams-big-dns-answer PASS "$D1 bytes came through the site filter ($D0 without it)"
else result seams-big-dns-answer FAIL "$D0 bytes without the site filter; with it: $D1"; fi
open_admin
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
fi
