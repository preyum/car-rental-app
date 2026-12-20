package dev.triplog

import androidx.room.Room
import dev.triplog.fare.AppliedExtra
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareCalculator
import java.math.BigDecimal
import java.time.OffsetDateTime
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
        val database = Room.databaseBuilder(context, TripStore::class.java, name)
            .addMigrations(TripStore.migration1To2, TripStore.migration2To3).build()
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

    @Test fun paidReceiptCannotBeReopenedOrOverwrittenFromAnOldDraft() = runBlocking {
        val due = Trip(isPast = true, minutes = 420, km = BigDecimal("70"),
            fare = FareCalculator.calculate(420, BigDecimal("70"), false))
        withDatabase { db ->
            db.start(original)
            assertTrue(runCatching { db.markPaid(original.id, 0) }.isFailure)
            assertTrue(runCatching { db.confirm(due.copy(paid = true)) }.isFailure)
            db.confirm(due)
            db.edit(due.copy(customerName = "Asha"))
            assertTrue(runCatching { db.markPaid(due.id, 0) }.isFailure)
            val saved = db.all().single { it.id == due.id }
            assertTrue(!saved.paid)
            db.markPaid(due.id, saved.revision)
            db.markPaid(due.id, saved.revision)
            assertTrue(runCatching { db.edit(saved.copy(customerName = "Different")) }.isFailure)
        }
        withDatabase { db ->
            val paid = db.all().single { it.id == due.id }
            assertTrue(paid.paid)
            assertEquals("Asha", paid.customerName)
            assertEquals(2, paid.revision)
            assertTrue(runCatching { db.edit(paid.copy(paid = false, customerName = "Changed")) }.isFailure)
            assertTrue(runCatching { db.confirm(paid.copy(paid = false)) }.isFailure)
            assertEquals(TripChange("Payment status", "Due", "Paid"), db.history(due.id).first().changes.single())
        }
    }

    @Test fun deletionChecksLatestTripAndOnlyRemovesItsOwnHistory() = runBlocking {
        val due = Trip(isPast = true, minutes = 420, km = BigDecimal("70"),
            fare = FareCalculator.calculate(420, BigDecimal("70"), false))
        withDatabase { db ->
            db.start(original)
            db.confirm(due)
            db.edit(due.copy(customerName = "Asha"))
            assertTrue(runCatching { db.delete(due) }.isFailure)
            val updated = db.all().single { it.id == due.id }
            db.markPaid(updated.id, updated.revision)
            assertTrue(runCatching { db.delete(updated) }.isFailure)
            val paid = db.all().single { it.id == due.id }
            assertTrue(runCatching { db.delete(paid) }.isFailure)
            assertTrue(runCatching { db.delete(paid.copy(paid = false)) }.isFailure)
            assertEquals(2, db.history(paid.id).size)
        }
        withDatabase { db ->
            val pickup = db.all().single { it.id == original.id }
            db.confirm(pickup.copy(end = pickup.start!!.plusHours(7), endKm = pickup.startKm!! + BigDecimal("70"),
                minutes = 420, km = BigDecimal("70"), fare = FareCalculator.calculate(420, BigDecimal("70"), false, rates = pickup.rates)))
            assertTrue(runCatching { db.delete(pickup) }.isFailure)
            db.delete(db.all().single { it.id == original.id })
            assertTrue(db.all().single().paid)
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

    @Test fun v1UpgradePreservesAnActivePickupAndPreviousReceiptAndAllowsEdits() = runBlocking {
        // Use the original v1 column types and JSON payloads instead of writing
        // through the current model, which would hide incompatible migrations.
        val tariff = """{"base":"160000","includedHours":7,"includedKm":70,"perHour":"16000","perKm":"1600","nightAmount":"20000"}"""
        val receipt = """{"base":"160000","extraHours":0,"extraKm":"0","timeExtra":"0","distanceExtra":"0","appliedExtra":"NONE","appliedAmount":"0","night":"0","total":"168000","charges":[{"amount":"8000","reason":"Toll"}]}"""
        context.openOrCreateDatabase(name, 0, null).use { db ->
            db.execSQL("""
                CREATE TABLE trips (
                    id TEXT NOT NULL, activeSlot INTEGER, isPast INTEGER NOT NULL, date TEXT NOT NULL,
                    startAt TEXT, endAt TEXT, startKm TEXT, endKm TEXT, minutes INTEGER, km TEXT,
                    night INTEGER NOT NULL, tariff TEXT NOT NULL, receipt TEXT, PRIMARY KEY(id)
                )
            """.trimIndent())
            db.execSQL("CREATE UNIQUE INDEX index_trips_activeSlot ON trips (activeSlot)")
            db.execSQL("INSERT INTO trips VALUES ('active',1,0,'2026-12-04',?,NULL,'20000.25',NULL,NULL,NULL,0,?,NULL)",
                arrayOf(pickup.toString(), tariff))
            db.execSQL("INSERT INTO trips VALUES ('past',NULL,1,'2026-12-03',NULL,NULL,NULL,NULL,420,'70',0,?,?)",
                arrayOf(tariff, receipt))
            db.version = 1
        }
        withDatabase { db ->
            val (active, past) = db.all()
            assertEquals("", active.customerName)
            assertEquals(pickup, active.start)
            assertEquals(original.startKm, active.startKm)
            assertEquals("Toll", past.fare?.charges?.single()?.label)
            assertEquals(BigDecimal("1680.00"), past.fare?.total)
            assertEquals(0, past.revision)
            assertTrue(!past.paid)
            assertTrue(db.history(past.id).isEmpty())
            db.edit(past.copy(customerName = "Mira"))
            db.edit(active.copy(customerName = "Anil", startKm = BigDecimal("20005")))
            assertTrue(runCatching { db.start(original) }.isFailure)
        }
        withDatabase { db ->
            val (active, past) = db.all()
            assertEquals("Mira", past.customerName)
            assertEquals("Anil", active.customerName)
            assertEquals(BigDecimal("20005"), active.startKm)
            assertEquals(TripChange("Customer name", "", "Mira"), db.history(past.id).single().changes.single())
            assertEquals(2, db.history(active.id).single().changes.size)
        }
    }

    @Test fun editsUseSavedRatesRejectStaleDraftsAndAppendChangesOnce() = runBlocking {
        withDatabase { db ->
            db.start(original)
            val first = original.copy(
                customerName = "Anu", end = pickup.plusMinutes(60), endKm = BigDecimal("20100"),
                minutes = 60, km = BigDecimal("80"),
                fare = FareCalculator.calculate(60, BigDecimal("80"), false, rates = original.rates),
            )
            db.confirm(first)
            db.confirm(first)
            val saved = db.all().single()
            assertEquals("Anu", db.history(first.id).single().changes.single().after)
            val updated = saved.copy(
                km = BigDecimal("90"),
                fare = FareCalculator.calculate(60, BigDecimal("90"), false, rates = saved.rates),
            )
            assertTrue(runCatching { db.edit(saved.copy(km = BigDecimal("90"))) }.isFailure)
            db.edit(updated)
            db.edit(updated)
            assertTrue(runCatching { db.edit(saved.copy(customerName = "Stale")) }.isFailure)
            assertTrue(runCatching { db.edit(updated.copy(rates = Tariff())) }.isFailure)
            db.edit(db.all().single())
        }
        withDatabase { db ->
            val trip = db.all().single()
            assertEquals("Anu", trip.customerName)
            assertEquals(2, trip.revision)
            assertEquals(BigDecimal("1950.00"), trip.fare?.total)
            val edits = db.history(trip.id)
            assertEquals(2, edits.size)
            OffsetDateTime.parse(edits.first().editedAt)
            assertEquals(TripChange("Total fare", "₹1775.00", "₹1950.00"), edits.first().changes.last())
        }
    }
}
