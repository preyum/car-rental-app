# Trip Log for Android

Trip Log lets car rental staff record a trip, calculate the customer’s fare, and reopen the receipt on the same Android phone. The full trip works offline.

## APK versions

| Version | Android | What's included | APK |
| --- | --- | --- | --- |
| 1.4 | 8.0+ | Delete an active trip or any saved receipt after confirmation. | [Download Trip Log 1.4](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.4-debug.apk) |
| 1.3 | 8.0+ | Home totals for collected and due fares, payment filters and date ranges. | [Download Trip Log 1.3](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.3-debug.apk) |
| 1.2 | 8.0+ | Due and Paid badges, confirmation before locking a receipt, and payment history. | [Download Trip Log 1.2](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.2-debug.apk) |
| 1.1 | 8.0+ | Customer names, pickup and receipt edits, change history and in-app updates from main. | [Download Trip Log 1.1](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.1-debug.apk) |
| 2.4-preview | 8.0+ | [Fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with confirmed deletion of unpaid trips and a permanent lock on paid trips. Manual download only. | [Download Fleet 2.4](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.4-preview-debug.apk) |
| 2.3-preview | 8.0+ | [Fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with owner and rider collection totals, payment filters and date ranges. Manual download only. | [Download Fleet 2.3](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.3-preview-debug.apk) |
| 2.2-preview | 8.0+ | [Fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with shared payment status and locked paid receipts. Manual download only. | [Download Fleet 2.2](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.2-preview-debug.apk) |
| 2.1-preview | 8.0+ | [Fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with customer names, assignment and receipt edits, and shared audit history. Manual download only. | [Download Fleet 2.1](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.1-preview-debug.apk) |
| 2.0-preview | 8.0+ | [Separate fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with owner and rider views, assignments, plans, and shared fares. | [Download fleet debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.0-preview-debug.apk) |
| 1.0 | 8.0+ | Live pickup and drop-off, restart recovery, previous trips, billable overrides, and saved receipts. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.0-debug.apk) |
| 0.1 | 8.0+ | Offline fare calculator with itemised time and distance extras, an optional night charge, and editable additional charges. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v0.1-debug.apk) |

## Update Trip Log

On 1.0 or earlier, install 1.4 once from the table over the existing app. Keep the old app installed so Android can preserve the local database.

From 1.1 onward, tap **Check for updates** on the home screen. The app checks the [release manifest](apks/updates.json) on `main`, downloads a newer matching APK and verifies it. If Android asks, allow installs from Trip Log, return to the app and approve the update. Trip records stay on the phone. The standalone app only needs Internet access for this check. Preview downloads in the table are excluded from automatic updates.

## Record a trip

1. Tap **Start a trip**. Enter the customer's name if known, check the pickup date and time, enter the starting odometer, and tap **Start trip**. If you started driving earlier, enter the original pickup details.
2. At drop-off, tap **Resume trip**. Check the end time and ending odometer, then tap **Review fare**. You can correct the readings or adjust the billable duration and distance while keeping the measurements.
3. Check the night charge, add any tolls or other charges, and tap **Confirm fare**. Reopen the receipt from **Trip history**.

Use **Add previous trip** to record a finished journey. You can enter hours and minutes or use both timestamps, and enter kilometres or use both odometer readings. **Fare calculator** gives a quick quote without saving a trip.

The minimum fare of ₹1,600 includes seven hours and 70 km. The app adds the larger of ₹160 per started extra hour and ₹16 per extra kilometre. A tie counts once. The [project brief](TRIP_APP_BRIEF.md) covers night charges, rounding and worked examples.

## Filter trip history

On Home, **Total collected** adds up paid receipts and **Total due** adds up unpaid receipts. Tap **All dates** to choose **Today**, **This month** or a custom range. Both endpoints count. Each receipt belongs to its pickup date or the date entered for a manual trip, even if payment came later.

In **Trip history**, tap **Paid** or **Due** to narrow the list. The counts and both totals still cover the selected dates. Tap **All** to see both groups again. Trips in progress and unsaved quotes never count.

## Record a payment

New and existing receipts start as **Due**. Open a receipt after confirming the fare or from **Trip history**. Tap **Mark as paid** and check the amount in the warning. **Keep due** cancels without changing the trip. **Confirm paid** permanently locks the trip and the payment status. The receipt and change history stay available. This records a full payment received outside the app.

## Delete a trip

In standalone Trip Log, use **Delete trip** on the active trip card or at the bottom of a receipt in **Trip history**. Check the details and choose **Cancel** to keep the trip or **Delete trip** to remove it permanently. This removes its change history and subtracts the fare from the appropriate home total. Paid receipts can be deleted even though their details and payment status stay locked. Deleting a receipt does not refund a payment.

## Correct a trip

Use **Edit pickup** while a trip is in progress. For a completed trip that is still due, open its receipt in **Trip history** and tap **Edit trip**. Correct the customer name, times, odometer readings or manual totals, then review the billable values, night charge and extras. Saving recalculates the fare on the same receipt. Backing out without saving leaves it unchanged.

Open **Change history** on a corrected receipt to see when each field changed and compare the old and new values. Offline edits are labelled **On this device** because the standalone app has no accounts. Old records start with an empty customer name.

## Build and test

Use JDK 17 or 21 and Android SDK Platform 35. Open the project in Android Studio to configure the SDK, or set `ANDROID_HOME` to your SDK directory.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

The build writes the APK to `app/build/outputs/apk/debug/app-debug.apk`. See the [Android module](app/) for source locations, the [test guide](app/src/test/) for verification steps and the [APK guide](apks/) to prepare an update.

## Codex skills

The [skills directory](skills/) contains the documentation and pull request review workflows used in this project.
