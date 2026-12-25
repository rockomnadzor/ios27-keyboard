#!/bin/bash
# Ставит APK на эмулятор, включает клавиатуру и снимает скриншоты.
set -ex
APK=app/build/outputs/apk/debug/app-debug.apk
IME=com.rockomnadzor.ioskeyboard/.KeyboardService
adb logcat -G 16M
# эмулятор иногда показывает «не отвечает» от лаунчера поверх приложения
adb shell settings put global hide_error_dialogs 1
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
  # закрываем «… isn't responding», если успел появиться
  if grep -q 'android:id/aerr_close' /tmp/ui.xml; then
    read CX CY < <(python3 -c "
import re
m=re.search(r'resource-id=\"android:id/aerr_close\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',open('/tmp/ui.xml').read())
a,b,c,d=map(int,m.groups()); print((a+c)//2,(b+d)//2)")
    adb shell input tap $CX $CY; sleep 2
    adb shell am start -W -n com.rockomnadzor.ioskeyboard/.SetupActivity
  fi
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

# 2.0: калькулятор, варианты букв, курсор пробелом, символ через «123»
clear_field() { adb shell input keycombination 113 29; sleep 1; adb shell input keyevent 67; sleep 1; }
hold() { read HX HY < <(pos $1 $2); adb shell input motionevent DOWN $HX $HY; sleep 0.8; }
clear_field
adb shell input text "25*4="; sleep 2
adb exec-out screencap -p > shots/a-calc.png
tap 93 24
adb exec-out screencap -p > shots/b-calc-done.png
clear_field
hold 87 74
adb exec-out screencap -p > shots/c-variants.png
adb shell input motionevent UP $HX $HY; sleep 1
clear_field
adb shell input text "Helo"; sleep 1
hold 195 242
for k in 1 2 3 4; do read MX MY < <(pos $((195 - k * 5)) 242); adb shell input motionevent MOVE $MX $MY; done
adb exec-out screencap -p > shots/d-trackpad.png
adb shell input motionevent UP $MX $MY; sleep 1
tap 349 130
read A B < <(pos 30 242); read C D < <(pos 24 74)
adb shell input swipe $A $B $C $D 600; sleep 2
adb exec-out screencap -p > shots/e-slide.png

# ряд цифр, одна рука и новый стиль задаём через настройки
prefs() {
  adb shell am force-stop com.rockomnadzor.ioskeyboard
  printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>$1</map>" > /tmp/kb.xml
  adb push /tmp/kb.xml /data/local/tmp/kb.xml >/dev/null
  adb shell "run-as com.rockomnadzor.ioskeyboard sh -c 'mkdir -p shared_prefs; cat /data/local/tmp/kb.xml > shared_prefs/kb.xml'"
  adb shell ime enable $IME; adb shell ime set $IME
  adb shell am start -W -n com.rockomnadzor.ioskeyboard/.SetupActivity; sleep 4
  adb shell input tap $X $Y; sleep 5
}
prefs '<int name="style" value="11" /><boolean name="numberrow" value="true" />'
adb exec-out screencap -p > shots/f-glass-numbers.png
prefs '<int name="style" value="12" /><int name="onehand" value="2" />'
adb exec-out screencap -p > shots/g-onehand.png
adb logcat -d | grep -A30 "FATAL EXCEPTION" | head -50 || true
prefs ''

# своё фото на фоне: кладём тестовую картинку прямо в файлы приложения
python3 -c "
import zlib,struct
w,h=600,400
raw=b''.join(b'\x00'+b''.join(bytes((x*255//w, y*255//h, 160 if (x//60+y//60)%2 else 60)) for x in range(w)) for y in range(h))
c=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
open('/tmp/bg.png','wb').write(b'\x89PNG\r\n\x1a\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+c(b'IDAT',zlib.compress(raw))+c(b'IEND',b''))
"
adb push /tmp/bg.png /data/local/tmp/bg.png >/dev/null
adb shell "run-as com.rockomnadzor.ioskeyboard sh -c 'mkdir -p files; cat /data/local/tmp/bg.png > files/background.jpg'"
prefs ''
adb exec-out screencap -p > shots/h-photo.png
adb shell "run-as com.rockomnadzor.ioskeyboard rm files/background.jpg"
prefs ''

# 2.1: объёмный дизайн на простых стилях и нажатая клавиша
prefs '<int name="style" value="3" />'
adb exec-out screencap -p > shots/i-amoled.png
hold 233 130; sleep 0.2
adb exec-out screencap -p > shots/j-press.png
adb shell input motionevent UP $HX $HY; sleep 1
prefs '<int name="style" value="1" />'
adb exec-out screencap -p > shots/k-light.png
prefs ''
adb exec-out screencap -p > shots/l-dark.png
hold 99 74; sleep 0.1
adb exec-out screencap -p > shots/m-dark-press.png
adb shell input motionevent UP $HX $HY; sleep 1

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

# 2.3: стеклянные переключатели в настройках, покой, под пальцем и запись движения
adb shell am force-stop com.rockomnadzor.ioskeyboard
adb shell ime set $IME
adb shell am start -W -n com.rockomnadzor.ioskeyboard/.SetupActivity; sleep 4
find_switch() {
  for i in $(seq 25); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null
    if read QX QY < <(NAME="$1" python3 -c "
import re,os,sys
m=re.search('content-desc=\"'+os.environ['NAME']+'\"[^>]*bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]\"',open('/tmp/ui.xml').read())
if not m: sys.exit()
a,b,c,d=map(int,m.groups())
if b>400 and d<1900: print((a+c)//2,(b+d)//2)") && [ -n "$QX" ]; then return 0; fi
    adb shell input swipe 540 1700 540 1100 500; sleep 1
  done
  return 1
}
find_switch "Анимации"
adb exec-out screencap -p > shots/s-rest.png
adb shell screenrecord --time-limit 9 /sdcard/switch.mp4 &
sleep 1.5
# тап, потом медленно тянем туда и обратно
adb shell input tap $QX $QY; sleep 1.2
adb shell input tap $QX $QY; sleep 1.2
adb shell input swipe $((QX + 40)) $QY $((QX - 90)) $QY 1500; sleep 1
adb shell input swipe $((QX - 40)) $QY $((QX + 90)) $QY 1500; sleep 1
wait
adb pull /sdcard/switch.mp4 shots/switch.mp4 || true
adb shell input motionevent DOWN $((QX + 30)) $QY; sleep 0.7
adb exec-out screencap -p > shots/s-press-on.png
adb shell input motionevent MOVE $((QX - 10)) $QY; sleep 0.5
adb exec-out screencap -p > shots/s-press-mid.png
adb shell input motionevent UP $((QX - 90)) $QY; sleep 1
adb exec-out screencap -p > shots/s-off.png
adb logcat -d | grep -A30 "FATAL EXCEPTION" | head -50 || true
