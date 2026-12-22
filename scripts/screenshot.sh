#!/bin/bash
# Ставит APK на эмулятор, включает клавиатуру и снимает скриншоты.
set -ex
APK=app/build/outputs/apk/debug/app-debug.apk
IME=com.rockomnadzor.ioskeyboard/.KeyboardService
adb install "$APK"
for i in $(seq 30); do adb shell ime list -a -s | grep -q ioskeyboard && break; sleep 2; done
adb shell ime enable $IME
adb shell ime set $IME
adb shell am start -W -n com.rockomnadzor.ioskeyboard/.SetupActivity
sleep 8
mkdir -p shots
SIZE=$(adb shell wm size | awk '{print $3}' | tr -d '\r')
W=${SIZE%x*}; H=${SIZE#*x}
# тап по полю ввода (первое касание фокусирует и открывает клавиатуру)
adb shell uiautomator dump /sdcard/ui.xml
adb pull /sdcard/ui.xml /tmp/ui.xml
read X Y < <(python3 - <<'PY'
import re
x = open('/tmp/ui.xml').read()
m = re.search(r'class="android.widget.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
a, b, c, d = map(int, m.groups())
print((a + c) // 2, (b + d) // 2)
PY
)
adb shell input tap $X $Y
sleep 6
adb exec-out screencap -p > shots/1.png
adb shell dumpsys input_method | grep -E "mInputShown|mCurMethodId|mCurId" || true
adb logcat -d | grep -E "AndroidRuntime|ioskeyboard" | tail -40 || true
