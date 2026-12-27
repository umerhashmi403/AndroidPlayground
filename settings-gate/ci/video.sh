# Video scenario (2.14). Sourced by e2e.sh once Settings Gate is set up and everything is locked.
# The stand-ins: SG limit A plays videos in its own player, SG limit B plays music in the
# background, SG limit C also plays videos but isn't covered at first.
#
# uiautomator dumps switch the watchdog off for a moment, so nothing below dumps the screen while a
# video is being watched; focus is read from dumpsys instead.

VA=app.sgtest.lima; VB=app.sgtest.limb; VC=app.sgtest.limc
vid() { local p="$1"; shift; sh_ am start -W -n "$p/app.sgtest.VidActivity" "$@" > /dev/null 2>&1; }
play() { vid "$1" --es mode video --es view "${2:-surface}" --es clip "${3:-sound}" --es size "${4:-full}"; }
in_front() { focus | grep -q "^$1/"; }
gone_after() { # pkg max-s -> prints seconds until it's no longer in front (or nothing)
  # It has to have opened first, or an app that never came up would pass for one that was closed.
  local t0 i; t0=$(date +%s)
  if [ "${MAY_NOT_OPEN:-}" != yes ]; then
    for i in $(seq 1 16); do in_front "$1" && break; sleep 0.5; done
    in_front "$1" || { say "$1 never opened: $(focus)"; echo "NEVER-OPENED"; return 1; }
  fi
  while [ $(( $(date +%s) - t0 )) -lt "$2" ]; do in_front "$1" || { echo $(( $(date +%s) - t0 )); return 0; }; sleep 0.5; done
  return 1
}
slow_up() { sh_ input swipe $((SW / 2)) $((SH * 7 / 10)) $((SW / 2)) $((SH * 3 / 10)) 600 > /dev/null; sleep 0.6; }
to_top() { for _ in $(seq 1 14); do sh_ input swipe $((SW / 2)) $((SH / 4)) $((SW / 2)) $((SH * 8 / 10)) 120 > /dev/null; done; sleep 1; }
video_open() { # user|admin
  if [ "$1" = admin ]; then
    enter_password "$PW" admin
    for _ in $(seq 1 20); do focus | grep -q AdminActivity && break; sleep 0.5; done
    tap_scroll id "$PKG:id/adminVideo" > /dev/null
  else
    open_app; tap_scroll id "$PKG:id/video" > /dev/null
  fi
  for _ in $(seq 1 20); do focus | grep -q VideoActivity && return 0; sleep 0.5; done
  say "video screen didn't open ($1): $(focus)"; return 1
}
fill() { # field value
  tap_node id "$PKG:id/$1" || { say "no field $1"; return 1; }
  sh_ input keyevent KEYCODE_MOVE_END $(printf 'KEYCODE_DEL %.0s' $(seq 1 12)) > /dev/null
  sh_ input text "$2" > /dev/null; sleep 0.4; hide_ime; sleep 0.4
}
field() { node_attr id "$PKG:id/$1" | sed -E "s/.*text='([^']*)'.*/\1/; s/.*text=([^ ]*) desc=.*/\1/"; }
status() { node_attr id "$PKG:id/videoStatus" | tr '\n' ' ' | cut -c1-400; }
tick() { # pkg or "every"
  if [ "$1" = every ]; then find_slow id "$PKG:id/videoEvery"; else find_slow desc "block video $1"; fi
}
find_slow() { for _ in $(seq 1 26); do tap_node "$@" && return 0; grep -oE 'content-desc="block video [^"]*"' "$DUMP" >> "$OUT/list-seen.txt"; slow_up; done; return 1; }
save_video() { # taps Save; a dialog (without the password) is read into DLG and confirmed
  to_top; DLG=""
  tap_node id "$PKG:id/videoSave" || { say "no save button"; return 1; }
  sleep 1
  if [ "$1" = user ]; then
    DLG="$(node_attr id 'android:id/message' | tr '\n' ' ')"; [ -n "$DLG" ] && cp "$DUMP" "$OUT/dialog-${2:-x}.xml"
    shot "video-dialog-${2:-x}"; tap_node id 'android:id/button1' > /dev/null
  fi
  sleep 2
}
readings() { timeout 20 adb logcat -d -v time -s SettingsGate:I 2> /dev/null | grep -E ' video: ' | sed -E 's/^([^ ]+ [^ ]+) .*video: /\1 /' ; }
last_reading() { readings | grep "$1" | tail -1 | cut -c1-160; }

