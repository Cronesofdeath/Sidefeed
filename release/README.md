# Sidefeed 1.0.0

The first public release of Sidefeed packages Reddit’s web interface with GeckoView, native Android tabs, appearance settings and optional uBlock Origin. Opening comments on a video keeps the player above the replies.

## Choose an APK

| File | Device |
| --- | --- |
| [arm64-v8a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-arm64-v8a.apk) | Most Android phones |
| [armeabi-v7a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-armeabi-v7a.apk) | Older devices running 32-bit ARM Android |
| [x86_64](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-x86_64.apk) | 64-bit Intel or AMD Android devices and emulators |
| [Universal](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-universal.apk) | All three architectures in one download |

Download one APK on a device running Android 8.0 or later, open it and follow Android’s installation prompt.

**Known issue:** The video comments sort menu can fail to open on Android 17. Comment search operates on loaded replies.

## Verify your download

Version code 29 is the first public release signed with the Sidefeed release key. Its Android package name is `org.sidefeed.android.gecko`.

Release certificate SHA-256:

```text
614dfd426ad94231578716d287bda09f67c8addb2c8d791289990e1e58daad88
```

Verify the downloaded files against `SHA256SUMS`. To check the signing identity, run `apksigner verify --print-certs` on each APK.

Earlier development APKs used a different key. Uninstalling one of those builds clears its local tabs, settings and session. Future updates signed with the public release key can install over this version.
