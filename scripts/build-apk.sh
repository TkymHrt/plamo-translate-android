#!/usr/bin/env bash
# Windows Git Bash. Build and sign the CPU app and (debug builds only) its test APK.
set -euo pipefail
cd "$(dirname "$0")/.."
root=$(pwd -W)
cache=$(cygpath -am "${RODIN_CACHE_DIR:-.cache}")
sdk=$(cygpath -am "${ANDROID_SDK_ROOT:-$cache/sdk}")
platform=${ANDROID_JAR:-$sdk/android-36/android.jar}
tools=${ANDROID_BUILD_TOOLS:-$sdk/android-16}
build=$(cygpath -am "${RODIN_NATIVE_BUILD_DIR:-build/native}")
llama=$(cygpath -am "${LLAMA_SOURCE:-$cache/llama.cpp-b13171}")
kleidiai=$(cygpath -am "${KLEIDIAI_SOURCE:-$build/_deps/kleidiai-src}")
out="$root/build/apk"
key=$(cygpath -am "${APK_KEYSTORE:-.cache/debug.keystore}")
native="$build/librodinmt-stripped.so"
[[ -f "$platform" && -f "$tools/aapt2.exe" && -f "$native" && -f "$llama/LICENSE" ]]
mkdir -p "$out" "$(dirname "$key")"
app_mode=(--debug-mode)
if [[ ${RELEASE:-0} == 1 ]]; then
  : "${APK_KEYSTORE:?set APK_KEYSTORE for release}" "${APK_KEY_ALIAS:?set APK_KEY_ALIAS for release}" \
    "${RODIN_APK_STORE_PASS:?set RODIN_APK_STORE_PASS for release}"
  [[ -f "$key" ]]
  app_mode=()
elif [[ ! -f "$key" ]]; then
  keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias androiddebugkey -storepass android \
    -keypass android -dname 'CN=Android Debug,O=Android,C=US' -keyalg RSA -keysize 2048 -validity 10000
fi
export MSYS2_ARG_CONV_EXCL='*'
export RODIN_APK_STORE_PASS=${RODIN_APK_STORE_PASS:-android}
sign() {
  local file=$1
  "$tools/zipalign.exe" -f -P 16 4 "$out/$file-raw.apk" "$out/$file-aligned.apk"
  java --enable-native-access=ALL-UNNAMED -jar "$tools/lib/apksigner.jar" sign --ks "$key" \
    --ks-key-alias "${APK_KEY_ALIAS:-androiddebugkey}" --ks-pass env:RODIN_APK_STORE_PASS \
    --out "$out/$file.apk" "$out/$file-aligned.apk"
  java --enable-native-access=ALL-UNNAMED -jar "$tools/lib/apksigner.jar" verify "$out/$file.apk"
  "$tools/zipalign.exe" -c -P 16 4 "$out/$file.apk"
}

rm -rf "$out/app-classes" "$out/test-classes" "$out/payload" "$out/test-payload" "$out/licenses"
mkdir -p "$out"/{app-classes,test-classes,payload/lib/arm64-v8a,test-payload,licenses}
cp "$native" "$out/payload/lib/arm64-v8a/librodinmt.so"
cp "$llama/LICENSE" "$out/licenses/llama.cpp-LICENSE.txt"
licenses=("$kleidiai/LICENSES/"*.txt)
[[ -f "${licenses[0]}" ]]
for license in "${licenses[@]}"; do cp "$license" "$out/licenses/KleidiAI-$(basename "$license")"; done
"$tools/aapt2.exe" compile --dir app/res -o "$out/app-res.zip"
"$tools/aapt2.exe" link "${app_mode[@]}" -I "$platform" --manifest app/AndroidManifest.xml \
  --java "$out/generated" -A "$out/licenses" -o "$out/rodin-mt-raw.apk" "$out/app-res.zip"
find app/src "$out/generated" -name '*.java' -print0 | xargs -0 javac --release 11 -encoding UTF-8 -classpath "$platform" -d "$out/app-classes"
jar --create --file "$out/app-classes.jar" -C "$out/app-classes" .
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 31 --lib "$platform" \
  --output "$out/payload" "$out/app-classes.jar"
jar --update --no-manifest --no-compress --file "$out/rodin-mt-raw.apk" -C "$out/payload" .
sign rodin-mt

if [[ ${RELEASE:-0} != 1 ]]; then
  find tests/android/src -name '*.java' -print0 | xargs -0 javac --release 11 -encoding UTF-8 \
    -classpath "$platform;$out/app-classes.jar" -d "$out/test-classes"
  jar --create --file "$out/test-classes.jar" -C "$out/test-classes" .
  java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 31 --lib "$platform" \
    --classpath "$out/app-classes.jar" --output "$out/test-payload" "$out/test-classes.jar"
  "$tools/aapt2.exe" link --debug-mode -I "$platform" --manifest tests/android/AndroidManifest.xml -o "$out/rodin-mt-test-raw.apk"
  jar --update --no-manifest --no-compress --file "$out/rodin-mt-test-raw.apk" -C "$out/test-payload" .
  sign rodin-mt-test
else
  rm -f "$out/rodin-mt-test"{.apk,.apk.idsig,-raw.apk,-aligned.apk}
fi
printf 'APK: %s/rodin-mt.apk\n' "$out"
