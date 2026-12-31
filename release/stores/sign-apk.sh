#!/usr/bin/env bash
# Run only on the trusted signing computer. The key never enters the build job.
set -euo pipefail
umask 077
if [[ $# != 3 ]]; then
  echo 'Usage: sign-apk.sh unsigned.apk previous-highest-version-code output-directory' >&2
  exit 2
fi
apk=$1
previous=$2
dest=$3
: "${STORE_KEYSTORE:?Set STORE_KEYSTORE to the absolute path of the encrypted PKCS12 file}"
: "${STORE_PASSWORD_FILE:?Set STORE_PASSWORD_FILE to the protected single-line password file}"
tools=${ANDROID_BUILD_TOOLS:?Set ANDROID_BUILD_TOOLS to your Android SDK build-tools directory}
pin=5f5c3c36393186cdf6c67187b8145afe4e2337ddcdd4c860ab4ec6e33af95a65
[[ $previous =~ ^[0-9]+$ && -f "$apk" && -f "$STORE_PASSWORD_FILE" && -f "$STORE_KEYSTORE" ]]
mkdir -p "$dest"
stage=$(mktemp -d "$dest/.stage.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
keytool -exportcert -alias pulsesplice -keystore "$STORE_KEYSTORE" -storetype PKCS12 \
  -storepass:file "$STORE_PASSWORD_FILE" -file "$stage/signer.der"
if [[ $(sha256sum "$stage/signer.der" | cut -d' ' -f1) != "$pin" ]]; then
  echo 'Wrong signer. Stop and locate the original production key.' >&2
  exit 1
fi
"$tools/aapt2" dump badging "$apk" > "$stage/package"
grep -q "^package: name='com.framevideoeditor' " "$stage/package"
grep -q "^application: label='PulseSplice'" "$stage/package"
grep -q "^launchable-activity: name='com.framevideoeditor.MainActivity'" "$stage/package"
if grep -q '^application-debuggable' "$stage/package"; then
  echo 'Refusing a debuggable APK.' >&2
  exit 1
fi
code=$(sed -n "s/^package: .*versionCode='\([0-9]*\)'.*/\1/p" "$stage/package")
if [[ -z "$code" ]] || (( code <= previous )); then
  echo 'Increase versionCode above both stores before signing.' >&2
  exit 1
fi
name=PulseSplice-store-v$code
for ext in apk zip sha256 certificate.txt; do
  if [[ -e "$dest/$name.$ext" ]]; then echo "Output already exists: $name.$ext" >&2; exit 1; fi
done
"$tools/apksigner" sign --ks "$STORE_KEYSTORE" --ks-type PKCS12 --ks-key-alias pulsesplice \
  --ks-pass "file:$STORE_PASSWORD_FILE" --v4-signing-enabled false --out "$stage/$name.apk" "$apk"
"$tools/apksigner" verify --verbose --print-certs "$stage/$name.apk" > "$stage/$name.certificate.txt"
grep -Fx "Signer #1 certificate SHA-256 digest: $pin" "$stage/$name.certificate.txt"
grep -Fx 'Number of signers: 1' "$stage/$name.certificate.txt"
(
  cd "$stage"
  zip -q "$name.zip" "$name.apk"
  unzip -p "$name.zip" "$name.apk" | cmp - "$name.apk"
  sha256sum "$name.apk" "$name.zip" | tee "$name.sha256"
)
mv "$stage/$name".{apk,zip,sha256,certificate.txt} "$dest/"
