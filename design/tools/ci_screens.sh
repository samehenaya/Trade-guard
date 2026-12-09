#!/usr/bin/env bash
# Runs inside the Android emulator job: installs each APK, seeds sample data and takes
# screenshots of every tab in English/Arabic and dark/light at a 390 dp wide phone.
# Usage: ci_screens.sh <apk> <label> <outdir>
set -u
APK=$1; LABEL=$2; OUT=$3
PKG=com.tradeguard.watch
SVC=$PKG/com.tradeguard.app.watcher.ScreenWatcherService
mkdir -p "$OUT"
adb shell wm density 443          # 1080 px / (443/160) = 390 dp wide
adb uninstall $PKG >/dev/null 2>&1 || true
adb install -r -g "$APK"
adb shell settings put secure enabled_accessibility_services $SVC
adb shell settings put secure accessibility_enabled 1
adb shell settings put global animator_duration_scale 1
adb logcat -c || true
tap_text() {  # tap the view whose text is $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "text=\"$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ -z "$b" ] && { echo "no view with text $1"; return 1; }
  set -- $b; adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); sleep 2
}
for lang in en ar; do
  for dark in 1 0; do
    theme=$([ $dark = 1 ] && echo dark || echo light)
    adb shell am force-stop $PKG
    NOW=$(adb shell date +%s | tr -d '\r')
    python3 design/tools/seed_prefs.py "$NOW" $lang $dark /tmp/tg.xml
    adb push /tmp/tg.xml /data/local/tmp/tg.xml >/dev/null
    adb shell chmod 644 /data/local/tmp/tg.xml
    adb shell run-as $PKG mkdir -p shared_prefs
    adb shell run-as $PKG cp /data/local/tmp/tg.xml shared_prefs/trade_guard.xml
    adb shell am start -n $PKG/com.tradeguard.app.MainActivity >/dev/null
    sleep 5
    adb exec-out screencap -p > "$OUT/${LABEL}_${lang}_${theme}_1home.png"
    if [ $lang = en ]; then names=("Trades" "Statistics" "Setup"); else names=("الصفقات" "الإحصائيات" "الضبط"); fi
    slugs=("2trades" "3stats" "4setup")
    for i in 0 1 2; do
      tap_text "${names[$i]}" && adb exec-out screencap -p > "$OUT/${LABEL}_${lang}_${theme}_${slugs[$i]}.png"
      echo "--- $LABEL $lang $theme ${slugs[$i]}:"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | tr '>' '\n' | sed -n 's/.* text="\([^"]\+\)".*/\1/p' | head -25 | tr '\n' '|'; echo
    done
  done
done
# Checks printed to the job log: app crashes and the texts each screen showed.
echo "=== crashes ($LABEL) ==="
adb logcat -d -b crash | grep -E "FATAL|AndroidRuntime|Exception" | head -40 || true
echo "=== end crashes ==="
ls "$OUT"
