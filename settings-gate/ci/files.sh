# shellcheck shell=bash
# Saving settings to a file and importing them (2.15). Sourced by e2e.sh after setup. Files are picked
# in Android's own file picker, and what the phone ends up with is read from Settings Gate's saved
# state and compared with the file by ci/files.py, which shares no code with the app.
LIMA=app.sgtest.lima; LIMB=app.sgtest.limb; LIMC=app.sgtest.limc
DL=/sdcard/Download
FY="$HERE/files.py"
W="$OUT/files"; mkdir -p "$W"
as_root

state() { timeout 20 adb exec-out cat "/data/user_de/0/$PKG/shared_prefs/gate.xml" > "$OUT/state.xml" 2> /dev/null; python3 "$HERE/state.py" "$OUT/state.xml" --settings; }
put() { adb push "$W/$1" "$DL/$1" > /dev/null; }                   # a file from $W onto the phone
make() { python3 "$FY" make "$W/$1" "$W/$2" "${@:3}" || say "couldn't make $2"; put "$2"; }
differs() { diff <(echo "$1") <(echo "$2") | grep '^[<>]' | tr '\n' ' ' | cut -c1-400; }  # state wanted -> "" when the same
item() { # id -> the full text of that item on Settings Gate's file screen, scrolling to it
  local _i
  for _i in $(seq 1 6); do dump; python3 "$FY" node "$DUMP" "$PKG:id/$1" && return 0; up_swipe; done
  for _i in $(seq 1 10); do down_swipe; dump; python3 "$FY" node "$DUMP" "$PKG:id/$1" && return 0; done
  return 1
}
on_file_screen() { focus | grep -q SettingsFileActivity; }
open_file_screen() { on_file_screen || open_page user settingsFile - SettingsFileActivity; }
pick() { # name -> picks it in the file picker; its text is then in INFO
  local _t; INFO=""
  for _t in 1 2 3; do
    open_file_screen || return 1
    tap_scroll id "$PKG:id/fileOpen" > /dev/null
    for _ in $(seq 1 20); do focus | grep -qi documentsui && break; sleep 0.5; done
    sleep 2; PICKER="$(focus)"
    for _ in $(seq 1 6); do tap_node text "$(echo "$1" | sed 's/[.]/[.]/g')" && break; up_swipe; done
    for _ in $(seq 1 20); do on_file_screen && break; sleep 0.5; done
    sleep 2; INFO="$(item fileInfo)"
    echo "$INFO" | grep -qF "$1" && return 0
    say "couldn't open $1 (picker: $PICKER; screen: $(focus); shows: ${INFO:-nothing})"; shot "pick-failed"; home
  done
  return 1
}
# Typing the password can fail without a sound (the field was behind the keyboard at first), and a check
# that nothing was imported would then pass for nothing: TYPED says whether it's really there.
TYPED=""
give_password() { # password -> types it on the file screen
  TYPED=""
  find_scroll "$PKG:id/filePassword" > /dev/null || { look no-field; return 1; }
  sleep 1; dump; find_node id "$PKG:id/filePassword" > /dev/null || { look field-hidden; HIDDEN=$((HIDDEN + 1)); }
  type_secret filePassword "$1"; hide_ime
  [ "$(item filePassword | grep -o '•' | wc -l)" = "${#1}" ] && TYPED=yes || { look not-typed; return 1; }
}
HIDDEN=0
press_import() { tap_scroll id "$PKG:id/fileImport" > /dev/null; }
import_with() { # password, or "" for none [looks] -> 0 when the screen then says there's nothing left to change
  if [ -n "$1" ]; then give_password "$1" || return 1; fi
  press_import
  for _ in $(seq 1 "${2:-6}"); do sleep 2; item filePreview | grep -q "Nothing would change" && return 0; done
  return 1
}
look() { # name -> keeps what's on the screen (pictures of it are black: the app forbids them)
  dump; cp "$DUMP" "$OUT/screen-$1.xml"
  say "$1: $(focus) | password field: $(find_node id "$PKG:id/filePassword") | button: $(find_node id "$PKG:id/fileImport") | $(sh_ dumpsys input_method | grep -oE 'mInputShown=[a-z]+' | head -1)"
}
tick() { find_scroll "$PKG:id/$1" > /dev/null; sleep 3; }           # a tick box on the file screen
checked() { item "$1" > /dev/null; find_node id "$PKG:id/$1" | grep -q checked=true; }

