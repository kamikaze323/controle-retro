#!/usr/bin/env bash
# Compila os APKs sem Gradle: aapt2 + javac + d8 + zipalign + apksigner.
# Uso (Git Bash):  bash build.sh          -> os dois
#                  bash build.sh celular  -> build/ControleRetro.apk     (controle, para o celular)
#                  bash build.sh box      -> build/ControleRetroBox.apk  (mini janela e atalhos, para a TV box)
set -euo pipefail
export MSYS_NO_PATHCONV=1

AQUI=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))
SDK="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"
SDK=$(cygpath -m "$SDK" 2>/dev/null || echo "$SDK")
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
CHAVE="$AQUI/assinatura/controle-retro.jks"
SRC="$AQUI/src/com/controleretro/gamepad"

compilar() {
  local alvo=$1 manifesto nome fontes
  local extras=()
  if [ "$alvo" = celular ]; then
    manifesto="$AQUI/AndroidManifest.xml"; nome=ControleRetro
    fontes="MainActivity PadView RemotoView"
  else
    manifesto="$AQUI/box/AndroidManifest.xml"; nome=ControleRetroBox
    fontes="Visivel Esquecer MenuJogo TeclaMenu Retro ServidorNavegador AdbLocal MdnsNome Qr QrNavegador"
    extras=(-A "$AQUI/box/assets")
  fi
  local OUT="$AQUI/build/$alvo"
  rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"

  echo "== [$alvo] recursos"
  "$BT/aapt2.exe" compile --dir "$AQUI/res" -o "$OUT/res.zip"
  "$BT/aapt2.exe" link -I "$JAR" --manifest "$manifesto" \
    --min-sdk-version 28 --target-sdk-version 34 \
    --java "$OUT/gen" "${extras[@]}" -o "$OUT/base.apk" "$OUT/res.zip"

  echo "== [$alvo] java"
  : > "$OUT/fontes.txt"
  for f in $fontes; do echo "\"$SRC/$f.java\"" >> "$OUT/fontes.txt"; done
  find "$OUT/gen" -name '*.java' | sed 's/.*/"&"/' >> "$OUT/fontes.txt"
  javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$JAR" \
    -d "$OUT/classes" @"$OUT/fontes.txt"

  echo "== [$alvo] dex"
  jar cf "$OUT/classes.jar" -C "$OUT/classes" .
  "$BT/d8.bat" --release --min-api 28 --lib "$JAR" --output "$OUT/dex" "$OUT/classes.jar"

  echo "== [$alvo] apk"
  python -I - "$OUT/base.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "a") as z:
    z.write(sys.argv[2], "classes.dex")
PY
  "$BT/zipalign.exe" -f -p 4 "$OUT/base.apk" "$OUT/alinhado.apk"
  "$BT/apksigner.bat" sign --ks "$CHAVE" --ks-pass pass:controleretro \
    --out "$AQUI/build/$nome.apk" "$OUT/alinhado.apk"
  "$BT/apksigner.bat" verify "$AQUI/build/$nome.apk"
  echo "== pronto: $AQUI/build/$nome.apk"
}

if [ ! -f "$CHAVE" ]; then
  echo "== criando chave de assinatura (guarde a pasta assinatura/)"
  mkdir -p "$(dirname "$CHAVE")"
  keytool -genkeypair -keystore "$CHAVE" -alias controle -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass controleretro -keypass controleretro \
    -dname "CN=Controle Retro" >/dev/null
fi

mkdir -p "$AQUI/build"
case "${1:-todos}" in
  celular) compilar celular ;;
  box) compilar box ;;
  *) compilar celular; compilar box ;;
esac
