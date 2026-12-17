package com.cybercodezilla.lastpulse.transport

import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.crypto.TinkMissionCrypto
import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.protocol.ChallengePayload
import com.cybercodezilla.lastpulse.protocol.ChallengeProofPayload
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.HelloPayload
import com.cybercodezilla.lastpulse.protocol.InventoryItemWire
import com.cybercodezilla.lastpulse.protocol.InventoryPagePayload
import com.cybercodezilla.lastpulse.protocol.PeerErrorPayload
import com.cybercodezilla.lastpulse.protocol.PeerFrame
import com.cybercodezilla.lastpulse.protocol.PeerMessageType
import com.cybercodezilla.lastpulse.protocol.PeerReceiptV1
import com.cybercodezilla.lastpulse.protocol.PeerStatusPayload
import com.cybercodezilla.lastpulse.protocol.RosterBundlePayload
import com.cybercodezilla.lastpulse.protocol.RosterMemberWire
import com.cybercodezilla.lastpulse.protocol.WantPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.UUID
import kotlin.random.Random

data class PendingHostApproval(
    val endpointId: String,
    val peerKeyId: String,
    val peerPubSpki: String,
    val peerAlias: String,
    val authenticationDigits: String
)

/**
 * Coordinates authenticated peer handshakes, signed challenge proofs, roster distribution,
 * priority outbox flushing, durable receipt tracking, inventory reconciliation, and peer status.
 */
