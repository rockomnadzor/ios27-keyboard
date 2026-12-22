#!/bin/bash
# Ставит APK на эмулятор, включает клавиатуру и снимает скриншоты.
set -ex
APK=app/build/outputs/apk/debug/app-debug.apk
IME=com.rockomnadzor.ioskeyboard/.KeyboardService
adb logcat -G 16M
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
for i in $(seq 20); do
  adb shell uiautomator dump /sdcard/ui.xml || true
  adb pull /sdcard/ui.xml /tmp/ui.xml || true
  grep -q 'android.widget.EditText' /tmp/ui.xml && break
  adb exec-out screencap -p > shots/0.png
  sleep 3
done
adb logcat -d | grep -A20 "FATAL EXCEPTION" | head -40 || true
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
# эмодзи: смайлы, прокрутка, раздел людей и выбор цвета кожи
tap 81 242
adb exec-out screencap -p > shots/3.png
read A B < <(pos 195 180); read C D < <(pos 195 40)
adb shell input swipe $A $B $C $D 150; sleep 2
adb exec-out screencap -p > shots/4.png
tap 122 242; sleep 1
read A B < <(pos 30 45)
adb shell input swipe $A $B $A $B 900 &
sleep 0.7; adb exec-out screencap -p > shots/5.png; wait
sleep 1
tap 26 242

# буфер обмена: копируем набранное, открываем панель и вставляем
adb shell input keycombination 113 29; sleep 1
adb shell input keyevent 278; sleep 1
adb shell input keyevent 22; sleep 1
tap 22 24
adb exec-out screencap -p > shots/4a.png
tap 100 60
adb exec-out screencap -p > shots/4b.png
tap 41 242

# свайп: очищаем поле и «проводим» два слова по буквам
adb shell input keycombination 113 29; sleep 1; adb shell input keyevent 67; sleep 1
gesture() {
  local px py prev=""
  for point in "$@"; do
    read px py < <(pos ${point%,*} ${point#*,})
    if [ -z "$prev" ]; then adb shell input motionevent DOWN $px $py
    else
      read ox oy <<< "$prev"
      for k in 1 2 3; do adb shell input motionevent MOVE $((ox + (px - ox) * k / 3)) $((oy + (py - oy) * k / 3)); done
    fi
    prev="$px $py"
  done
  adb shell input motionevent UP $px $py
  sleep 2
}
gesture 233,130 99,74 349,130 329,74
gesture 61,74 329,74 137,74 349,130 118,130
adb exec-out screencap -p > shots/4c.png

# выбор стиля в настройках
adb shell input keyevent 4; sleep 2
adb shell input swipe 540 1900 540 900 600; sleep 2
adb exec-out screencap -p > shots/6.png
style() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null
  read SX SY < <(NAME="$1" python3 -c "
import re,os
m=re.search('text=\"'+os.environ['NAME']+'\"[^>]*bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"',open('/tmp/ui.xml').read())
a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)")
  adb shell input tap $SX $SY; sleep 2
}
shot_style() {
  style "$1"
  adb shell input swipe 540 700 540 2000 200; sleep 1; adb shell input swipe 540 700 540 2000 200; sleep 2
  adb shell input tap $X $Y; sleep 4
  adb exec-out screencap -p > shots/$2.png
  adb shell input keyevent 4; sleep 2
  adb shell input swipe 540 1900 540 900 600; sleep 2
}
shot_style "Жидкое стекло" 7
shot_style "Сакура" 8
