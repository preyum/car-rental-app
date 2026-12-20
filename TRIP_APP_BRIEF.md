# Rental Trip Log for Android

**Version 1.4.** One employee uses one Android phone to record a rental trip, calculate an itemised customer fare, and look it up later. The active pickup and confirmed receipts are stored locally and survive closing the app.

## Deletion in 1.4

Standalone users can delete the active pickup or any confirmed receipt, including paid receipts. Show the trip details and an irreversible deletion warning first. Remove the trip and its change history together. Keep paid receipts locked against edits.

## History and balances in 1.3

Home shows collected and due customer fares across completed trips. Filter by pickup date or manual trip date, including the first and last day. All dates is the default. The payment filter changes only the visible receipts. Calculate both balances from the current receipts without storing duplicate totals.

## Payment status in 1.2

Completed trips default to Due, including receipts from earlier versions. Show the status in history and on the receipt. Confirming payment displays the full amount and a warning that the trip cannot be edited afterward. Cancellation leaves the receipt unchanged. Confirmation changes Due to Paid, locks the receipt against further edits and appends one timestamped history entry. Keep the lock across restarts and reject stale drafts. The app records payments without collecting money.

## Corrections and updates in 1.1

- Enter an optional customer name of up to 160 characters. Earlier trips migrate with a blank name. Show the name alongside pickup details, history and the receipt.
- Correct an active pickup or reopen a completed live or previous trip. Keep the trip ID and original tariff. Prefill recorded readings, billing overrides, additional charges and the night choice. Review the recalculated amount before saving.
- Record each correction with its time and old and new values in the same transaction. Cancelled edits and unchanged values add no events. Offline records identify the device as the source. Stale drafts cannot overwrite newer edits.
- Keep recording available offline. A manual update check downloads only a newer, matching, verified APK published on `main`. Android handles installation approval. See the [update guide](README.md#update-trip-log).

## Fare agreement

The minimum fare is ₹1,600 and includes 7 hours and 70 km. Calculate both extras at **₹160 for each started hour beyond 7 hours** and **₹16 per kilometre beyond 70 km**. Add the larger extra to the base fare. Count a tie once. Then add the night charge, if selected, and all additional charges.

Every live and past trip has a visible **Night charge ₹200 — Yes / No** choice. A trip starting after 11 pm or continuing past 11 pm local time starts with Yes suggested. A trip ending at exactly 11 pm does not trigger that suggestion. A fresh pickup after midnight also qualifies, even if the trip never crossed 11 pm. Until a morning cutoff is agreed, the employee decides for a fresh early-morning pickup. The employee can change the choice before confirmation. Yes adds ₹200 once for the whole trip.

Either trip flow accepts any number of additional charges. Each has an amount and an optional reason, such as “Toll” or “Parking”. Display a blank reason as “Extra charge”. Allow editing and removal before confirmation.

## User journey and screens

| Screen | What the employee does |
| --- | --- |
| **Home and history** | Start a trip, resume the active one, add a previous trip, or open a confirmed fare. Show the pickup date and time on the active trip so the employee can recognise it. |
| **Live trip · Start** | At pickup, confirm the prefilled local date and time, enter the starting odometer, and tap **Start trip**. If already driving, use the same screen and enter the original pickup time and reading manually. Save immediately. |
| **Live trip · Finish** | At the actual drop-off, tap **Resume trip**, confirm the end date and time and enter the end odometer. Show elapsed hours and minutes and distance travelled. Allow corrections. If the amount to bill uses different km or duration, keep those values alongside the recorded measurements. |
| **Add previous trip** | Enter the start and end dates and times and the odometer readings manually when known. Calculate hours and km from each available pair. The employee can also enter km and hours/minutes directly when only totals are known. Require a trip date and enough information to establish both billable totals. |
| **Fare preview and saved detail** | Review billable hours and km, the base fare, which extra applies and why, the night choice, and each additional charge. Show the revised total as inputs change. Confirm once to save. Opening the trip in history shows the same itemised fare. |

## Data on the phone

Use a Room database on the device. Store money in paise and duration in minutes. Store timestamps with enough local time-zone information to display the times the employee entered and evaluate the local 11 pm rule.

| Record | Fields to retain |
| --- | --- |
| Trip | ID, trip date, live or previous entry, active or confirmed status, and the tariff in effect at entry. |
| Measurements | Available pickup and drop-off timestamps and odometer readings, plus any manually entered distance and duration. Preserve measured values when the employee overrides billable km or minutes. |
| Charges | The employee’s night selection and each additional charge’s amount and optional reason. |
| Confirmed fare | Billable km and minutes, base, time and distance extras considered, applied extra, night amount, additional charge lines and total. Save the breakdown with the trip so a later app or tariff change preserves the original quote. |

## Acceptance criteria

- **Delete a trip.** Cancel to keep all data. Confirm to remove only the selected trip and its history, update the balances and free an active pickup slot if needed. Refuse a stale confirmation if the trip changed. The deletion survives a restart.

- **History filters.** With a paid ₹1,600 trip yesterday and a due ₹1,760 trip today, Today shows ₹0 collected and ₹1,760 due. Selecting Paid shows no matches and keeps both balances. Extend the dates to include yesterday and confirm payment for today’s trip. The two days now show ₹3,360 collected and ₹0 due.

| Billable duration | Billable distance | Other charges | Expected fare |
| --- | ---: | --- | ---: |
| 7h | 70 km | None | ₹1,600 |
| 7h 1m | 70 km | None | ₹1,760 |
| 9h | 75 km | None | ₹1,920 |
| 6h | 90 km | Night | ₹2,120 |
| 7h 15m | 80 km | Night, ₹80 toll, ₹50 unnamed | ₹2,090 |
| 7h 15m | 75 km | None | ₹1,760 |
| 8h | 80 km | None | ₹1,760 |

- **Pickup and recovery.** Start a trip in airplane mode, close the app, and reopen it. Resume the same trip with its pickup details intact. Finish and confirm it offline.
- **Missed start.** At 11 am enter a 9 am pickup and 12,000 km starting reading. Finish at 4 pm with 12,070 km. The preview shows 7 hours and 70 km and a ₹1,600 fare with night and additional charges off.
- **Previous trip.** Enter 10:30 pm to 12:15 am the next day and readings of 20,000 and 20,082 km. See 1h 45m and 82 km. Change billable km to 78 and retain the original 82. A separate date-only trip with 78 km and 1h 45m entered directly also produces a preview.
- **Corrections.** A drop-off before pickup or a lower ending odometer identifies the field to fix and prevents confirmation. Fixing the field recalculates the preview.
- **Night choice.** A daytime pickup ending exactly at 11 pm has no automatic surcharge. Ending at 11:01 pm suggests Yes. A fresh 2 am pickup allows Yes and No. Toggling changes the total by exactly ₹200. History retains the final choice.
- **Additional charges and ties.** Both the toll and the unnamed line appear on the receipt. Removing the ₹50 line reduces the total by ₹50. When both extras are equal, the breakdown charges the common amount once.
- **Confirmation and history.** Repeated taps on Confirm save one completed trip. Reopen it offline after restarting the app and see the same total and line items.

## Assumptions and scope

One phone has at most one active live trip. A late start assumes the employee can supply the original pickup details. When only totals are available, the previous-trip form can record them. Time rounding applies only to the extra time for billing. Keep the actual duration in minutes. Preserve entered distance precision when calculating the kilometre extra and round money to paise.

The standalone app uses manual odometer entry and a fixed tariff. The Kotlin app uses Jetpack Compose and Room. Trip logging runs offline without a hosted service or paid API. Custom rates, camera recognition, account management and payment collection are outside the standalone edition.

## Verification

Run the [Android checks](README.md#build-and-test) and use the [device walkthrough](app/src/test/README.md) to verify offline recovery, corrections and history. The [version table](README.md#apk-versions) links to the debug builds.
