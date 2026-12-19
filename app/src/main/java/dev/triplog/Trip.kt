package dev.triplog

import dev.triplog.fare.FareBreakdown
import dev.triplog.fare.FareCalculator
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

data class Tariff(
    val base: BigDecimal = FareCalculator.base,
    val includedHours: Int = FareCalculator.INCLUDED_HOURS,
    val includedKm: Int = FareCalculator.INCLUDED_KM,
    val perHour: BigDecimal = FareCalculator.perHour,
    val perKm: BigDecimal = FareCalculator.perKm,
    val nightAmount: BigDecimal = FareCalculator.nightAmount,
) : java.io.Serializable

data class Trip(
    val id: String = UUID.randomUUID().toString(),
    val isPast: Boolean = false,
    val date: LocalDate = LocalDate.now(),
    val start: ZonedDateTime? = null,
    val end: ZonedDateTime? = null,
    val startKm: BigDecimal? = null,
    val endKm: BigDecimal? = null,
    val minutes: Long? = null,
    val km: BigDecimal? = null,
    val night: Boolean = false,
    val fare: FareBreakdown? = null,
    val rates: Tariff = Tariff(),
    val customerName: String = "",
    val revision: Int = 0,
    val paid: Boolean = false,
) : java.io.Serializable {
    val measuredMinutes: Long?
        get() = if (start != null && end != null) Duration.between(start, end).toMinutes() else null

    val measuredKm: BigDecimal?
        get() = if (startKm != null && endKm != null) endKm - startKm else null

    fun suggestNight(): Boolean {
        val pickup = start ?: return false
        val cutoff = pickup.toLocalDate().atTime(LocalTime.of(23, 0)).atZone(pickup.zone)
        return pickup.isAfter(cutoff) || end?.isAfter(cutoff) == true
    }
}
