#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
cd build
if [[ -z "${JAVA_HOME:-}" ]]; then
  if compgen -G 'zulu*/zulu*/Contents/Home' >/dev/null; then
    export JAVA_HOME="$(pwd)/$(echo zulu*/zulu*/Contents/Home)"
  else
    export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
  fi
fi
export PATH="$JAVA_HOME/bin:$PWD/android-15:$PATH"
download(){
  if [[ ! -f "$1" ]]; then curl -fSL "$2" -o "$1"; fi
  echo "$3  $1" | shasum -a 256 -c -
}
if [[ ! -x android-15/aapt2 ]]; then
  download tools.zip https://dl.google.com/android/repository/build-tools_r35_macosx.zip 530cdbd1ec315e1477624d7ed2f0f2962108d69f36eddba5894cef9ea2cedb48
  unzip -qo tools.zip
fi
if [[ ! -f android-35/android.jar ]]; then
  download platform.zip https://dl.google.com/android/repository/platform-35_r02.zip 0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0
  unzip -qo platform.zip '*/android.jar'
fi
if [[ ! -f rtc/classes.jar ]]; then
  download rtc.aar https://repo.maven.apache.org/maven2/io/github/webrtc-sdk/android/144.7559.15/android-144.7559.15.aar fc7c8d027eb33860ccbb7847988f7f942d44a92d1f575348bba6c0250cde4071
  unzip -qo rtc.aar -d rtc
fi
sdk=android-35/android.jar
mkdir -p classes dex
javac --release 8 -cp "$sdk:rtc/classes.jar" -d classes ../android/*.java
jar cf code.jar -C classes .
d8 --min-api 26 --lib "$sdk" --output dex code.jar rtc/classes.jar
aapt2 compile --dir ../android/res -o res.zip
aapt2 link -I "$sdk" --manifest ../android/AndroidManifest.xml -o base.apk res.zip
cp dex/classes.dex .
if [ ! -d lib ]; then cp -R rtc/jni lib; fi
zip -q -r base.apk classes.dex lib -i '*.so' 'classes.dex'
zipalign -f -p 4 base.apk aligned.apk
umask 077
if [ ! -f key.p12 ]; then
  openssl rand -hex 32 > key.pass
  keytool -genkeypair -keystore key.p12 -storepass:file key.pass -keyalg RSA -keysize 3072 -validity 10000 -alias lenslink -dname "CN=LensLink"
fi
apksigner sign --ks key.p12 --ks-pass file:key.pass --out ../LensLink.apk aligned.apk
apksigner verify --verbose ../LensLink.apk
aapt2 dump badging ../LensLink.apk | grep -E "package:|sdkVersion|native-code|uses-permission"
