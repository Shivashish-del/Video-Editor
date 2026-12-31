# PulseSplice publishing handoff

The release candidate uses com.framevideoeditor, version 0.2.0 (2), Android API 36 and minimum API 23. Make sure 2 is higher than every version code already uploaded. The listing and policy are drafts for publisher review. Nothing here submits the app.

## Signing and distribution

The beta key with certificate SHA-256 `df83f53d3a94340e0e00b045a3032ed74ff99eec67fa71f30218da10a964144b` is an Android Debug certificate. Keep the existing beta signing process separate. A Play upload key authenticates bundles to Google. The Play app signing key signs the APKs delivered to devices. For an existing listing, check both fingerprints under App integrity before proceeding. Never replace a deployed signing identity casually. If a Play APK uses a different certificate, devices with the sideloaded beta cannot update in place. Uninstalling erases drafts and permissions. Back up edits and original files first.

1. Merge the reviewed workflow into the default branch for manual dispatch. Limit the `play-signing` GitHub environment to reviewed release branches and required reviewers.
2. In that environment, set secrets `PLAY_KEYSTORE_BASE64`, `PLAY_KEY_ALIAS`, `PLAY_STORE_PASSWORD` and `PLAY_KEY_PASSWORD` for the approved release upload key. Set `PLAY_UPLOAD_SHA256` as a variable with the 64 hex digits of its public certificate fingerprint, without colons. Never put key files or passwords in chat, source or artifacts.
3. Run **Prepare PulseSplice bundle** on the intended commit. The default result is unsigned. Selecting sign produces a separate upload bundle only if the certificate matches and passes the debug certificate checks. No keys are generated. No artifact is sent to Play.
4. Enable Play App Signing and use the approved upload certificate for the Play Console listing. Review app content, countries, release track, account requirements and version code before submitting.

## Optional Firebase

Register the Android app for the exact application ID in the publisher's Firebase project. Add the base64-encoded google-services.json as `GOOGLE_SERVICES_JSON_BASE64` in Actions and select Firebase in the workflow. For a local build put the untracked original at app/google-services.json. Without this file the app omits the Firebase plugin integration, Crashlytics dependency and switch. With it, collection starts disabled. Settings offers opt-in. No Analytics dependency is added. Review Firebase retention, consent and privacy disclosures for the exact shipping variant.

## Console checklist

- Publish store/privacy.html on a public, accessible HTTPS page controlled by hikaru and enter its URL in Play Console. Keep the text aligned with app/src/main/assets/privacy.txt. Confirm the support email, retention terms and applicable rights.
- Enter the store listing, upload the icon and feature graphic, and supply current phone screenshots. Complete content rating, audience, ads declaration, advertising ID declaration, app access, country availability and developer verification.
- Review AdMob privacy messages, partner controls, regional requirements and advertising ID use. Publish app-ads.txt on the developer website after confirming the publisher record with AdMob. The app requests non-personalized rewarded ads. G-rated ad requests alone do not establish Families compliance.
- Confirm any target audience or child-directed settings with the publisher. Do not assume a child audience or a particular age range.
- Check native-library 16 KB page support for the final bundle and all third-party SDKs before Play submission. Confirm licenses and redistribution rights for stock media and fonts.
- Confirm applicable production-access requirements in Play Console. Review the data inventory in DATA-SAFETY.md for the exact uploaded variant.
