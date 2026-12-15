#!/bin/bash
# Mini Browser (Android) build script. No Gradle needed.
# Needs (Debian/Ubuntu): sudo apt-get install -y default-jdk-headless aapt apksigner zipalign libandroid-23-java dalvik-exchange
set -e
cd "$(dirname "$0")"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
DX=$(ls /usr/share/java/com.android.dx*.jar | head -1)
OUT=build
KEY=${KEYSTORE:-keys/minibrowser.jks}
PASS=${KEYPASS:-minibrowser}
rm -rf $OUT && mkdir -p $OUT/classes $OUT/gen
aapt package -f -m -J $OUT/gen -M AndroidManifest.xml -S res -I $JAR
javac --release 8 -nowarn -encoding UTF-8 -cp $JAR -d $OUT/classes $(find src $OUT/gen -name '*.java') 2>&1 | grep -v -E '^(Note:|warning: \[options\])' || true
[ -f $OUT/classes/kr/archikhc/minibrowser/MainActivity.class ] || { echo "COMPILE FAILED"; exit 1; }
java -cp $DX com.android.dx.command.Main --dex --output=$OUT/classes.dex $OUT/classes
aapt package -f -M AndroidManifest.xml -S res -I $JAR -F $OUT/unsigned.apk
(cd $OUT && aapt add -f unsigned.apk classes.dex >/dev/null)
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
if [ ! -f "$KEY" ]; then
  mkdir -p "$(dirname "$KEY")"
  keytool -genkeypair -keystore "$KEY" -storepass "$PASS" -keypass "$PASS" -alias minibrowser \
    -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=Kim Hyun Chul, O=ArchiKHC, C=KR" >/dev/null 2>&1
fi
apksigner sign --ks "$KEY" --ks-pass pass:"$PASS" --key-pass pass:"$PASS" --out $OUT/MiniBrowser.apk $OUT/aligned.apk
apksigner verify $OUT/MiniBrowser.apk && echo "OK: $OUT/MiniBrowser.apk ($(stat -c%s $OUT/MiniBrowser.apk) bytes)"
