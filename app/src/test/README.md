# Testing the offline app

Run `./gradlew :app:testDebugUnitTest` from the repository root for the [JVM and Robolectric tests](java/).

## Device walkthrough

1. Enable airplane mode, start a trip at 12,000 km, close the app and reopen it. Check that **Resume trip** shows the original pickup.
2. Try 11,999 km at drop-off and check the validation message. Correct the reading to 12,082 km. For a trip under seven hours, set billable distance to 78 km and turn off the night charge. The fare should be ₹1,728.
3. Confirm and reopen the receipt from history. Verify that it shows 82 km recorded and 78 km billed.
4. Add a previous trip of 7h 15m and 80 km. Enable the night charge, add an ₹80 toll and ₹50 with no reason, and check the ₹2,090 total. Removing the ₹50 line should bring the preview to ₹2,040.
