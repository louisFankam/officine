#!/usr/bin/env bash
# Publie une mise à jour que l'app proposera dans Paramètres.
# Avant : augmenter versionCode et versionName dans app/build.gradle.kts
# Usage : ./publier.sh "Ce qui change dans cette version"
set -euo pipefail
cd "$(dirname "$0")"
notes="${1:?Écrire ce qui change, entre guillemets}"
depot="$(sed -n 's/^updateRepo=//p' gradle.properties)"
[ -n "$depot" ] || { echo "Régler updateRepo dans gradle.properties"; exit 1; }
export JAVA_HOME="${JAVA_HOME:-/snap/android-studio/current/jbr}"

code="$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)"
nom="$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)"
./gradlew -q assembleRelease
rm -rf dist && mkdir dist
cp app/build/outputs/apk/release/app-release.apk dist/Ludi.apk
cp dist/Ludi.apk Ludi.apk
python3 - "$code" "$nom" "$notes" <<'PY'
import hashlib, json, os, sys
apk = open("dist/Ludi.apk", "rb").read()
json.dump({"versionCode": int(sys.argv[1]), "versionName": sys.argv[2], "notes": sys.argv[3],
           "apk": "Ludi.apk", "sha256": hashlib.sha256(apk).hexdigest(), "size": len(apk)},
          open("dist/version.json", "w"), ensure_ascii=False, indent=2)
PY
gh release create "v$nom" dist/Ludi.apk dist/version.json --repo "$depot" --title "Ludi $nom" --notes "$notes" --latest
echo "Version $nom publiée. Elle est proposée dans Paramètres, Rechercher une mise à jour."
