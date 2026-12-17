# Trip recording and receipts

[MainActivity](MainActivity.kt) opens [FleetApp](fleet/FleetApp.kt) for sign-in and dispatch. The [fleet guide](fleet/) covers both roles. The offline [TripLog](TripLog.kt) switches between the home screen, trip forms, calculator and receipts.

- [TripEntry](TripEntry.kt) collects either readings and timestamps or manual totals.
- [Trip](Trip.kt) keeps measured values alongside billable values and evaluates the local 11 pm cutoff.
- [FareCalculatorScreen](FareCalculatorScreen.kt) uses the [fare calculator](fare/) for quotes and confirmation.
- [TripStore](TripStore.kt) saves the active pickup and confirmed receipts with Room. Its unique active slot permits one live trip. Each receipt carries its own tariff and line items.
