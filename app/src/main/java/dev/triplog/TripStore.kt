package dev.triplog

import android.content.Context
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
import androidx.room.withTransaction
import dev.triplog.fare.AppliedExtra
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareBreakdown
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

@Database(entities = [StoredTrip::class], version = 1, exportSchema = false)
abstract class TripStore : RoomDatabase() {
    internal abstract fun trips(): TripDao

    suspend fun all(): List<Trip> = trips().all().map { it.toTrip() }

    suspend fun start(trip: Trip) {
        require(!trip.isPast && trip.fare == null && trip.start != null)
        require(trip.startKm != null && trip.startKm.signum() >= 0)
        trips().insert(trip.toRow())
    }

    suspend fun confirm(trip: Trip) {
        require(trip.fare != null && trip.minutes != null && trip.minutes >= 0)
        require(trip.km != null && trip.km.signum() >= 0)
        if (!trip.isPast) {
            require(trip.start != null && trip.end != null && trip.startKm != null && trip.endKm != null)
        }
        require((trip.measuredMinutes ?: 0) >= 0 && (trip.measuredKm?.signum() ?: 0) >= 0)
        val row = trip.toRow()
        withTransaction {
            val previous = trips().find(trip.id)
            when {
                previous == null -> {
                    check(trip.isPast) { "This trip has no saved pickup." }
                    trips().insert(row)
                }
                previous.receipt != null -> {
                    check(previous == row) { "This trip already has a different confirmed fare." }
                }
                else -> {
                    check(!trip.isPast && previous.tariff == row.tariff)
                    trips().update(row)
                }
            }
        }
    }

    companion object {
        @Volatile private var instance: TripStore? = null

        fun get(context: Context): TripStore = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TripStore::class.java, "trips.db")
                .build().also { instance = it }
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
) {
    fun toTrip() = Trip(
        id = id,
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
