# Sidefeed

Sidefeed brings Reddit’s website to Android with its own browser engine, native tabs, and optional built-in uBlock Origin.

## Why this exists

I got tired of the enshittification of Reddit's official app.

Ads everywhere, a supposedly global Popular feed full of local posts, forced recommendations, and a bunch of features nobody asked for.

Reddit's website still gives you more control over what you see. Sidefeed makes it usable as a daily driver on Android.

## Download Sidefeed 1.2.1

Requires **Android 8.0 or later**. Choose **ARM64** for most current phones or **Universal** if you are unsure.

| Download | Device |
| --- | --- |
| [ARM64 · arm64-v8a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.2.1/Sidefeed-1.2.1-arm64-v8a.apk) | Most current Android phones and tablets |
| [ARM32 · armeabi-v7a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.2.1/Sidefeed-1.2.1-armeabi-v7a.apk) | Devices running 32-bit ARM Android |
| [Intel / AMD · x86_64](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.2.1/Sidefeed-1.2.1-x86_64.apk) | 64-bit x86 Android devices and emulators |
| [Universal](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.2.1/Sidefeed-1.2.1-universal.apk) | Includes all three architectures |

### Install on your phone

1. Download one APK from the table and open it from Downloads.
2. If Android asks, allow your browser or file manager to install unknown apps, then tap **Install**. You can turn that permission off afterward.
3. Open Sidefeed and browse Reddit. Sign in on Reddit’s website if you want to use your account.

**Coming from a development build?** The public release uses a new signing key. If Android reports a signature conflict, uninstall the development build before installing the current release. Uninstalling clears Sidefeed’s local tabs, settings and login session.

### Using Sidefeed

- **Refresh the feed.** Pull down at the top until the indicator fills, then release. A short pull cancels.
- **Return to the top.** When you are several screens down, scroll up a little to reveal the arrow. Tap it to return without reloading the feed.

- **Full Reddit threads.** Tapping a video post’s title or comment count opens the regular thread with the post and replies together.
- **Fullscreen photos.** Tap a photo to open it, pinch to zoom, and drag to pan. The viewer tries a higher-resolution source when available.
- **Background video.** Playback pauses when you leave by default. Start a Reddit video and select **Page actions → Play in background** to get play/pause, mute, and stop in the notification shade for that video.
- **Chat.** On phones, open Chat to see the inbox and conversation one at a time.
- **Content filters.** Change ad blocking, app prompts, sensitive media and game cards in Settings. Reddit tabs refresh as you return to them.

Sidefeed is an independent project and is unaffiliated with Reddit or uBlock Origin.

## Build from source

Use JDK 17 and Android SDK Platform 37.2. Set `ANDROID_HOME` to the SDK directory or set `sdk.dir` in a local `local.properties`. The wrapper downloads Gradle 9.6.0 on first use. Gradle resolves dependencies from Google, Maven Central and Mozilla.

```sh
./gradlew :app:assembleGeckoRelease -PsidefeedGeckoAbi=arm64-v8a
```

On Windows, use `.\gradlew.bat` in place of `./gradlew`. On Unix, if a browser upload or ZIP extraction stripped the executable bit, run `chmod +x gradlew`.

Release outputs are written to `app/build/outputs/apk/gecko/release/`. Without a signing identity, the release output is unsigned. For a locally installable development build, run `:app:assembleGeckoDebug`. Choose the ABI with `-PsidefeedGeckoAbi`:

| APK | Value |
| --- | --- |
| ARM64 | `arm64-v8a` |
| ARM32 | `armeabi-v7a` |
| x86-64 | `x86_64` |
| Universal | Omit the property to include all three |

The application ID is `org.sidefeed.android.gecko`, version code 35, minimum Android API 26.

### Signing

For a signed release, set `SIDEFEED_SIGNING_DIR` to a private directory outside the checkout. The build reads a PKCS12 keystore named `sidefeed-release.p12` with alias `sidefeed`, and its password from `keystore-password.txt` in that directory. The key and store use the same password. Keep a secure offline backup of both files. Forks should generate their own signing identity. The public release certificate fingerprint is in [release/README.md](release/README.md).

## Source layout

- `app/src/main/` — Android UI, settings, tabs and browser interfaces.
- `app/src/gecko/` — GeckoView integration and bundled extensions.
- `app/src/gecko/assets/ublock/` — Sidefeed's modified uBlock Origin, including filter inputs and precompiled lists. To regenerate the lists, run `node tools/precompile-filters.mjs /path/to/firefox` with Node 22+ and Firefox. Normal APK builds use the checked-in lists.

## License

Sidefeed's original code, build scripts and artwork are available under the GNU General Public License, version 3 or (at your option) any later version (`GPL-3.0-or-later`). See [LICENSE](LICENSE). Bundled dependencies retain their own licenses. See the [third-party notices](app/src/gecko/assets/THIRD-PARTY.txt) and the [Gradle wrapper license](gradle/wrapper/LICENSE).

See [release/SHA256SUMS](release/SHA256SUMS) for the four public release downloads.