say "V0: diagnostics mode on, so the readings reach the log"
open_app; tap_scroll id "$PKG:id/blockerStatus" > /dev/null; sleep 1.5
node_attr id "$PKG:id/statusDiagMode" | grep -q "ON" || tap_scroll id "$PKG:id/statusDiagMode" > /dev/null
sleep 1; home

CAPS="$(guard_caps)"   # 128: may take screenshots
if [ $(( ${CAPS:-0} & 128 )) -ne 0 ]; then result video-capability PASS "the watchdog may take screenshots (capabilities $CAPS)"
else result video-capability FAIL "capabilities ${CAPS:-not shown}"; fi

say "V0b: Android 15 and later draw behind the title bar: each screen's first line has to be below it"
BAD=""; SEEN=""
for b in limits sites media video blockerStatus; do
  open_app; tap_scroll id "$PKG:id/$b" > /dev/null; sleep 1.5; dump > /dev/null
  R="$(python3 "$HERE/top.py" "$DUMP")"; SEEN="$SEEN $b: $R;"; case "$R" in ok*) ;; *) BAD="$BAD $b" ;; esac
  shot "top-$b"
done
home
if [ -z "$BAD" ]; then result screens-top PASS "$SEEN"; else result screens-top FAIL "hidden behind the title bar:$BAD ($SEEN)"; fi

say "V1: without anything planned a video plays on"
play $VA; sleep 25
if in_front $VA; then result video-off PASS "nothing planned: a video played for 25 s"; else result video-off FAIL "now $(focus)"; fi
shot video-playing; home

say "V2: plan it without the password"
video_open user; shot video-screen
fill videoStartIn 0; fill videoLasts 90; fill videoAllowed 10; fill videoClosedFor 1
tick $VA || { say "SG limit A isn't in the list"; cp "$DUMP" "$OUT/list-end.xml"; shot video-list-end; }
save_video user plan; ST="$(status)"; shot video-planned; home
if echo "$ST" | grep -q "On now, until"; then result video-plan PASS "started without the password; the question said: $(echo "$DLG" | grep -oE "From .*seconds of video[^.]*" | cut -c1-200)"
else result video-plan FAIL "status: $ST; dialog: $DLG"; fi

say "V3: a video with sound in the app's own player"
sleep 6; play $VA; T="$(gone_after $VA 60)"; F="$(focus)"
if [ "${T:-0}" -gt 0 ] 2> /dev/null; then result video-closed PASS "closed ${T} s after the video opened (10 s allowed); now $F"
else result video-closed FAIL "still playing after 60 s; last reading: $(last_reading $VA)"; fi
readings > "$OUT/readings-1.txt"
MAY_NOT_OPEN=yes; vid $VA --es mode still; sleep 1; T="$(gone_after $VA 15)"; MAY_NOT_OPEN=
if [ -n "$T" ]; then result video-stays-closed PASS "opened again within its minute, with no video: closed after ${T} s"
else result video-stays-closed FAIL "opened again and stayed"; fi
sleep 75; vid $VA --es mode still; sleep 12
if in_front $VA; then result video-opens-again PASS "after its minute it opens and stays"; else result video-opens-again FAIL "now $(focus)"; fi

