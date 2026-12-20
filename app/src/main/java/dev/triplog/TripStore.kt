package dev.triplog

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.triplog.fare.AppliedExtra
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareBreakdown
import dev.triplog.fare.FareCalculator
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

@Database(entities = [StoredTrip::class, StoredEdit::class], version = 3, exportSchema = false)
abstract class TripStore : RoomDatabase() {
    internal abstract fun trips(): TripDao

    suspend fun all(): List<Trip> = trips().all().map { it.toTrip() }

    suspend fun history(tripId: String): List<TripAuditEntry> = trips().history(tripId).map { it.toEntry() }

    suspend fun start(trip: Trip) {
        require(trip.revision == 0 && trip.fare == null)
        trip.validate()
        trips().insert(trip.toRow())
    }

    suspend fun confirm(trip: Trip) {
        require(trip.fare != null)
        trip.validate()
        val row = trip.toRow()
        withTransaction {
            val previous = trips().find(trip.id)
            when {
                previous == null -> {
                    check(trip.isPast && trip.revision == 0) { "This trip has no saved pickup." }
                    trips().insert(row)
                }
                previous.receipt != null -> {
                    check(previous == row.copy(revision = previous.revision)) {
                        "This trip already has a different confirmed fare."
                    }
                }
                else -> {
                    check(!trip.isPast && previous.tariff == row.tariff && previous.revision == trip.revision)
                    // Corrections made to pickup fields at drop-off are also edits.
                    val pickup = previous.toTrip()
                    val changes = tripChanges(pickup, pickup.copy(
                        customerName = trip.customerName, date = trip.date,
                        start = trip.start, startKm = trip.startKm,
                    ))
                    if (changes.isEmpty()) trips().update(row) else recordEdit(row, changes)
                }
            }
        }
    }

    suspend fun delete(trip: Trip) {
        withTransaction {
            val saved = checkNotNull(trips().find(trip.id))
            // Confirming an active pickup can change its state without incrementing its revision.
            check(saved.toTrip() == trip) { "Trip changed. Check the trip again." }
            check(!saved.paid || BuildConfig.ALLOW_PAID_TRIP_DELETION) { "Paid trips cannot be deleted." }
            trips().deleteHistory(trip.id)
            trips().deleteTrip(trip.id)
        }
    }

    suspend fun markPaid(id: String, revision: Int) {
        withTransaction {
            val receipt = checkNotNull(trips().find(id))
            check(receipt.receipt != null)
            if (receipt.paid) return@withTransaction
            check(receipt.revision == revision) { "The receipt changed. Check the fare again." }
            recordEdit(receipt.copy(paid = true), listOf(TripChange("Payment status", "Due", "Paid")))
        }
    }

    suspend fun edit(trip: Trip) {
        trip.validate()
        val row = trip.toRow()
        withTransaction {
            val previous = checkNotNull(trips().find(trip.id))
            check(!previous.paid) { "Paid trips cannot be edited." }
            check(previous.isPast == row.isPast && previous.tariff == row.tariff &&
                previous.activeSlot == row.activeSlot)
            val changes = tripChanges(previous.toTrip(), trip)
            if (changes.isEmpty()) return@withTransaction
            check(previous.revision == trip.revision) { "This trip has been updated. Reopen it to edit." }
            recordEdit(row, changes)
        }
    }

    // The edit and its history must commit together. Compare the revision in the
    // same transaction so an old form can never overwrite a newer correction.
    private suspend fun recordEdit(row: StoredTrip, changes: List<TripChange>) {
        val revision = row.revision + 1
        val fields = JSONArray()
        changes.forEach { fields.put(JSONObject().put("field", it.field).put("before", it.before).put("after", it.after)) }
        trips().insertEdit(StoredEdit(row.id, revision, OffsetDateTime.now().toString(), fields.toString()))
        trips().update(row.copy(revision = revision))
    }

