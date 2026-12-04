#!/usr/bin/env bash
# Comprueba firma, applicationId y versionCode antes de publicar un APK.
set -uo pipefail

apk=$1 app_id=$2 code_esperado=$3 permitir_debug=${4:-}
falla() { echo "::error::$*"; exit 1; }

[ -f "$apk" ] || falla "No existe $apk"
bt=""
for d in $(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -rV); do
  if [ -x "$d/apksigner" ] && [ -x "$d/aapt2" ]; then bt=$d; break; fi
done
[ -n "$bt" ] || falla "No encontré apksigner y aapt2 en $ANDROID_HOME/build-tools"
echo "build-tools: $bt"

firma=$("$bt/apksigner" verify --print-certs "$apk" 2>&1) || { echo "$firma"; falla "apksigner: la firma no es válida"; }
echo "--- apksigner"
echo "$firma"
if [ "$permitir_debug" != "--permitir-debug" ] && echo "$firma" | grep -qi "CN=Android Debug"; then
  falla "El APK quedó firmado con la llave de depuración"
fi

badging=$("$bt/aapt2" dump badging "$apk" 2>&1) || { echo "$badging"; falla "aapt2 no pudo leer el APK"; }
echo "--- aapt2"
echo "$badging" | grep -E "^(package|minSdkVersion|sdkVersion|targetSdkVersion):" || true
paquete=$(echo "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -1)
code=$(echo "$badging" | sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p" | head -1)
vname=$(echo "$badging" | sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p" | head -1)
minsdk=$(echo "$badging" | sed -n "s/^\(minSdkVersion\|sdkVersion\):'\([0-9]*\)'.*/\2/p" | head -1)
echo "--- leído: paquete=$paquete versionCode=$code versionName=$vname minSdk=$minsdk"

[ "$paquete" = "$app_id" ] || falla "Paquete '$paquete' ≠ '$app_id'"
[ "$code" = "$code_esperado" ] || falla "versionCode '$code' ≠ '$code_esperado'"
[ -n "$vname" ] || falla "No pude leer versionName"
[[ "$minsdk" =~ ^[0-9]+$ ]] || falla "No pude leer minSdk"

sha=$(sha256sum "$apk" | cut -d' ' -f1)
echo "sha256=$sha"
if [ -n "${GITHUB_OUTPUT:-}" ]; then
  { echo "sha256=$sha"; echo "code=$code"; echo "name=$vname"; echo "minsdk=$minsdk"; } >> "$GITHUB_OUTPUT"
fi
echo "APK verificado."
