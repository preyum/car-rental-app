# Workflow checks

[TripJourneyTest](TripJourneyTest.kt) drives pickup, restart, odometer correction, billing overrides, customer names, saved trip edits, date selection, rotation and balance changes after payment. [TripHistoryTest](TripHistoryTest.kt) checks inclusive date ranges, payment counts, empty results and paise. [TripStoreTest](TripStoreTest.kt) checks the 1.0 database migration, repeated confirmation, original prices, permanent payment locks and concurrent drafts. [FareScreenTest](FareScreenTest.kt) covers standalone quotes and charge edits.

[MainUpdatesTest](MainUpdatesTest.kt) uses simulated HTTPS responses to verify main-only downloads, version and package selection, checksum and signer checks, cancellation, cache reuse and installer file access. See the [device walkthrough](../../../README.md#device-walkthrough) for Android installation checks.

See the [fare tests](fare/) for pricing edge cases and [fleet tests](fleet/) for the assignment and receipt journey.