say "V4: what isn't a video"
sleep 28   # 40 s of a still page in all
if in_front $VA; then result video-still-page PASS "a still page stayed open for 40 s ($(last_reading $VA))"; else result video-still-page FAIL "now $(focus)"; fi
vid $VB --es mode music; sleep 2; vid $VA --es mode still; sleep 35
R="$(last_reading $VA)"
if in_front $VA && echo "$R" | grep -q "media sound"; then result video-music PASS "music from another app over a still page for 35 s: stayed open ($R)"
elif in_front $VA; then result video-music INFO "stayed open, but no media sound was seen ($R)"
else result video-music FAIL "now $(focus); $R"; fi
vid $VA --es mode list; sleep 2
for _ in $(seq 1 22); do sh_ input swipe $((SW / 2)) $((SH * 7 / 10)) $((SW / 2)) $((SH * 3 / 10)) 250 > /dev/null; sleep 0.6; done
R="$(last_reading $VA)"
if in_front $VA; then result video-scrolling PASS "scrolling a list for ~25 s with music on: stayed open ($R)"; else result video-scrolling FAIL "now $(focus); $(readings | grep $VA | tail -8 | tr '\n' ';')"; fi
vid $VB --es mode stopmusic; home
play $VC; sleep 25
if in_front $VC; then result video-other-app PASS "an app that isn't ticked played a video for 25 s"; else result video-other-app FAIL "now $(focus)"; fi
home

vid $VA --es mode still; sleep 4
PIDG="$(sh_ pidof $PKG | awk '{print $1}')"
cpu() { sh_ cat "/proc/$PIDG/stat" | awk '{print $14 + $15}'; }
C0="$(cpu)"; sleep 30; C1="$(cpu)"; home; sleep 4; C2="$(cpu)"; sleep 30; C3="$(cpu)"
result video-cost INFO "Settings Gate's processor time in 30 s: $(( (C1 - C0) * 10 )) ms while watching a covered app, $(( (C3 - C2) * 10 )) ms on the home screen"

say "V5: other kinds of player"
play $VA texture silent; T="$(gone_after $VA 60)"
if [ "${T:-0}" -gt 0 ] 2> /dev/null; then result video-silent PASS "a silent full-screen video: closed after ${T} s"; else result video-silent FAIL "still playing after 60 s; $(last_reading $VA)"; fi
sleep 66; play $VA surface sound small; T="$(gone_after $VA 60)"
if [ "${T:-0}" -gt 0 ] 2> /dev/null; then result video-small PASS "a video in a fifth of the page, with sound: closed after ${T} s"; else result video-small FAIL "still playing after 60 s; $(last_reading $VA)"; fi
sleep 66; vid $VA --es mode video --es view surface --es clip sound --es size full --ez pip true; sleep 3; home; sleep 2
PIP0="$(sh_ dumpsys activity activities | grep -cE 'mode=pinned|windowingMode=2 ')"; shot video-floating
T=""; for i in $(seq 1 60); do [ "$(sh_ dumpsys activity activities | grep -cE 'mode=pinned|windowingMode=2 ')" = 0 ] && { T=$i; break; }; sleep 1; done
if [ "$PIP0" = 0 ]; then result video-floating INFO "no floating window on this image"
elif [ -n "$T" ]; then sleep 6; result video-floating PASS "a floating video: its window was ended after ~$((T + 3)) s; app paused afterwards: $(suspended_state $VA)"
else result video-floating FAIL "still floating after 60 s; $(last_reading $VA)"; sh_ am force-stop $VA > /dev/null; fi
readings > "$OUT/readings-2.txt"

say "V6: without the password it can't be loosened"
video_open user; S0="$(status)"
fill videoLasts 5; fill videoAllowed 60; fill videoClosedFor 0
save_video user loosen; D1="$DLG"; A1="$(field videoAllowed)"; C1="$(field videoClosedFor)"; L1="$(field videoLasts)"; S1="$(status)"
find_slow_info() { local h; for _ in $(seq 1 26); do h="$(node_attr "$@")" && { echo "$h"; return 0; }; slow_up; done; return 1; }
B1="$(find_slow_info desc "block video $VA")"; home
E0="$(echo "$S0" | grep -oE 'On now, until [^.]*')"; E1="$(echo "$S1" | grep -oE 'On now, until [^.]*')"
if [ "$A1" = 10 ] && [ "$C1" = 1 ] && [ -n "$E0" ] && [ "$E0" = "$E1" ] && echo "$D1" | grep -q "Needs the password" \
   && echo "$B1" | grep -q "enabled=false" && echo "$B1" | grep -q "checked=true"; then
  result video-no-loosening PASS "ending sooner, allowing more and closing for less were refused ($E1, $A1 s, $C1 min) and the ticked app is greyed out"
