#!/bin/bash
# 새 버전 배포: ./release.sh 2 1.0.1   (versionCode versionName)
set -e
cd "$(dirname "$0")"
[ $# -eq 2 ] || { echo "사용법: ./release.sh <versionCode> <versionName>   예) ./release.sh 2 1.0.1"; exit 1; }
sed -i "s/android:versionCode=\"[0-9]*\" android:versionName=\"[^\"]*\"/android:versionCode=\"$1\" android:versionName=\"$2\"/" AndroidManifest.xml
./build.sh
cp build/MiniBrowser.apk MiniBrowser.apk
REPO=$(grep -o 'iagapeu/[A-Za-z0-9_.-]*' src/kr/archikhc/minibrowser/Config.java | head -1)
cat > version.json <<EOF
{"versionCode": $1, "versionName": "$2", "apk": "https://raw.githubusercontent.com/$REPO/main/MiniBrowser.apk"}
EOF
echo "완료. 이제 git add -A && git commit -m \"v$2\" && git push"
