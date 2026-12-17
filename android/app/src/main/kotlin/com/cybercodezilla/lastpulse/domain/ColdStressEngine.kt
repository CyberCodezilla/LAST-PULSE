package com.cybercodezilla.lastpulse.domain

import kotlin.math.min

enum class BatteryHealthFlag {
    GOOD,
    COLD,
    OVERHEAT,
    DEAD_OR_FAILURE,
    UNKNOWN
}

enum class TelemetryQuality {
    COMPLETE,
    LIMITED,
    UNKNOWN
}

enum class ColdStressState {
    NORMAL,
    WATCH,
    ELEVATED,
    UNKNOWN
}

data class BatterySample(
    val chargePercent: Int?,
    val temperatureC: Double?,
    val voltageMv: Int?,
    val isCharging: Boolean?,
    val health: BatteryHealthFlag,
    val bootSessionId: String,
    val observedElapsedMs: Long,
    val observedWallEpochS: Long,
    val isSynthetic: Boolean = false
)

data class ColdObservation(
    val csiScore: Int?,
    val state: ColdStressState,
    val quality: TelemetryQuality,
    val reasons: List<String>,
    val availability: List<String>,
    val policyVersion: String = Limits.CSI_POLICY_VERSION,
    val sampleAgeS: Long,
    val latestChargePercent: Int?,
    val latestTempC: Double?,
    val healthWarning: BatteryHealthFlag,
    val isSynthetic: Boolean
)

/**
 * Pure Kotlin Cold-Stress Index (CSI) evaluator with strict separation of polling vs
 * broadcast observation timestamps (T47 / E132) and conservative hysteresis (§9.3).
 */
class ColdStressEngine {
    private val buffer = ArrayDeque<BatterySample>()
    private var lastPollElapsedMs: Long? = null
    private var lastBroadcastElapsedMs: Long? = null
    private var lastValueChangeElapsedMs: Long? = null
    private var lastSampleFingerprint: String? = null
    private var lastChargingState: Boolean? = null

    private var stableState: ColdStressState = ColdStressState.UNKNOWN
    private var stateChangedAtMs: Long = 0L
    private var pendingUpCount: Int = 0
    private var pendingUpTarget: ColdStressState? = null
    private var pendingDownCount: Int = 0
    private var pendingDownTarget: ColdStressState? = null
    private var lastEvaluatedBroadcastMs: Long? = null

    /**
     * Records an OS poll tick without manufacturing fresh sensor evidence (T47).
     */
    fun recordPollOnly(nowElapsedMs: Long): ColdObservation {
        lastPollElapsedMs = nowElapsedMs
        return evaluateCurrent(nowElapsedMs)
    }

    /**
     * Records an independent OS battery broadcast or explicitly watermarked synthetic sample.
     */
    fun observeBroadcast(sample: BatterySample, nowElapsedMs: Long): ColdObservation {
        val sanitized = sanitize(sample)
        lastPollElapsedMs = nowElapsedMs

        if (lastChargingState != null && sanitized.isCharging != null && lastChargingState != sanitized.isCharging) {
            buffer.clear()
        }
        if (sanitized.isCharging != null) {
            lastChargingState = sanitized.isCharging
        }

        // Reboot invalidates previous boot-session samples
        if (buffer.isNotEmpty() && buffer.last().bootSessionId != sanitized.bootSessionId) {
            buffer.clear()
        }

        val fp = "${sanitized.chargePercent}|${sanitized.temperatureC}|${sanitized.voltageMv}|${sanitized.health}|${sanitized.isCharging}"
        if (fp != lastSampleFingerprint) {
            lastValueChangeElapsedMs = nowElapsedMs
            lastSampleFingerprint = fp
        }
        lastBroadcastElapsedMs = nowElapsedMs

        if (sanitized.chargePercent != null || sanitized.temperatureC != null || sanitized.health != BatteryHealthFlag.UNKNOWN) {
            buffer.addLast(sanitized)
            val maxAgeMs = Limits.TELEMETRY_BUFFER_WINDOW_S * 1000L
            while (buffer.size > Limits.TELEMETRY_BUFFER_MAX_SAMPLES ||
                (buffer.isNotEmpty() && nowElapsedMs - buffer.first().observedElapsedMs > maxAgeMs)
            ) {
                buffer.removeFirst()
            }
        }

        return evaluateCurrent(nowElapsedMs)
    }

