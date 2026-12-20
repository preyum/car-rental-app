# Trip recording and receipts

[MainActivity](MainActivity.kt) opens [FleetApp](fleet/FleetApp.kt) for sign-in and dispatch. The [fleet guide](fleet/) covers both roles. The offline [TripLog](TripLog.kt) switches between the home screen, trip forms, calculator and receipts.

- [TripEntry](TripEntry.kt) collects the optional customer name and either readings and timestamps or manual totals. It also opens saved pickup and receipt values for correction.
- [Trip](Trip.kt) keeps measured values alongside billable values and evaluates the local 11 pm cutoff.
- [FareCalculatorScreen](FareCalculatorScreen.kt) uses the [fare calculator](fare/) for quotes and confirmation.
- [TripStore](TripStore.kt) saves the active pickup and confirmed receipts with Room. Its unique active slot permits one live trip. Each receipt carries its own tariff and line items.
- [TripHistory](TripHistory.kt) filters completed receipts by date and payment status. It calculates both customer balances with decimal arithmetic before applying the payment filter.
- [DeleteTrip](DeleteTrip.kt) asks for confirmation on the active pickup and receipts. The UI and store both check `ALLOW_PAID_TRIP_DELETION`. The store compares the displayed trip with the saved version and removes the trip and its edits in a single transaction.
- [ReceiptPayment](ReceiptPayment.kt) displays the status and confirms a permanent payment lock. Room migration 2 to 3 adds a flag defaulting to Due. Only `markPaid` can change it. The store checks the receipt revision and records the change atomically.
- [TripAudit](TripAudit.kt) compares the old and new values and shows the most recent edit first. Room migration 1 to 2 keeps existing pickups and receipts. Each edit writes the changed fields and increments the trip revision in the same transaction.
- [UpdateButton](UpdateButton.kt) handles downloads, Android installation settings and cancellation. [MainUpdates](MainUpdates.kt) restricts requests to the main branch and checks the file against the [release manifest](../../../../../../apks/updates.json) and the installed app.
