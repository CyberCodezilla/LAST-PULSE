package com.cybercodezilla.lastpulse.domain

data class VerifiedMissionEvent(
    val eventId: String,
    val authorKeyId: String,
    val envelopeHash: String,
    val cloudAllowed: Boolean,
    val expiresAtEpochS: Long,
    val content: MissionEventContent
)

data class ResolvedCheckIn(
    val eventId: String,
    val authorKeyId: String,
    val createdAtEpochS: Long,
    val text: String,
    val lat: Double?,
    val lon: Double?,
    val accuracyMeters: Float?,
    val correctedFromEventId: String? = null
)

data class ReducedMissionState(
    val activeRouteEvent: VerifiedMissionEvent?,
    val conflictingRouteHeads: List<VerifiedMissionEvent>,
    val unresolvedRouteEvents: List<VerifiedMissionEvent>,
    val quarantinedDuplicateIds: Set<String>,
    val latestCloudEligibleRouteChain: List<VerifiedMissionEvent>,
    val hasPrivateAncestorOnHead: Boolean,
    val checkIns: List<ResolvedCheckIn>,
    val isClosed: Boolean,
    val closeReason: String?,
    val protectionTruth: ProtectionTruth
)

/**
 * Deterministic immutable event set reducer (§11.5, §11.6, §13.1).
 * Identical event sets yield identical derived state regardless of arrival order.
 */
