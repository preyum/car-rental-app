package dev.triplog.fare

import dev.triplog.Tariff
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode

data class ExtraCharge(val amount: BigDecimal, val reason: String = "") : Serializable {
    init {
        require(amount.signum() >= 0)
        amount.setScale(2, RoundingMode.UNNECESSARY)
    }

    val label: String get() = reason.trim().ifEmpty { "Extra charge" }
}

enum class AppliedExtra { NONE, TIME, DISTANCE, TIE }

data class FareBreakdown(
    val base: BigDecimal,
    val extraHours: Long,
    val extraKm: BigDecimal,
    val timeExtra: BigDecimal,
    val distanceExtra: BigDecimal,
    val night: BigDecimal,
    val charges: List<ExtraCharge>,
    val appliedExtra: AppliedExtra = when {
        timeExtra.signum() == 0 && distanceExtra.signum() == 0 -> AppliedExtra.NONE
        timeExtra > distanceExtra -> AppliedExtra.TIME
        distanceExtra > timeExtra -> AppliedExtra.DISTANCE
        else -> AppliedExtra.TIE
    },
    val appliedAmount: BigDecimal = maxOf(timeExtra, distanceExtra),
    val total: BigDecimal = charges.fold(base + appliedAmount + night) { sum, line -> sum + line.amount },
) : Serializable

object FareCalculator {
    const val INCLUDED_HOURS = 7
    const val INCLUDED_KM = 70
    val base = BigDecimal(1600)
    val perHour = BigDecimal(160)
    val perKm = BigDecimal(16)
    val nightAmount = BigDecimal(200)

    fun calculate(
        durationMinutes: Long,
        distanceKm: BigDecimal,
        night: Boolean,
        charges: List<ExtraCharge> = emptyList(),
        rates: Tariff = Tariff(),
    ): FareBreakdown {
        require(durationMinutes >= 0 && distanceKm.signum() >= 0)
        val extraMinutes = (durationMinutes - rates.includedHours * 60L).coerceAtLeast(0)
        val extraHours = if (extraMinutes == 0L) 0L else 1 + (extraMinutes - 1) / 60
        val extraKm = (distanceKm - rates.includedKm.toBigDecimal()).max(BigDecimal.ZERO)
        return FareBreakdown(
            base = rates.base,
            extraHours = extraHours,
            extraKm = extraKm,
            timeExtra = extraHours.toBigDecimal() * rates.perHour,
            distanceExtra = (extraKm * rates.perKm).setScale(2, RoundingMode.HALF_UP),
            night = if (night) rates.nightAmount else BigDecimal.ZERO,
            charges = charges.toList(),
        )
    }
}