# ---- 0. a field low on the screen has to stay in view when the keyboard comes up ------------------------
# Until 2.15 it didn't on Android 15 and later; the tests above had been scrolling fields up first.
keyboard_check() { # name -> on an open screen: taps a field in the lower part, looks where it went
  local xy="" at
  for _ in $(seq 1 14); do dump; xy="$(python3 "$FY" field "$DUMP" $((SH * 70 / 100)) $((SH * 92 / 100)))" && break; xy=""; up_swipe; done
  if [ -z "$xy" ]; then result "$1" INFO "no text field in the lower part of this screen"; return; fi
  sh_ input tap $xy > /dev/null; sleep 3; dump
  sh_ dumpsys input_method | grep -q 'mInputShown=true' || { result "$1" INFO "the keyboard didn't come up"; return; }
  if at="$(python3 "$FY" typing "$DUMP")"; then result "$1" PASS "tapped at ${xy#* }, still in view at $at above the keyboard"
  else result "$1" FAIL "tapped at ${xy#* }: the keyboard came up over it"; fi
}
open_limits user; keyboard_check keyboard-limits; home
open_admin; keyboard_check keyboard-admin; home

# ---- 1. saving: by anyone, and nothing secret in it ---------------------------------------------
say "saving"
sh_ "rm -f $DL/*" > /dev/null
L="$(set_limits user "$LIMB=45")"; add_site 'https://www.example.com/Some/Page'; add_site example.org
[ "$(lim_of "$L" "$LIMB")" = 45 ] || say "the limit wasn't set: $L"
open_file_screen; tap_scroll id "$PKG:id/fileSave" > /dev/null; sleep 6
SHARE="$(focus)"; shot saved; back; home
NAME="$(sh_ ls -1 $DL/ | grep '^SettingsGate-settings-.*[.]txt$' | tail -1)"
if [ -z "$NAME" ]; then result files-save FAIL "no file in Downloads ($SHARE)"; must "there's no file to go on with"; fi
adb pull "$DL/$NAME" "$W/a.txt" > /dev/null; S0="$(state)"
D="$(differs "$(python3 "$FY" lines "$W/a.txt")" "$S0")"
if [ -n "$D" ]; then result files-save FAIL "the file and Settings Gate's saved state differ: $D"
elif ! echo "$S0" | grep -q "^limit $LIMB 45$" || ! echo "$S0" | grep -q "^site example.com/Some/Page$"; then result files-save FAIL "not saved with a limit and a site in it: $(echo "$S0" | tr '\n' ' ' | cut -c1-200)"
else result files-save PASS "$NAME holds every setting ($(echo "$S0" | wc -l) of them), no password asked; then: $SHARE"; fi
LEAK=""; for k in pw_salt pw_hash file_key; do
  V="$(pref $k)"; [ -n "$V" ] || LEAK="$LEAK [no $k to look for]"; [ -n "$V" ] && grep -qF "$V" "$W/a.txt" && LEAK="$LEAK [$k is in it]"; done
grep -qiF "$PW" "$W/a.txt" && LEAK="$LEAK [the password is in it]"
if [ -z "$LEAK" ]; then result files-no-secrets PASS "neither the password, its hash nor the seal's key is in the file"; else result files-no-secrets FAIL "$LEAK"; fi

# ---- 2. opened straight back: unchanged, nothing to do ----------------------------------------------
if pick "$NAME"; then
  PV="$(item filePreview)"; shot opened
  if echo "$INFO" | grep -q "unchanged since" && echo "$PV" | grep -q "Nothing would change"; then result files-open-same PASS "$(echo "$INFO" | tail -1) $PV"
  else result files-open-same FAIL "$INFO / $PV"; fi
else result files-open-same FAIL "couldn't pick it in the file picker ($PICKER)"; fi
must "the file couldn't be opened"

