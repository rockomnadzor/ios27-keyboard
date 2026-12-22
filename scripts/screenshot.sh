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

# жестовая навигация, как на большинстве телефонов
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural || true
sleep 3
adb shell input keyevent 4; sleep 2
adb shell input tap $X $Y; sleep 4
adb exec-out screencap -p > shots/1.png

# координаты клавиш в единицах макета; положение клавиатуры берём из лога
read TOP UNIT < <(adb logcat -d -s ios27kbd | sed -n 's/.*top=\([0-9]*\) unit=\([0-9.]*\).*/\1 \2/p' | tail -1)
pos() { python3 -c "print(int($1*$UNIT), int($TOP+$2*$UNIT))"; }
tap() { adb shell input tap $(pos $1 $2); sleep 1; }
tap 233 130; tap 99 74; tap 349 130; tap 349 130; tap 349 130; tap 329 74
adb exec-out screencap -p > shots/2.png
tap 195 242
tap 81 242
adb exec-out screencap -p > shots/3.png
tap 32 242
read A B < <(pos 130 242)
adb shell input swipe $A $B $((A + 400)) $B 200
sleep 2
adb exec-out screencap -p > shots/4.png

# экран настроек и светлая тема
adb shell input keyevent 4; sleep 2
adb exec-out screencap -p > shots/5.png
