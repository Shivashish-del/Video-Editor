# Google Play Data Safety working inventory

For hikaru to reconcile with the shipping SDKs, mediation configuration, privacy messages, regions and support inbox. This is not a completed Play Console declaration.

| Source | Data to assess | Handling and purpose |
|---|---|---|
| Project editor | Photos, video, audio, captions, typed text, file locations | On-device editing, draft persistence and cache. Android file picker grants access. No editor server upload. User-selected backup and sharing destinations may be external. |
| Automatic subtitles | Clip audio, transcript | Android on-device recognition, microphone permission for the recognition API. No automatic upload to a developer server. |
| ML Kit | Device and app details, API use, diagnostics, identifiers | On-device person segmentation. Reconcile technical telemetry with the exact ML Kit SDK guidance. |
| Google Mobile Ads and UMP | Approximate location derived from IP, device or other IDs, app interactions, diagnostics, consent choices | Google and advertising partners. Review collection and sharing for advertising, analytics, fraud prevention and compliance. Preloading may run before a rewarded video is watched. Consent and regional settings affect delivery. |
| Crashlytics-enabled builds | Crash logs, diagnostics, installation IDs | Optional collection after opt-in. Review service-provider treatment, including any persisted crash reports sent after opt-in. Omit Crashlytics-specific declarations when absent. |
| Email support | Email address, free text, OS and app version | User chooses whether to send a message in an external email app. Review support processing and any user-initiated transfer exemption. |

No app account or in-app purchases are implemented. Project deletion removes the draft and previous save. Files copied or shared elsewhere need separate deletion. Confirm encryption in transit and deletion options for all processors before selecting the corresponding Play answers. Non-personalized ads may still involve collection and sharing. Do not select “no data collected” based only on local editing.

## Publisher references

- https://support.google.com/googleplay/android-developer/answer/10787469
- https://developers.google.com/admob/android/privacy/play-data-disclosure
- https://developers.google.com/ml-kit/android-data-disclosure
- https://firebase.google.com/docs/android/play-data-disclosure
- https://firebase.google.com/docs/crashlytics/customize-crash-reports?platform=android