# ---- 3. the password --------------------------------------------------------------------------------
say "importing needs the password"
L="$(set_limits user "$LIMB=20")"; add_site news.example.net
S1="$(state)"
pick "$NAME"; PV="$(item filePreview)"; shot looser
if echo "$PV" | grep -q "⚠ Unblock news.example.net" && echo "$PV" | grep -q "⚠ Daily limit for .*$LIMB.*20 min → 45 min" && echo "$PV" | grep -q "Check these 2"; then
  result files-looser-marked PASS "the preview marks what gets looser: $(echo "$PV" | tr '\n' ' ' | cut -c1-260)"
else result files-looser-marked FAIL "$(echo "$PV" | tr '\n' ' ' | cut -c1-300)"; fi
import_with "" 1; A="$(state)"; import_with "wrong-password-1" 2; B="$(state)"; FA="$(pref fails)"
if [ "$HIDDEN" = 0 ] && [ "$TYPED" = yes ]; then result files-field-visible PASS "the password field stays in view above the keyboard"
else result files-field-visible FAIL "tapping the password field put the keyboard over it"; fi
if [ "$S0" = "$S1" ]; then result files-needs-password FAIL "couldn't stage it: nothing was changed first"
elif [ "$A" = "$S1" ] && [ "$B" = "$S1" ] && [ "$FA" = 1 ]; then result files-needs-password PASS "nothing changed without the password or with a wrong one, which counted as a wrong attempt"
else result files-needs-password FAIL "no password: $(differs "$S1" "$A") wrong password: $(differs "$S1" "$B") wrong attempts counted: $FA"; fi
import_with "$PW"; A="$(state)"
if [ "$A" = "$S0" ]; then result files-import PASS "with the password the phone has the file's settings again (site and limit back as they were)"
else result files-import FAIL "$(differs "$S0" "$A")"; fi
if [ "$(sh_ dumpsys package app.sgtest.browser | grep -m1 -oE 'suspended=(true|false)')" != suspended=true ]; then result files-import-enforced FAIL "sites are blocked, but the other browser isn't paused"
elif [ "$(pref fails)" = 0 ]; then result files-import-enforced PASS "the other browser is still paused; the wrong attempt was cleared"
else result files-import-enforced FAIL "wrong attempts still $(pref fails)"; fi
home

[ "${ONLY:-}" = S3 ] && return 0   # "only": "S3" stops here

# ---- 4. a file with something in every part, edited by hand --------------------------------------------
say "every kind of setting"
NOWMS=$(( $(sh_ date +%s) * 1000 ))
UNTIL=$(( NOWMS + 5 * 3600000 ))
make a.txt rich.txt "daily limits=$LIMA 0|$LIMB 45|com.not.here 30|nonsense" "blocked sites=example.org|example.com/Some/Page|youtube.com/watch?v=AbC" \
  "photos and videos blocked=$LIMC" "photo picker paused=$LIMC" "files picker paused too=on" \
  "protected apps+com.not.here" "expected to stay on+usage access com.not.here|running $BLOCKER_A11Y|makes coffee $BLOCKER" \
  "protections-admin_trip on" "protections+admin_trip off" "rules-no_config_date_time on" "rules+no_config_date_time off" \
  "video blocking=allowed 30|closed 7|every off|from $NOWMS|until $UNTIL|app $LIMB"
WANT="$(python3 "$FY" lines "$W/rich.txt" | grep -vE "nonsense|makes coffee|^protected com.not.here|com.not.here$" ; echo "limit com.not.here 30")"
WANT="$(echo "$WANT" | grep -v '^limit com.not.here$' | LC_ALL=C sort -u)"
eff_has no_config_date_time || say "the date rule wasn't on before"
pick rich.txt; PV="$(item filePreview)"; shot rich
if echo "$INFO" | grep -q "no seal"; then result files-edited-said PASS "$(echo "$INFO" | tail -1)"; else result files-edited-said FAIL "$INFO"; fi
if echo "$PV" | grep -q "not protected: com.not.here" && echo "$PV" | grep -q "2 lines make no sense" && echo "$PV" | grep -q "⚠ No changing date.*on → off"; then
  result files-left-out-said PASS "an app that isn't here, lines that make no sense and a rule switched off are all named"
