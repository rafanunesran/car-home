#!/bin/bash
# Publica uma versao nova: compila, copia o APK para web/ e atualiza web/version.json e a pagina.
# Uso: CARHOME_KS_PASS=... ./release.sh "Notas da versao"
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
CODE=$(sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' AndroidManifest.xml)
NAME=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
NOTES=${1:-""}
cp build/CarHome.apk web/CarHome.apk
python3 - "$CODE" "$NAME" "$NOTES" <<'PY'
import json, sys, re, hashlib, os
code, name, notes = int(sys.argv[1]), sys.argv[2], sys.argv[3]
apk = open('web/CarHome.apk', 'rb').read()
json.dump({"versionCode": code, "versionName": name, "apk": "CarHome.apk", "notes": notes,
           "sha256": hashlib.sha256(apk).hexdigest()}, open('web/version.json', 'w'), ensure_ascii=False, indent=2)
html = open('web/index.html').read()
html = re.sub(r'Vers&atilde;o [0-9.]+', 'Vers&atilde;o ' + name, html)
html = re.sub(r'<small>\d+ KB</small>', '<small>%d KB</small>' % (len(apk) // 1024 + 1), html)
html = re.sub(r'(SHA-256 \(in&iacute;cio\): <code>)[0-9a-f]+', r'\g<1>' + hashlib.sha256(apk).hexdigest()[:16], html)
open('web/index.html', 'w').write(html)
PY
echo "Versao $NAME ($CODE) pronta em web/. Faca commit e push para publicar."
