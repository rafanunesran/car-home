#!/bin/bash
# Gera o APK do app do celular (Car Home Celular) e copia para web/celular/CarHomeCelular.apk.
# Usa o mesmo keystore do Car Home. Uso: CARHOME_KS_PASS=... KEYSTORE=/caminho/carhome.keystore ./celular-app/build.sh
set -euo pipefail
cd "$(dirname "$0")"
SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
JAVA_SDK=${JAVA_SDK:-/tmp/claude-0/aa/android-all.jar}
KS=${KEYSTORE:-../carhome.keystore}
: "${CARHOME_KS_PASS:?Defina CARHOME_KS_PASS com a senha do keystore}"
rm -rf build && mkdir -p build/gen build/classes build/dex
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$JAVA_SDK" -F build/res.apk
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$JAVA_SDK" -classpath "$SDK" \
  -d build/classes $(find src build/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=24 --output=build/dex/classes.dex build/classes
cp build/res.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
zipalign -f 4 build/unsigned.apk build/aligned.apk
apksigner sign --ks "$KS" --ks-pass env:CARHOME_KS_PASS --key-pass env:CARHOME_KS_PASS --ks-key-alias carhome \
  --out build/CarHomeCelular.apk build/aligned.apk
apksigner verify build/CarHomeCelular.apk
cp build/CarHomeCelular.apk ../web/celular/CarHomeCelular.apk
# o app instalado le este arquivo e se atualiza sozinho
CODE=$(sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' AndroidManifest.xml)
NAME=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
printf '{\n  "versionCode": %s,\n  "versionName": "%s",\n  "apk": "CarHomeCelular.apk"\n}\n' "$CODE" "$NAME" > ../web/celular/version.json
echo "APK: web/celular/CarHomeCelular.apk (faca commit e push para publicar)"
