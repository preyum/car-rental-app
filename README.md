# Trip Log for Android

Trip Log is an offline fare calculator for car rental staff. Enter the trip duration and distance, choose whether to apply the night charge, and add tolls or other fees to see an itemised fare.

## APK versions

| Version | Android | What's included | APK |
| --- | --- | --- | --- |
| 0.1 | 8.0+ | Offline fare calculator with itemised time and distance extras, an optional night charge, and editable additional charges. | [Build the debug APK](#build-and-test) |

Add a row for each new APK version. If the APK is published as a GitHub Release asset, link directly to that version's download in the table.

## Build and test

Use JDK 17 or 21 and Android SDK Platform 35. Open the project in Android Studio to configure the SDK, or set `ANDROID_HOME` to your SDK directory.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The build writes the APK to `app/build/outputs/apk/debug/app-debug.apk`.

See the [project brief](TRIP_APP_BRIEF.md) for the fare rules and planned trip recording workflow.
