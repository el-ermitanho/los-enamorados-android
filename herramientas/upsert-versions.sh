#!/usr/bin/env bash
# Agrega o reemplaza la entrada de una app en el manifiesto público de actualizaciones.
set -euo pipefail

if [ "$#" -lt 9 ]; then
  echo "Uso: $0 <versions.json> <appId> <nombre> <versionCode> <versionName> <apkUrl> <sha256> <minSdk> <commitDate> [notas]" >&2
  exit 2
fi
archivo=$1 app_id=$2 nombre=$3 code=$4 vname=$5 url=$6 sha=$7 min_sdk=$8 fecha=$9 notas=${10:-}

[[ "$code" =~ ^[1-9][0-9]*$ ]] || { echo "versionCode inválido: $code" >&2; exit 2; }
[[ "$min_sdk" =~ ^[1-9][0-9]*$ ]] || { echo "minSdk inválido: $min_sdk" >&2; exit 2; }
sha=$(printf '%s' "$sha" | tr 'A-F' 'a-f')
[[ "$sha" =~ ^[0-9a-f]{64}$ ]] || { echo "sha256 inválido" >&2; exit 2; }
[[ "$url" == https://github.com/el-ermitanho/* || "$url" == https://el-ermitanho.github.io/* ]] \
  || { echo "apkUrl fuera de el-ermitanho: $url" >&2; exit 2; }

if [ -s "$archivo" ]; then
  base=$(cat "$archivo")
else
  base='{"schemaVersion":1,"apps":{}}'
fi

ahora=$(date -u +%Y-%m-%dT%H:%M:%SZ)
tmp=$(mktemp)
printf '%s' "$base" | jq --sort-keys \
  --arg id "$app_id" --arg nombre "$nombre" --argjson code "$code" --arg vname "$vname" \
  --arg url "$url" --arg sha "$sha" --argjson minsdk "$min_sdk" --arg fecha "$fecha" \
  --arg notas "$notas" --arg ahora "$ahora" '
  .schemaVersion = 1
  | .generatedAt = $ahora
  | .apps = ((.apps // {}) + {($id): ({
      appId: $id, nombre: $nombre, versionCode: $code, versionName: $vname,
      apkUrl: $url, sha256: $sha, minSdk: $minsdk, commitDate: $fecha
    } + (if $notas == "" then {} else {notas: $notas} end))})
' > "$tmp"
mv "$tmp" "$archivo"
echo "versions.json: $app_id → $vname ($code)"
