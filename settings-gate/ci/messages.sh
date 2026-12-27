# shellcheck shell=bash
# Google Messages' own video player (2.14), on a video someone sent. An emulator has no carrier
# picture messaging (Messages refuses attachments), so a received picture message holding the test
# clip is put into the phone's message store, where Messages picks it up. Sourced by video.sh.
# Information only: the app changes often, and parts of its screens don't show up in a layout dump,
# so the clip is found by its colours (spot.py) and every step's screen is kept.
GM=com.google.android.apps.messaging
FROM=5551234567
step() { dump > /dev/null; cp "$DUMP" "$OUT/gm-$1.xml" 2> /dev/null; shot "gm-$1"; }
spot() { timeout 20 adb exec-out screencap > /tmp/screen.raw 2> /dev/null; python3 "$HERE/spot.py" /tmp/screen.raw; }
chat() {
  sh_ am start -a android.intent.action.SENDTO -d "sms:$FROM" -p $GM > /dev/null; sleep "${1:-5}"
  tap_node any '(use messages without an account)' --up > /dev/null && { sleep 4; sh_ am start -a android.intent.action.SENDTO -d "sms:$FROM" -p $GM > /dev/null; sleep 5; }
}
first_id() { grep -oE '_id=[0-9]+' | head -1 | cut -d= -f2; }
give_mms() { # a received picture message with the clip in it; prints what each step said
  # Messages reads a message the moment it appears, so the clip and the sender go in first, under
  # the number the message will get.
  local thread mms part got
  sh_ cmd appops set com.android.shell WRITE_SMS allow > /dev/null 2>&1
  thread="$(sh_ "content query --uri 'content://mms-sms/threadID?recipient=$FROM'" | first_id)"
  mms="$(sh_ "content query --uri content://mms --projection _id --sort '_id DESC'" | first_id)"; mms=$(( ${mms:-0} + 1 ))
  sh_ "content insert --uri content://mms/$mms/addr --bind address:s:$FROM --bind type:i:137 --bind charset:i:106" 2>&1 | head -2
  sh_ "content insert --uri content://mms/$mms/addr --bind address:s:insert-address-token --bind type:i:151 --bind charset:i:106" 2>&1 | head -2
  sh_ "content insert --uri content://mms/$mms/part --bind seq:i:0 --bind ct:s:video/mp4 --bind name:s:sgclip.mp4 --bind cl:s:sgclip.mp4 --bind cid:s:'<sgclip>'" 2>&1 | head -2
  part="$(sh_ "content query --uri content://mms/$mms/part --projection _id:ct" | grep video | first_id)"
  adb shell "content write --uri content://mms/part/$part" < "$HERE/../testapp/src/main/res/raw/clip_sound.mp4" 2>&1 | head -2
  sh_ "content insert --uri content://mms/inbox --bind thread_id:i:${thread:-1} --bind msg_box:i:1 --bind m_type:i:132 --bind v:i:18 --bind read:i:0 --bind seen:i:0 --bind date:l:$(sh_ date +%s) --bind ct_t:s:application/vnd.wap.multipart.related --bind m_id:s:sgclip1 --bind tr_id:s:sgclip1" 2>&1 | head -2
  got="$(sh_ "content query --uri content://mms --projection _id --sort '_id DESC'" | first_id)"
  echo "thread=$thread expected=$mms got=$got part=$part bytes=$(sh_ "content read --uri content://mms/part/$part" 2> /dev/null | wc -c)"
}
chat 8; step chat; home
result messages-given INFO "$(give_mms | tr '\n' ' ' | cut -c1-500)"
sleep 10; chat 12; step video
if [ -z "$(spot)" ]; then home; sleep 20; sh_ am force-stop $GM > /dev/null; chat 15; step video-again; fi
P="$(spot)"; F0="$(focus)"; sh_ logcat -c > /dev/null 2>&1
if [ -n "$P" ]; then
  # The clip is 10 s long; some versions play it inside the chat, so it's started again until closed.
  sh_ input tap $P > /dev/null; sleep 3; shot gm-tapped; F1="$(focus)"; T0=$(date +%s); T=""
  for _ in 1 2 3; do
    gone_after $GM 11 > /dev/null && { T=$(( $(date +%s) - T0 )); break; }
    sh_ input tap $P > /dev/null
  done
  shot gm-end; readings | grep $GM > "$OUT/readings-gm.txt"
  result messages-player INFO "clip at $P ($F0), tapped: $F1; closed: ${T:+after ~$((T + 3)) s}${T:-no}; readings: $(tail -3 "$OUT/readings-gm.txt" | cut -c1-140 | tr '\n' ';')"
  chat 6; in_front $GM && O=yes || O=no
  sleep 66; chat 6; sleep 14; in_front $GM && Q=yes || Q=no; shot gm-later
  result messages-after INFO "open again straight away: $O; after its minute, 14 s in the chat with the video's still picture: $Q"
else
  result messages-player INFO "the clip isn't in the chat ($F0)"
fi
home
