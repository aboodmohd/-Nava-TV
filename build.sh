#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
java_bin=("$sdk"/jdk-*/bin)
platform=("$sdk"/android-*/android.jar)
build_tools=("$sdk"/android-*/aapt2)
jdk="${java_bin[0]}"
export PATH="$jdk:$PATH"
android_jar="${platform[0]}"
tools="$(dirname "${build_tools[0]}")"
rm -rf build/classes build/dex
mkdir -p build/classes build/dex
"$jdk/javac" --release 8 -classpath "$android_jar" -d build/classes src/tv/nava/home/MainActivity.java
"$jdk/jar" cf build/classes.jar -C build/classes .
"$jdk/java" -cp "$sdk/r8.jar" com.android.tools.r8.D8 --lib "$android_jar" --min-api 26 --output build/dex build/classes.jar
"$tools/aapt2" link -o build/unsigned.apk --manifest AndroidManifest.xml -A assets -I "$android_jar"
"$jdk/jar" uf build/unsigned.apk -C build/dex classes.dex
"$tools/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f build/nava.keystore ]; then
  "$jdk/keytool" -genkeypair -keystore build/nava.keystore -storepass android -keypass android -alias nava -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Nava TV'
fi
JAVA_HOME="$(dirname "$jdk")" "$tools/apksigner" sign --ks build/nava.keystore --ks-pass pass:android --out build/nava-tv.apk build/aligned.apk
