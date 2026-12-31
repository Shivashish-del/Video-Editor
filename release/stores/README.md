# PulseSplice · OPPO App Market and Samsung Galaxy Store

Use the same signed APK on both stores. The Android package is `com.framevideoeditor`. The production alias is `pulsesplice`. The public signing certificate is in PulseSplice.pem. Its SHA-256 fingerprint is:

`5f5c3c36393186cdf6c67187b8145afe4e2337ddcdd4c860ab4ec6e33af95a65`

## Key custody

Keep the password-protected PKCS12 file in two independent secure locations, with the password in a separate password manager. A backup and its original on the same cloud computer share the same risk of loss. The certificate alone cannot sign updates. Do not send the keystore or password to a store or add them to Git. The password file contains one line and the key and store use the same password.

## Future updates

1. Check the highest published version code across both stores and the production certificate fingerprints. If an earlier store release has a different signing certificate, stop and consult that store before uploading.
2. Set a higher versionCode and suitable versionName in app/build.gradle.kts. Build the reviewed commit using the **Prepare OPPO and Galaxy Store APK** workflow. It assembles an unsigned release. Extract the artifact on the trusted signing computer and check `sha256sum -c unsigned.sha256`.
3. Set ANDROID_BUILD_TOOLS to the absolute SDK build-tools directory. Set STORE_KEYSTORE and STORE_PASSWORD_FILE to protected local file paths outside the repository. On Linux with Bash, a JDK, Android build tools, zip, unzip and coreutils, run the following from the repository root, replacing 2 with the highest prior version code.

```sh
release/stores/sign-apk.sh app-release-unsigned.apk 2 output
```

4. Keep the signed APK, digest list and signer report. Submit the APK from output to each seller console. Make sure the signing option preserves this certificate. A store-managed re-signing service that uses a different key breaks cross-store update compatibility.
5. For any later Google Play distribution, decide how to preserve the same app signing identity before enrolling. A Play upload certificate and the app signing certificate have different roles.

The historical debug-signed beta cannot be upgraded in place with this key. Export finished videos and back up projects and original media before uninstalling the beta. The current JSON backups require media permissions, which uninstalling removes. Older beta versions may lack backup support. Keep the beta installed if any drafts still need editing.
