#!/usr/bin/env bash
# Runs the real app on an emulator and tries to get past the lock.
# This is plain Android, not One UI, so it says nothing about Samsung's own features.
# Usage: e2e.sh blocking | restart | endings. The parts run on separate emulators at the same time.
set -uo pipefail
PART="${1:?blocking, restart or endings}"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
OUT=e2e-results
APP=app.strictlock
VICTIM=app.strictlock.victim
VICTIM_UI="$VICTIM/.VictimActivity"
mkdir -p "$OUT"
FAILED=0
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"
echo "| Result | Check |" >> "$SUMMARY"
echo "| --- | --- |" >> "$SUMMARY"

# No single command may hang the whole test.
adb() { timeout 60 "$ANDROID_HOME/platform-tools/adb" "$@"; }

result() { # ok|FAIL|info text
  echo "[$1] $2"
  echo "| $1 | $2 |" >> "$SUMMARY"
  echo "$1 $2" >> "$OUT/results.txt"
  if [ "$1" = FAIL ]; then
    FAILED=$((FAILED + 1))
    shot "fail-$FAILED"
    { echo "::group::Details"; adb shell dumpsys activity service $APP; adb shell dumpsys activity activities | grep -E 'ResumedActivity|mode=pinned'; adb shell dumpsys usagestats | grep -E 'ACTIVITY_(RESUMED|PAUSED|STOPPED)' | tail -15; echo "::endgroup::"; } 2>&1 | cut -c1-900
  fi
}
check() { # text command...
  local text="$1"; shift
  if "$@"; then result ok "$text"; else result FAIL "$text"; fi
}
within() { # seconds command...
  local end=$((SECONDS + $1)); shift
  while :; do
    "$@" && return 0
    [ $SECONDS -ge $end ] && return 1
    sleep 0.3
  done
}
holds() { # seconds command...
  local end=$((SECONDS + $1)); shift
  while [ $SECONDS -lt $end ]; do "$@" || return 1; sleep 0.3; done
}
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
tell() { adb shell am broadcast --include-stopped-packages -n $APP/.DebugReceiver "$@" | sed -n 's/.*data="\(.*\)".*/\1/p'; }
state() { tell --es do state; }
top() { adb shell dumpsys activity activities | grep -m1 topResumedActivity; }
on_top() { top | grep -q "$1"; }
focus_on_top() { on_top "$APP/.FocusActivity"; }
dump() { adb shell dumpsys activity service $APP; }
covers() { dump | sed -n 's/.*coversShown=\([0-9]*\).*/\1/p'; }
covering() { dump | grep -q 'covering=true'; }
not_covering() { ! covering; }
running() { state | grep -q 'remainingMs='; }
ended() { state | grep -q "lastEnd=$1"; }
remaining() { state | sed -n 's/.*remainingMs=\([0-9]*\).*/\1/p'; }
# Waiting for the launch can hang when Focus takes over first, so it is cut short.
open_app() { timeout 8 "$ANDROID_HOME/platform-tools/adb" shell am start -W "$@" > /dev/null 2>&1; }
home() { adb shell input keyevent KEYCODE_HOME; }
grants() {
  adb shell appops set $APP GET_USAGE_STATS allow
  adb shell appops set $APP SYSTEM_ALERT_WINDOW allow
  adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
  adb shell cmd deviceidle whitelist +$APP > /dev/null
}
start_lock() { tell --es do start --ei minutes "$1"; }
stop_lock() { # Uses the real "damaged data" path, which is the quickest way out.
  tell --es do damage > /dev/null
  within 40 ended DATA_DAMAGED
}
calm() { dump | grep -E '^ *[0-9]+ (Clear|Focus|Cover|Close)' | tail -1 | grep -q Clear; }
calm_for_two_seconds() { holds 2 calm; }
came_back() { # text, then an am start command: the page must be covered and Focus must return
  local text="$1" before; shift
  # Wait until the lock has nothing left to do. Otherwise a Focus launch from the previous check
  # can win before the page has even appeared, and then there is nothing to cover.
  within 5 focus_on_top; within 15 calm_for_two_seconds
  before="$(covers)"
  open_app "$@"
  if within 5 focus_on_top && [ "$(covers)" -gt "$before" ]; then
    result ok "$text is covered, then Focus returns"
  else
    result FAIL "$text is covered, then Focus returns (covers $before to $(covers), $(top))"
  fi
  check "$text: the cover goes away once Focus is back" within 5 not_covering
}

