#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."

RELEASE=false
if [ "${1:-}" = "--release" ]; then RELEASE=true; fi

APP_NAME=$(node -p "require('./package.json').name")
echo "=== Building ${APP_NAME} APK ==="

# Auto-detect ANDROID_HOME from local.properties or ~/.bashrc
if [ -z "${ANDROID_HOME:-}" ]; then
  if [ -f android/local.properties ]; then
    export ANDROID_HOME=$(grep '^sdk\.dir' android/local.properties | cut -d= -f2)
  elif [ -f ~/.bashrc ]; then
    export ANDROID_HOME=$(grep '^export ANDROID_HOME=' ~/.bashrc | cut -d= -f2 | tr -d '"')
  fi
fi
: "${ANDROID_HOME:=/opt/android-sdk}"

# Auto-detect JAVA_HOME if not set
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_PATH=$(readlink -f "$(which java)" 2>/dev/null || true)
  if [ -n "$JAVA_PATH" ]; then
    export JAVA_HOME="${JAVA_PATH%/bin/java}"
  elif [ -f ~/.bashrc ]; then
    export JAVA_HOME=$(grep '^export JAVA_HOME=' ~/.bashrc | cut -d= -f2 | tr -d '"')
  fi
fi

# Auto-wrap box64 if on ARM
[ "$(uname -m)" = "aarch64" ] || [ "$(uname -m)" = "arm64" ] && bash scripts/wrap-x86_64.sh

echo "[1/5] Building web (Vite)..."
npm run build

echo "[2/5] Copying to Capacitor..."
npx cap copy 2>&1

echo "[3/5] Syncing Android..."
npx cap sync android 2>&1

echo "[3.5/5] Syncing app name to Android strings.xml..."
node -e "
const fs = require('fs');
const cfg = JSON.parse(fs.readFileSync('capacitor.config.json','utf8'));
const name = cfg.appName || 'PWA App Builder';
let xml = fs.readFileSync('android/app/src/main/res/values/strings.xml','utf8');
xml = xml.replace(/(<string name=\"app_name\">)[^<]+(<\/string>)/, '\$1' + name + '\$2');
xml = xml.replace(/(<string name=\"title_activity_main\">)[^<]+(<\/string>)/, '\$1' + name + '\$2');
fs.writeFileSync('android/app/src/main/res/values/strings.xml', xml);
console.log('  appName => ' + name);
"

if [ "$RELEASE" = true ]; then
  echo "[4/5] Building RELEASE APK..."
  echo "       Full log: gradle-build.log"
  cd android && ./gradlew assembleRelease --no-daemon 2>&1 | tee ../gradle-build.log && cd ..
  APK_FILE=$(ls android/app/build/outputs/apk/release/app-release*.apk 2>/dev/null | head -1)
  if [ -n "$APK_FILE" ]; then
    cp "$APK_FILE" "docs/apk/${APP_NAME}-release.apk"
    echo ""
    echo "=== Release APK ready ==="
    ls -lh "docs/apk/${APP_NAME}-release.apk"
    bash scripts/build-gh-pages.sh
  else
    echo ""
    echo "=== ERROR: Build failed ==="
    echo "Check gradle-build.log for the full error."
    echo "Common causes:"
    echo "  • Android SDK missing: npm run setup:android"
    echo "  • JDK version: need 17+ (java -version)"
    echo "  • ARM/Apple Silicon: box64 may need re-run"
    exit 1
  fi
else
  echo "[4/5] Building DEBUG APK..."
  echo "       Full log: gradle-build.log"
  cd android && ./gradlew assembleDebug --no-daemon 2>&1 | tee ../gradle-build.log && cd ..
  APK_FILE=$(ls android/app/build/outputs/apk/debug/app-debug*.apk 2>/dev/null | head -1)
  if [ -n "$APK_FILE" ]; then
    cp "$APK_FILE" "docs/apk/${APP_NAME}.apk"
    echo ""
    echo "=== Debug APK ready ==="
    ls -lh "docs/apk/${APP_NAME}.apk"
    bash scripts/build-gh-pages.sh
  else
    echo ""
    echo "=== ERROR: Build failed ==="
    echo "Check gradle-build.log for the full error."
    echo "Common causes:"
    echo "  • Android SDK missing: npm run setup:android"
    echo "  • JDK version: need 17+ (java -version)"
    echo "  • ARM/Apple Silicon: box64 may need re-run"
    exit 1
  fi
fi