object EventReducer {
    fun reduce(
        events: List<VerifiedMissionEvent>,
        creatorKeyId: String,
        peerCopies: List<PeerCopySummary>,
        cloudStoredSourceEventIds: Set<String>
    ): ReducedMissionState {
        // 1. Deterministic deduplication & conflict quarantine by eventId
        val byId = sortedMapOf<String, VerifiedMissionEvent>()
        val quarantined = sortedSetOf<String>()

        for (ev in events.sortedWith(compareBy<VerifiedMissionEvent> { it.eventId }.thenBy { it.envelopeHash })) {
            if (ev.eventId in quarantined) continue
            val existing = byId[ev.eventId]
            if (existing == null) {
                byId[ev.eventId] = ev
            } else if (existing.envelopeHash != ev.envelopeHash) {
                byId.remove(ev.eventId)
                quarantined.add(ev.eventId)
            }
        }

        val uniqueEvents = byId.values.toList()

        // 2. Partition authorized ROUTE_REVISION events (P0 creator is route editor)
        val routeCandidates = uniqueEvents
            .filter { it.content.kind == EventKind.ROUTE_REVISION && it.authorKeyId == creatorKeyId }
            .associateBy { it.eventId }

        val resolvedRoutes = mutableMapOf<String, VerifiedMissionEvent>()
        val unresolvedRoutes = mutableListOf<VerifiedMissionEvent>()

        // Iteratively resolve DAG nodes whose parents all exist and are resolved (prevents cycles and missing parents)
        var progress = true
        while (progress) {
            progress = false
            for ((id, ev) in routeCandidates) {
                if (id in resolvedRoutes) continue
                val parents = ev.content.parentEventIds
                if (parents.size <= Limits.MAX_ROUTE_PARENTS &&
                    parents.all { it != id && it in resolvedRoutes }
                ) {
                    resolvedRoutes[id] = ev
                    progress = true
                }
            }
        }
        for ((id, ev) in routeCandidates) {
            if (id !in resolvedRoutes) {
                unresolvedRoutes.add(ev)
            }
        }

        // Heads = resolved route revisions not referenced as parent by another resolved revision
        val referencedAsParent = resolvedRoutes.values
            .flatMap { it.content.parentEventIds }
            .toSet()

        val heads = resolvedRoutes.values
            .filter { it.eventId !in referencedAsParent }
            .sortedWith(
                compareBy<VerifiedMissionEvent> { it.content.createdAtEpochS }
                    .thenBy { it.content.revisionNumber ?: 0 }
                    .thenBy { it.eventId }
            )

        val activeRoute = if (heads.size == 1) heads.first() else heads.lastOrNull()
        val conflictingHeads = if (heads.size > 1) heads else emptyList()

        // 3. Private ancestor check for cloud eligibility (§13.1 & T39)
        val cloudEligibleIds = mutableSetOf<String>()
        fun isChainCloudEligible(id: String, visiting: MutableSet<String>): Boolean {
            if (id in cloudEligibleIds) return true
            if (!visiting.add(id)) return false
            val ev = resolvedRoutes[id] ?: return false
            if (!ev.cloudAllowed) return false
            val ok = ev.content.parentEventIds.all { parentId -> isChainCloudEligible(parentId, visiting) }
            if (ok) cloudEligibleIds.add(id)
            return ok
        }
        resolvedRoutes.keys.sorted().forEach { id -> isChainCloudEligible(id, mutableSetOf()) }

        val hasPrivateAncestorOnHead = activeRoute != null && activeRoute.eventId !in cloudEligibleIds

        // Longest or latest cloud-eligible chain in deterministic topological order
        val cloudChain = buildTopologicalCloudChain(resolvedRoutes, cloudEligibleIds)

        // 4. Check-ins + corrections (append-only, deterministic order)
        val correctionsByTarget = uniqueEvents
            .filter { it.content.kind == EventKind.CHECK_IN_CORRECTION }
            .groupBy { it.content.targetEventId.orEmpty() }

        val checkIns = uniqueEvents
            .filter { it.content.kind == EventKind.CHECK_IN }
            .sortedWith(compareBy<VerifiedMissionEvent> { it.content.createdAtEpochS }.thenBy { it.eventId })
            .map { ev ->
                val latestCorrection = correctionsByTarget[ev.eventId]
                    ?.filter { it.authorKeyId == ev.authorKeyId }
                    ?.maxWithOrNull(compareBy<VerifiedMissionEvent> { it.content.createdAtEpochS }.thenBy { it.eventId })
                if (latestCorrection != null) {
                    ResolvedCheckIn(
                        eventId = ev.eventId,
                        authorKeyId = ev.authorKeyId,
                        createdAtEpochS = latestCorrection.content.createdAtEpochS,
                        text = latestCorrection.content.checkInText.orEmpty(),
                        lat = latestCorrection.content.checkInLat,
                        lon = latestCorrection.content.checkInLon,
                        accuracyMeters = latestCorrection.content.checkInAccuracyMeters,
                        correctedFromEventId = ev.eventId
                    )
                } else {
                    ResolvedCheckIn(
                        eventId = ev.eventId,
                        authorKeyId = ev.authorKeyId,
                        createdAtEpochS = ev.content.createdAtEpochS,
                        text = ev.content.checkInText.orEmpty(),
                        lat = ev.content.checkInLat,
                        lon = ev.content.checkInLon,
                        accuracyMeters = ev.content.checkInAccuracyMeters
                    )
                }
            }

        // 5. Creator-signed close notice
        val closeEv = uniqueEvents
            .filter { it.content.kind == EventKind.MISSION_CLOSE && it.authorKeyId == creatorKeyId }
            .maxWithOrNull(compareBy<VerifiedMissionEvent> { it.content.createdAtEpochS }.thenBy { it.eventId })

        // 6. Protection Truth Table (§5.4)
        val truth = computeProtectionTruth(
            activeRoute = activeRoute,
            hasConflict = conflictingHeads.isNotEmpty(),
            peerCopies = peerCopies,
            cloudStored = activeRoute != null && activeRoute.eventId in cloudStoredSourceEventIds
        )

        return ReducedMissionState(
            activeRouteEvent = activeRoute,
            conflictingRouteHeads = conflictingHeads,
            unresolvedRouteEvents = unresolvedRoutes.sortedBy { it.eventId },
            quarantinedDuplicateIds = quarantined,
            latestCloudEligibleRouteChain = cloudChain,
            hasPrivateAncestorOnHead = hasPrivateAncestorOnHead,
            checkIns = checkIns,
            isClosed = closeEv != null,
            closeReason = closeEv?.content?.closeReason,
            protectionTruth = truth
        )
    }

