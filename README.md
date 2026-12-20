# Trip Log for Android

Trip Log records rental trips and calculates itemised fares. **Version 1.4** is the offline trip log on `main`. **2.4-preview** adds owner and rider accounts on `preview/fleet`. You can install both builds on the same phone. Each keeps its own data.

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

## Correct a shared trip

Owners can enter an optional customer name on assignment and use **Edit assignment** to correct the name, locations, scheduled time or notes before pickup. The assigned rider and owner can **Edit pickup** during a ride. On a completed receipt that is still due, choose **Edit trip**, check the revised bill and tap **Save changes**. A current plan is required to edit assignments and completed receipts.

Open **Change history** on an assignment or receipt to see who made each change, when it happened and the previous and new values. Both parties see the same updated fare and split, calculated using the original owner's percentage. If another person saved first, go back, refresh and reopen the trip before correcting it. Update the [server](server/) before using these features on two phones.

## Update Trip Log

Install Fleet 2.4 manually over your older Fleet build to keep demo data. **Check for updates** on the sign-in screen and dashboard accepts only the same edition from the [main release manifest](https://github.com/preyum/car-rental-app/blob/main/apks/updates.json). No Fleet build is published on main yet. The standalone 1.4 app checks for its own updates.

## Record a trip

In the fleet preview, choose **Offline trip log** on the sign-in screen for the standalone workflow. These trips stay on the device and outside the shared fleet.

1. Tap **Start a trip**. Enter the customer's name if known, check the pickup date and time, enter the starting odometer, and tap **Start trip**. If you started driving earlier, enter the original pickup details.
2. At drop-off, tap **Resume trip**. Check the end time and ending odometer, then tap **Review fare**. You can correct the readings or adjust the billable duration and distance while keeping the measurements.
3. Check the night charge, add any tolls or other charges, and tap **Confirm fare**. Reopen the receipt from **Trip history**.

Use **Add previous trip** to record a finished journey. You can enter hours and minutes or use both timestamps, and enter kilometres or use both odometer readings. **Fare calculator** gives a quick quote without saving a trip.

The minimum fare of ₹1,600 includes seven hours and 70 km. The app adds the larger of ₹160 per started extra hour and ₹16 per extra kilometre. A tie counts once. The [project brief](TRIP_APP_BRIEF.md) covers night charges, rounding and worked examples.

## Filter trip history

On Fleet dashboards, owners see customer fares for their fleet and riders see their own trips. Both roles can choose dates beside **Customer fares** or **Completed trips**. The earnings card shows the account’s all-time share. Changing dates leaves open assignments, dispatch and earnings unchanged.

On Home, **Total collected** adds up paid receipts and **Total due** adds up unpaid receipts. Tap **All dates** to choose **Today**, **This month** or a custom range. Both endpoints count. Each receipt belongs to its pickup date or the date entered for a manual trip, even if payment came later.

In **Completed trips** or the offline **Trip history**, tap **Paid** or **Due** to narrow the list. The counts and both totals still cover the selected dates. Tap **All** to see both groups again. Trips in progress and unsaved quotes never count.

## Record a payment

On shared trips, the owner or the assigned rider can confirm payment on a completed receipt. Both accounts see the same status, and change history shows who confirmed it. The original fare and shares stay fixed. If the other person edits the trip first, refresh and check the new total before confirming. For two phones, deploy the updated [fleet service](server/) before recording payments.

New and existing receipts start as **Due**. Open a receipt after confirming the fare or from **Trip history**. Tap **Mark as paid** and check the amount in the warning. **Keep due** cancels without changing the trip. **Confirm paid** permanently locks the trip and the payment status. The receipt and change history stay available. This records a full payment received outside the app.

## Delete a trip

**Fleet** only allows deletion of unpaid trips. Choose **Delete trip** on the open ride or at the bottom of a due receipt. Only the owner can remove an unstarted assignment. The owner or assigned rider can remove an active or due trip. Confirm to remove it from both accounts and recalculate balances and shares. The service and local demo retain the deleted trip and its history for auditing. There is no undo. For two phones, update the [fleet service](server/) first.

The **Offline trip log** inside Fleet also protects paid receipts. Deleting an unpaid offline trip removes its history from the device.

In standalone Trip Log, use **Delete trip** on the active trip card or at the bottom of a receipt in **Trip history**. Check the details and choose **Cancel** to keep the trip or **Delete trip** to remove it permanently. This removes its change history and subtracts the fare from the appropriate home total. Paid receipts can be deleted even though their details and payment status stay locked. Deleting a receipt does not refund a payment.

## Correct a trip

Use **Edit pickup** while a trip is in progress. For a completed trip that is still due, open its receipt in **Trip history** and tap **Edit trip**. Correct the customer name, times, odometer readings or manual totals, then review the billable values, night charge and extras. Saving recalculates the fare on the same receipt. Backing out without saving leaves it unchanged.

Open **Change history** on a corrected receipt to see when each field changed and compare the old and new values. Offline edits are labelled **On this device** because the standalone app has no accounts. Old records start with an empty customer name.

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
