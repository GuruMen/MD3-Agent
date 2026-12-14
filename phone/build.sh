#!/bin/bash
set -eu -o pipefail
cd "$(dirname "$0")"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
export PATH="$ANDROID_HOME/build-tools/35.0.0:$PATH"
mkdir -p lib/arm64-v8a classes
tag=rust-v0.177.4
name=codex-aarch64-unknown-linux-musl
gh api "repos/openai/codex/releases/tags/$tag" >release.json
url=$(jq -er --arg n "$name.tar.gz" '.assets[]|select(.name==$n)|.browser_download_url' release.json)
digest=$(jq -er --arg n "$name.tar.gz" '.assets[]|select(.name==$n)|.digest' release.json)
gh release download "$tag" -R openai/codex -p "$name.tar.gz" -O codex.tar.gz
echo "${digest#sha256:}  codex.tar.gz" | sha256sum -c -
tar xzf codex.tar.gz "$name"
mv "$name" lib/arm64-v8a/libcodex.so
file lib/arm64-v8a/libcodex.so
! readelf -l lib/arm64-v8a/libcodex.so | grep 'Requesting program interpreter'
curl -fsSL "https://raw.githubusercontent.com/openai/codex/$tag/LICENSE" -o CODEX-LICENSE
gh api -H "Accept: application/vnd.github.raw+json" "repos/openai/codex/contents/NOTICE?ref=$tag" > CODEX-NOTICE
javac --release 11 -classpath "$sdk" -d classes *.java
d8 --min-api 29 --lib "$sdk" --output . classes/dev/huecoder/md3agent/probe/*.class
aapt2 link -I "$sdk" --manifest AndroidManifest.xml -o app.zip
zip -q app.zip classes.dex lib/arm64-v8a/libcodex.so CODEX-LICENSE CODEX-NOTICE
zipalign 4 app.zip aligned.apk
keytool -genkeypair -keystore test.jks -storepass android -keypass android -alias test -keyalg RSA -validity 90 -dname 'CN=MD3 local test'
apksigner sign --ks test.jks --ks-pass pass:android --out MD3-Phone.apk aligned.apk
apksigner verify --verbose MD3-Phone.apk
sha256sum MD3-Phone.apk
