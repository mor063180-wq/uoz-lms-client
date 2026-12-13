#!/usr/bin/env bash
# All build logic lives here so it can be updated without touching
# .github/workflows/build.yml (which stays a thin, stable wrapper).
set -euo pipefail
gradle testDebugUnitTest
gradle assembleRelease
echo "$KEYSTORE_BASE64" | base64 -d > /tmp/signing.keystore
APK=$(ls app/build/outputs/apk/release/*.apk | head -1)
"$ANDROID_HOME/build-tools/35.0.0/apksigner" sign --ks /tmp/signing.keystore \
  --ks-pass pass:lmsclient --key-pass pass:lmsclient --out lms-client.apk "$APK"
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs lms-client.apk

# Publish a GitHub Release with the APK attached (public download, no
# sign-in needed). Needs GH_TOKEN from the workflow; skipped without it.
if [ -n "${GH_TOKEN:-}" ]; then
  VERSION=$(grep -o 'versionName = "[^"]*"' app/build.gradle.kts | head -1 | cut -d'"' -f2)
  gh release create "v$VERSION" lms-client.apk \
    --title "lms-client v$VERSION" \
    --notes "Signed APK build from main (${GITHUB_SHA:-local})." \
    || gh release upload "v$VERSION" lms-client.apk --clobber
else
  echo "Release publish skipped (no GH_TOKEN)"
fi

# Publish the signed APK to the apk-dist branch so it can be downloaded
# without a signed-in browser (Actions artifacts require sign-in).
# Non-fatal: the artifact upload still happens if this is not permitted.
(
  cp lms-client.apk /tmp/lms-client.apk
  git config user.name "github-actions[bot]"
  git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
  git checkout --orphan apk-dist
  git rm -rf . >/dev/null 2>&1 || true
  cp /tmp/lms-client.apk lms-client.apk
  git add -f lms-client.apk
  git commit -m "APK build ${GITHUB_SHA:-local}"
  git push -f origin apk-dist
) || echo "APK publish to apk-dist skipped (not permitted)"
