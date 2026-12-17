# Fare calculation

[FareCalculator.kt](FareCalculator.kt) compares the started-hour and distance extras, applies the larger amount once, then adds the selected night fee and individual charge lines. Inputs use minutes and decimal kilometres. Currency calculations use decimal rupees rounded to paise.

Run `./gradlew :app:testDebugUnitTest --tests dev.triplog.fare.FareCalculatorTest` from the repository root to check the tariff examples.