else result files-left-out-said FAIL "$(echo "$PV" | tr '\n' ' ' | cut -c1-500)"; fi
import_with "$PW"; A="$(state | LC_ALL=C sort -u)"
D="$(differs "$WANT" "$A")"
if [ -z "$D" ]; then result files-every-part PASS "limits, sites, photos, pickers, a protection, a rule, an expectation and a video plan are all as in the file"
else result files-every-part FAIL "$D"; fi
home; sleep 6
BAD=""
[ "$(suspended_state "$LIMA")" = true ] || BAD="$BAD [the app with a 0-minute limit isn't paused]"
eff_has no_config_date_time && BAD="$BAD [the date rule is still on]"
sh_ dumpsys package "$LIMC" | grep -E 'READ_MEDIA_IMAGES: granted=false.*POLICY_FIXED' > /dev/null || BAD="$BAD [photo access isn't denied by policy]"
[ "$(sh_ settings get secure always_on_vpn_app)" = "$PKG" ] || BAD="$BAD [the site filter isn't on]"
[ "$(pref video_state)" = RUNNING ] || BAD="$BAD [video blocking isn't running: $(pref video_state)]"
if [ -z "$BAD" ]; then result files-every-part-enforced PASS "the app out of time is paused, the date rule lifted, photo access denied, the site filter on, video blocking running"
else result files-every-part-enforced FAIL "$BAD"; fi

# Saved again: this is the file the checks below go back to.
open_file_screen; tap_scroll id "$PKG:id/fileSave" > /dev/null; sleep 6; back; home
NAME="$(sh_ ls -1 $DL/ | grep '^SettingsGate-settings-.*[.]txt$' | sort | tail -1)"
adb pull "$DL/$NAME" "$W/b.txt" > /dev/null; put b.txt; SB="$(state)"
read -r _ U1 <<< "$(python3 "$FY" plan "$W/b.txt")"
if [ -n "$U1" ] && [ $(( (U1 - UNTIL) / 1000 )) -gt -60 ] && [ $(( (U1 - UNTIL) / 1000 )) -lt 60 ]; then result files-video-end-kept PASS "saved again, the video plan has the same end (off by $(( (U1 - UNTIL) / 1000 )) s)"
else result files-video-end-kept FAIL "end was $UNTIL, now $U1"; fi

# ---- 5. files that were changed, come from elsewhere, or are broken ---------------------------------------
say "changed and broken files"
make b.txt changed.txt seal "daily limits-$LIMB 45" "daily limits+$LIMB 900"
sed -E 's/^[0-9a-f]{16} /0123456789abcdef /' "$W/b.txt" > "$W/elsewhere.txt"; put elsewhere.txt
head -c 700 "$W/b.txt" > "$W/cut.txt"; put cut.txt
sed 's/^format 1$/format 2/' "$W/b.txt" > "$W/newer.txt"; put newer.txt
head -c 300000 /dev/urandom > "$W/noise.txt"; put noise.txt
: > "$W/empty.txt"; put empty.txt
{ head -5 "$W/b.txt"; yes 'padding padding padding padding' | head -c 3000000; } > "$W/huge.txt"; put huge.txt
printf 'dear diary\n' > "$W/diary.txt"; put diary.txt
check_file() { # name text-expected -> notes a miss in BAD
  if pick "$1"; then echo "$INFO" | grep -q "$2" || BAD="$BAD [$1: $(echo "$INFO" | tr '\n' ' ' | cut -c1-160)]"; else BAD="$BAD [$1 couldn't be opened]"; fi
}
BAD=""
check_file changed.txt "changed after Settings Gate saved it"
check_file elsewhere.txt "another phone, or before this one was set up again"
check_file cut.txt "no seal"
if [ -z "$BAD" ]; then result files-seal PASS "a changed file, one from elsewhere and one cut short are each called what they are"; else result files-seal FAIL "$BAD"; fi
BAD=""
check_file newer.txt "newer Settings Gate"
check_file noise.txt "isn't a Settings Gate settings file"
check_file empty.txt "isn't a Settings Gate settings file"
check_file diary.txt "isn't a Settings Gate settings file"
check_file huge.txt "too big"
dump; find_node id "$PKG:id/fileImport" > /dev/null && BAD="$BAD [there's an Import button for a file that was refused]"
A="$(state)"; [ "$A" = "$SB" ] || BAD="$BAD [settings changed: $(differs "$SB" "$A")]"
if [ -z "$BAD" ]; then result files-broken PASS "a newer format, noise, an empty file, another text and a 3 MB file were refused with a reason, and nothing changed"; else result files-broken FAIL "$BAD"; fi
home; sh_ "rm -f $DL/huge.txt $DL/noise.txt $DL/diary.txt $DL/empty.txt $DL/newer.txt $DL/cut.txt" > /dev/null