    private fun buildTopologicalCloudChain(
        resolvedRoutes: Map<String, VerifiedMissionEvent>,
        cloudEligibleIds: Set<String>
    ): List<VerifiedMissionEvent> {
        val eligible = cloudEligibleIds.mapNotNull { resolvedRoutes[it] }
            .sortedWith(
                compareBy<VerifiedMissionEvent> { it.content.revisionNumber ?: 0 }
                    .thenBy { it.content.createdAtEpochS }
                    .thenBy { it.eventId }
            )
        return eligible
    }

    private fun computeProtectionTruth(
        activeRoute: VerifiedMissionEvent?,
        hasConflict: Boolean,
        peerCopies: List<PeerCopySummary>,
        cloudStored: Boolean
    ): ProtectionTruth {
        if (activeRoute == null) {
            return ProtectionTruth(
                level = ProtectionLevel.LOCAL_ONLY,
                headline = "No route revision saved yet",
                caveat = "Create a route card before pairing or departing.",
                currentRevisionId = null,
                currentRevisionNumber = 0,
                verifiedPeerCountForCurrent = 0,
                cloudStoredForCurrent = false
            )
        }
        val revNum = activeRoute.content.revisionNumber ?: 1
        if (hasConflict) {
            return ProtectionTruth(
                level = ProtectionLevel.AWAITING_BACKUP_FOR_EDIT,
                headline = "Review required — conflicting route heads",
                caveat = "No automatically authoritative newest route until organizer resolves conflict.",
                currentRevisionId = activeRoute.eventId,
                currentRevisionNumber = revNum,
                verifiedPeerCountForCurrent = peerCopies.count { it.hasLatestRevision },
                cloudStoredForCurrent = cloudStored
            )
        }

        val currentPeers = peerCopies.filter { it.hasLatestRevision }
        val anyPriorPeer = peerCopies.any { it.verifiedAtEpochS != null }
        val allCurrentUnreachable = currentPeers.isNotEmpty() && currentPeers.none { it.reachable }

        return when {
            currentPeers.size >= 2 -> ProtectionTruth(
                level = ProtectionLevel.PEER_VERIFIED_MULTI,
                headline = "${currentPeers.size} verified peer copies (rev $revNum)",
                caveat = "Does not guarantee devices stay powered on or reachable.",
                currentRevisionId = activeRoute.eventId,
                currentRevisionNumber = revNum,
                verifiedPeerCountForCurrent = currentPeers.size,
                cloudStoredForCurrent = cloudStored
            )
            currentPeers.size == 1 && allCurrentUnreachable -> ProtectionTruth(
                level = ProtectionLevel.PEER_UNREACHABLE_STALE,
                headline = "1 verified peer copy (rev $revNum); peer unreachable",
                caveat = "Peer copy is historical from last receipt; live reachability unknown.",
                currentRevisionId = activeRoute.eventId,
                currentRevisionNumber = revNum,
                verifiedPeerCountForCurrent = 1,
                cloudStoredForCurrent = cloudStored
            )
            currentPeers.size == 1 -> ProtectionTruth(
                level = ProtectionLevel.PEER_VERIFIED_ONE,
                headline = "1 verified peer copy (rev $revNum)",
                caveat = "Confirms durable commit on peer; does not imply physical safety.",
                currentRevisionId = activeRoute.eventId,
                currentRevisionNumber = revNum,
                verifiedPeerCountForCurrent = 1,
                cloudStoredForCurrent = cloudStored
            )
            anyPriorPeer -> ProtectionTruth(
                level = ProtectionLevel.AWAITING_BACKUP_FOR_EDIT,
                headline = "Latest revision (rev $revNum) awaiting peer backup",
                caveat = "Older peer copy does not protect this new revision.",
                currentRevisionId = activeRoute.eventId,
                currentRevisionNumber = revNum,
                verifiedPeerCountForCurrent = 0,
                cloudStoredForCurrent = cloudStored
            )
            else -> ProtectionTruth(
                level = ProtectionLevel.LOCAL_ONLY,
                headline = "Local only — no verified peer copy",
                caveat = "No recovery guarantee if this phone shuts down.",
                currentRevisionId = activeRoute.eventId,
                currentRevisionNumber = revNum,
                verifiedPeerCountForCurrent = 0,
                cloudStoredForCurrent = cloudStored
            )
        }
    }
}