    fun reset() {
        buffer.clear()
        lastPollElapsedMs = null
        lastBroadcastElapsedMs = null
        lastValueChangeElapsedMs = null
        lastSampleFingerprint = null
        lastChargingState = null
        stableState = ColdStressState.UNKNOWN
        stateChangedAtMs = 0L
        pendingUpCount = 0
        pendingUpTarget = null
        pendingDownCount = 0
        pendingDownTarget = null
        lastEvaluatedBroadcastMs = null
    }

    fun freshnessMetadata(): Triple<Long?, Long?, Long?> =
        Triple(lastPollElapsedMs, lastBroadcastElapsedMs, lastValueChangeElapsedMs)

    private fun sanitize(raw: BatterySample): BatterySample {
        val validCharge = raw.chargePercent?.takeIf { it in 0..100 }
        val validTemp = raw.temperatureC?.takeIf { !it.isNaN() && it in -40.0..85.0 }
        val validVolt = raw.voltageMv?.takeIf { it in 2000..25000 }
        return raw.copy(
            chargePercent = validCharge,
            temperatureC = validTemp,
            voltageMv = validVolt
        )
    }

    private fun evaluateCurrent(nowElapsedMs: Long): ColdObservation {
        val broadcastAt = lastBroadcastElapsedMs
        val sampleAgeS = if (broadcastAt == null) Long.MAX_VALUE else ((nowElapsedMs - broadcastAt).coerceAtLeast(0L) / 1000L)
        val latest = buffer.lastOrNull()
        val isStale = broadcastAt == null || sampleAgeS > Limits.TELEMETRY_STALE_S

        val availability = mutableListOf<String>()
        if (latest?.chargePercent != null && !isStale) availability.add("charge:ok") else availability.add("charge:missing_or_stale")
        if (latest?.temperatureC != null && !isStale) availability.add("temp:ok") else availability.add("temp:missing_or_stale")
        if (latest?.voltageMv != null && !isStale) availability.add("voltage:ok") else availability.add("voltage:unavailable")

        if (latest == null) {
            stableState = ColdStressState.UNKNOWN
            return ColdObservation(
                csiScore = null,
                state = ColdStressState.UNKNOWN,
                quality = TelemetryQuality.UNKNOWN,
                reasons = listOf("NO_TELEMETRY_OBSERVED"),
                availability = availability,
                sampleAgeS = sampleAgeS,
                latestChargePercent = null,
                latestTempC = null,
                healthWarning = BatteryHealthFlag.UNKNOWN,
                isSynthetic = false
            )
        }

        val reasons = mutableListOf<String>()
        val healthWarning = latest.health
        val hasSystemWarning = healthWarning == BatteryHealthFlag.COLD ||
            healthWarning == BatteryHealthFlag.OVERHEAT ||
            healthWarning == BatteryHealthFlag.DEAD_OR_FAILURE

        if (healthWarning == BatteryHealthFlag.OVERHEAT) {
            reasons.add("R-HEALTH:OS_OVERHEAT_WARNING")
        } else if (healthWarning == BatteryHealthFlag.COLD) {
            reasons.add("R-HEALTH:OS_COLD_WARNING")
        } else if (healthWarning == BatteryHealthFlag.DEAD_OR_FAILURE) {
            reasons.add("R-HEALTH:OS_ABNORMAL_BATTERY_HEALTH")
        }

        val charge = if (isStale) null else latest.chargePercent
        val temp = if (isStale) null else medianLatestTemps()

        // Trend computations over >= 60s in same boot session
        val tempTrendOk = !isStale && hasWindowSpan(Limits.CSI_TEMP_FALL_MIN_WINDOW_S * 1000L)
        val tempFall = if (tempTrendOk) computeTempDeclineC() else null
        val voltTrendOk = !isStale && hasWindowSpan(Limits.CSI_TEMP_FALL_MIN_WINDOW_S * 1000L) &&
            buffer.count { it.voltageMv != null } >= 2
        val voltDeclinePct = if (voltTrendOk) computeVoltageDeclinePercent() else null

        val quality = when {
            charge == null || temp == null -> TelemetryQuality.UNKNOWN
            tempTrendOk || voltTrendOk -> TelemetryQuality.COMPLETE
            else -> TelemetryQuality.LIMITED
        }

        if (isStale) {
            reasons.add("STALE_TELEMETRY_${sampleAgeS}S")
        }

        var score = 0
        if (temp != null) {
            if (temp <= Limits.CSI_COLD_TEMP_MAX_C) {
                score += 35
                reasons.add("R-COLD:temp=${"%.1f".format(temp)}C<=5C")
            } else if (temp <= Limits.CSI_COOL_TEMP_MAX_C) {
                score += 15
                reasons.add("R-COOL:temp=${"%.1f".format(temp)}C<=10C")
            }
        }
        if (charge != null) {
            if (charge <= Limits.CSI_CHARGE_CRITICAL_MAX) {
                score += 25
                reasons.add("R-CHARGE:charge=${charge}%<=20%")
            } else if (charge <= Limits.CSI_CHARGE_LOW_MAX) {
                score += 10
                reasons.add("R-CHARGE-LOW:charge=${charge}%<=35%")
            }
        }
        if (tempFall != null && tempFall >= Limits.CSI_TEMP_FALL_MIN_DELTA_C) {
            score += 15
            reasons.add("R-FALL:drop=${"%.1f".format(tempFall)}C>=2C")
        }
        if (voltDeclinePct != null && voltDeclinePct >= Limits.CSI_VOLTAGE_FALL_MIN_PERCENT && quality != TelemetryQuality.UNKNOWN) {
            score += 20
            reasons.add("R-VOLT:drop=${"%.1f".format(voltDeclinePct)}%>=3%")
        }

        val csi = if (quality == TelemetryQuality.UNKNOWN && !hasSystemWarning && (charge == null || charge > Limits.CSI_CHARGE_VERY_LOW_MAX)) {
            null
        } else {
            min(100, score)
        }

        val severeTrigger = hasSystemWarning || (charge != null && charge <= Limits.CSI_CHARGE_VERY_LOW_MAX)
        if (charge != null && charge <= Limits.CSI_CHARGE_VERY_LOW_MAX) {
            reasons.add("VERY_LOW_CHARGE_${charge}%")
        }

        val rawState = when {
            severeTrigger -> ColdStressState.ELEVATED
            quality == TelemetryQuality.UNKNOWN -> ColdStressState.UNKNOWN
            (csi ?: 0) >= Limits.CSI_ELEVATED_MIN_SCORE -> ColdStressState.ELEVATED
            (csi ?: 0) >= Limits.CSI_WATCH_MIN_SCORE || (tempFall != null && tempFall >= Limits.CSI_TEMP_FALL_MIN_DELTA_C) -> ColdStressState.WATCH
            else -> ColdStressState.NORMAL
        }

        val isNewBroadcast = broadcastAt != null && broadcastAt != lastEvaluatedBroadcastMs
        if (isNewBroadcast) {
            lastEvaluatedBroadcastMs = broadcastAt
        }

        stableState = applyHysteresis(
            rawState = rawState,
            csi = csi,
            severeTrigger = severeTrigger,
            isNewIndependentSample = isNewBroadcast,
            nowElapsedMs = nowElapsedMs
        )

        return ColdObservation(
            csiScore = csi,
            state = stableState,
            quality = quality,
            reasons = reasons.ifEmpty { listOf("NO_STRESS_SIGNAL_OBSERVED") },
            availability = availability,
            sampleAgeS = sampleAgeS,
            latestChargePercent = latest.chargePercent,
            latestTempC = latest.temperatureC,
            healthWarning = healthWarning,
            isSynthetic = buffer.any { it.isSynthetic }
        )
    }

