# Talia

Phone dialer, contacts, SMS messaging and a web browser for Android.

## Build

Pushing to `main` runs `.github/workflows/build-apk.yml`, which produces a debug and a benchmark APK.

Locally: `gradle :app:assembleDebug` (JDK 17, Gradle 9.3.1).

## Signing

`debug.keystore` is a throwaway test key, committed so that each test build installs over the last one.
It is **not** for Google Play. Release builds read `KEYSTORE_PATH`, `STORE_PASSWORD` and `KEY_PASSWORD`
from the environment (key alias `upload`). Never commit a release key.
