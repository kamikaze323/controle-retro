#!/usr/bin/env bash
# Compila o APK sem Gradle: aapt2 + javac + d8 + zipalign + apksigner.
# Uso (Git Bash):  bash build.sh
set -euo pipefail
export MSYS_NO_PATHCONV=1

AQUI=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
SDK=$(cygpath -m "$SDK" 2>/dev/null || echo "$SDK")
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
OUT="$AQUI/build"
CHAVE="$AQUI/assinatura/controle-retro.jks"

rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"

echo "== recursos"
"$BT/aapt2.exe" compile --dir "$AQUI/res" -o "$OUT/res.zip"
"$BT/aapt2.exe" link -I "$JAR" --manifest "$AQUI/AndroidManifest.xml" \
  --min-sdk-version 28 --target-sdk-version 34 \
  --java "$OUT/gen" -o "$OUT/base.apk" "$OUT/res.zip"

echo "== java"
find "$AQUI/src" "$OUT/gen" -name '*.java' | sed 's/.*/"&"/' > "$OUT/fontes.txt"
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$JAR" \
  -d "$OUT/classes" @"$OUT/fontes.txt"

echo "== dex"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
"$BT/d8.bat" --release --min-api 28 --lib "$JAR" --output "$OUT/dex" "$OUT/classes.jar"

echo "== apk"
python -I - "$OUT/base.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "a") as z:
    z.write(sys.argv[2], "classes.dex")
PY
"$BT/zipalign.exe" -f -p 4 "$OUT/base.apk" "$OUT/alinhado.apk"

if [ ! -f "$CHAVE" ]; then
  echo "== criando chave de assinatura (guarde a pasta assinatura/)"
  mkdir -p "$(dirname "$CHAVE")"
  keytool -genkeypair -keystore "$CHAVE" -alias controle -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass controleretro -keypass controleretro \
    -dname "CN=Controle Retro" >/dev/null
fi
"$BT/apksigner.bat" sign --ks "$CHAVE" --ks-pass pass:controleretro \
  --out "$OUT/ControleRetro.apk" "$OUT/alinhado.apk"
"$BT/apksigner.bat" verify "$OUT/ControleRetro.apk"
echo "== pronto: $OUT/ControleRetro.apk"
