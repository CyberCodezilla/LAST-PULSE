package com.cybercodezilla.lastpulse.domain

/**
 * Orthogonalized Role Ranking Policy 2 (§10.3).
 * Advisory navigator recommendation only; never triggers automatic external actions.
 */
data class LinkProbeSample(
    val rttMs: Double?, // null on timeout
    val observedElapsedMs: Long
)

data class RoleCandidateInput(
    val deviceKeyId: String,
    val alias: String,
    val inActiveRoster: Boolean,
    val authenticatedReachable: Boolean,
    val hasLatestRevision: Boolean,
    val userPausedOrDeclined: Boolean,
    val criticalStoragePressure: Boolean,
    val observation: ColdObservation,
    val linkProbes: List<LinkProbeSample>,
    val workloadPenalty: Double = 0.0
)

data class CandidateEvaluation(
    val deviceKeyId: String,
    val alias: String,
    val eligible: Boolean,
    val utility: Double?,
    val rejectionReasons: List<String>
)

data class RoleRecommendation(
    val suggestedDeviceKeyId: String?,
    val suggestedAlias: String?,
    val isLocalSubgroupOnly: Boolean,
    val headline: String,
    val reasonCodes: List<String>,
    val candidates: List<CandidateEvaluation>,
    val policyVersion: String = Limits.RANKING_POLICY_VERSION
)

object RoleScheduler {
    /**
     * Computes link quality over the last <=10 authenticated probes within 120 seconds.
     * Returns null when fewer than 3 independent probes exist.
     */
    fun computeLinkQuality(probes: List<LinkProbeSample>, nowElapsedMs: Long): Double? {
        val cutoff = nowElapsedMs - Limits.LINK_QUALITY_WINDOW_S * 1000L
        val recent = probes
            .filter { it.observedElapsedMs in cutoff..nowElapsedMs }
            .takeLast(Limits.RANK_MAX_LINK_PROBES)
        if (recent.size < Limits.RANK_MIN_LINK_PROBES) return null
        val scores = recent.map { sample ->
            val rtt = sample.rttMs ?: return@map 0.0
            (1.0 - rtt / Limits.RANK_LINK_RTT_TIMEOUT_MS).coerceIn(0.0, 1.0)
        }
        return scores.average()
    }

    /**
     * Computes RANK_POLICY_2 utility U using unrounded inputs.
     */
    fun computeUtility(
        csiScore: Int,
        chargePercent: Int,
        batteryTempC: Double,
        linkQuality: Double,
        quality: TelemetryQuality,
        workloadPenalty: Double
    ): Double {
        val csiTerm = Limits.RANK_WEIGHT_CSI_INVERSE * (1.0 - csiScore.toDouble() / 100.0)
        val chargeHeadroom = ((chargePercent.toDouble() - 35.0) / 65.0).coerceIn(0.0, 1.0)
        val thermalHeadroom = ((batteryTempC - 10.0) / 15.0).coerceIn(0.0, 1.0)
        val clampedWorkload = workloadPenalty.coerceIn(0.0, Limits.RANK_MAX_WORKLOAD_PENALTY)
        val uncertainty = if (quality == TelemetryQuality.LIMITED) Limits.RANK_UNCERTAINTY_PENALTY_LIMITED else 0.0

        return csiTerm +
            Limits.RANK_WEIGHT_CHARGE_HEADROOM * chargeHeadroom +
            Limits.RANK_WEIGHT_THERMAL_HEADROOM * thermalHeadroom +
            Limits.RANK_WEIGHT_LINK_QUALITY * linkQuality.coerceIn(0.0, 1.0) -
            clampedWorkload -
            uncertainty
    }

