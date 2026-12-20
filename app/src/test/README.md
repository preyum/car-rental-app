# Testing the offline app

Run `./gradlew :app:testDebugUnitTest` from the repository root for the [JVM and Robolectric tests](java/).

## Device walkthrough

1. Enable airplane mode, start a trip at 12,000 km, close the app and reopen it. Check that **Resume trip** shows the original pickup.
2. Try 11,999 km at drop-off and check the validation message. Correct the reading to 12,082 km. For a trip under seven hours, set billable distance to 78 km and turn off the night charge. The fare should be ₹1,728.
3. Confirm and reopen the receipt from history. Verify that it shows 82 km recorded and 78 km billed.
4. Add a previous trip of 7h 15m and 80 km. Enable the night charge, add an ₹80 toll and ₹50 with no reason, and check the ₹2,090 total. Removing the ₹50 line should bring the preview to ₹2,040.
5. Open a receipt, select **Edit trip**, change the customer name and update the distance. Cancel once to verify that no changes are saved. Repeat and save. Check that history still has one entry for that trip and that **Change history** lists the original and corrected values after restarting.
6. On a device with 1.0, record a pickup and a previous trip. Install 1.4 over it and confirm both records are available. With Internet access, tap **Check for updates** and expect the current version notice when 1.4 is still the latest standalone release. Repeat offline and check that retry is available and the recorded trips remain accessible.
7. On a test receipt, select **Mark as paid**, check the amount and choose **Keep due**. Verify that editing remains available. Repeat and confirm. Restart and check the Paid badge, the single Due to Paid history entry and the absence of editing controls.
8. Save trips on two different dates and mark one paid. Check both totals against the receipts. Switch between All, Paid and Due. Select a single date and then both dates. Check the counts, rotate the phone and verify the filters are retained. A due trip should disappear from Due and move its full fare to collected after payment.
9. Use test data. Choose **Delete trip** on an active trip, cancel, then confirm and start a new trip. Repeat on a due receipt. Confirm that paid receipts have no delete option in Fleet, including its offline log. Verify the counts and both totals after reopening the app.
