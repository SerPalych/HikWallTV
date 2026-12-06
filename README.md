<p align="center"><img src="app/src/main/res/drawable-xhdpi/hikwall_banner.png" width="200" alt="HikWall TV"></p>

<h1 align="center">HikWall TV</h1>

<p align="center"><strong>Watch Hikvision cameras live and play back recordings on Android TV.</strong></p>

<p align="center">Use your remote to switch between cameras, open a recording, or take one camera full screen. Recordings from several cameras can play in sync.</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android_TV-10%2B-367D49" alt="Android TV 10+">
  <img src="https://img.shields.io/badge/ARM-armeabi--v7a-366695" alt="armeabi-v7a">
  <img src="https://img.shields.io/badge/i18n-17-7355A4" alt="17">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-0BSD-AD7215" alt="0BSD"></a>
</p>

<p align="center"><strong>English</strong> · <a href="docs/uk.md">Українська</a> · <a href="docs/ar.md">العربية الفصحى</a> · <a href="docs/ar-EG.md">مصري</a> · <a href="docs/bn.md">বাংলা</a> · <a href="docs/de.md">Deutsch</a> · <a href="docs/es.md">Español</a> · <a href="docs/fr.md">Français</a> · <a href="docs/hi.md">हिन्दी</a> · <a href="docs/id.md">Bahasa Indonesia</a> · <a href="docs/ja.md">日本語</a> · <a href="docs/mr.md">मराठी</a> · <a href="docs/pcm.md">Naijá Pidgin</a> · <a href="docs/pl.md">Polski</a> · <a href="docs/pt.md">Português</a> · <a href="docs/ur.md">اردو</a> · <a href="docs/zh.md">简体中文</a></p>

<p align="center">
  <a href="https://github.com/SerPalych/HikWallTV/releases/latest/download/HikWallTV.apk"><img src="https://img.shields.io/badge/Download%20APK-236BC1?style=for-the-badge" alt="Download APK"></a>
  <a href="#setup"><img src="https://img.shields.io/badge/Setup%20guide-465366?style=for-the-badge" alt="Setup guide"></a>
</p>

## Looking for iVMS-4200 or Hik-Connect on Android TV?

HikWall TV is an independent **Hikvision client for Android TV**. If you searched for **iVMS-4200** (also written *iVMS 4200*) or **Hik-Connect** (also written *HikConnect*), this app offers a remote-friendly way to view live cameras and recorder playback. It connects directly to a reachable recorder or camera using the device’s credentials and SDK port. HikWall TV is a separate project and has no affiliation with Hikvision.

<a id="setup"></a>

## Installation and language

Download the [APK from Releases](https://github.com/SerPalych/HikWallTV/releases) and open it with a file manager on your TV. Allow installation from that file manager if Android asks. This package requires Android TV 10 or later and a device that supports 32-bit ARM apps (`armeabi-v7a`). Install updates over the existing app to keep your devices and camera folders.

On first launch, select **Use TV language** or choose one of 17 languages. Automatic mode follows the TV’s preferred supported language and falls back to English. To change it later, open **Menu → Settings → Language**.

## Add cameras and recorders

Open **Menu → Discover devices**. Select a camera or recorder and enter the device credentials. The app imports recorder channels into a dedicated folder. For a remote recorder, choose **Add recorder manually**, then enter the reachable IPv4 address or domain name and the configured SDK port (usually `8000`).

## Watch with the remote

Select a folder in the sidebar and check the cameras to display. A folder can include channels from different recorders. The grid normally uses the substream. A single camera uses the main stream. Hold **OK** on a camera to change the stream, adjust audio or open playback.

In playback, use the calendar to find days with recordings. Browse the timeline, pause, skip five seconds or watch several cameras in sync. Motion markers and audio depend on the recorder’s data.

Device addresses, camera names and folders stay on the TV. If you choose to save a password, the app encrypts the credentials using AES-GCM with a key held in Android Keystore.

In live view or playback, hold **OK** on a camera and select **Full screen**. Press **Back** to return to the previous view.

## Build from source

Use JDK 17, Android SDK Platform 34 and Build Tools 34.0.0. Set `ANDROID_HOME` or set `sdk.dir` in a local `local.properties` file.

Place `HCNetSDK.jar` and `PlayerSDK_hcnetsdk.jar` (renamed to `PlayerSDK.jar`) from the Hikvision Android SDK 6.1.9.5 build 20220614 in `app/libs/`. Add `AudioEngineSDK.jar`, `jna-5.17.0.aar`, `libvlc-all-3.6.5.aar`, `javacv-1.5.8.jar`, `javacpp-1.5.8.jar` and `ffmpeg-5.1.2-1.5.8.jar`. [Android Network SDK downloads](https://www.hikmicrotech.com/en_us/support/download-center/tool/)

Put the corresponding native Hikvision, JavaCPP and FFmpeg libraries and their dependencies in `app/src/main/jniLibs/armeabi-v7a/`. See the [dependency names and checksums](dependencies.sha256). Third-party SDKs and libraries are subject to their vendors’ terms.

Run `.\gradlew.bat assembleDebug` on Windows or `sh gradlew assembleDebug` on Linux or macOS. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The application ID is `ua.kts.hikwalltv`.

When publishing a stable release, attach the APK as `HikWallTV.apk` so the download buttons always point to the latest build.

## License

Original HikWall TV code and documentation are available under the [BSD Zero Clause License (0BSD)](LICENSE). You may use, modify and distribute them for any purpose, including commercially. Third-party components retain their own licenses.