# A freshly started emulator can restart its system once, so installing is tried for a while.
put() { adb install -r "$1" > /tmp/install.txt 2>&1; }
for apk in apks/app/build/outputs/apk/debug/app-debug.apk apks/e2e-victim/build/outputs/apk/debug/e2e-victim-debug.apk; do
  within 180 put "$apk" || { head -5 /tmp/install.txt; echo "::error::$apk did not install"; exit 1; }
done
booted() { [ "$(adb shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ]; }
within 60 booted; sleep 5
adb shell svc power stayon true
adb shell locksettings set-disabled true > /dev/null 2>&1
adb shell wm dismiss-keyguard
adb shell settings put global enable_freeform_support 1
adb shell settings put global force_resizable_activities 1

if [ "$PART" = blocking ]; then

# --- the checklist holds the lock back
open_app -n $APP/.MainActivity; sleep 3; shot setup-1-checklist
check "Lock refuses to start before the checklist is done" [ "$(start_lock 5)" = NotReady ]
grants
open_app -n $APP/.MainActivity; sleep 2; shot setup-2-ready
echo "ready: $(tell --es do ready)"
adb shell input swipe 500 1800 500 500; sleep 1; shot setup-3-timer

# --- a floating window that was open before the lock
open_app -n $VICTIM_UI --ez pip true; sleep 3
pinned() { adb shell dumpsys activity activities | grep -qE 'mode=pinned|mWindowingMode=pinned|windowingMode=pinned'; }
not_pinned() { ! pinned; }
if pinned; then HAD_PIP=1; else HAD_PIP=0; result info "The test app could not open a floating window here"; fi

# --- blocking
start_lock 30 > /dev/null
check "Lock starts" within 5 running
check "Focus screen comes up" within 6 focus_on_top
sleep 2; shot focus
[ $HAD_PIP = 1 ] && check "Floating window opened before the lock is pushed out" within 15 not_pinned
within 8 focus_on_top
for i in 1 2 3; do
  home
  check "Home press $i brings Focus back" within 5 focus_on_top
  sleep 1
done
adb shell input keyevent KEYCODE_BACK; sleep 1
check "Back does not leave Focus" focus_on_top
adb shell input keyevent KEYCODE_APP_SWITCH; sleep 1
check "Recent apps brings Focus back" within 5 focus_on_top
came_back "Blocked app" -n $VICTIM_UI
came_back "Settings" -a android.settings.SETTINGS
came_back "App info page" -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$APP
came_back "Uninstall screen" -a android.intent.action.DELETE -d package:$APP
came_back "Usage Access page" -a android.settings.USAGE_ACCESS_SETTINGS
came_back "Date and time page" -a android.settings.DATE_SETTINGS

# catch the cover itself in a picture
adb shell am start -n $VICTIM_UI > /dev/null 2>&1 & 
for i in 1 2 3 4 5 6; do covering && { shot cover; break; }; done; wait $!
within 5 focus_on_top

# --- what must stay usable
N="$(covers)"
open_app -a android.intent.action.DIAL; sleep 1
check "Phone app stays open" holds 4 on_top dialer
open_app -a android.intent.action.VIEW -d content://com.android.contacts/contacts; sleep 1
check "Contacts stay open" holds 3 on_top contacts
open_app -a android.intent.action.SENDTO -d smsto:5551234; sleep 1
check "Messages stay open" holds 3 on_top messag
open_app -a android.intent.action.SHOW_ALARMS; sleep 1
check "Clock stays open" holds 3 on_top clock
check "None of those was covered" [ "$(covers)" = "$N" ]
home; within 5 focus_on_top
adb shell cmd statusbar expand-settings; sleep 3; shot quick-settings
check "Quick settings open without a cover" not_covering
adb shell cmd statusbar collapse; sleep 1

# --- no way to change the lock
check "Allowed list cannot change" [ "$(tell --es do allow --es pkg $VICTIM)" = false ]
check "A second, shorter lock is refused" [ "$(start_lock 5)" = AlreadyRunning ]
check "Extending past three hours is refused" [ "$(tell --es do extend --ei minutes 151)" = false ]
check "Extending works" [ "$(tell --es do extend --ei minutes 10)" = true ]

# --- calls
adb emu gsm call 5551234 > /dev/null; sleep 4; shot incoming-call
ringing() { dump | grep -q "call=RINGING"; }
check "The ringing call is noticed" within 3 ringing
check "Incoming call is not covered" holds 4 not_covering
N="$(covers)"
open_app -n $VICTIM_UI; sleep 1
check "No cover while a call rings, even over a blocked app" holds 4 not_covering
adb emu gsm accept 5551234 > /dev/null; sleep 3
echo "during the call: $(dump | grep -o 'call=[A-Z]*')"
in_call() { dump | grep -q "call=PHONE"; }
check "The connected call is noticed" within 3 in_call
open_app -n $VICTIM_UI; sleep 2
check "No cover during a call" [ "$(covers)" = "$N" ]
check "Focus still comes forward during a call" within 5 focus_on_top
adb emu gsm cancel 5551234 > /dev/null; sleep 5
home; within 6 focus_on_top
came_back "Blocked app after the call" -n $VICTIM_UI

elif [ "$PART" = restart ]; then

grants
start_lock 60 > /dev/null; within 6 focus_on_top

# --- the clock and a killed app
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
A="$(remaining)"
adb shell settings put global auto_time 0
adb shell "date -s @$(( $(adb shell date +%s | tr -d '\r') + 7200 ))" > /dev/null; sleep 3
B="$(remaining)"
echo "remaining before and after the clock moved two hours: $A $B"
check "Moving the clock two hours does not change the time left" [ "$B" -le "$A" -a "$B" -gt $((A - 30000)) ]
came_back "Blocked app after the clock moved" -n $VICTIM_UI
A="$(remaining)"
adb shell "kill -9 \$(pidof $APP)"
sleep 2
back_after_kill() { dump | grep -q 'running=true'; }
check "Service returns after being killed" within 100 back_after_kill
B="$(remaining)"
check "Killing the app did not add time" [ -n "$B" -a "$B" -le "$A" ]
came_back "Blocked app after the kill" -n $VICTIM_UI

# --- phone restart
A="$(remaining)"
adb reboot
sleep 10
within 180 booted
adb shell wm dismiss-keyguard
check "Service is back after a phone restart" within 60 back_after_kill
B="$(remaining)"
echo "remaining before and after the restart: $A $B"
check "Restart did not add time" [ -n "$B" -a "$B" -le "$A" ]
check "Restart after a clock change keeps the saved time" [ -n "$B" -a "$B" -gt $((A - 150000)) ]
came_back "Blocked app after the restart" -n $VICTIM_UI

# --- pop-up window again: free windows need the restart above
adb shell am start --windowingMode 5 -n $VICTIM_UI > /dev/null 2>&1; sleep 5
result info "Pop-up window after restart: $(top | tr -s ' ' | cut -c1-120), covering=$(covering && echo yes || echo no)"
shot popup
adb shell am force-stop $VICTIM; sleep 3
check "Cover goes once the pop-up is gone" within 8 not_covering

else

# --- ways a lock must end
grants
start_lock 5 > /dev/null; within 6 focus_on_top
check "Damaged data ends the lock" stop_lock
check "Cover is gone" not_covering
tell --es do allow --es pkg $VICTIM > /dev/null
start_lock 5 > /dev/null; within 6 focus_on_top
open_app -n $VICTIM_UI; sleep 1
check "An app I allowed stays open" holds 5 on_top $VICTIM
adb shell appops set $APP SYSTEM_ALERT_WINDOW deny
check "Losing a permission ends the lock" within 5 ended PERMISSION_LOST
grants
start_lock 5 > /dev/null; within 6 focus_on_top
tell --es do testend > /dev/null; sleep 40
check "Test button has not ended the lock after 40 seconds" running
check "Test button ends the lock after a minute" within 30 ended TEST_BUTTON
start_lock 5 > /dev/null; within 6 focus_on_top
serving() { dump | grep -q 'running=true'; }
for i in 1 2; do
  tell --es do crash > /dev/null; sleep 2
  check "The lock carries on after crash $i" within 40 serving
done
tell --es do crash > /dev/null; sleep 2
check "Three crashes end the lock" within 10 ended REPEATED_CRASHES
not_serving() { ! serving; }
check "Nothing is left running after that" holds 5 not_serving
open_app -n $VICTIM_UI; sleep 1
check "After that a blocked app opens normally" holds 3 on_top $VICTIM

# --- the timer itself, with the screen off
open_app -n $APP/.MainActivity
start_lock 5 > /dev/null; S=$SECONDS; within 6 focus_on_top
adb shell svc power stayon false; adb shell input keyevent KEYCODE_SLEEP
sleep 285
check "Lock still on shortly before the end" running
check "Lock ends by itself with the screen off" within 40 ended TIME_UP
echo "ended after $((SECONDS - S)) seconds"


fi

adb logcat -d -s StrictLock:* AndroidRuntime:E > "$OUT/logcat.txt"
# If Android itself crashed, say so: that is a fault of the emulator, or of StrictLock upsetting it.
echo "::group::System crashes during this run"
adb logcat -b crash -d | cut -c1-260 | tail -80
echo "::endgroup::"
echo "$FAILED failed"
[ $FAILED = 0 ]