else result video-no-loosening FAIL "before: $E0; after: $E1, allowed $A1, closed $C1, left $L1; dialog: $(echo "$D1" | cut -c1-300); box: $B1"; fi

video_open user
fill videoLasts 3h; fill videoAllowed 6; save_video user tighten; A2="$(field videoAllowed)"; L2="$(field videoLasts)"; home
if [ "$A2" = 6 ] && { [ "$L2" = 3h ] || [ "$L2" = "2h 60m" ] || [ "$L2" = 180 ]; }; then result video-stricter PASS "without the password: more time ($L2 left) and less video ($A2 s) were saved"
else result video-stricter FAIL "allowed $A2, left $L2; dialog $(echo "$DLG" | cut -c1-200)"; fi

say "V7: moving the clock"
sh_ settings put global auto_time 0 > /dev/null
adb root > /dev/null 2>&1; sleep 3; timeout 60 adb wait-for-device
W0="$(sh_ date +%s)"; sh_ "date @$((W0 + 6 * 3600))" > /dev/null; W1="$(sh_ date +%s)"
sleep 8; play $VA; T="$(gone_after $VA 60)"
video_open user; S7="$(status)"; L7="$(field videoLasts)"; home
if [ $((W1 - W0)) -lt 20000 ]; then result video-clock INFO "couldn't move the clock ($W0 -> $W1)"
elif [ "${T:-0}" -gt 0 ] 2> /dev/null && echo "$S7" | grep -q "On now"; then result video-clock PASS "clock moved 6 h ahead, past the end: still on ($L7 left), and a video was closed after ${T} s"
else result video-clock FAIL "closed after ${T:-never}; $S7"; fi

say "V8: a restart (the clock still 6 h ahead)"
adb reboot; sleep 5; wait_boot; sleep 25
MAY_NOT_OPEN=yes; vid $VA --es mode still; sleep 2; T8="$(gone_after $VA 6)"; MAY_NOT_OPEN=   # closed a minute before the restart
home; sleep 55; play $VA; T="$(gone_after $VA 90)"
video_open user; S8="$(status)"; L8="$(field videoLasts)"; home
if [ "${T:-0}" -gt 0 ] 2> /dev/null && echo "$S8" | grep -q "On now"; then result video-restart PASS "after a restart still on ($L8 left); the app closed just before it was ${T8:+still closed}${T8:-open again}; a new video was closed after ${T} s"
else result video-restart FAIL "closed after ${T:-never}; $S8"; fi
adb root > /dev/null 2>&1; sleep 2; timeout 60 adb wait-for-device; sh_ "date @$(date +%s)" > /dev/null; sh_ settings put global auto_time 1 > /dev/null

say "V9: with the password"
video_open admin; fill videoLasts 45; fill videoAllowed 30; save_video admin; A9="$(field videoAllowed)"
focus | grep -q VideoActivity || video_open admin
A9="$(field videoAllowed)"; L9="$(field videoLasts)"
to_top; tap_node id "$PKG:id/videoCancel" > /dev/null; sleep 1.5; S9="$(status)"; home
sleep 5; play $VA; sleep 25; IN=no; in_front $VA && IN=yes; home
if [ "$A9" = 30 ] && [ "${L9:-0}" -le 45 ] 2> /dev/null && echo "$S9" | grep -q "Off\." && [ "$IN" = yes ]; then
  result video-admin PASS "with the password it was shortened ($L9 min left), loosened ($A9 s) and cancelled; a video then played on"
else result video-admin FAIL "allowed $A9, left $L9; after cancelling: $(echo "$S9" | cut -c1-120); video played on: $IN"; fi