    fun recommend(
        candidates: List<RoleCandidateInput>,
        currentHolderKeyId: String?,
        currentHolderSinceElapsedMs: Long,
        nowElapsedMs: Long,
        isPartitionedSubgroup: Boolean = false
    ): RoleRecommendation {
        val evaluations = candidates.map { evaluateCandidate(it, nowElapsedMs) }
        val eligible = evaluations.filter { it.eligible && it.utility != null }
            .sortedWith(compareByDescending<CandidateEvaluation> { it.utility!! }.thenBy { it.deviceKeyId })

        if (eligible.isEmpty()) {
            return RoleRecommendation(
                suggestedDeviceKeyId = null,
                suggestedAlias = null,
                isLocalSubgroupOnly = isPartitionedSubgroup,
                headline = "No suitable automatic successor — choose manually or use independent backup",
                reasonCodes = listOf(Limits.RANKING_POLICY_VERSION, "NO_ELIGIBLE_CANDIDATE"),
                candidates = evaluations
            )
        }

        val top = eligible.first()
        val currentEval = currentHolderKeyId?.let { id -> eligible.find { it.deviceKeyId == id } }
        val dwellElapsed = nowElapsedMs - currentHolderSinceElapsedMs

        val chosen = if (currentEval == null) {
            top
        } else {
            val margin = top.utility!! - currentEval.utility!!
            val dwellMet = dwellElapsed >= Limits.ROLE_DWELL_S * 1000L
            if (top.deviceKeyId != currentEval.deviceKeyId && margin >= Limits.RANK_MIN_SWITCH_MARGIN && dwellMet) {
                top
            } else {
                currentEval
            }
        }

        val codes = mutableListOf(Limits.RANKING_POLICY_VERSION)
        if (isPartitionedSubgroup) codes.add("LOCAL_SUBGROUP_ONLY")
        if (currentEval == null && currentHolderKeyId != null) codes.add("PREVIOUS_HOLDER_INELIGIBLE")
        if (chosen.deviceKeyId == currentHolderKeyId && top.deviceKeyId != currentHolderKeyId) {
            codes.add("HYSTERESIS_RETAINED")
        } else if (chosen.deviceKeyId != currentHolderKeyId) {
            codes.add("SUGGESTED_HANDOFF")
        }

        val suffix = if (isPartitionedSubgroup) " (local subgroup)" else ""
        return RoleRecommendation(
            suggestedDeviceKeyId = chosen.deviceKeyId,
            suggestedAlias = chosen.alias,
            isLocalSubgroupOnly = isPartitionedSubgroup,
            headline = "Suggested navigator: ${chosen.alias}$suffix",
            reasonCodes = codes,
            candidates = evaluations
        )
    }

    private fun evaluateCandidate(input: RoleCandidateInput, nowElapsedMs: Long): CandidateEvaluation {
        val reasons = mutableListOf<String>()
        val obs = input.observation
        if (!input.inActiveRoster) reasons.add("NOT_IN_ROSTER")
        if (!input.authenticatedReachable) reasons.add("UNREACHABLE_OR_UNAUTHENTICATED")
        if (!input.hasLatestRevision) reasons.add("MISSING_LATEST_REVISION")
        if (input.userPausedOrDeclined) reasons.add("USER_PAUSED_OR_DECLINED")
        if (input.criticalStoragePressure) reasons.add("CRITICAL_STORAGE_PRESSURE")
        if (obs.quality == TelemetryQuality.UNKNOWN || obs.sampleAgeS > Limits.TELEMETRY_STALE_S) {
            reasons.add("TELEMETRY_STALE_OR_UNKNOWN")
        }
        if (obs.healthWarning != BatteryHealthFlag.GOOD && obs.healthWarning != BatteryHealthFlag.UNKNOWN) {
            reasons.add("OS_BATTERY_WARNING_${obs.healthWarning.name}")
        }
        if (obs.state == ColdStressState.ELEVATED) {
            reasons.add("ELEVATED_COLD_STRESS")
        }

        val linkQ = computeLinkQuality(input.linkProbes, nowElapsedMs)
        if (linkQ == null) {
            reasons.add("INSUFFICIENT_LINK_PROBES")
        }

        if (reasons.isNotEmpty()) {
            return CandidateEvaluation(
                deviceKeyId = input.deviceKeyId,
                alias = input.alias,
                eligible = false,
                utility = null,
                rejectionReasons = reasons
            )
        }

        val csi = obs.csiScore ?: 0
        val charge = obs.latestChargePercent ?: 0
        val temp = obs.latestTempC ?: 0.0
        val u = computeUtility(
            csiScore = csi,
            chargePercent = charge,
            batteryTempC = temp,
            linkQuality = linkQ!!,
            quality = obs.quality,
            workloadPenalty = input.workloadPenalty
        )

        return CandidateEvaluation(
            deviceKeyId = input.deviceKeyId,
            alias = input.alias,
            eligible = true,
            utility = u,
            rejectionReasons = emptyList()
        )
    }
}
