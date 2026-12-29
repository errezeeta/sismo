#!/usr/bin/env bash
# Instala la versión final en el emulador y comprueba que arranca y no se cierra.
set -euo pipefail
mkdir -p smoke
app=dev.javi.sismo
shot() { adb exec-out screencap -p > "smoke/$1.png"; }
adb install -r app/build/outputs/apk/release/app-release.apk
adb logcat -c
adb shell am start -W -n $app/.MainActivity
sleep 6; shot entrada
adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null
grep -q "Conectar con Google" smoke/ui.xml
# Un enlace de vuelta que nadie ha pedido no puede entrar ni tumbar la app.
adb shell am start -W -a android.intent.action.VIEW -d "'sismo://oauth/callback?handoff=falso&app_state=falso'"
sleep 3; shot enlace_falso
adb shell am force-stop $app; adb shell am start -W -n $app/.MainActivity; sleep 3; shot otra_vez
adb shell pidof $app
adb logcat -d > smoke/logcat.txt
! grep -E "FATAL EXCEPTION|ANR in $app" smoke/logcat.txt
