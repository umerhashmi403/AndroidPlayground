# shellcheck shell=bash
# Google Messages' own video player (2.14), the way a person gets to it: attach a clip through the
# Files picker, tap it, send it, tap it in the chat. Sourced by video.sh. Information only: the app
# changes often, and parts of its screens don't show up in a layout dump, so the clip is found by
# its colours (spot.py) and every step's screen is kept.
GM=com.google.android.apps.messaging
step() { dump > /dev/null; cp "$DUMP" "$OUT/gm-$1.xml" 2> /dev/null; shot "gm-$1"; }
at() { sh_ input tap $(( $1 * SW / 1080 )) $(( $2 * SH / 2400 )) > /dev/null; }
spot() { timeout 20 adb exec-out screencap > /tmp/screen.raw 2> /dev/null; python3 "$HERE/spot.py" /tmp/screen.raw; }
chat() { sh_ am start -a android.intent.action.SENDTO -d "sms:5551234567" -p $GM > /dev/null; sleep "${1:-5}"; }
play_spot() { # name: taps the clip, then watches
  local p t f0 f1; p="$(spot)"; f0="$(focus)"; sh_ logcat -c > /dev/null 2>&1
  [ -n "$p" ] && sh_ input tap $p > /dev/null; sleep 3; shot "gm-$1-tapped"; f1="$(focus)"
  t="$(gone_after $GM 40)"; shot "gm-$1-end"; readings | grep $GM > "$OUT/readings-gm-$1.txt"
  result "messages-$1" INFO "clip at ${p:-not found} ($f0), tapped: $f1; closed: ${t:+after ~$((t + 3)) s}${t:-no}; readings: $(tail -3 "$OUT/readings-gm-$1.txt" | cut -c1-120 | tr '\n' ';')"
}
chat 8; step chat
for p in "745 1705" "410 1715"; do   # where the two known layouts put Files
  tap_node desc '(show attach content.*)' > /dev/null; sleep 3; shot gm-attach
  tap_node any '(files?)' --up > /dev/null || at $p
  sleep 4; focus | grep -q documentsui && break
  shot gm-not-files; back; in_front $GM || chat
done
result messages-files INFO "after tapping Files: $(focus)"
step files
tap_node any '(sgclip.*)' --up > /dev/null || { tap_node desc '(show roots)' > /dev/null; sleep 2; tap_node any '(videos?)' --up > /dev/null; sleep 3; step videos; tap_node any '(movies|sgclip.*)' --up > /dev/null; sleep 2; tap_node any '(sgclip.*)' --up > /dev/null; }
sleep 6; step attached
play_spot draft
home; sleep 66; chat; step back
tap_node desc '(send.*(sms|mms|message|encrypted|rcs).*|send)' > /dev/null || at 985 "$(( $(find_node desc '.*(send|voice).*' | cut -d' ' -f2) * 2400 / SH ))"
sleep 8; step sent
play_spot sent
home