# ---- 6. keep whatever is stricter -----------------------------------------------------------------------------
say "keep whatever is stricter"
make b.txt mix.txt "daily limits=$LIMB 90|$LIMC 25" "blocked sites=only.example.net" "photos and videos blocked=" "rules-no_factory_reset on" "rules+no_factory_reset off" "video blocking!"
pick mix.txt; PV="$(item filePreview)"
N1="$(echo "$PV" | grep -c '⚠')"
tick fileKeep; PV="$(item filePreview)"; N2="$(echo "$PV" | grep -c '⚠')"
import_with "$PW"; A="$(state)"
WANT="$( { echo "$SB"; echo "limit $LIMC 25"; echo "site only.example.net"; } | LC_ALL=C sort)"
if [ "$N1" -lt 5 ]; then result files-keep-stricter FAIL "couldn't stage it: only $N1 changes marked without the box"
elif [ "$N2" = 0 ] && [ "$A" = "$WANT" ]; then result files-keep-stricter PASS "$N1 looser changes without the box, none with it; only the new limit and site were added"
else result files-keep-stricter FAIL "still marked: $N2; $(differs "$WANT" "$A")"; fi
# Without the box the file counts as it is, except that a running video plan can't be ended by one.
pick mix.txt; checked fileKeep && tick fileKeep; import_with "$PW"; A="$(state)"
WANT="$( { python3 "$FY" lines "$W/mix.txt"; echo "$SB" | grep '^video'; } | LC_ALL=C sort)"
if [ "$A" = "$WANT" ] && [ "$(pref video_state)" = RUNNING ]; then result files-replace PASS "without the box the phone matched the file, and the running video plan went on"
else result files-replace FAIL "video $(pref video_state); $(differs "$WANT" "$A")"; fi
SMIX="$A"; home

# ---- 7. something expected that's off -----------------------------------------------------------------------------
say "expected in the file, off on the phone"
OV="display over other apps $BLOCKER"
make b.txt noov.txt "expected to stay on-$OV"
pick noov.txt; import_with "$PW"; home
sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null; sleep 2
if state | grep -qF "$OV"; then result files-off-now FAIL "couldn't stage it: it's still expected"
elif wait_lockdown 15; then result files-off-now FAIL "couldn't stage it: a lockdown started"; release_lockdown
else
  pick b.txt; T="$(item fileLeaveOff)"; checked fileLeaveOff && TK=ticked || TK=unticked; shot off-now
  import_with "$PW"; home
  if ! echo "$T" | grep -q "Display over other apps, $BLOCKER"; then result files-off-now FAIL "the screen didn't name what's off (${T:-no box})"
  elif wait_lockdown 25; then result files-off-now FAIL "importing started a lockdown (the box was $TK)"; release_lockdown
  elif state | grep -qF "$OV"; then result files-off-now FAIL "it's expected although it's off"
  else result files-off-now PASS "named, $TK by default and left out: no lockdown within 25 s"; fi
  pick b.txt; checked fileLeaveOff && tick fileLeaveOff
  import_with "$PW"; home
  if wait_lockdown 30; then result files-off-now-expected PASS "with the box unticked it's expected, and being off it started the lockdown"
  else result files-off-now-expected FAIL "no lockdown within 30 s"; fi
  # During a lockdown nothing can be imported, not even a file that was opened before it.
fi
sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 4; in_lockdown && release_lockdown
A="$(state)"
if [ "$A" = "$SB" ]; then result files-off-now-back PASS "switched on again and released: the phone has the file's settings"; else result files-off-now-back FAIL "$(differs "$SB" "$A")"; fi

