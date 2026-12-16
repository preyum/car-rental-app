package dev.triplog.fare

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FareCalculatorTest {
    private val toll = ExtraCharge(BigDecimal("80"), "Toll")
    private val unnamed = ExtraCharge(BigDecimal("50"), "  ")

    @Test fun agreedFareExamples() {
        data class Case(
            val minutes: Long, val km: String, val night: Boolean,
            val charges: List<ExtraCharge>, val total: String, val winner: AppliedExtra,
        )
        val examples = listOf(
            Case(420, "70", false, emptyList(), "1600", AppliedExtra.NONE),
            Case(421, "70", false, emptyList(), "1760", AppliedExtra.TIME),
            Case(540, "75", false, emptyList(), "1920", AppliedExtra.TIME),
            Case(360, "90", true, emptyList(), "2120", AppliedExtra.DISTANCE),
            Case(435, "80", true, listOf(toll, unnamed), "2090", AppliedExtra.TIE),
            Case(435, "75", false, emptyList(), "1760", AppliedExtra.TIME),
            Case(480, "80", false, emptyList(), "1760", AppliedExtra.TIE),
        )
        examples.forEach { case ->
            val fare = FareCalculator.calculate(case.minutes, BigDecimal(case.km), case.night, case.charges)
            assertEquals(case.toString(), 0, BigDecimal(case.total).compareTo(fare.total))
            assertEquals(case.winner, fare.appliedExtra)
        }
    }

    @Test fun enteredKilometresRetainPrecisionAndMoneyRoundsToPaise() {
        val fare = FareCalculator.calculate(0, BigDecimal("70.1003125"), false)
        assertEquals(BigDecimal("0.1003125"), fare.extraKm)
        assertEquals(BigDecimal("1.61"), fare.distanceExtra)
        assertEquals(BigDecimal("1601.61"), fare.total)
    }

    @Test fun amountEditsAndRemovalRecalculateWithoutMutatingThePreviousQuote() {
        val charges = mutableListOf(toll, unnamed)
        fun preview(night: Boolean) = FareCalculator.calculate(435, BigDecimal("80"), night, charges)
        val initial = preview(true)
        assertEquals("Extra charge", initial.charges.last().label)
        charges.removeAt(1)
        assertEquals(0, BigDecimal("2040").compareTo(preview(true).total))
        charges[0] = toll.copy(amount = BigDecimal("80.50"))
        assertEquals(0, BigDecimal("1840.50").compareTo(preview(false).total))
        assertEquals(2, initial.charges.size)
    }

    @Test fun eachStartedExtraHourIsBilledOnce() {
        fun extra(duration: Long) = FareCalculator.calculate(duration, BigDecimal.ZERO, false).extraHours
        assertEquals(0L, extra(419))
        assertEquals(1L, extra(480))
        assertEquals(2L, extra(481))
    }

    @Test fun negativeInputsAndSubPaiseChargeAmountsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { FareCalculator.calculate(-1, BigDecimal.ZERO, false) }
        assertThrows(IllegalArgumentException::class.java) { FareCalculator.calculate(0, BigDecimal("-1"), false) }
        assertThrows(IllegalArgumentException::class.java) { ExtraCharge(BigDecimal("-0.01")) }
        assertThrows(ArithmeticException::class.java) { ExtraCharge(BigDecimal("0.001")) }
    }
}
