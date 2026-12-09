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
| `readme.md`, `MTLS-BUILD.md`, `build-mtls.sh` | Fork notice, this file, and the build script. |

The debug build installs **alongside** the official app (package `com.audiobookshelf.app.debug`).

**Known limit:** Chromecast can't work through mTLS. The Cast device fetches the audio itself and
has no client certificate.

## 1. One-time setup (Arch Linux and derivatives)

Official repos. The Android build needs **both JDK 21** (Gradle and Capacitor run on it) **and
JDK 17** (the app module compiles with it). They install alongside any other Java you have and
don't change your system default:

```bash
sudo pacman -S --needed git nodejs npm jdk17-openjdk jdk21-openjdk
```

Android SDK: install only the command-line tools from the AUR (use `yay` instead of `paru` if
that's your helper):

```bash
paru -S android-sdk-cmdline-tools-latest
```

Then use its `sdkmanager` to put the SDK parts this project needs into a folder you own,
`~/.android-sdk` (a hidden folder; not `~/.android`, which Android tools use for their own settings and your debug signing key). Nothing under `/opt` is changed, and
no root is needed:

```bash
SDKMANAGER=/opt/android-sdk/cmdline-tools/latest/bin/sdkmanager
$SDKMANAGER --sdk_root=$HOME/.android-sdk --licenses
$SDKMANAGER --sdk_root=$HOME/.android-sdk "platforms;android-36" "build-tools;35.0.0"
```

(If a future version of the project needs different versions, the build downloads them into
`~/.android-sdk` by itself.) To remove everything later, delete `~/.android-sdk` and uninstall the
AUR package.

**Node version:** this was tested with Node 22. Newer versions will probably work; if
`npm run generate` fails, switch to the `nodejs-lts-jod` package (Node 22) and try again.

## 2. Build

Once:

```bash
git clone https://github.com/Flyer924/audiobookshelf-app-mtls.git
cd audiobookshelf-app-mtls
git checkout claude/mtls-support   # skip once this is merged into master
```

Then, every time you want a build:

```bash
./build-mtls.sh
```

The script sets `ANDROID_HOME` and `JAVA_HOME` just for the build (your shell configuration is
not touched), runs the web build, copies it into the Android project, and builds the APK. Edit the
two paths at the top of the script if your SDK or JDK is somewhere else.

The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`.
The first build downloads a lot (Gradle, libraries) and takes a few minutes; later builds are faster.

## 3. Install on the phone

Copy `app-debug.apk` to the phone and open it from a file manager. Allow "install unknown apps"
for that file manager when asked.

Each machine signs debug builds with its own key, so if you switch to an APK built on a
different computer, uninstall the old one first.

## 4. First run

1. Make sure your client certificate is installed in Android:
   Settings → Security → Encryption & credentials → Install a certificate → **VPN & app user certificate**.
2. Open **Audiobookshelf mTLS**. Android shows a **"Choose certificate"** dialog right away.
   Pick your certificate. The app remembers it and uses it for everything: the UI, playback,
   downloads, notification/widget covers, Android Auto. (If you cancel, it asks again next launch.)
3. Enter your server address (`https://...`).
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

Then run `./build-mtls.sh` again. The changes to upstream code files are small, so
conflicts should be rare. If one happens, it will be in one of the few lines marked with an
`mTLS` comment, or at the top of `readme.md`.
