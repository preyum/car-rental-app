package dev.triplog

import androidx.room.Room
import dev.triplog.fare.AppliedExtra
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareCalculator
import java.math.BigDecimal
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TripStoreTest {
    private val context = RuntimeEnvironment.getApplication()
    private val name = "trip-test-${UUID.randomUUID()}.db"
    private val pickup = ZonedDateTime.parse("2026-12-04T22:30:00+05:30[Asia/Kolkata]")
    private val original = Trip(
        start = pickup,
        date = pickup.toLocalDate(),
        startKm = BigDecimal("20000.25"),
        rates = Tariff(perKm = BigDecimal("17.50")),
    )

    private suspend fun withDatabase(block: suspend (TripStore) -> Unit) {
        val database = Room.databaseBuilder(context, TripStore::class.java, name).build()
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    @Test fun pickupAndItemisedFareSurviveReopeningAndRepeatedConfirmation() = runBlocking {
        withDatabase { database ->
            database.start(original)
            assertTrue(runCatching { database.start(original.copy(id = "second")) }.isFailure)
        }
        withDatabase { database ->
            val resumed = database.all().single()
            assertEquals(pickup, resumed.start)
            assertEquals(original.startKm, resumed.startKm)
            assertEquals(BigDecimal("17.50"), resumed.rates.perKm)
            val charges = listOf(ExtraCharge(BigDecimal("80.25"), "Toll"), ExtraCharge(BigDecimal("50")))
            val km = BigDecimal("78")
            val fare = FareCalculator.calculate(105, km, true, charges, resumed.rates)
            val confirmed = resumed.copy(
                end = pickup.plusMinutes(105),
                endKm = BigDecimal("20082.25"),
                minutes = 105,
                km = km,
                night = true,
                fare = fare,
            )
            database.confirm(confirmed)
            database.confirm(confirmed)
            assertTrue(runCatching { database.confirm(confirmed.copy(km = BigDecimal("82"))) }.isFailure)
        }
        withDatabase { database ->
            val saved = database.all().single()
            assertEquals(BigDecimal("82.00"), saved.measuredKm)
            assertEquals(BigDecimal("78"), saved.km)
            assertEquals(105L, saved.measuredMinutes)
            val receipt = requireNotNull(saved.fare)
            assertEquals(AppliedExtra.DISTANCE, receipt.appliedExtra)
            assertEquals(listOf("Toll", "Extra charge"), receipt.charges.map { it.label })
            assertEquals(BigDecimal("2070.25"), receipt.total)
            database.start(original.copy(id = "next"))
            assertEquals(2, database.all().size)
        }
    }

    @Test fun previousTripCoexistsWithAnActivePickup() = runBlocking {
        withDatabase { database ->
            database.start(original)
            val past = Trip(
                isPast = true,
                date = original.date.minusDays(1),
                minutes = 420,
                km = BigDecimal("70"),
                fare = FareCalculator.calculate(420, BigDecimal("70"), false),
            )
            database.confirm(past)
            database.confirm(past)
            assertEquals(listOf(original.id, past.id), database.all().map { it.id })
        }
    }
}
