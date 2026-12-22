#!/usr/bin/env bash
# An emulated phone, started and ready to use (CI; a computer with /dev/kvm).
#
#   start-phone.sh <system image> <width>x<height> <density> <language>
set -euo pipefail
image="$1" screen="$2" density="$3" language="$4"
sdk="$ANDROID_HOME"
export PATH="$sdk/platform-tools:$PATH"
export ANDROID_USER_HOME="$HOME/.android" ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"

log="${RUNNER_TEMP:-/tmp}/phone"
(yes || true) | "$sdk/cmdline-tools/latest/bin/sdkmanager" --install emulator platform-tools "$image" > "$log-install.log" 2>&1 \
  || { tail -20 "$log-install.log"; echo "Android for the phone couldn't be fetched."; exit 1; }
echo no | "$sdk/cmdline-tools/latest/bin/avdmanager" create avd --force --name phone --package "$image" > /dev/null

config="$ANDROID_AVD_HOME/phone.avd/config.ini"
set_to() { sed -i "/^$1 *=/d" "$config"; echo "$1=$2" >> "$config"; }
set_to hw.lcd.width "${screen%x*}"
set_to hw.lcd.height "${screen#*x}"
set_to hw.lcd.density "$density"
set_to hw.ramSize 3072
set_to hw.cpu.ncore 3
set_to hw.keyboard no # the phone's own keyboard comes up, as on a real one
set_to hw.mainKeys no # the buttons at the bottom are on the screen; without them Android 8's own System UI crashes
set_to hw.gsmModem yes
set_to disk.dataPartition.size 4G

nohup "$sdk/emulator/emulator" -avd phone -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -camera-back none -camera-front none -timezone Asia/Dhaka > "$log.log" 2>&1 &

started() {
  timeout 60 adb wait-for-device || return 1
  timeout 420 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2> /dev/null | tr -d "\r")" = 1 ]; do sleep 2; done'
}
started || { tail -40 "$log.log"; echo "The phone didn't start."; exit 1; }

# The language asked for (it needs the phone's root, which these images give), and what hands in SMS (SmsIn.java).
adb root > /dev/null; sleep 2; adb wait-for-device
if [ "$language" != en-US ]; then
  adb shell "setprop persist.sys.locale $language; setprop sys.boot_completed 0; stop; sleep 2; start"
  started
fi
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $scale 0; done
# Pages behind the newest phones' line at the bottom, and behind the buttons of the others.
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]; then adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural || true; fi
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard || true
# The first launcher and its welcome can take a while on a slow machine.
sleep 5
tool="$(mktemp -d)"
javac --release 8 -Xlint:-options -d "$tool" "$(dirname "$0")/SmsIn.java"
"$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)/d8" --min-api 26 --output "$tool" "$tool/SmsIn.class"
adb push "$tool/classes.dex" /data/local/tmp/smsin.dex > /dev/null
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r') is up: $screen, $density dpi, $language."