say "V10: starting later, then sooner"
video_open user; fill videoStartIn 30; fill videoLasts 60; fill videoAllowed 8; fill videoClosedFor 1
save_video user wait; S10="$(status)"; home
sleep 4; play $VA; sleep 20; IN=no; in_front $VA && IN=yes; home
video_open user; fill videoStartIn 0; save_video user sooner; D10="$DLG"; S11="$(status)"; home
E10="$(echo "$S10" | grep -oE 'ends [^.]*' | head -1 | sed 's/ends //')"; E11="$(echo "$S11" | grep -oE 'On now, until [^.]*' | sed 's/On now, until //')"
sleep 4; play $VA; T="$(gone_after $VA 60)"
if echo "$S10" | grep -q "Starts " && [ "$IN" = yes ] && [ -n "$E10" ] && [ "$E10" = "$E11" ] && [ "${T:-0}" -gt 0 ] 2> /dev/null; then
  result video-start-sooner PASS "waiting 30 min a video played on; cut to 0, it was on at once (closed after ${T} s) and still ends at $E11"
else result video-start-sooner FAIL "waiting: $(echo "$S10" | cut -c1-140); played on: $IN; after: $(echo "$S11" | cut -c1-120); closed: ${T:-never}; dialog $(echo "$D10" | cut -c1-200)"; fi

say "V11: every app"
sleep 62; video_open user; tick every; save_video user every; home; sleep 4
play $VC; T="$(gone_after $VC 60)"
if [ "${T:-0}" -gt 0 ] 2> /dev/null; then result video-every-app PASS "with Every app on, an app that was never ticked was closed after ${T} s"
else result video-every-app FAIL "still playing after 60 s; $(last_reading $VC)"; fi

# ---- real apps: information only -----------------------------------------------------------------
say "V12: real apps"
sleep 5; readings > "$OUT/readings-3.txt"
CLIP="$HERE/../testapp/src/main/res/raw/clip_sound.mp4"
adb push "$CLIP" /sdcard/Movies/sgclip.mp4 > /dev/null 2>&1
sh_ content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1; sleep 4
ID="$(sh_ "content query --uri content://media/external/video/media --projection _id:_display_name" | grep sgclip | grep -oE '_id=[0-9]+' | cut -d= -f2 | head -1)"
URI="content://media/external/video/media/$ID"
real() { # name pkg start-args...: opens it, watches 45 s, reports what happened
  local name="$1" p="$2" t; shift 2
  installed "$p" || { result "real-$name" INFO "$p isn't on this image"; return; }
  sh_ logcat -c > /dev/null 2>&1
  local o; o="$(sh_ am start "$@" | tail -1)"; sleep 6; shot "real-$name-a"; local f0; f0="$(focus)"
  [ -n "${REAL_TAP:-}" ] && { sh_ input tap $REAL_TAP > /dev/null; sleep 3; shot "real-$name-b"; }
  t="$(gone_after "$p" 40)"; shot "real-$name-c"
  readings | grep "$p" > "$OUT/readings-real-$name.txt"
  result "real-$name" INFO "opened: $f0; closed: ${t:+after ~$((t + 6)) s}${t:-no}; readings: $(tail -3 "$OUT/readings-real-$name.txt" | cut -c1-110 | tr '\n' ';')"
  home; sleep 1
}
result real-clip INFO "clip in the media store: ${ID:-not found}"
if [ -n "$ID" ]; then
  real photos com.google.android.apps.photos -a android.intent.action.VIEW -d "$URI" -t video/mp4 -p com.google.android.apps.photos --grant-read-uri-permission
  real messages-share com.google.android.apps.messaging -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "$URI" -p com.google.android.apps.messaging --grant-read-uri-permission
  # Google Messages' own player, the way a person gets to it: attach the clip through the Files
  # picker, then tap it. Every step's screen is kept, since the app changes often.
  GM=com.google.android.apps.messaging
  step_dump() { dump > /dev/null; cp "$DUMP" "$OUT/gm-$1.xml" 2> /dev/null; shot "gm-$1"; }
  sh_ am start -a android.intent.action.SENDTO -d "sms:5551234567" -p $GM > /dev/null; sleep 6; step_dump chat
  tap_node desc '(show attach content.*|.*attach.*content.*|.*more attach.*)' > /dev/null; sleep 3; step_dump attach
  tap_node any '(files?|documents?|attach files?)' --up > /dev/null; sleep 4; step_dump files
  tap_node any '(sgclip.*)' --up > /dev/null || { tap_node any '(videos?)' --up > /dev/null; sleep 2; tap_node any '(sgclip.*)' --up > /dev/null; }
  sleep 5; step_dump attached
  F0="$(focus)"
  tap_node desc '(.*(video|attachment|preview|sgclip).*)' --clickable > /dev/null || tap_node any '(.*(video|sgclip|0:1).*)' --up > /dev/null
  sleep 1; F1="$(focus)"; sh_ logcat -c > /dev/null 2>&1; T="$(gone_after $GM 40)"; shot gm-playing-end
  readings | grep $GM > "$OUT/readings-real-gm-draft.txt"
  result real-messages-draft INFO "attached through Files ($F0), tapped the clip ($F1): closed after ${T:-no} s; readings: $(sort -t' ' -k5 "$OUT/readings-real-gm-draft.txt" | tail -2 | cut -c1-120 | tr '\n' ';')"
  home; sleep 66
  sh_ am start -a android.intent.action.SENDTO -d "sms:5551234567" -p $GM > /dev/null; sleep 5; step_dump back
  tap_node desc '(send.*(sms|mms|message|encrypted).*|send)' --clickable > /dev/null; sleep 6; step_dump sent
  tap_node desc '(.*(video|play).*)' --clickable > /dev/null || tap_node any '(.*(video|play|0:1).*)' --up > /dev/null
  sleep 1; F1="$(focus)"; sh_ logcat -c > /dev/null 2>&1; T="$(gone_after $GM 40)"; shot gm-sent-end
  readings | grep $GM > "$OUT/readings-real-gm-sent.txt"
  result real-messages-sent INFO "sent it, tapped it in the chat ($F1): closed after ${T:-no} s; readings: $(tail -2 "$OUT/readings-real-gm-sent.txt" | cut -c1-120 | tr '\n' ';')"
  home
