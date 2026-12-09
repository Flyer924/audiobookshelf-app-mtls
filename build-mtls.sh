#!/usr/bin/env bash
# Builds the Android debug APK of this mTLS fork. See MTLS-BUILD.md for the one-time setup.
# Usage: ./build-mtls.sh
set -euo pipefail

# Where the Android SDK and JDK are. Edit these if yours are elsewhere.
# Gradle runs on JDK 21; JDK 17 must also be installed (the app module compiles with it,
# and Gradle finds it automatically in /usr/lib/jvm).
export ANDROID_HOME="$HOME/.android-sdk"
export JAVA_HOME="/usr/lib/jvm/java-21-openjdk"

cd "$(dirname "$0")"   # always run from the repo root, wherever the script is called from

npm ci                  # install JS dependencies (exactly as locked in package-lock.json)
npm run generate        # build the web UI into dist/
npx cap sync android    # copy it into the Android project
(cd android && ./gradlew assembleDebug)

echo
echo "Done. APK: $(pwd)/android/app/build/outputs/apk/debug/app-debug.apk"
