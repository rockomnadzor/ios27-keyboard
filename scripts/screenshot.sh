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

# набор текста: координаты в единицах макета (ширина 390)
NAV=132
tap() { read PX PY < <(python3 -c "u=$W/390; print(int($1*u), int($H-$NAV-316*u+$2*u))"); adb shell input tap $PX $PY; sleep 1; }
tap 233 131; tap 99 74; tap 349 131; tap 349 131; tap 349 131; tap 329 74
adb exec-out screencap -p > shots/2.png
tap 198 240
tap 40 290
adb exec-out screencap -p > shots/3.png
tap 40 290
read A B < <(python3 -c "u=$W/390; print(int(140*u), int($H-$NAV-316*u+240*u))")
adb shell input swipe $A $B $((A + 400)) $B 200
sleep 2
adb exec-out screencap -p > shots/4.png
