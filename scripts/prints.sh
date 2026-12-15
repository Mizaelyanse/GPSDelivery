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
  n=$((n + 1))
  adb exec-out screencap -p > "$OUT/$(printf %02d $n)_$1.png"
}

dump() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml > /dev/null 2>&1
}

tap() {
  dump
  local xy
  xy=$(python3 "$DIR/ui.py" /tmp/ui.xml "$1") || { echo "nao achei: $1"; return 1; }
  adb shell input tap $xy
  echo "$xy"
}

gps() {
  # Posição falsa do emulador, perto de Ribeirão Preto
  adb emu geo fix -47.2906 -21.7183 > /dev/null 2>&1
}

adb install -r "$APK"
adb shell cmd location set-location-enabled true 2>/dev/null
gps

adb shell am start -n $PKG/.MainActivity
sleep 0.6
print abertura
sleep 3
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
sleep 3
print tela_desligada

BTN=$(tap "texto=ON")
sleep 1.5
print escolha_app_trabalho
tap "item=0"
sleep 1.5
print escolha_app_navegacao
tap "item=1"
sleep 1
print pronto_para_ligar

# Liga (o botão não muda de lugar; a tela ligada anima e não dá para ler)
for i in $(seq 1 40); do gps; sleep 0.5; done &
adb shell input tap $BTN
sleep 8
print ligado
adb shell cmd statusbar expand-notifications
sleep 2
print notificacoes
adb shell cmd statusbar collapse
sleep 1

# Vai para outro app e volta: a lista não pode ter buraco
adb shell input keyevent KEYCODE_HOME
sleep 6
adb shell am start -n $PKG/.MainActivity
sleep 1
print volta_do_segundo_plano

adb shell input tap $BTN
sleep 1.5
print desligado
wait
ls -l "$OUT"
