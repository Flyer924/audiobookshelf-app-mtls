# mTLS fork: build & install (Android only)

This branch adds client-certificate (mTLS) support to the Android app, using a certificate
installed in Android's own certificate store. All the logic is in
`android/app/src/main/java/com/audiobookshelf/app/managers/ClientCertManager.kt`; the other
changed files only add a line or two to hook it in.

The debug build installs **alongside** the official app (package `com.audiobookshelf.app.debug`,
shown as **"Audiobookshelf mTLS"** on the home screen).

## 1. One-time setup (CachyOS / Arch)

```bash
sudo pacman -S --needed git unzip nodejs-lts-jod npm jdk17-openjdk android-tools
```

- `nodejs-lts-jod` is Node 22, which this project was tested with. If you already have a newer
  `nodejs`, try it first; switch only if `npm run generate` fails.
- The Android project requires JDK 17.
- `android-tools` gives you `adb`, for installing on the phone over USB (optional).

Install the Android SDK (no Android Studio needed):

```bash
mkdir -p ~/Android/Sdk/cmdline-tools && cd ~/Android/Sdk/cmdline-tools
curl -LO https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
unzip commandlinetools-linux-*_latest.zip && mv cmdline-tools latest && rm commandlinetools-linux-*_latest.zip
export ANDROID_HOME=~/Android/Sdk
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-36" "build-tools;35.0.0" "platform-tools"
```

(If that zip link ever 404s, get the current "Command line tools only" Linux link from
https://developer.android.com/studio#command-line-tools-only.)

## 2. Build

```bash
git clone https://github.com/flyer924/audiobookshelf-app.git
cd audiobookshelf-app
git checkout claude/mtls-support

export ANDROID_HOME=~/Android/Sdk
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk

npm ci                  # JS dependencies
npm run generate        # build the web UI into dist/
npx cap sync android    # copy it into the Android project
cd android
./gradlew assembleDebug # build the APK
```

The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`.
The first build downloads a lot (Gradle, libraries) and takes a few minutes; later builds are faster.

## 3. Install on the phone

Either copy `app-debug.apk` to the phone and open it (allow "install unknown apps" when asked), or
with USB debugging enabled:

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## 4. First run

1. Make sure your client certificate is installed in Android:
   Settings → Security → Encryption & credentials → Install a certificate → **VPN & app user certificate**.
2. Open **Audiobookshelf mTLS**, enter `https://audiobookshelf.mydomain.com`.
3. Android shows a **"Choose certificate"** dialog. Pick your certificate. The app remembers it,
   and uses it for everything: the UI, playback, downloads, notification/widget covers, Android Auto.
4. Log in as usual.

To pick a different certificate later: Settings → Apps → Audiobookshelf mTLS → Storage → Clear storage.
(If the saved certificate is deleted from Android, the app asks again automatically.)

**Known limit:** Chromecast can't work through mTLS. The Cast device fetches the audio itself and
has no client certificate.

## Troubleshooting

See what the mTLS code is doing (phone connected with USB debugging):

```bash
adb logcat -s ClientCertManager
```

## Updating to a new upstream release

```bash
git remote add upstream https://github.com/advplyr/audiobookshelf-app.git   # once
git fetch upstream
git merge upstream/master
```

Then rebuild from step 2 (`npm ci` onward). The changes to upstream files are small, so conflicts
should be rare; if one happens it will be in one of the few lines marked with an `mTLS` comment.
