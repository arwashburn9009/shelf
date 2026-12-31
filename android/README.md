# Shelf for Android

The Shelf audiobook player as a real Android app (Kotlin, Compose, Media3). Same features as the web app, plus:

- A watch, headset or lock screen can start the book again after Shelf was closed or the phone restarted.
- Next/previous on those controls move by chapter.
- Books are played from where they are on the phone, not copied. Don't delete the file after adding it.

## Build
Needs JDK 21, the Android SDK (`ANDROID_HOME`) and Gradle 9.9.

    gradle testDebugUnitTest assembleRelease

The release is signed only when `SHELF_KEYSTORE` and `SHELF_KEYSTORE_PASSWORD` are set. Always use the same key:
Android refuses an update signed with a different one. Raise `versionCode` in `app/build.gradle.kts` for each release.