    private fun applyHysteresis(
        rawState: ColdStressState,
        csi: Int?,
        severeTrigger: Boolean,
        isNewIndependentSample: Boolean,
        nowElapsedMs: Long
    ): ColdStressState {
        if (severeTrigger) {
            pendingUpCount = 0
            pendingDownCount = 0
            if (stableState != ColdStressState.ELEVATED) {
                stateChangedAtMs = nowElapsedMs
            }
            return ColdStressState.ELEVATED
        }

        if (rawState == ColdStressState.UNKNOWN) {
            pendingUpCount = 0
            pendingDownCount = 0
            return ColdStressState.UNKNOWN
        }

        if (stableState == ColdStressState.UNKNOWN) {
            stateChangedAtMs = nowElapsedMs
            return rawState
        }

        if (!isNewIndependentSample) {
            return stableState
        }

        val rankOf = mapOf(
            ColdStressState.NORMAL to 0,
            ColdStressState.WATCH to 1,
            ColdStressState.ELEVATED to 2
        )
        val curRank = rankOf[stableState] ?: 0
        val newRank = rankOf[rawState] ?: 0

        if (newRank > curRank) {
            pendingDownCount = 0
            if (pendingUpTarget == rawState) {
                pendingUpCount++
            } else {
                pendingUpTarget = rawState
                pendingUpCount = 1
            }
            if (pendingUpCount >= Limits.CSI_HYSTERESIS_UP_SAMPLES) {
                pendingUpCount = 0
                pendingUpTarget = null
                stateChangedAtMs = nowElapsedMs
                return rawState
            }
            return stableState
        }

        if (newRank < curRank) {
            pendingUpCount = 0
            val scoreVal = csi ?: 100
            val clearMargin = when (stableState) {
                ColdStressState.ELEVATED -> scoreVal <= Limits.CSI_ELEVATED_MIN_SCORE - Limits.CSI_HYSTERESIS_DOWN_MARGIN_POINTS
                ColdStressState.WATCH -> scoreVal <= Limits.CSI_WATCH_MIN_SCORE - Limits.CSI_HYSTERESIS_DOWN_MARGIN_POINTS
                else -> true
            }
            val dwellMet = (nowElapsedMs - stateChangedAtMs) >= Limits.ROLE_DWELL_S * 1000L
            if (clearMargin) {
                if (pendingDownTarget == rawState) {
                    pendingDownCount++
                } else {
                    pendingDownTarget = rawState
                    pendingDownCount = 1
                }
                if (pendingDownCount >= Limits.CSI_HYSTERESIS_DOWN_SAMPLES && dwellMet) {
                    pendingDownCount = 0
                    pendingDownTarget = null
                    stateChangedAtMs = nowElapsedMs
                    return rawState
                }
            } else {
                pendingDownCount = 0
                pendingDownTarget = null
            }
            return stableState
        }

        pendingUpCount = 0
        pendingDownCount = 0
        return stableState
    }