pick mix.txt; give_password "$PW"
sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW deny > /dev/null
if wait_lockdown 25; then
  F="$(focus)"; on_file_screen || { sh_ am start -W -n "$PKG/.MainActivity" > /dev/null; say "the file screen was closed by the lockdown ($F)"; }
  item fileInfo > /dev/null; T2="$TYPED"; press_import; sleep 8; A="$(state)"
  if [ "$T2" != yes ]; then result files-not-in-lockdown FAIL "couldn't stage it: the password wasn't typed"
  elif [ "$A" = "$SB" ]; then result files-not-in-lockdown PASS "with a lockdown on, the import button changed nothing"; else result files-not-in-lockdown FAIL "$(differs "$SB" "$A")"; fi
else result files-not-in-lockdown FAIL "couldn't stage it: no lockdown"; fi   # that the button works otherwise: sections 3-6
sh_ appops set "$BLOCKER" SYSTEM_ALERT_WINDOW allow > /dev/null; sleep 4; in_lockdown && release_lockdown

# ---- 8. the phone turned with a file open -------------------------------------------------------------------------------
pick mix.txt; tick fileKeep; PV="$(item filePreview)"
sh_ settings put system accelerometer_rotation 0 > /dev/null; sh_ settings put system user_rotation 1 > /dev/null; sleep 4
# On its side the screen is as wide as it was high: the swipes have to know.
T="$SW"; SW="$SH"; SH="$T"
F="$(focus)"; PV2="$(item filePreview)"; checked fileKeep && K=yes || K=no
T="$SW"; SW="$SH"; SH="$T"
sh_ settings put system user_rotation 0 > /dev/null; sleep 3
if echo "$F" | grep -q SettingsFileActivity && [ -n "$PV" ] && [ "$PV" = "$PV2" ] && [ "$K" = yes ]; then result files-rotation PASS "the open file, its preview and the ticked box were still there"
else result files-rotation FAIL "screen $F, box ticked: $K, preview $([ "$PV" = "$PV2" ] && echo same || echo changed)"; fi
home

# ---- 9. cut short halfway -------------------------------------------------------------------------------------------------
# Killed the moment the new settings are written, before anything was done about them, and killed
# while the password is still being checked. Each time: the old settings or the new ones, no mix.
say "interrupted imports"
G="/data/user_de/0/$PKG/shared_prefs/gate.xml"
sh_ "echo 'p=\$(pidof $PKG); n=0; while [ \$n -lt 4000 ]; do if [ ! -e $G.bak ] && grep -q only.example.net $G; then kill -9 \$p; echo cut > /data/local/tmp/cut; exit; fi; n=\$((n+1)); sleep 0.01; done' > /data/local/tmp/cutter.sh" > /dev/null
pick mix.txt; checked fileKeep && tick fileKeep
sh_ rm -f /data/local/tmp/cut > /dev/null
give_password "$PW"
sh_ "nohup sh /data/local/tmp/cutter.sh > /dev/null 2>&1 &" > /dev/null
press_import; sleep 12
CUT="$(sh_ cat /data/local/tmp/cut)"; A="$(state)"; BAD=""
[ "$A" = "$SMIX" ] || BAD="$BAD [settings: $(differs "$SMIX" "$A")]"
for _ in $(seq 1 20); do [ "$(suspended_state "$LIMA")" = false ] && break; sleep 2; done
[ "$(suspended_state "$LIMA")" = false ] || BAD="$BAD [the app whose limit is gone is still paused]"
eff_has no_factory_reset && BAD="$BAD [the rule that's off now is still on]"
sh_ dumpsys package "$LIMC" | grep -E 'READ_MEDIA_IMAGES: .*POLICY_FIXED' > /dev/null && BAD="$BAD [photo access is still denied]"
if [ "$CUT" != cut ] || [ "$TYPED" != yes ]; then result files-cut-short FAIL "couldn't stage it: the kill didn't happen"
elif [ -z "$BAD" ]; then result files-cut-short PASS "killed right after the write: everything from the file was there, and in force once it was back"
else result files-cut-short FAIL "$BAD"; fi
home; pick b.txt; give_password "$PW"
press_import; sh_ "kill -9 \$(pidof $PKG)" > /dev/null; sleep 10
A="$(state)"
if [ "$TYPED" != yes ]; then result files-cut-early FAIL "couldn't stage it: the password wasn't typed"
elif [ "$A" = "$SMIX" ] || [ "$A" = "$SB" ]; then result files-cut-early PASS "killed while it was checking the password: $([ "$A" = "$SB" ] && echo "all of the new settings" || echo "the old settings"), no mix"
else result files-cut-early FAIL "neither the old nor the new settings: $(differs "$SMIX" "$A")"; fi

