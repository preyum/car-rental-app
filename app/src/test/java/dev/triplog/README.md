# Workflow checks

[TripJourneyTest](TripJourneyTest.kt) drives pickup, restart, odometer correction, overrides and historical entry. [TripStoreTest](TripStoreTest.kt) reopens a disk-backed Room database and checks repeated confirmation. [FareScreenTest](FareScreenTest.kt) covers standalone quotes and charge edits.

See the [fare tests](fare/) for pricing edge cases and [fleet tests](fleet/) for the assignment and receipt journey.
