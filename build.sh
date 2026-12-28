#!/bin/bash
# Ubuntu: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-17-jdk-headless
set -e; cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
JAVAC=${JAVAC:-/usr/lib/jvm/java-17-openjdk-amd64/bin/javac}
rm -rf out; mkdir -p out/gen out/cls
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -A assets -I "$JAR" -F out/a.apk
$JAVAC -nowarn -g:source,lines -source 8 -target 8 -encoding UTF-8 -bootclasspath "$JAR" -d out/cls $(find src out/gen -name '*.java')
dalvik-exchange --dex --output=out/classes.dex out/cls
(cd out && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 out/a.apk out/b.apk
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass tvbekci -keypass tvbekci -alias a -keyalg RSA -keysize 2048 -validity 10000 -dname CN=TvBekci
apksigner sign --ks key.jks --ks-pass pass:tvbekci --min-sdk-version 21 --out TvBekci.apk out/b.apk
rm -f TvBekci.apk.idsig; apksigner verify --min-sdk-version 21 TvBekci.apk; ls -l TvBekci.apk
