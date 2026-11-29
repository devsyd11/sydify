# SydTube

Ad-free YouTube for Android phones and Android TV, in mint and ink.

- **SydTube** (phone): a touch app with background play, a mini player, Shorts, a music player with lyrics, downloads,
  casting to your TV, live chat and SponsorBlock.
- **SydTube TV**: a remote-friendly app for Android TV, Google TV and TV boxes.

Both are version 1.0.0 and install next to each other.

- **Sydify for Windows**: a desktop music app with music from YouTube Music. It now has its own repo:
  [devsyd11/sydify](https://github.com/devsyd11/sydify).
- **Sydify for Android**: music only, from YouTube Music, in the style of the desktop app. It's built here from the
  phone app (the `stsydify` build, files in [smarttubetv/src/stsydify](smarttubetv/src/stsydify)) and released in
  [devsyd11/sydify](https://github.com/devsyd11/sydify/releases/latest).
- **Sydify in the terminal**: the same music, keyboard only, in a terminal window. See [sydify-cli](sydify-cli/README.md).

| App | Package | APK |
| --- | --- | --- |
| SydTube | `com.sydtube.phone` | `SydTube_phone_1.0.0_<abi>.apk` |
| SydTube TV | `com.sydtube.tv` | `SydTube_tv_1.0.0_<abi>.apk` |
| Sydify | `com.sydify.app` | `Sydify_1.0.0_<abi>.apk` |

## Install

**Phone:** open the `arm64-v8a` APK on your phone and allow installing from your browser or file manager when Android
asks.

**TV:** copy the `armeabi-v7a` APK to the TV with a USB stick or an app such as Send Files to TV, then open it with a
file manager on the TV. If it won't install, use the `universal` APK.

## Build

Needs JDK 17 and the Android SDK (compile SDK 34).

1. Create `local.properties` with your SDK path, using forward slashes:
   ```
   sdk.dir=C:/Users/<you>/AppData/Local/Android/Sdk
   ```
2. For signed release builds, create `keystore.properties` (it is git-ignored):
   ```
   storeFile=C:/path/to/your-release.p12
   storePassword=...
   keyAlias=...
   keyPassword=...
   ```
3. Build:
   ```
   ./gradlew :smarttubetv:assembleStphoneRelease   # SydTube (phone)
   ./gradlew :smarttubetv:assembleSttvRelease      # SydTube TV
   ```
   The APKs are written to `smarttubetv/build/outputs/apk/<flavor>/release/`.

On Windows, turn on long paths for git (`git config core.longpaths true`).

## Credits and license

SydTube is built on [StreamTube](https://github.com/shreyas-bangera/streamtube), the phone port of
[SmartTube](https://github.com/yuliskov/SmartTube) by Yuriy Liskov. Their code is used under the MIT license, which
is kept in [LICENSE](LICENSE). Other open-source parts and their licenses are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

SydTube is not affiliated with or endorsed by YouTube or Google.
