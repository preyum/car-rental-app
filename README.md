# Trip Log for Android

Trip Log is an offline fare calculator for car rental staff. Enter the trip duration and distance, choose whether to apply the night charge, and add tolls or other fees to see an itemised fare.

## APK versions

| Version | Android | What's included | APK |
| --- | --- | --- | --- |
| 0.1 | 8.0+ | Offline fare calculator with itemised time and distance extras, an optional night charge, and editable additional charges. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v0.1-debug.apk) |

Add a row for each new APK version and link directly to its download.

## Build and test

Use JDK 17 or 21 and Android SDK Platform 35. Open the project in Android Studio to configure the SDK, or set `ANDROID_HOME` to your SDK directory.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The build writes the APK to `app/build/outputs/apk/debug/app-debug.apk`.

## Codex skills

The [skills directory](skills/) contains the documentation and pull request review workflows used in this project.

See the [project brief](TRIP_APP_BRIEF.md) for the fare rules and planned trip recording workflow.
