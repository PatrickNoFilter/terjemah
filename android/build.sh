#!/bin/bash
# Terjemah Android APK: no bundled languages — packs download on first use.
# Rust tinytranslate (vendored) staticlib + JNI shim + manual aapt2 pipeline.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/jdk/jdk-17.0.20.1+1}"
export PATH="$JAVA_HOME/bin:$HOME/.cargo/bin:$PATH"
SDK="${ANDROID_SDK:-$HOME/workspace/android-sdk}"
BT34="$SDK/build-tools/34.0.0"
BT36="$SDK/build-tools/36.1.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
NDK="${ANDROID_NDK:-$HOME/workspace/ndk/android-ndk-r27c}/toolchains/llvm/prebuilt/linux-x86_64/bin"
CLANG="$NDK/aarch64-linux-android26-clang"
VERSION_NAME=$(grep -o 'android:versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
APK="dist/Terjemah-v${VERSION_NAME}.apk"
TT_SRC="$(cd ../vendor/tinytranslate && pwd)"

echo "== cargo tinytranslate aarch64 =="
(cd "$TT_SRC" && CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CLANG" CARGO_BUILD_JOBS=2 \
  cargo build --release --features c-api --target aarch64-linux-android 2>&1 | tail -2)
STATICLIB="$TT_SRC/target/aarch64-linux-android/release/libtinytranslate.a"
ASR_SRC="$(cd ../vendor/tinyasr && pwd)"
echo "== cargo tinyasr aarch64 =="
(cd "$ASR_SRC" && CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CLANG" CARGO_BUILD_JOBS=2 \
  cargo build --release --features c-api --target aarch64-linux-android 2>&1 | tail -2)
ASR_LIB="$ASR_SRC/target/aarch64-linux-android/release/libtinyasr.a"
ls -la "$STATICLIB" "$ASR_LIB"

rm -rf build
mkdir -p build/compiled build/classes build/dex build/lib/arm64-v8a dist

echo "== JNI libterjemah.so =="
"$CLANG" -O2 -fPIC -shared -Wl,-z,max-page-size=16384 \
  -I "$TT_SRC/include" \
  -o build/lib/arm64-v8a/libterjemah.so jni/terjemah_jni.c "$STATICLIB" -lm -ldl
"$CLANG" -O2 -fPIC -shared -Wl,-z,max-page-size=16384 \
  -I "$ASR_SRC/include" \
  -o build/lib/arm64-v8a/libasr.so jni/asr_jni.c "$ASR_LIB" -lm -ldl
"$NDK/llvm-strip" build/lib/arm64-v8a/libterjemah.so build/lib/arm64-v8a/libasr.so
ls -la build/lib/arm64-v8a/

echo "== aapt2 compile/link (no assets — no bundled languages) =="
"$BT34/aapt2" compile --dir res -o build/compiled/res.zip
"$BT34/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml build/compiled/res.zip

echo "== javac/d8 =="
find src -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" \
  -d build/classes @build/sources.txt
"$BT36/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')

cp build/unsigned.apk build/with-dex.apk
(cd build/dex && zip -q ../with-dex.apk classes.dex)
(cd build && zip -q -0 with-dex.apk lib/arm64-v8a/libterjemah.so lib/arm64-v8a/libasr.so)
"$BT34/zipalign" -f -p 4 build/with-dex.apk build/aligned.apk

if [ ! -f keystore.jks ]; then
  keytool -genkeypair -keystore keystore.jks -alias terjemah \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=Terjemah, O=PatrickNoFilter, C=ID" >/dev/null 2>&1
fi
"$BT34/apksigner" sign --ks keystore.jks --ks-pass pass:android \
  --key-pass pass:android --out "$APK" build/aligned.apk
"$BT34/apksigner" verify --verbose "$APK" | sed -n "1,5p"
"$BT34/aapt2" dump badging "$APK" | sed -n "1,6p"
"$BT34/aapt2" dump permissions "$APK"
ls -lh "$APK"; md5sum "$APK"
echo "BUILD OK: $APK"
