# shellcheck shell=bash
# Driving Settings Gate's "Save or import settings" screen and Android's file picker, and comparing
# what the phone has with a file (2.15). Sourced by files.sh and upgrade.sh.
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
# Whether the field being typed in is wholly above the keyboard; AT says where both are. The keyboard's
# place is asked of Android, and when it can't be told that's no pass.
above_keyboard() {
  local top; dump; top="$(sh_ dumpsys window | tee "$OUT/window-state.txt" | python3 "$FY" keyboard)" || { AT="can't tell where the keyboard is"; return 1; }
  AT="$(python3 "$FY" typing "$DUMP" "$top")"
}
give_password() { # password -> types it on the file screen
  TYPED=""
  find_scroll "$PKG:id/filePassword" > /dev/null || { look no-field; return 1; }
  sleep 2; above_keyboard || { look field-hidden; HIDDEN="$HIDDEN $AT;"; }
  type_secret filePassword "$1"; hide_ime
  [ "$(item filePassword | grep -o '•' | wc -l)" = "${#1}" ] && TYPED=yes || { look not-typed; return 1; }
}
HIDDEN=""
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