class ReplicationCoordinator(
    private val db: AppDatabase,
    private val repository: MissionRepository,
    val transport: PeerTransport,
    private val scope: CoroutineScope,
    private val clockEpochS: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    private val json = Json { ignoreUnknownKeys = false; isLenient = false; encodeDefaults = true }
    private val rng = SecureRandom()

    private val _pendingVerifications = MutableStateFlow<List<PendingPeerVerification>>(emptyList())
    val pendingVerifications: StateFlow<List<PendingPeerVerification>> = _pendingVerifications.asStateFlow()

    private val _pendingHostApprovals = MutableStateFlow<List<PendingHostApproval>>(emptyList())
    val pendingHostApprovals: StateFlow<List<PendingHostApproval>> = _pendingHostApprovals.asStateFlow()

    private val _lastTransportError = MutableStateFlow<String?>(null)
    val lastTransportError: StateFlow<String?> = _lastTransportError.asStateFlow()

    private data class EndpointSession(
        val endpointId: String,
        var missionId: String? = null,
        var isHostingMode: Boolean = false,
        var peerKeyId: String? = null,
        var peerPubSpki: String? = null,
        var peerAlias: String? = null,
        var issuedChallenge: ChallengePayload? = null,
        var authenticated: Boolean = false,
        var authDigits: String = "",
        var sessionSeq: Long = 0L
    )

    private val sessions = mutableMapOf<String, EndpointSession>()
    private var activeMissionId: String? = null
    private var isHosting: Boolean = false
    private var shareHistoryOnJoin: Boolean = false
    private var collectorJob: Job? = null
    private var outboxPumpJob: Job? = null
    private var statusJob: Job? = null
    private var latestLocalObservation: ColdObservation? = null

    fun startListening() {
        if (collectorJob != null) return
        collectorJob = scope.launch(Dispatchers.IO) {
            transport.events.collect { ev ->
                when (ev) {
                    is TransportEvent.VerificationRequired -> {
                        val sess = sessions.getOrPut(ev.pending.endpointId) {
                            EndpointSession(ev.pending.endpointId)
                        }
                        sess.authDigits = ev.pending.authenticationDigits
                        _pendingVerifications.value = (_pendingVerifications.value
                            .filterNot { it.endpointId == ev.pending.endpointId } + ev.pending)
                    }
                    is TransportEvent.Connected -> {
                        val sess = sessions.getOrPut(ev.endpointId) {
                            EndpointSession(ev.endpointId)
                        }
                        sess.missionId = activeMissionId
                        sess.isHostingMode = isHosting
                        sendHelloAndChallenge(sess)
                    }
                    is TransportEvent.FrameReceived -> handleFrame(ev.endpointId, ev.frame)
                    is TransportEvent.Disconnected -> {
                        val sess = sessions.remove(ev.endpointId)
                        _pendingVerifications.value = _pendingVerifications.value
                            .filterNot { it.endpointId == ev.endpointId }
                        _pendingHostApprovals.value = _pendingHostApprovals.value
                            .filterNot { it.endpointId == ev.endpointId }
                        if (sess?.missionId != null && sess.peerKeyId != null) {
                            db.rosterDao().updateReachability(
                                sess.missionId!!,
                                sess.peerKeyId!!,
                                reachable = false,
                                contactAt = clockEpochS()
                            )
                        }
                    }
                    is TransportEvent.Error -> _lastTransportError.value = ev.message
                }
            }
        }
    }

    fun startHostingMission(missionId: String, shareHistory: Boolean) {
        startListening()
        activeMissionId = missionId
        isHosting = true
        shareHistoryOnJoin = shareHistory
        val opaqueAdvert = "LP-${UUID.randomUUID().toString().take(6).uppercase()}"
        transport.startHosting(opaqueAdvert)
        startPumps(missionId)
    }

    fun startJoiningMission(localAlias: String) {
        startListening()
        activeMissionId = null
        isHosting = false
        val opaqueAdvert = "LPJ-${UUID.randomUUID().toString().take(5).uppercase()}"
        transport.startDiscovery(opaqueAdvert)
    }

    fun confirmDigits(endpointId: String) {
        _pendingVerifications.value = _pendingVerifications.value.filterNot { it.endpointId == endpointId }
        transport.acceptVerification(endpointId)
    }

    fun rejectDigits(endpointId: String) {
        _pendingVerifications.value = _pendingVerifications.value.filterNot { it.endpointId == endpointId }
        transport.rejectVerification(endpointId)
    }

    fun approveJoiningPeerOnHost(endpointId: String) {
        val approval = _pendingHostApprovals.value.find { it.endpointId == endpointId } ?: return
        _pendingHostApprovals.value = _pendingHostApprovals.value.filterNot { it.endpointId == endpointId }
        scope.launch(Dispatchers.IO) {
            val missionId = activeMissionId ?: return@launch
            val mission = db.missionDao().getMission(missionId) ?: return@launch
            val memberWire = RosterMemberWire(
                deviceKeyId = approval.peerKeyId,
                publicKeySpki = approval.peerPubSpki,
                alias = approval.peerAlias,
                shareHistory = shareHistoryOnJoin
            )
            repository.enrollPeerAndLockRoster(missionId, memberWire, shareHistoryOnJoin)

            val allMembers = db.rosterDao().getMembers(missionId).map {
                RosterMemberWire(
                    deviceKeyId = it.deviceKeyId,
                    publicKeySpki = it.publicKeySpki,
                    alias = it.alias,
                    shareHistory = it.shareHistory
                )
            }
            val keyset = repository.loadMissionKeysetOrNull(missionId) ?: return@launch
            val rosterSigBytes = EnvelopeCodec.canonicalRosterSigningBytes(
                version = Limits.PROTOCOL_VERSION,
                missionId = missionId,
                rosterVersion = mission.rosterVersion,
                creatorKeyId = mission.creatorKeyId,
                createdAtEpochS = mission.createdAtEpochS,
                expiresAtEpochS = mission.expiresAtEpochS,
                members = allMembers
            )
            val bundle = RosterBundlePayload(
                version = Limits.PROTOCOL_VERSION,
                missionId = missionId,
                rosterVersion = mission.rosterVersion,
                creatorKeyId = mission.creatorKeyId,
                creatorPubSpki = mission.creatorPubSpki,
                createdAtEpochS = mission.createdAtEpochS,
                expiresAtEpochS = mission.expiresAtEpochS,
                members = allMembers,
                wrappedMissionKeyBase64Url = CanonicalJson.base64UrlEncode(keyset),
                creatorSignature = repository.signer.sign(rosterSigBytes)
            )
            val sess = sessions[endpointId] ?: return@launch
            sess.authenticated = true
            sess.missionId = missionId
            transport.sendFrame(
                endpointId,
                PeerFrame(
                    version = Limits.PROTOCOL_VERSION,
                    type = PeerMessageType.ROSTER,
                    missionId = missionId,
                    payloadJson = json.encodeToString(bundle)
                )
            )
            flushOutboxOnce(missionId)
        }
    }

    fun declineJoiningPeerOnHost(endpointId: String) {
        _pendingHostApprovals.value = _pendingHostApprovals.value.filterNot { it.endpointId == endpointId }
        transport.disconnect(endpointId)
    }

    fun updateLocalObservation(obs: ColdObservation) {
        latestLocalObservation = obs
    }

    fun triggerImmediateFlush(missionId: String) {
        scope.launch(Dispatchers.IO) {
            flushOutboxOnce(missionId)
        }
    }

    fun stop() {
        outboxPumpJob?.cancel()
        statusJob?.cancel()
        outboxPumpJob = null
        statusJob = null
        transport.stopAll()
        sessions.clear()
        _pendingVerifications.value = emptyList()
        _pendingHostApprovals.value = emptyList()
    }

    private fun startPumps(missionId: String) {
        outboxPumpJob?.cancel()
        statusJob?.cancel()
        outboxPumpJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                flushOutboxOnce(missionId)
                delay(3000L + Random.nextLong(250L, 750L))
            }
        }
        statusJob = scope.launch(Dispatchers.IO) {
            var ticks = 0
            while (isActive) {
                delay(Limits.STATUS_BROADCAST_INTERVAL_S * 1000L)
                broadcastStatus(missionId)
                ticks++
                if (ticks % 6 == 0) { // ~120s periodic bounded inventory refresh
                    sendInventory(missionId)
                }
            }
        }
    }

    private suspend fun sendHelloAndChallenge(sess: EndpointSession) {
        val identity = repository.ensureLocalIdentity()
        val hello = HelloPayload(
            deviceKeyId = identity.deviceKeyId,
            publicKeySpki = identity.publicKeySpki,
            alias = identity.alias
        )
        val missionId = sess.missionId ?: "pending"
        transport.sendFrame(
            sess.endpointId,
            PeerFrame(
                type = PeerMessageType.HELLO,
                missionId = missionId,
                payloadJson = json.encodeToString(hello)
            )
        )
        val nowS = clockEpochS()
        val nonce = ByteArray(16).also { rng.nextBytes(it) }
        val challenge = ChallengePayload(
            challengeId = UUID.randomUUID().toString().lowercase(),
            nonce = CanonicalJson.base64UrlEncode(nonce),
            issuedAtEpochS = nowS,
            expiresAtEpochS = nowS + Limits.PAIRING_CHALLENGE_EXPIRY_S
        )
        sess.issuedChallenge = challenge
        transport.sendFrame(
            sess.endpointId,
            PeerFrame(
                type = PeerMessageType.CHALLENGE,
                missionId = missionId,
                payloadJson = json.encodeToString(challenge)
            )
        )
    }

    private suspend fun handleFrame(endpointId: String, frame: PeerFrame) {
        val sess = sessions[endpointId] ?: return
        when (frame.type) {
            PeerMessageType.HELLO -> {
                val hello = json.decodeFromString<HelloPayload>(frame.payloadJson)
                if (hello.protocolVersion != Limits.PROTOCOL_VERSION) {
                    sendError(endpointId, frame.missionId, "UNSUPPORTED_VERSION", "Protocol mismatch")
                    transport.disconnect(endpointId)
                    return
                }
                if (EcdsaVerifier.fingerprintFromSpkiBase64Url(hello.publicKeySpki) != hello.deviceKeyId) {
                    sendError(endpointId, frame.missionId, "INVALID_KEY", "Fingerprint mismatch")
                    transport.disconnect(endpointId)
                    return
                }
                sess.peerKeyId = hello.deviceKeyId
                sess.peerPubSpki = hello.publicKeySpki
                sess.peerAlias = hello.alias
                if (sess.missionId == null && frame.missionId != "pending") {
                    sess.missionId = frame.missionId
                }
            }
            PeerMessageType.CHALLENGE -> {
                val challenge = json.decodeFromString<ChallengePayload>(frame.payloadJson)
                val nowS = clockEpochS()
                if (challenge.expiresAtEpochS <= nowS) return
                val peerKeyId = sess.peerKeyId ?: "unknown"
                val mId = sess.missionId ?: frame.missionId
                val proofBytes = EnvelopeCodec.canonicalChallengeProofBytes(
                    challengeId = challenge.challengeId,
                    nonce = challenge.nonce,
                    missionId = mId,
                    signerKeyId = repository.signer.deviceKeyId,
                    peerKeyId = peerKeyId,
                    protocolVersion = Limits.PROTOCOL_VERSION
                )
                val proof = ChallengeProofPayload(
                    challengeId = challenge.challengeId,
                    nonce = challenge.nonce,
                    missionId = mId,
                    signerKeyId = repository.signer.deviceKeyId,
                    signerPubSpki = repository.signer.publicKeySpkiBase64Url,
                    peerKeyId = peerKeyId,
                    signature = repository.signer.sign(proofBytes)
                )
                transport.sendFrame(
                    endpointId,
                    PeerFrame(
                        type = PeerMessageType.PROOF,
                        missionId = mId,
                        payloadJson = json.encodeToString(proof)
                    )
                )
            }
            PeerMessageType.PROOF -> {
                val proof = json.decodeFromString<ChallengeProofPayload>(frame.payloadJson)
                val expected = sess.issuedChallenge ?: return
                val nowS = clockEpochS()
                if (proof.challengeId != expected.challengeId ||
                    proof.nonce != expected.nonce ||
                    nowS > expected.expiresAtEpochS
                ) {
                    sendError(endpointId, frame.missionId, "CHALLENGE_EXPIRED", "Expired or mismatched challenge")
                    transport.disconnect(endpointId)
                    return
                }
                if (EcdsaVerifier.fingerprintFromSpkiBase64Url(proof.signerPubSpki) != proof.signerKeyId) {
                    transport.disconnect(endpointId)
                    return
                }
                val proofBytes = EnvelopeCodec.canonicalChallengeProofBytes(
                    challengeId = proof.challengeId,
                    nonce = proof.nonce,
                    missionId = proof.missionId,
                    signerKeyId = proof.signerKeyId,
                    peerKeyId = proof.peerKeyId,
                    protocolVersion = proof.protocolVersion
                )
                if (!EcdsaVerifier.verifyDerSignature(proof.signerPubSpki, proofBytes, proof.signature)) {
                    sendError(endpointId, frame.missionId, "BAD_PROOF", "Signature invalid")
                    transport.disconnect(endpointId)
                    return
                }
                sess.peerKeyId = proof.signerKeyId
                sess.peerPubSpki = proof.signerPubSpki

                val mId = activeMissionId
                if (mId != null) {
                    val existingMember = db.rosterDao().getMember(mId, proof.signerKeyId)
                    if (existingMember != null) {
                        sess.authenticated = true
                        sess.missionId = mId
                        db.rosterDao().updateReachability(mId, proof.signerKeyId, true, nowS)
                        sendInventoryForEndpoint(endpointId, mId)
                        flushOutboxOnce(mId)
                    } else if (isHosting) {
                        val mission = db.missionDao().getMission(mId)
                        if (mission != null && (mission.state.name == "DRAFT" || mission.state.name == "PAIRING")) {
                            _pendingHostApprovals.value = _pendingHostApprovals.value + PendingHostApproval(
                                endpointId = endpointId,
                                peerKeyId = proof.signerKeyId,
                                peerPubSpki = proof.signerPubSpki,
                                peerAlias = sess.peerAlias ?: "Peer",
                                authenticationDigits = sess.authDigits
                            )
                        } else {
                            sendError(endpointId, mId, "ROSTER_LOCKED", "Not enrolled in locked roster")
                            transport.disconnect(endpointId)
                        }
                    } else {
                        sendError(endpointId, mId, "UNAUTHORIZED_PEER", "Not in mission roster")
                        transport.disconnect(endpointId)
                    }
                } else {
                    sess.authenticated = true
                }
            }
            PeerMessageType.ROSTER -> {
                if (!sess.authenticated) return
                val bundle = json.decodeFromString<RosterBundlePayload>(frame.payloadJson)
                if (EcdsaVerifier.fingerprintFromSpkiBase64Url(bundle.creatorPubSpki) != bundle.creatorKeyId) {
                    transport.disconnect(endpointId)
                    return
                }
                val rosterSigBytes = EnvelopeCodec.canonicalRosterSigningBytes(
                    version = bundle.version,
                    missionId = bundle.missionId,
                    rosterVersion = bundle.rosterVersion,
                    creatorKeyId = bundle.creatorKeyId,
                    createdAtEpochS = bundle.createdAtEpochS,
                    expiresAtEpochS = bundle.expiresAtEpochS,
                    members = bundle.members
                )
                if (!EcdsaVerifier.verifyDerSignature(bundle.creatorPubSpki, rosterSigBytes, bundle.creatorSignature)) {
                    sendError(endpointId, bundle.missionId, "BAD_ROSTER_SIG", "Creator signature invalid")
                    transport.disconnect(endpointId)
                    return
                }
                val keysetBytes = CanonicalJson.base64UrlDecode(bundle.wrappedMissionKeyBase64Url)
                repository.joinMissionFromHostRoster(
                    missionId = bundle.missionId,
                    creatorKeyId = bundle.creatorKeyId,
                    creatorPubSpki = bundle.creatorPubSpki,
                    rosterVersion = bundle.rosterVersion,
                    createdAtEpochS = bundle.createdAtEpochS,
                    expiresAtEpochS = bundle.expiresAtEpochS,
                    members = bundle.members,
                    missionKeysetBytes = keysetBytes
                )
                activeMissionId = bundle.missionId
                sess.missionId = bundle.missionId
                startPumps(bundle.missionId)
                sendInventoryForEndpoint(endpointId, bundle.missionId)
            }
            PeerMessageType.EVENT -> {
                if (!sess.authenticated) return
                val missionId = sess.missionId ?: frame.missionId
                val receiptRes = repository.ingestPeerEnvelope(missionId, frame.payloadJson)
                receiptRes.onSuccess { receipt ->
                    transport.sendFrame(
                        endpointId,
                        PeerFrame(
                            type = PeerMessageType.RECEIPT,
                            missionId = missionId,
                            payloadJson = json.encodeToString(receipt)
                        )
                    )
                }.onFailure { err ->
                    sendError(endpointId, missionId, "EVENT_REJECTED", err.message ?: "Rejected")
                }
            }
            PeerMessageType.RECEIPT -> {
                if (!sess.authenticated) return
                val receipt = json.decodeFromString<PeerReceiptV1>(frame.payloadJson)
                repository.recordVerifiedPeerReceipt(receipt)
            }
            PeerMessageType.INVENTORY -> {
                if (!sess.authenticated) return
                val missionId = sess.missionId ?: frame.missionId
                val inv = json.decodeFromString<InventoryPagePayload>(frame.payloadJson)
                val localIds = db.eventDao().getEvents(missionId).map { it.eventId }.toSet()
                val missing = inv.items.map { it.eventId }.filter { it !in localIds }
                    .take(Limits.WANT_BATCH_MAX_IDS)
                if (missing.isNotEmpty()) {
                    transport.sendFrame(
                        endpointId,
                        PeerFrame(
                            type = PeerMessageType.WANT,
                            missionId = missionId,
                            payloadJson = json.encodeToString(
                                WantPayload(inv.sessionId, missing)
                            )
                        )
                    )
                }
            }
            PeerMessageType.WANT -> {
                if (!sess.authenticated) return
                val missionId = sess.missionId ?: frame.missionId
                val want = json.decodeFromString<WantPayload>(frame.payloadJson)
                for (id in want.eventIds.take(Limits.WANT_BATCH_MAX_IDS)) {
                    val ev = db.eventDao().getEvent(missionId, id)
                    if (ev != null && !ev.isQuarantined) {
                        transport.sendFrame(
                            endpointId,
                            PeerFrame(
                                type = PeerMessageType.EVENT,
                                missionId = missionId,
                                payloadJson = ev.envelopeJson
                            )
                        )
                    }
                }
            }
            PeerMessageType.STATUS -> {
                if (!sess.authenticated) return
                val missionId = sess.missionId ?: frame.missionId
                val status = json.decodeFromString<PeerStatusPayload>(frame.payloadJson)
                if (status.isSynthetic) return // Synthetic telemetry never updates live pilot peer table
                val member = db.rosterDao().getMember(missionId, status.senderKeyId) ?: return
                if (status.sampleAgeS < 0) return
                val nowS = clockEpochS()
                db.rosterDao().updatePeerTelemetry(
                    missionId = missionId,
                    deviceKeyId = member.deviceKeyId,
                    csi = status.csiScore,
                    stressState = status.stressState,
                    quality = status.quality,
                    charge = status.chargePercent,
                    tempC = status.tempC,
                    ageS = status.sampleAgeS,
                    revId = status.latestRouteRevisionId,
                    contactAt = nowS
                )
            }
            PeerMessageType.ERROR -> {
                val err = json.decodeFromString<PeerErrorPayload>(frame.payloadJson)
                _lastTransportError.value = "${err.code}: ${err.message}"
            }
            else -> Unit
        }
    }

    private suspend fun flushOutboxOnce(missionId: String) {
        val mission = db.missionDao().getMission(missionId) ?: return
        if (mission.state.name == "PAUSED" || mission.state.name == "EXPIRED" || mission.state.name == "PURGED") {
            return
        }
        val nowS = clockEpochS()
        if (nowS >= mission.expiresAtEpochS) return
        val pending = db.outboxDao().getPendingPeerOutbox(missionId)
        if (pending.isEmpty()) return

        // Priority + fairness: critical first; after 10 criticals allow 1 standard
        val critical = pending.filter { it.priority == EventPriority.CRITICAL }
        val standard = pending.filter { it.priority == EventPriority.STANDARD }
        val ordered = if (critical.size > Limits.FAIRNESS_CRITICAL_BEFORE_STANDARD && standard.isNotEmpty()) {
            critical.take(Limits.FAIRNESS_CRITICAL_BEFORE_STANDARD) + standard.take(1) + critical.drop(Limits.FAIRNESS_CRITICAL_BEFORE_STANDARD)
        } else {
            critical + standard
        }

        val activeSessions = sessions.values.filter { it.authenticated && it.missionId == missionId && it.peerKeyId != null }
        for (item in ordered) {
            if (item.nextAttemptEpochS > nowS) continue
            val targetKeyId = item.destination.removePrefix("PEER:")
            val sess = activeSessions.find { it.peerKeyId == targetKeyId } ?: continue
            val ev = db.eventDao().getEvent(missionId, item.eventId) ?: continue
            if (ev.isQuarantined) continue

            val sent = transport.sendFrame(
                sess.endpointId,
                PeerFrame(
                    type = PeerMessageType.EVENT,
                    missionId = missionId,
                    payloadJson = ev.envelopeJson
                )
            )
            val nextAttempt = item.attempts + 1
            val backoffS = when {
                nextAttempt <= Limits.PEER_ACK_TIMERS_S.size -> Limits.PEER_ACK_TIMERS_S[nextAttempt - 1]
                else -> Limits.PEER_RECONNECT_BACKOFF_S[
                    (nextAttempt - Limits.PEER_ACK_TIMERS_S.size - 1)
                        .coerceIn(0, Limits.PEER_RECONNECT_BACKOFF_S.lastIndex)
                ]
            }
            db.outboxDao().updateAttempt(
                missionId = missionId,
                eventId = item.eventId,
                destination = item.destination,
                state = if (sent) DeliveryState.AWAITING_RECEIPT else DeliveryState.RETRY_WAIT,
                attempts = nextAttempt,
                nextAttemptEpochS = nowS + backoffS,
                lastError = if (sent) null else "SEND_FAILED"
            )
        }
    }

    private suspend fun sendInventory(missionId: String) {
        sessions.values
            .filter { it.authenticated && it.missionId == missionId }
            .forEach { sendInventoryForEndpoint(it.endpointId, missionId) }
    }

    private suspend fun sendInventoryForEndpoint(endpointId: String, missionId: String) {
        val events = db.eventDao().getEvents(missionId).filter { !it.isQuarantined }
        val items = events.map { InventoryItemWire(it.eventId, it.envelopeHash) }
        val sessionId = UUID.randomUUID().toString().lowercase()
        val pages = items.chunked(50).ifEmpty { listOf(emptyList()) }
        pages.forEachIndexed { idx, chunk ->
            val payload = InventoryPagePayload(
                sessionId = sessionId,
                pageIndex = idx,
                isLastPage = idx == pages.lastIndex,
                items = chunk
            )
            transport.sendFrame(
                endpointId,
                PeerFrame(
                    type = PeerMessageType.INVENTORY,
                    missionId = missionId,
                    payloadJson = json.encodeToString(payload)
                )
            )
        }
    }

    private suspend fun broadcastStatus(missionId: String) {
        val obs = latestLocalObservation ?: return
        if (obs.isSynthetic) return // Never leak synthetic replay over live peer channel
        val activeSessions = sessions.values.filter { it.authenticated && it.missionId == missionId }
        if (activeSessions.isEmpty()) return
        for (sess in activeSessions) {
            sess.sessionSeq++
            val payload = PeerStatusPayload(
                senderKeyId = repository.signer.deviceKeyId,
                sessionSeq = sess.sessionSeq,
                sampleAgeS = obs.sampleAgeS,
                chargePercent = obs.latestChargePercent,
                tempC = obs.latestTempC,
                csiScore = obs.csiScore,
                stressState = obs.state.name,
                quality = obs.quality.name,
                latestRouteRevisionId = null,
                isSynthetic = false,
                signature = "auth-channel"
            )
            transport.sendFrame(
                sess.endpointId,
                PeerFrame(
                    type = PeerMessageType.STATUS,
                    missionId = missionId,
                    payloadJson = json.encodeToString(payload)
                )
            )
        }
    }

    private suspend fun sendError(endpointId: String, missionId: String, code: String, msg: String) {
        transport.sendFrame(
            endpointId,
            PeerFrame(
                type = PeerMessageType.ERROR,
                missionId = missionId,
                payloadJson = json.encodeToString(PeerErrorPayload(code, msg))
            )
        )
    }
}