    companion object {
        @Volatile private var instance: TripStore? = null

        internal val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN customerName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE trips ADD COLUMN revision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""
                    CREATE TABLE trip_edits (
                        tripId TEXT NOT NULL, revision INTEGER NOT NULL, editedAt TEXT NOT NULL,
                        changes TEXT NOT NULL, PRIMARY KEY (tripId, revision)
                    )
                """.trimIndent())
            }
        }

        internal val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN paid INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): TripStore = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TripStore::class.java, "trips.db")
                .addMigrations(migration1To2, migration2To3).build().also { instance = it }
        }
    }
}

@Dao
internal interface TripDao {
    @Query("SELECT * FROM trips ORDER BY date DESC, rowid DESC")
    suspend fun all(): List<StoredTrip>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun find(id: String): StoredTrip?

    @Insert suspend fun insert(trip: StoredTrip)
    @Update suspend fun update(trip: StoredTrip)
    @Insert suspend fun insertEdit(edit: StoredEdit)

    @Query("DELETE FROM trip_edits WHERE tripId = :id")
    suspend fun deleteHistory(id: String)

    @Query("DELETE FROM trips WHERE id = :id")
    suspend fun deleteTrip(id: String)

    @Query("SELECT * FROM trip_edits WHERE tripId = :id ORDER BY revision DESC")
    suspend fun history(id: String): List<StoredEdit>
}

@Entity(tableName = "trip_edits", primaryKeys = ["tripId", "revision"])
internal data class StoredEdit(
    val tripId: String,
    val revision: Int,
    val editedAt: String,
    val changes: String,
) {
    fun toEntry(): TripAuditEntry {
        val fields = JSONArray(changes)
        return TripAuditEntry(editedAt, "On this device", List(fields.length()) { index ->
            val item = fields.getJSONObject(index)
            TripChange(item.getString("field"), item.getString("before"), item.getString("after"))
        })
    }
}

private fun Trip.validate() {
    require(!paid) { "Payment can only be recorded from a saved receipt." }
    require(customerName.length <= 160)
    require((startKm?.signum() ?: 0) >= 0 && (endKm?.signum() ?: 0) >= 0)
    if (fare == null) {
        require(!isPast && start != null && startKm != null && end == null && endKm == null)
        require(minutes == null && km == null)
        return
    }
    require(minutes != null && minutes >= 0 && km != null && km.signum() >= 0)
    require((start == null) == (end == null) && (startKm == null) == (endKm == null))
    require(isPast || (start != null && startKm != null))
    require((start == null || !requireNotNull(end).isBefore(start)) && (measuredKm?.signum() ?: 0) >= 0)
    val expected = FareCalculator.calculate(minutes, km, night, fare.charges, rates)
    require(fare.snapshot() == expected.snapshot()) { "The receipt must match the billed trip." }
}

// SQLite permits multiple NULLs in a unique index. Only an active pickup occupies slot 1.
@Entity(tableName = "trips", indices = [Index(value = ["activeSlot"], unique = true)])
internal data class StoredTrip(
    @PrimaryKey val id: String,
    val activeSlot: Int?,
    val isPast: Boolean,
    val date: String,
    val startAt: String?,
    val endAt: String?,
    val startKm: String?,
    val endKm: String?,
    val minutes: Long?,
    val km: String?,
    val night: Boolean,
    val tariff: String,
    val receipt: String?,
    @ColumnInfo(defaultValue = "''") val customerName: String,
    @ColumnInfo(defaultValue = "0") val revision: Int,
    @ColumnInfo(defaultValue = "0") val paid: Boolean,
) {
    fun toTrip() = Trip(
        id = id,
        customerName = customerName,
        revision = revision,
        paid = paid,
        isPast = isPast,
        date = LocalDate.parse(date),
        start = startAt?.let(ZonedDateTime::parse),
        end = endAt?.let(ZonedDateTime::parse),
        startKm = startKm?.toBigDecimal(),
        endKm = endKm?.toBigDecimal(),
        minutes = minutes,
        km = km?.toBigDecimal(),
        night = night,
        rates = JSONObject(tariff).toTariff(),
        fare = receipt?.let { JSONObject(it).toFare() },
    )
}

private fun Trip.toRow() = StoredTrip(
    id = id,
    paid = paid,
    customerName = customerName,
    revision = revision,
    activeSlot = if (fare == null) 1 else null,
    isPast = isPast,
    date = date.toString(),
    startAt = start?.toString(),
    endAt = end?.toString(),
    startKm = startKm?.toPlainString(),
    endKm = endKm?.toPlainString(),
    minutes = minutes,
    km = km?.toPlainString(),
    night = night,
    tariff = rates.snapshot(),
    receipt = fare?.snapshot(),
)

// Store integer paise as strings so JSON never converts large monetary values to doubles.
private fun BigDecimal.paise(): String = movePointRight(2).toBigIntegerExact().toString()
private fun JSONObject.rupees(key: String): BigDecimal = getString(key).toBigDecimal().movePointLeft(2)

private fun Tariff.snapshot() = JSONObject()
    .put("base", base.paise())
    .put("includedHours", includedHours)
    .put("includedKm", includedKm)
    .put("perHour", perHour.paise())
    .put("perKm", perKm.paise())
    .put("nightAmount", nightAmount.paise())
    .toString()

private fun JSONObject.toTariff() = Tariff(
    base = rupees("base"),
    includedHours = getInt("includedHours"),
    includedKm = getInt("includedKm"),
    perHour = rupees("perHour"),
    perKm = rupees("perKm"),
    nightAmount = rupees("nightAmount"),
)

private fun FareBreakdown.snapshot() = JSONObject()
    .put("base", base.paise())
    .put("extraHours", extraHours)
    .put("extraKm", extraKm.toPlainString())
    .put("timeExtra", timeExtra.paise())
    .put("distanceExtra", distanceExtra.paise())
    .put("appliedExtra", appliedExtra.name)
    .put("appliedAmount", appliedAmount.paise())
    .put("night", night.paise())
    .put("total", total.paise())
    .put("charges", JSONArray().apply {
        for (line in charges) {
            put(JSONObject().put("amount", line.amount.paise()).put("reason", line.reason))
        }
    })
    .toString()

private fun JSONObject.toFare(): FareBreakdown {
    val lines = getJSONArray("charges")
    return FareBreakdown(
        base = rupees("base"),
        extraHours = getLong("extraHours"),
        extraKm = getString("extraKm").toBigDecimal(),
        timeExtra = rupees("timeExtra"),
        distanceExtra = rupees("distanceExtra"),
        appliedExtra = AppliedExtra.valueOf(getString("appliedExtra")),
        appliedAmount = rupees("appliedAmount"),
        night = rupees("night"),
        total = rupees("total"),
        charges = List(lines.length()) { index ->
            val line = lines.getJSONObject(index)
            ExtraCharge(line.rupees("amount"), line.getString("reason"))
        },
    )
}