fi
( cd "$HERE/../testapp/src/main/res/raw" && printf '<html><body style="margin:0"><h1>Video page</h1><video src="clip_silent.mp4" autoplay muted loop playsinline controls style="width:100%%"></video><p>text</p></body></html>' > /tmp/v.html && cp clip_silent.mp4 /tmp/clip_silent.mp4; cd /tmp && exec python3 -m http.server 8931 > /dev/null 2>&1 ) & SRV=$!
sh_ "echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line" > /dev/null 2>&1
sh_ am set-debug-app --persistent com.android.chrome > /dev/null 2>&1; sh_ pm grant com.android.chrome android.permission.POST_NOTIFICATIONS > /dev/null 2>&1
real chrome com.android.chrome -n com.android.chrome/com.google.android.apps.chrome.Main -a android.intent.action.VIEW -d "http://10.0.2.2:8931/v.html"
kill $SRV 2> /dev/null

say "diagnostics report"
open_app; tap_scroll id "$PKG:id/blockerStatus" > /dev/null; sleep 1.5; tap_scroll id "$PKG:id/statusDiagSave" > /dev/null; sleep 12; home
RF="$(sh_ ls -t /sdcard/Download/ | grep -m1 diagnostics)"; sh_ cat "/sdcard/Download/$RF" > "$OUT/diagnostics-video.txt"
VS="$(awk '/^==== Video blocking/{f=1; next} /^====/{f=0} f' "$OUT/diagnostics-video.txt")"
if echo "$VS" | grep -q "moving"; then result video-report PASS "the diagnostics report lists the readings ($(echo "$VS" | grep -c moving) lines)"
else result video-report FAIL "$(echo "$VS" | head -4 | tr '\n' ' ')"; fi
sh_ dumpsys accessibility > "$OUT/accessibility.txt"