# ---- 10. a phone set up from scratch: what the file is for ----------------------------------------------------------------------
say "onto a freshly set up phone"
home; for _ in 1 2; do open_admin && break; done
tap_scroll any '(remove device owner)' --clickable > /dev/null; sleep 1.5; tap_node any '(remove)' --clickable > /dev/null; sleep 5
tap_node any '(ok)' --clickable > /dev/null; sleep 2
if sh_ dpm list-owners | grep -q "$PKG"; then result files-fresh-phone FAIL "couldn't stage it: device owner wasn't removed"
else
  sh_ am force-stop "$PKG" > /dev/null; sh_ rm -rf "/data/user_de/0/$PKG/shared_prefs" > /dev/null; preset_adb
  for _ in $(seq 1 36); do DO_OUT="$(sh_ dpm set-device-owner "$PKG/.AdminReceiver")"; echo "$DO_OUT" | grep -q "Success: Device owner set" && break; sleep 5; done
  sh_ pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS > /dev/null
  set_password || true; pw_took || { home; set_password || true; pw_took || true; }
  home; as_root; has_a11y "$BLOCKER_A11Y" || sh_ settings put secure enabled_accessibility_services "$(a11y | sed 's/^null$//'):$BLOCKER_A11Y" > /dev/null
  sleep 3; S2="$(state)"
  pick b.txt; PV="$(item filePreview)"; shot fresh
  import_with "$PW"; A="$(state)"; D="$(differs "$SB" "$A")"; home; sleep 6
  read -r _ U2 <<< "$(sh_ cat "$G" | tr '\n' ' ' | grep -oE 'name="video_plan">[0-9]+ [0-9]+' | sed 's/.*>//')"
  CLK="$(pref video_clock)"; read -r ST WL _ <<< "$CLK"; END=$(( ${U2:-0} - ${ST:-0} + ${WL:-0} ))
  BAD=""
  [ "$(suspended_state "$LIMA")" = true ] || BAD="$BAD [the app with a 0-minute limit isn't paused]"
  sh_ dumpsys package "$LIMC" | grep -E 'READ_MEDIA_IMAGES: granted=false.*POLICY_FIXED' > /dev/null || BAD="$BAD [photo access isn't denied]"
  [ "$(pref video_state)" = RUNNING ] || BAD="$BAD [video blocking isn't running]"
  [ $(( (END - UNTIL) / 1000 )) -gt -90 ] && [ $(( (END - UNTIL) / 1000 )) -lt 90 ] || BAD="$BAD [the video plan ends at another time: $END instead of $UNTIL]"
  in_lockdown && BAD="$BAD [a lockdown started]"
  if [ "$S2" = "$SB" ] || echo "$S2" | grep -q '^protected'; then result files-fresh-phone FAIL "couldn't stage it: the phone wasn't fresh"
  elif ! echo "$INFO" | grep -q "another phone, or before"; then result files-fresh-phone FAIL "the screen didn't say the file is from before: $INFO"
  elif [ -n "$D" ]; then result files-fresh-phone FAIL "$D"
  elif [ -n "$BAD" ]; then result files-fresh-phone FAIL "$BAD"
  else result files-fresh-phone PASS "after setting up again, one import brought every setting back and into force, with the video plan's end as before"; fi
  # And the blocker is guarded again.
  expect_lockdown files-fresh-guarded "appops set $BLOCKER SYSTEM_ALERT_WINDOW deny" "appops set $BLOCKER SYSTEM_ALERT_WINDOW allow"
fi
home
