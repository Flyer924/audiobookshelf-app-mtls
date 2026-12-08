# mTLS fork: changes, build & install (Android only)

Unofficial personal fork of [audiobookshelf-app](https://github.com/advplyr/audiobookshelf-app).
It adds client-certificate (mTLS) support to the Android app, using a certificate installed in
Android's own certificate store. Written entirely by Claude (Anthropic's AI assistant) using Claude Code.

## What this fork changes

| File | Change |
|---|---|
| `android/app/src/main/java/com/audiobookshelf/app/managers/ClientCertManager.kt` | **New.** All the mTLS logic: remembers which certificate you picked, loads it from Android's KeyChain, and provides it to TLS connections. |
| `android/app/src/main/java/com/audiobookshelf/app/MainActivity.kt` | Shows Android's "Choose certificate" dialog when the server asks the WebView (the app's UI) for a certificate. |
| `android/app/src/main/java/com/audiobookshelf/app/server/ApiHandler.kt` | Native API calls (progress sync etc.) send the certificate. |
| `android/app/src/main/java/com/audiobookshelf/app/managers/InternalDownloadManager.kt` | Downloads send the certificate. |
| `android/app/src/main/java/com/audiobookshelf/app/player/PlayerNotificationService.kt` | Sets up mTLS when the player starts without the main app (e.g. Android Auto). Audio streaming and cover art then send the certificate. |
| `android/app/src/debug/res/values/strings.xml` | Debug build is named **"Audiobookshelf mTLS"**. |
| `readme.md`, `MTLS-BUILD.md` | Fork notice and this file. |

The debug build installs **alongside** the official app (package `com.audiobookshelf.app.debug`).

**Known limit:** Chromecast can't work through mTLS. The Cast device fetches the audio itself and
has no client certificate.

## 1. One-time setup (CachyOS / Arch)

Official repos (JDK 17 is required by the Android project; it installs alongside other JDKs and
doesn't change your system default):

```bash
sudo pacman -S --needed git nodejs npm jdk17-openjdk
```

Android SDK from the AUR (use `yay` instead of `paru` if that's your helper):

```bash
paru -S android-sdk-cmdline-tools-latest android-sdk-platform-tools android-sdk-build-tools
```

The SDK is installed to `/opt/android-sdk`, owned by root. Gradle needs to write there to download
the exact versions this project needs (Android platform 36, build-tools 35.0.0), so give your user
write access with a group. (This is not from the Arch wiki; the wiki's alternative is the
fuse-overlayfs method in its "Using /opt/android-sdk as read-only with CoW" section, which leaves
`/opt` untouched but has to be re-mounted after each reboot.)

```bash
sudo groupadd android-sdk
sudo gpasswd -a $USER android-sdk
sudo setfacl -R -m g:android-sdk:rwx /opt/android-sdk
sudo setfacl -d -m g:android-sdk:rwX /opt/android-sdk
```

Log out and back in (for the group change), then accept the SDK licenses (with the group access
above this works as your normal user; without it, it must run as root or it silently fails):

```bash
/opt/android-sdk/cmdline-tools/latest/bin/sdkmanager --licenses
```

**Node version:** this was tested with Node 22. Newer versions will probably work; if
`npm run generate` fails, switch to the `nodejs-lts-jod` package (Node 22) and try again.

## 2. Build

```bash
git clone https://github.com/Flyer924/audiobookshelf-app-mtls.git
cd audiobookshelf-app-mtls
git checkout claude/mtls-support   # skip once this is merged into master

export ANDROID_HOME=/opt/android-sdk
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk

npm ci                  # JS dependencies
npm run generate        # build the web UI into dist/
npx cap sync android    # copy it into the Android project
cd android
./gradlew assembleDebug # build the APK
```

The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`.
The first build downloads a lot (Gradle, libraries, Android platform) and takes a few minutes;
later builds are faster.

## 3. Install on the phone

Copy `app-debug.apk` to the phone and open it from a file manager. Allow "install unknown apps"
for that file manager when asked.

Each machine signs debug builds with its own key, so if you switch to an APK built on a
different computer, uninstall the old one first.

## 4. First run

1. Make sure your client certificate is installed in Android:
   Settings → Security → Encryption & credentials → Install a certificate → **VPN & app user certificate**.
2. Open **Audiobookshelf mTLS** and enter your server address (`https://...`).
3. Android shows a **"Choose certificate"** dialog. Pick your certificate. The app remembers it
   and uses it for everything: the UI, playback, downloads, notification/widget covers, Android Auto.
4. Log in as usual.

To pick a different certificate later: Settings → Apps → Audiobookshelf mTLS → Storage → Clear storage.
(If the saved certificate is deleted from Android, the app asks again automatically.)

## Troubleshooting

Log messages from the mTLS code are tagged `ClientCertManager`. To read them you need `adb`
(`sudo pacman -S android-tools`) and USB debugging enabled on the phone:

```bash
adb logcat -s ClientCertManager
```

## Updating to a new upstream release

```bash
git remote add upstream https://github.com/advplyr/audiobookshelf-app.git   # once
git fetch upstream
git merge upstream/master
```

Then rebuild from step 2 (`npm ci` onward). The changes to upstream code files are small, so
conflicts should be rare. If one happens, it will be in one of the few lines marked with an
`mTLS` comment, or at the top of `readme.md`.
