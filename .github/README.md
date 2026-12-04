# One Breath

One Breath is a local Android meditation timer and app-use limiter. Choose a guided meditation or set a timer with your own interval chimes. Select the apps you want to pause before opening, set daily or repeat-open limits, and review daily totals on your device.

[Download One Breath for Android 9 and later](https://github.com/ka2le/One-Breath/releases/latest/download/1Breath.apk)

<img src="../docs/screenshots/meditation.png" alt="Guided meditation timer" width="220"> <img src="../docs/screenshots/app-limits.png" alt="Choosing apps and reviewing limits" width="220">

## Installation

Download the APK on your phone, open it and allow installation from your browser if Android asks. The meditation timer works without usage monitoring. To pause selected apps, enable Usage Access and Display over other apps through One Breath’s setup. Notification permission is optional for reminders.

## Build

Open the project in Android Studio with Android SDK 36 installed, or set JAVA_HOME to JDK 21 and run the Gradle wrapper with testDebugUnitTest, lintDebug and assembleDebug. On Windows, build.ps1 runs these tasks and copies the result to dist/1Breath.apk. Local builds use their own development signing key.

## Latest update — 4 December 2026

Android **0.3.1 (4)** includes whole-second guided practice pauses and editing or replacing paused sessions. The full native app retains Block, History, limits and reminders. Original signing identity is preserved.

[Download the latest APK](https://github.com/ka2le/One-Breath/releases/latest/download/1Breath.apk) · [Changes and verification](../docs/RELEASE-2026-12-04.md)