    private fun medianLatestTemps(): Double? {
        val raw = buffer.mapNotNull { it.temperatureC }.takeLast(3)
        if (raw.isEmpty()) return null
        if (raw.size < 3) return raw.last()
        return raw.sorted()[1]
    }

    private fun hasWindowSpan(minSpanMs: Long): Boolean {
        if (buffer.size < 2) return false
        return (buffer.last().observedElapsedMs - buffer.first().observedElapsedMs) >= minSpanMs
    }

    private fun computeTempDeclineC(): Double? {
        val withTemp = buffer.filter { it.temperatureC != null }
        if (withTemp.size < 2) return null
        val earliest = withTemp.first()
        val latest = withTemp.last()
        if (latest.observedElapsedMs - earliest.observedElapsedMs < Limits.CSI_TEMP_FALL_MIN_WINDOW_S * 1000L) {
            return null
        }
        return (earliest.temperatureC!! - latest.temperatureC!!).coerceAtLeast(0.0)
    }

    private fun computeVoltageDeclinePercent(): Double? {
        val withVolt = buffer.filter { it.voltageMv != null }
        if (withVolt.size < 2) return null
        val earliest = withVolt.first()
        val latest = withVolt.last()
        if (latest.observedElapsedMs - earliest.observedElapsedMs < Limits.CSI_TEMP_FALL_MIN_WINDOW_S * 1000L) {
            return null
        }
        val base = earliest.voltageMv!!.toDouble()
        if (base <= 0.0) return null
        return ((base - latest.voltageMv!!.toDouble()) / base * 100.0).coerceAtLeast(0.0)
    }
}
