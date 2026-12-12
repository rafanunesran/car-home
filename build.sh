#!/bin/bash
# Gera o APK do Car Home com as ferramentas Android do Ubuntu (aapt, dx, apksigner).
set -euo pipefail
cd "$(dirname "$0")"
SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
JAVA_SDK=${JAVA_SDK:-/tmp/claude-0/aa/android-all.jar}
KS=${KEYSTORE:-carhome.keystore}
# Senha da chave de assinatura: defina CARHOME_KS_PASS antes de rodar (nao fica no repositorio).
PASS=${CARHOME_KS_PASS:?Defina CARHOME_KS_PASS com a senha do keystore}
rm -rf build && mkdir -p build/gen build/classes build/dex
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$JAVA_SDK" -F build/res.apk
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$JAVA_SDK" -classpath "$SDK:$(ls libs/*.jar | tr '\n' ':')" \
  -d build/classes $(find src build/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=build/dex/classes.dex build/classes libs/*.jar
cp build/res.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
zipalign -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias carhome -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$PASS" -keypass "$PASS" -dname "CN=Car Home" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass env:CARHOME_KS_PASS --key-pass env:CARHOME_KS_PASS --ks-key-alias carhome \
  --out build/CarHome.apk build/aligned.apk
apksigner verify build/CarHome.apk && echo "APK: build/CarHome.apk"
