# Trip Log for Android

Trip Log lets car rental staff record a trip, calculate the customer’s fare, and reopen the receipt on the same Android phone. The full trip works offline.

## APK versions

| Version | Android | What's included | APK |
| --- | --- | --- | --- |
| 2.0-preview | 8.0+ | [Separate fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with owner and rider views, assignments, plans, and shared fares. | [Download fleet debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.0-preview-debug.apk) |
| 1.0 | 8.0+ | Live pickup and drop-off, restart recovery, previous trips, billable overrides, and saved receipts. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.0-debug.apk) |
| 0.1 | 8.0+ | Offline fare calculator with itemised time and distance extras, an optional night charge, and editable additional charges. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v0.1-debug.apk) |

## Record a trip

1. Tap **Start a trip**. Check the pickup date and time, enter the starting odometer, and tap **Start trip**. If you started driving earlier, enter the original pickup details.
2. At drop-off, tap **Resume trip**. Check the end time and ending odometer, then tap **Review fare**. You can correct the readings or adjust the billable duration and distance while keeping the measurements.
3. Check the night charge, add any tolls or other charges, and tap **Confirm fare**. Reopen the receipt from **Trip history**.

Use **Add previous trip** to record a finished journey. You can enter hours and minutes or use both timestamps, and enter kilometres or use both odometer readings. **Fare calculator** gives a quick quote without saving a trip.

The minimum fare of ₹1,600 includes seven hours and 70 km. The app adds the larger of ₹160 per started extra hour and ₹16 per extra kilometre. A tie counts once. The [project brief](TRIP_APP_BRIEF.md) covers night charges, rounding and worked examples.

## Build and test

Use JDK 17 or 21 and Android SDK Platform 35. Open the project in Android Studio to configure the SDK, or set `ANDROID_HOME` to your SDK directory.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

The build writes the APK to `app/build/outputs/apk/debug/app-debug.apk`. See the [Android module](app/) for source locations and the [test guide](app/src/test/) for verification steps.

## Codex skills

The [skills directory](skills/) contains the documentation and pull request review workflows used in this project.
