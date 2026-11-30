# Sidefeed

Sidefeed brings Reddit’s website to Android with its own browser engine, native tabs and an optional built-in copy of uBlock Origin. Browse with your Reddit web session, switch between threads, or open a video’s comments and read replies below the player.

## Download Sidefeed 1.0.0

Requires **Android 8.0 or later**. Most current Android phones use **ARM64**. If you’re unsure which processor your device has, choose **Universal**.

| Download | Best for | Size |
| --- | --- | ---: |
| [ARM64 · arm64-v8a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-arm64-v8a.apk) | Most current phones and tablets | 100 MiB |
| [ARM32 · armeabi-v7a](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-armeabi-v7a.apk) | Devices running 32-bit ARM Android | 97 MiB |
| [Intel / AMD · x86_64](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-x86_64.apk) | 64-bit x86 Android devices and emulators | 104 MiB |
| [Universal](https://github.com/Cronesofdeath/Sidefeed/releases/download/v1.0.0/Sidefeed-1.0.0-universal.apk) | Includes all three architectures | 249 MiB |

### Install on your phone

1. Download one APK from the table and open it from Downloads.
2. If Android asks, allow your browser or file manager to install unknown apps, then tap **Install**. You can turn that permission off afterward.
3. Open Sidefeed and browse Reddit. Sign in on Reddit’s website if you want to use your account.

**Coming from a development build?** The public release uses a new signing key. If Android reports a signature conflict, uninstall the development build before installing 1.0.0. Uninstalling clears Sidefeed’s local tabs, settings and login session.

### Using Sidefeed

- **Video discussions.** Tap a video’s comment count to read replies below the player. The search field in the comments pane finds text in replies that have already loaded.
- **Tabs and appearance.** Use Sidefeed’s tabs to move between posts. Open Settings to change the app’s appearance and how it opens external links.
- **Content blocking.** uBlock Origin is bundled with the app. You can remove it and reinstall it from Settings.

**Known issue in 1.0.0:** On the Android 17 emulator, tapping **Best** in the video comments pane did not open the sort menu. Tagged-video playback on external hosts can also depend on whether Reddit and the host make the media available.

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

The application ID is `org.sidefeed.android.gecko`, version code 29, minimum Android API 26.

### Signing

For a signed release, set `SIDEFEED_SIGNING_DIR` to a private directory outside the checkout. The build reads a PKCS12 keystore named `sidefeed-release.p12` with alias `sidefeed`, and its password from `keystore-password.txt` in that directory. The key and store use the same password. Keep a secure offline backup of both files. Forks should generate their own signing identity. The public release certificate fingerprint is in [release/README.md](release/README.md).

## Source layout

- `app/src/main/` — Android UI, settings, tabs and browser interfaces.
- `app/src/gecko/` — GeckoView integration and bundled extensions.
- `app/src/gecko/assets/ublock/` — Sidefeed's modified uBlock Origin, including filter inputs and precompiled lists. To regenerate the lists, run `node tools/precompile-filters.mjs /path/to/firefox` with Node 22+ and Firefox. Normal APK builds use the checked-in lists.

## License

Sidefeed's original code, build scripts and artwork are available under the GNU General Public License, version 3 or (at your option) any later version (`GPL-3.0-or-later`). See [LICENSE](LICENSE). Bundled dependencies retain their own licenses. See the [third-party notices](app/src/gecko/assets/THIRD-PARTY.txt) and the [Gradle wrapper license](gradle/wrapper/LICENSE).

See [release/SHA256SUMS](release/SHA256SUMS) for the four public release downloads.
