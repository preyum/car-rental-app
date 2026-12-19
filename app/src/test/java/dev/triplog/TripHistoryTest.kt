package dev.triplog

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TripHistoryTest {
    private data class Receipt(val date: LocalDate, val paid: Boolean, val amount: BigDecimal)
    private val from = LocalDate.of(2028, 2, 29)
    private val to = from.plusDays(1)
    private val receipts = listOf(
        Receipt(from.minusDays(1), true, BigDecimal("500")),
        Receipt(from, true, BigDecimal("1600.15")),
        Receipt(to, false, BigDecimal("1900.75")),
        Receipt(to, true, BigDecimal("1600.86")),
        Receipt(to.plusDays(1), false, BigDecimal("400")),
    )
    private fun HistoryFilter.summary() = summarize(receipts, Receipt::date, Receipt::paid, Receipt::amount)

    @Test fun endpointsAreInclusiveAndStatusOnlyNarrowsDisplayedTrips() {
        val filter = HistoryFilter(dates = TripDates(from, to))
        for (status in PaymentFilter.entries) {
            val result = filter.copy(payment = status).summary()
            assertEquals(BigDecimal("3201.01"), result.collected)
            assertEquals(BigDecimal("1900.75"), result.due)
            assertEquals(2, result.paidCount)
            assertEquals(1, result.dueCount)
            val expected = when (status) {
                PaymentFilter.ALL -> listOf(1, 2, 3)
                PaymentFilter.PAID -> listOf(1, 3)
                PaymentFilter.DUE -> listOf(2)
            }
            assertEquals(expected.map { receipts[it] }, result.visible)
        }
    }

    @Test fun supportsSingleDayEmptyRangeAndAllDates() {
        assertEquals(receipts, HistoryFilter().summary().visible)
        val empty = from.minusDays(2)
        assertEquals(HistorySummary<Receipt>(emptyList(), BigDecimal.ZERO, BigDecimal.ZERO, 0, 0),
            HistoryFilter(dates = TripDates(empty, empty)).summary())
        assertEquals(listOf(receipts[1]), HistoryFilter(dates = TripDates(from, from)).summary().visible)
    }
}
