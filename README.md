# Trip Log for Android

Trip Log records rental trips and calculates itemised fares. **Version 1.0** is the offline trip log on `main`. **2.0-preview** adds owner and rider accounts on `preview/fleet`. You can install both builds on the same phone. Each keeps its own data.

## APK versions

| Version | Android | What's included | APK |
| --- | --- | --- | --- |
| 2.0-preview | 8.0+ | [Separate fleet preview](https://github.com/preyum/car-rental-app/tree/preview/fleet#try-both-roles-on-one-phone) with owner and rider views, assignments, plans, and shared fares. | [Download fleet debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/preview/fleet/apks/trip-log-v2.0-preview-debug.apk) |
| 1.0 | 8.0+ | Live pickup and drop-off, restart recovery, previous trips, billable overrides, and saved receipts. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v1.0-debug.apk) |
| 0.1 | 8.0+ | Offline fare calculator with itemised time and distance extras, an optional night charge, and editable additional charges. | [Download debug APK](https://github.com/preyum/car-rental-app/raw/refs/heads/main/apks/trip-log-v0.1-debug.apk) |

## Try both roles on one phone

The fleet preview starts in a local demo. It shows a six-digit code on the device so you can try sign-in without sending an SMS. Use two different test numbers with country codes.

1. **Owner** — Enter a number such as `+919000000001`, tap **Get demo code**, enter the code shown, and tap **Verify and sign in**. A previously unknown number creates an owner account.
2. On **Fleet overview**, tap **Choose a plan**, select monthly, quarterly, or yearly, then tap **Activate plan**. Plans track access and expiry. Activation and renewal are free in this preview.
3. In the local demo, **Add rider** creates the rider account directly. Save a name and a second number, such as `+919000000002`, before signing in with that number. Tap **Assign trip**, choose the rider, enter the pickup and destination, and confirm the scheduled time.
4. **Rider** — Sign out and sign back in with the rider’s number and a new code. Allow notifications to receive assignment alerts. Open **My rides**, tap **Start ride**, and record pickup. Tap **Finish ride** at drop-off, review the fare, and confirm it.
5. Open the completed trip, then sign out and return as the owner. Both accounts show the same customer fare and the two shares.

For a simple check, bill 8 hours and 80 km with night and other charges off. Time and distance each add ₹160, so the tie counts once. The ₹1,760 fare yields ₹176 for the owner and ₹1,584 for the rider. The owner can change the default 10% under **Share**. Each assignment keeps the percentage in effect when the owner created it.

## Connect two phones

For real SMS sign-in and shared trips, host the [fleet service](server/README.md) with HTTPS, persistent SQLite storage, and an SMS gateway. Select **Connect to server** on each phone and enter the same HTTPS base URL. Network access is required for server operations. Demo accounts and trips stay on their original phone.

1. **Owner** — Sign in using **Send SMS code**, activate a plan, and tap **Add rider**. Enter the rider’s name and mobile number. The invitation appears under **Pending invitations**, where you can withdraw it with **Cancel invitation**.
2. **Rider** — Verify the invited mobile number on your phone. If you already signed in and have never activated an owner plan, tap **Refresh**. Under **Fleet invitations**, check the inviting fleet and select **Join fleet** or **Decline**. Activating your own owner plan clears incoming invitations.
3. **Owner** — After the rider joins, refresh the dashboard. The rider is now available under **Assign trip**. Only riders who have accepted can receive assignments.

Tap **Refresh** to check assignments immediately. Android schedules periodic checks for signed-in riders and may delay background notifications. The server also supports an optional assignment SMS webhook. Hosting and SMS charges depend on the operator’s providers. The preview records fare shares and subscription periods without collecting or transferring money.

**Sign out** clears the session on that phone immediately and asks the server to revoke its token. Other devices stay signed in. If the server cannot confirm revocation, the app shows a warning because the token may still be valid on the server.

## Record a trip

In the fleet preview, choose **Offline trip log** on the sign-in screen for the standalone workflow. These trips stay on the device and outside the shared fleet.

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
python3 -B -m unittest discover -s server -v
```

The build writes the APK to `app/build/outputs/apk/debug/app-debug.apk`. See the [Android module](app/) for source locations and the [test guide](app/src/test/) for offline verification. The [fleet client guide](app/src/main/java/dev/triplog/fleet/) and [fleet tests](app/src/test/java/dev/triplog/fleet/) cover the account-based workflow. The [HTTPS integration test](integration/) runs the Android client against a temporary local server with simulated SMS delivery.

## Codex skills

The [skills directory](skills/) contains the documentation and pull request review workflows used in this project.
