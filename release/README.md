# Sidefeed 1.1.0

- Video titles and comment counts now open the full Reddit thread. The post, media and replies are together on Reddit’s page.
- Fullscreen photos support pinch-to-zoom and pan. The viewer tries a higher-resolution image when Reddit provides one and falls back to the preview if needed.
- Video pauses when you leave Sidefeed by default. Start a video and choose **Page actions → Keep video playing in background** to get play/pause, mute and stop in the notification shade for that video.
- Reddit may still show an app prompt or withhold playback for some tagged posts with externally hosted media.

## Choose an APK

| File | Device |
| --- | --- |
| [arm64-v8a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.1.0/Sidefeed-1.1.0-arm64-v8a.apk) | Most Android phones |
| [armeabi-v7a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.1.0/Sidefeed-1.1.0-armeabi-v7a.apk) | Devices running 32-bit ARM Android |
| [x86_64](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.1.0/Sidefeed-1.1.0-x86_64.apk) | 64-bit x86 Android devices and emulators |
| [Universal](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.1.0/Sidefeed-1.1.0-universal.apk) | Includes all three architectures |

Requires Android 8.0 or later. Version code 30 uses the same signing certificate and package name as the public 1.0.0 release.

## Verify your download

Check the APK against the release’s [SHA256SUMS](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.1.0/SHA256SUMS). Run `apksigner verify --print-certs` to check the signing identity. The release certificate SHA-256 is `614dfd426ad94231578716d287bda09f67c8addb2c8d791289990e1e58daad88`.
