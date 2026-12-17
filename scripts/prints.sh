#!/usr/bin/env bash
# Instala o app no emulador, passa pelas telas principais e salva prints.
# Uso: bash scripts/prints.sh caminho/app-debug.apk pasta_dos_prints
APK="$1"
OUT="$2"
PKG=com.gpsdelivery.app
DIR="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"
n=0

print() {
  [ "$2" = "anima" ] || fecha_avisos
  n=$((n + 1))
  adb exec-out screencap -p > "$OUT/$(printf %02d $n)_$1.png"
}

# Fecha avisos do próprio Android ("não está respondendo") do emulador lento
fecha_avisos() {
  for k in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml /tmp/ui.xml > /dev/null 2>&1
    xy=$(python3 "$DIR/ui.py" /tmp/ui.xml "texto=Wait") || return 0
    adb shell input tap $xy
    sleep 1
  done
}

dump() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml > /dev/null 2>&1
}

tap() {
  local xy=""
  for k in 1 2 3 4; do
    fecha_avisos
    dump
    xy=$(python3 "$DIR/ui.py" /tmp/ui.xml "$1") && break
    sleep 2
  done
  [ -n "$xy" ] || { echo "nao achei: $1" >&2; return 1; }
  adb shell input tap $xy
  echo "$xy"
}

gps() {
  # Posição falsa do emulador, perto de Ribeirão Preto
  adb emu geo fix -47.2906 -21.7183 550 12 > /dev/null 2>&1
}

# Espera o emulador acalmar e esconde avisos de erro do sistema
adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
adb shell input keyevent KEYCODE_HOME
sleep 20
fecha_avisos

adb install -r "$APK"
# Libera a bateria do app (como o motoboy faria pelo aviso do app)
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null
adb shell cmd location set-location-enabled true 2>/dev/null
gps

adb shell am start -n $PKG/.MainActivity
# Espera a abertura da Blvck Bloc aparecer (o emulador é lento)
for k in $(seq 1 10); do
  dump
  python3 "$DIR/ui.py" /tmp/ui.xml "desc=Blvck Bloc" > /dev/null && break
  sleep 0.5
done
print abertura_blvck_bloc anima
sleep 3
print abertura_laranja anima
sleep 4
print termos
tap "texto=ACEITAR"
sleep 1
print aviso_permissao

# Simula o motoboy permitindo a localização precisa e as notificações
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION
adb shell pm grant $PKG android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity
sleep 8
print tela_desligada
# Posição do mapa dos satélites (abre a legenda)
dump
MAPA=$(python3 "$DIR/ui.py" /tmp/ui.xml "desc=legenda")
tap "desc=Menu" > /dev/null
sleep 1
print menu
tap "texto=Dicas para melhorar o GPS" > /dev/null
sleep 1
print dicas
adb shell input keyevent KEYCODE_BACK
sleep 1

# Liga com um toque (o botão não muda de lugar)
for i in $(seq 1 160); do gps; sleep 0.5; done &
BTN=$(tap "texto=ON")
sleep 8
print ligado anima
adb shell input tap $MAPA
sleep 2
print legenda_do_mapa anima
adb shell input keyevent KEYCODE_BACK
sleep 1
# Simula o celular esquentando (bateria a 45 °C) para mostrar o termômetro e o aviso
adb shell dumpsys battery set temp 450
sleep 7
print celular_quente anima
adb shell cmd statusbar expand-notifications
sleep 2
print notificacoes anima
adb shell cmd statusbar collapse
sleep 1

# Vai para outro app e volta
adb shell input keyevent KEYCODE_HOME
sleep 6
adb shell am start -n $PKG/.MainActivity
sleep 1
print volta_do_segundo_plano anima

# Espera completar mais de 1 minuto ligado para aparecer o resumo do turno
sleep 50
adb shell input tap $BTN
sleep 2
print resumo_do_turno
adb shell input keyevent KEYCODE_BACK
sleep 1
print desligado
adb shell dumpsys battery reset
# Erros do app (travamentos), para conferir
adb logcat -d -b crash > "$OUT/erros.txt" 2>/dev/null
adb logcat -d AndroidRuntime:E '*:S' >> "$OUT/erros.txt" 2>/dev/null
wait
ls -l "$OUT"
