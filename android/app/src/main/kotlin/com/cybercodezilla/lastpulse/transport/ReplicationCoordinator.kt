package com.cybercodezilla.lastpulse.transport

import android.os.SystemClock
import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ColdStressState
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.LinkProbeSample
import com.cybercodezilla.lastpulse.domain.MissionState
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
import com.cybercodezilla.lastpulse.protocol.PingPayload
import com.cybercodezilla.lastpulse.protocol.PongPayload
import com.cybercodezilla.lastpulse.protocol.RosterAckPayload
import com.cybercodezilla.lastpulse.protocol.RosterBundlePayload
import com.cybercodezilla.lastpulse.protocol.RosterMemberWire
import com.cybercodezilla.lastpulse.protocol.WantPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.UUID
import kotlin.random.Random

enum class PeerAuthStage {
    DIGITS_ACCEPTED,
    HELLO_RECEIVED,
    CHALLENGE_VERIFIED,
    ROSTER_PENDING,
    ENROLLED
}

data class PendingHostApproval(
    val endpointId: String,
    val missionId: String,
    val peerKeyId: String,
    val peerPubSpki: String,
    val peerAlias: String,
    val authenticationDigits: String,
    val sessionGeneration: Long
)

/**
 * Coordinates explicit multi-stage peer auth, per-peer event authorization grants (R03),
 * lost-ACK & interrupted-enrollment recovery (R05), real PING/PONG RTT probes + signed status (R08),
 * unified policy enforcement (R09), and serialized concurrency + malformed frame isolation (R12).
 */
class ReplicationCoordinator(
    private val db: AppDatabase,
    private val repository: MissionRepository,
    val transport: PeerTransport,
    private val scope: CoroutineScope,
    private val clockEpochS: () -> Long = { System.currentTimeMillis() / 1000L },
    private val elapsedMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val json = Json { ignoreUnknownKeys = false; isLenient = false; encodeDefaults = true }
    private val rng = SecureRandom()
    private val stateMutex = Mutex()
    private var nextSessionGen = 1L

    private val _pendingVerifications = MutableStateFlow<List<PendingPeerVerification>>(emptyList())
    val pendingVerifications: StateFlow<List<PendingPeerVerification>> = _pendingVerifications.asStateFlow()

    private val _pendingHostApprovals = MutableStateFlow<List<PendingHostApproval>>(emptyList())
    val pendingHostApprovals: StateFlow<List<PendingHostApproval>> = _pendingHostApprovals.asStateFlow()

    private val _lastTransportError = MutableStateFlow<String?>(null)
    val lastTransportError: StateFlow<String?> = _lastTransportError.asStateFlow()

    private val _peerLinkProbes = MutableStateFlow<Map<String, List<LinkProbeSample>>>(emptyMap())
    val peerLinkProbes: StateFlow<Map<String, List<LinkProbeSample>>> = _peerLinkProbes.asStateFlow()

    private data class EndpointSession(
        val endpointId: String,
        val generation: Long,
        var stage: PeerAuthStage = PeerAuthStage.DIGITS_ACCEPTED,
        var missionId: String? = null,
        var isHostingMode: Boolean = false,
        var peerKeyId: String? = null,
        var peerPubSpki: String? = null,
        var peerAlias: String? = null,
        var receivedHello: Boolean = false,
        var issuedChallenge: ChallengePayload? = null,
        var challengeConsumed: Boolean = false,
        var authDigits: String = "",
        var outboundStatusSeq: Long = 0L,
        var localConnected: Boolean = false,
        var pendingInboundChallenge: ChallengePayload? = null
    )

    private val sessions = mutableMapOf<String, EndpointSession>()
    private val inFlightSends = mutableSetOf<String>()
    private val pendingPings = mutableMapOf<String, Long>()
    private var activeMissionId: String? = null
    private var isHosting: Boolean = false
    private var shareHistoryOnJoin: Boolean = false
    private var collectorJob: Job? = null
    private var outboxPumpJob: Job? = null
    private var statusJob: Job? = null
    @Volatile
    private var latestLocalObservation: ColdObservation? = null

    fun startListening() {
        if (collectorJob?.isActive == true) return
        collectorJob = scope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            transport.events.collect { ev ->
                try {
                    when (ev) {
                        is TransportEvent.VerificationRequired -> stateMutex.withLock {
                            val sess = sessions.getOrPut(ev.pending.endpointId) {
                                EndpointSession(ev.pending.endpointId, nextSessionGen++)
                            }
                            sess.authDigits = ev.pending.authenticationDigits
                            _pendingVerifications.value = (_pendingVerifications.value
                                .filterNot { it.endpointId == ev.pending.endpointId } + ev.pending)
                        }
                        is TransportEvent.Connected -> {
                            val sessToHello = stateMutex.withLock {
                                val existing = sessions[ev.endpointId]
                                val sess = existing ?: EndpointSession(ev.endpointId, nextSessionGen++).also {
                                    sessions[ev.endpointId] = it
                                }
                                sess.missionId = sess.missionId ?: activeMissionId
                                sess.isHostingMode = isHosting
                                sess.localConnected = true
                                if (!sess.receivedHello) {
                                    sess.stage = PeerAuthStage.DIGITS_ACCEPTED
                                }
                                sess
                            }
                            sendHelloAndChallenge(sessToHello)
                            maybeRespondToChallenge(ev.endpointId)
                        }
                        is TransportEvent.FrameReceived -> {
                            try {
                                handleFrame(ev.endpointId, ev.frame)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                // Isolate malformed frame to connection; keep collector alive (R12)
                                _lastTransportError.value = "Malformed peer frame rejected"
                                runCatching {
                                    sendError(ev.endpointId, ev.frame.missionId, "BAD_FRAME", "Rejected malformed payload")
                                }
                            }
                        }
                        is TransportEvent.Disconnected -> stateMutex.withLock {
                            val sess = sessions.remove(ev.endpointId)
                            _pendingVerifications.value = _pendingVerifications.value
                                .filterNot { it.endpointId == ev.endpointId }
                            _pendingHostApprovals.value = _pendingHostApprovals.value
                                .filterNot { it.endpointId == ev.endpointId }
                            sess?.peerKeyId?.let { pk ->
                                _peerLinkProbes.value = _peerLinkProbes.value - pk
                            }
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
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    _lastTransportError.value = t.message ?: "Transport loop error"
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

    fun startJoiningMission(localAlias: String, expectedMissionId: String? = null) {
        startListening()
        activeMissionId = expectedMissionId
        isHosting = false
        val opaqueAdvert = "LPJ-${UUID.randomUUID().toString().take(5).uppercase()}"
        transport.startDiscovery(opaqueAdvert)
        if (expectedMissionId != null) {
            startPumps(expectedMissionId)
        }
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
        scope.launch(Dispatchers.IO) {
            val approval = stateMutex.withLock {
                val found = _pendingHostApprovals.value.find { it.endpointId == endpointId } ?: return@withLock null
                val sess = sessions[endpointId] ?: return@withLock null
                if (sess.generation != found.sessionGeneration ||
                    sess.stage != PeerAuthStage.CHALLENGE_VERIFIED ||
                    sess.missionId != found.missionId ||
                    sess.peerKeyId != found.peerKeyId
                ) {
                    return@withLock null
                }
                _pendingHostApprovals.value = _pendingHostApprovals.value.filterNot { it.endpointId == endpointId }
                sess.stage = PeerAuthStage.ROSTER_PENDING
                found
            } ?: return@launch

            val mission = db.missionDao().getMission(approval.missionId) ?: return@launch
            if (!isMissionSyncPermitted(mission)) return@launch

            val memberWire = RosterMemberWire(
                deviceKeyId = approval.peerKeyId,
                publicKeySpki = approval.peerPubSpki,
                alias = approval.peerAlias,
                shareHistory = shareHistoryOnJoin
            )
            repository.enrollPeerPendingAck(approval.missionId, memberWire, shareHistoryOnJoin)
            sendRosterBundleToEndpoint(approval.endpointId, approval.missionId)
        }
    }

    private suspend fun sendRosterBundleToEndpoint(endpointId: String, missionId: String) {
        val mission = db.missionDao().getMission(missionId) ?: return
        val allMembers = db.rosterDao().getMembers(missionId).map {
            RosterMemberWire(
                deviceKeyId = it.deviceKeyId,
                publicKeySpki = it.publicKeySpki,
                alias = it.alias,
                shareHistory = it.shareHistory
            )
        }
        val keyset = repository.loadMissionKeysetOrNull(missionId) ?: return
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
        transport.sendFrame(
            endpointId,
            PeerFrame(
                version = Limits.PROTOCOL_VERSION,
                type = PeerMessageType.ROSTER,
                missionId = missionId,
                payloadJson = json.encodeToString(bundle)
            )
        )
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
        inFlightSends.clear()
        pendingPings.clear()
        _peerLinkProbes.value = emptyMap()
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
                sendPingToPeers(missionId)
                broadcastStatus(missionId)
                ticks++
                if (ticks % 6 == 0) {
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
        stateMutex.withLock {
            sess.issuedChallenge = challenge
            sess.challengeConsumed = false
        }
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
        when (frame.type) {
            PeerMessageType.HELLO -> {
                val hello = json.decodeFromString<HelloPayload>(frame.payloadJson)
                if (hello.protocolVersion != Limits.PROTOCOL_VERSION) {
                    sendError(endpointId, frame.missionId, "UNSUPPORTED_VERSION", "Protocol mismatch")
                    transport.disconnect(endpointId)
                    return
                }
                if (hello.deviceKeyId == repository.signer.deviceKeyId) {
                    sendError(endpointId, frame.missionId, "SELF_IDENTITY", "Rejected self key")
                    transport.disconnect(endpointId)
                    return
                }
                if (EcdsaVerifier.fingerprintFromSpkiBase64Url(hello.publicKeySpki) != hello.deviceKeyId) {
                    sendError(endpointId, frame.missionId, "INVALID_KEY", "Fingerprint mismatch")
                    transport.disconnect(endpointId)
                    return
                }
                val accepted = stateMutex.withLock {
                    val sess = sessions[endpointId] ?: return@withLock false
                    if (sess.receivedHello) return@withLock false // Reject repeated HELLO changes (R04)
                    sess.receivedHello = true
                    sess.peerKeyId = hello.deviceKeyId
                    sess.peerPubSpki = hello.publicKeySpki
                    sess.peerAlias = hello.alias.take(Limits.MISSION_ALIAS_MAX_CHARS)
                    sess.stage = PeerAuthStage.HELLO_RECEIVED
                    if (sess.missionId == null && frame.missionId != "pending") {
                        sess.missionId = frame.missionId
                    }
                    true
                }
                if (!accepted) {
                    sendError(endpointId, frame.missionId, "DUPLICATE_HELLO", "Repeated HELLO rejected")
                    transport.disconnect(endpointId)
                } else {
                    maybeRespondToChallenge(endpointId)
                }
            }

            PeerMessageType.CHALLENGE -> {
                val challenge = json.decodeFromString<ChallengePayload>(frame.payloadJson)
                val nowS = clockEpochS()
                if (challenge.expiresAtEpochS <= nowS) return
                stateMutex.withLock {
                    val sess = sessions[endpointId] ?: return@withLock
                    sess.pendingInboundChallenge = challenge
                    if (sess.missionId == null && frame.missionId != "pending") {
                        sess.missionId = frame.missionId
                    }
                }
                maybeRespondToChallenge(endpointId)
            }

            PeerMessageType.PROOF -> {
                val proof = json.decodeFromString<ChallengeProofPayload>(frame.payloadJson)
                val nowS = clockEpochS()
                val validation = stateMutex.withLock {
                    val sess = sessions[endpointId] ?: return@withLock null
                    if (sess.stage != PeerAuthStage.HELLO_RECEIVED || sess.challengeConsumed) {
                        return@withLock "BAD_STAGE_OR_REPLAY"
                    }
                    val expected = sess.issuedChallenge ?: return@withLock "NO_CHALLENGE"
                    sess.challengeConsumed = true // Consume once regardless of outcome (R04)

                    if (proof.challengeId != expected.challengeId ||
                        proof.nonce != expected.nonce ||
                        nowS > expected.expiresAtEpochS
                    ) {
                        return@withLock "CHALLENGE_EXPIRED"
                    }
                    if (proof.protocolVersion != Limits.PROTOCOL_VERSION) {
                        return@withLock "UNSUPPORTED_VERSION"
                    }
                    // Bind exact HELLO key and exact local recipient key (R04)
                    if (proof.signerKeyId != sess.peerKeyId ||
                        proof.signerPubSpki != sess.peerPubSpki ||
                        proof.peerKeyId != repository.signer.deviceKeyId
                    ) {
                        return@withLock "KEY_OR_RECIPIENT_MISMATCH"
                    }
                    val expectedMission = activeMissionId
                    if (expectedMission != null) {
                        val validMissionField = proof.missionId == expectedMission ||
                            (isHosting && proof.missionId == "pending")
                        if (!validMissionField) {
                            return@withLock "MISSION_MISMATCH"
                        }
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
                        return@withLock "BAD_PROOF_SIG"
                    }
                    sess.stage = PeerAuthStage.CHALLENGE_VERIFIED
                    null
                }
                if (validation != null) {
                    sendError(endpointId, frame.missionId, validation, "Challenge verification failed")
                    transport.disconnect(endpointId)
                    return
                }

                // Determine mission enrollment state cleanly
                val mId = activeMissionId
                if (mId != null) {
                    val mission = db.missionDao().getMission(mId)
                    val existingMember = db.rosterDao().getMember(mId, proof.signerKeyId)
                    if (existingMember != null && mission != null) {
                        if (!isMissionSyncPermitted(mission)) {
                            sendError(endpointId, mId, "MISSION_INACTIVE", "Mission is ${mission.state}")
                            return
                        }
                        val confirmedPeers = mission.rosterConfirmedByPeersCsv.split(",").toSet()
                        val isCreatorReconnecting = proof.signerKeyId == mission.creatorKeyId
                        val needsRosterRedelivery = isHosting && proof.signerKeyId !in confirmedPeers
                        stateMutex.withLock {
                            val sess = sessions[endpointId] ?: return@withLock
                            sess.missionId = mId
                            sess.stage = if (needsRosterRedelivery) PeerAuthStage.ROSTER_PENDING else PeerAuthStage.ENROLLED
                        }
                        db.rosterDao().updateReachability(mId, proof.signerKeyId, true, nowS)
                        if (needsRosterRedelivery) {
                            sendRosterBundleToEndpoint(endpointId, mId)
                        } else {
                            if (isCreatorReconnecting) {
                                sendRosterAck(endpointId, mId, mission.rosterVersion, nowS)
                            }
                            flushOutboxOnce(mId)
                            sendInventoryForEndpoint(endpointId, mId, proof.signerKeyId)
                            sendPing(endpointId, mId)
                        }
                    } else if (isHosting && mission != null &&
                        (mission.state == MissionState.DRAFT || mission.state == MissionState.PAIRING)
                    ) {
                        stateMutex.withLock {
                            val sess = sessions[endpointId] ?: return@withLock
                            sess.missionId = mId
                            _pendingHostApprovals.value = (_pendingHostApprovals.value
                                .filterNot { it.endpointId == endpointId } + PendingHostApproval(
                                endpointId = endpointId,
                                missionId = mId,
                                peerKeyId = proof.signerKeyId,
                                peerPubSpki = proof.signerPubSpki,
                                peerAlias = sess.peerAlias ?: "Peer",
                                authenticationDigits = sess.authDigits,
                                sessionGeneration = sess.generation
                            ))
                        }
                    } else {
                        sendError(endpointId, mId, "UNAUTHORIZED_PEER", "Not in mission roster")
                        transport.disconnect(endpointId)
                    }
                } else {
                    // Already-enrolled joiner reconnecting without preselected mission (R05)
                    val matchingMission = findEnrolledMissionForHost(proof.signerKeyId)
                    if (matchingMission != null) {
                        activeMissionId = matchingMission.missionId
                        stateMutex.withLock {
                            val sess = sessions[endpointId] ?: return@withLock
                            sess.missionId = matchingMission.missionId
                            sess.stage = PeerAuthStage.ENROLLED
                        }
                        if (isMissionSyncPermitted(matchingMission)) {
                            db.rosterDao().updateReachability(matchingMission.missionId, proof.signerKeyId, true, nowS)
                            sendRosterAck(endpointId, matchingMission.missionId, matchingMission.rosterVersion, nowS)
                            startPumps(matchingMission.missionId)
                            sendInventoryForEndpoint(endpointId, matchingMission.missionId, proof.signerKeyId)
                            sendPing(endpointId, matchingMission.missionId)
                        }
                    }
                }
            }

            PeerMessageType.ROSTER -> {
                val bundle = json.decodeFromString<RosterBundlePayload>(frame.payloadJson)
                val nowS = clockEpochS()
                val checkErr = stateMutex.withLock {
                    val sess = sessions[endpointId] ?: return@withLock "NO_SESSION"
                    // Must have passed challenge & must NOT accept unsolicited ROSTER after ENROLLED (R04)
                    if (sess.stage != PeerAuthStage.CHALLENGE_VERIFIED) {
                        return@withLock "UNSOLICITED_OR_UNAUTHENTICATED_ROSTER"
                    }
                    if (bundle.creatorKeyId != sess.peerKeyId || bundle.creatorPubSpki != sess.peerPubSpki) {
                        return@withLock "CREATOR_MISMATCH"
                    }
                    if (bundle.version != Limits.PROTOCOL_VERSION || bundle.expiresAtEpochS <= nowS) {
                        return@withLock "INVALID_OR_EXPIRED_ROSTER"
                    }
                    null
                }
                if (checkErr != null) {
                    sendError(endpointId, bundle.missionId, checkErr, "Rejected roster")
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
                val peerKey = stateMutex.withLock {
                    val sess = sessions[endpointId] ?: return@withLock null
                    sess.stage = PeerAuthStage.ENROLLED
                    sess.missionId = bundle.missionId
                    sess.peerKeyId
                } ?: return
                activeMissionId = bundle.missionId
                sendRosterAck(endpointId, bundle.missionId, bundle.rosterVersion, nowS)
                startPumps(bundle.missionId)
                sendInventoryForEndpoint(endpointId, bundle.missionId, peerKey)
                sendPing(endpointId, bundle.missionId)
            }

            PeerMessageType.ROSTER_ACK -> {
                val ack = json.decodeFromString<RosterAckPayload>(frame.payloadJson)
                val verified = stateMutex.withLock {
                    val sess = sessions[endpointId] ?: return@withLock false
                    if (sess.stage != PeerAuthStage.ROSTER_PENDING && sess.stage != PeerAuthStage.ENROLLED) {
                        return@withLock false
                    }
                    if (ack.receiverKeyId != sess.peerKeyId || ack.missionId != sess.missionId) {
                        return@withLock false
                    }
                    val pub = sess.peerPubSpki ?: return@withLock false
                    val bytes = EnvelopeCodec.canonicalRosterAckBytes(
                        ack.missionId, ack.rosterVersion, ack.receiverKeyId, ack.committedAtEpochS
                    )
                    if (!EcdsaVerifier.verifyDerSignature(pub, bytes, ack.signature)) {
                        return@withLock false
                    }
                    sess.stage = PeerAuthStage.ENROLLED
                    true
                }
                if (!verified) return
                repository.confirmPeerRosterAck(ack.missionId, ack.receiverKeyId)
                flushOutboxOnce(ack.missionId)
                sendInventoryForEndpoint(endpointId, ack.missionId, ack.receiverKeyId)
                sendPing(endpointId, ack.missionId)
            }

            PeerMessageType.EVENT -> {
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val mission = db.missionDao().getMission(sessInfo.first) ?: return
                if (!isMissionSyncPermitted(mission)) {
                    sendError(endpointId, sessInfo.first, "MISSION_INACTIVE", "Sync paused or expired")
                    return
                }
                val receiptRes = repository.ingestPeerEnvelope(sessInfo.first, frame.payloadJson)
                receiptRes.onSuccess { receipt ->
                    transport.sendFrame(
                        endpointId,
                        PeerFrame(
                            type = PeerMessageType.RECEIPT,
                            missionId = sessInfo.first,
                            payloadJson = json.encodeToString(receipt)
                        )
                    )
                }.onFailure { err ->
                    sendError(endpointId, sessInfo.first, "EVENT_REJECTED", err.message ?: "Rejected")
                }
            }

            PeerMessageType.RECEIPT -> {
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val receipt = json.decodeFromString<PeerReceiptV1>(frame.payloadJson)
                if (receipt.receiverKeyId != sessInfo.second || receipt.missionId != sessInfo.first) {
                    return // Receipt receiver MUST match authenticated peer (R05)
                }
                repository.recordVerifiedPeerReceipt(receipt)
            }

            PeerMessageType.INVENTORY -> {
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val (missionId, _) = sessInfo
                val mission = db.missionDao().getMission(missionId) ?: return
                if (!isMissionSyncPermitted(mission)) return

                val inv = json.decodeFromString<InventoryPagePayload>(frame.payloadJson)
                val localById = db.eventDao().getEvents(missionId).associateBy { it.eventId }
                val missing = mutableListOf<String>()
                for (item in inv.items) {
                    val local = localById[item.eventId]
                    if (local == null) {
                        missing.add(item.eventId)
                    } else if (local.envelopeHash != item.envelopeHash) {
                        _lastTransportError.value = "Hash conflict on event ${item.eventId.take(8)}; kept local copy"
                    }
                }
                if (missing.isNotEmpty()) {
                    transport.sendFrame(
                        endpointId,
                        PeerFrame(
                            type = PeerMessageType.WANT,
                            missionId = missionId,
                            payloadJson = json.encodeToString(WantPayload(inv.sessionId, missing.take(Limits.WANT_BATCH_MAX_IDS)))
                        )
                    )
                }
            }

            PeerMessageType.WANT -> {
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val (missionId, peerKeyId) = sessInfo
                val mission = db.missionDao().getMission(missionId) ?: return
                if (!isMissionSyncPermitted(mission)) return

                val want = json.decodeFromString<WantPayload>(frame.payloadJson)
                for (id in want.eventIds.take(Limits.WANT_BATCH_MAX_IDS)) {
                    // Enforce per-peer authorization grant before returning any event (R03)
                    if (!repository.isEventAuthorizedForPeer(missionId, peerKeyId, id)) {
                        continue
                    }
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
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val (missionId, peerKeyId) = sessInfo
                val status = json.decodeFromString<PeerStatusPayload>(frame.payloadJson)
                if (status.isSynthetic) return
                if (status.senderKeyId != peerKeyId || status.missionId != missionId) return
                if (status.sampleAgeS < 0 || status.sampleAgeS > 86400L) return
                val member = db.rosterDao().getMember(missionId, peerKeyId) ?: return
                if (status.sessionSeq <= member.lastSessionSeq) return // Reject stale/replayed seq (R08)
                val sigBytes = EnvelopeCodec.canonicalPeerStatusBytes(status)
                if (!EcdsaVerifier.verifyDerSignature(member.publicKeySpki, sigBytes, status.signature)) {
                    return // Reject forged/unsigned status (R08)
                }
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
                    receivedElapsedMs = elapsedMs(),
                    sessionSeq = status.sessionSeq,
                    revId = status.latestRouteRevisionId,
                    contactAt = nowS
                )
            }

            PeerMessageType.PING -> {
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val ping = json.decodeFromString<PingPayload>(frame.payloadJson)
                transport.sendFrame(
                    endpointId,
                    PeerFrame(
                        type = PeerMessageType.PONG,
                        missionId = sessInfo.first,
                        payloadJson = json.encodeToString(PongPayload(ping.probeId, ping.sentElapsedMs))
                    )
                )
            }

            PeerMessageType.PONG -> {
                val sessInfo = enrolledSessionInfo(endpointId, frame.missionId) ?: return
                val pong = json.decodeFromString<PongPayload>(frame.payloadJson)
                val sentAt = pendingPings.remove(pong.probeId) ?: return
                val nowElapsed = elapsedMs()
                val rtt = (nowElapsed - sentAt).coerceAtLeast(0L).toDouble()
                val updated = (_peerLinkProbes.value[sessInfo.second].orEmpty() + LinkProbeSample(rtt, nowElapsed))
                    .takeLast(Limits.RANK_MAX_LINK_PROBES)
                _peerLinkProbes.value = _peerLinkProbes.value + (sessInfo.second to updated)
            }

            PeerMessageType.ERROR -> {
                val err = json.decodeFromString<PeerErrorPayload>(frame.payloadJson)
                _lastTransportError.value = "${err.code}: ${err.message}"
            }

            else -> Unit
        }
    }

    private suspend fun maybeRespondToChallenge(endpointId: String) {
        val snap = stateMutex.withLock {
            val sess = sessions[endpointId] ?: return@withLock null
            if (!sess.localConnected) return@withLock null
            val pk = sess.peerKeyId ?: return@withLock null
            val ch = sess.pendingInboundChallenge ?: return@withLock null
            sess.pendingInboundChallenge = null
            val mId = sess.missionId ?: "pending"
            Triple(pk, ch, mId)
        } ?: return
        val (peerKeyId, challenge, mId) = snap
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

    private suspend fun sendRosterAck(endpointId: String, missionId: String, rosterVersion: Int, nowS: Long) {
        val bytes = EnvelopeCodec.canonicalRosterAckBytes(
            missionId, rosterVersion, repository.signer.deviceKeyId, nowS
        )
        val ack = RosterAckPayload(
            missionId = missionId,
            rosterVersion = rosterVersion,
            receiverKeyId = repository.signer.deviceKeyId,
            committedAtEpochS = nowS,
            signature = repository.signer.sign(bytes)
        )
        transport.sendFrame(
            endpointId,
            PeerFrame(type = PeerMessageType.ROSTER_ACK, missionId = missionId, payloadJson = json.encodeToString(ack))
        )
    }

    private suspend fun sendPingToPeers(missionId: String) {
        val endpoints = stateMutex.withLock {
            sessions.values.filter { it.stage == PeerAuthStage.ENROLLED && it.missionId == missionId }.map { it.endpointId }
        }
        endpoints.forEach { sendPing(it, missionId) }
    }

    private suspend fun sendPing(endpointId: String, missionId: String) {
        val id = UUID.randomUUID().toString().lowercase()
        val nowEl = elapsedMs()
        pendingPings[id] = nowEl
        transport.sendFrame(
            endpointId,
            PeerFrame(type = PeerMessageType.PING, missionId = missionId, payloadJson = json.encodeToString(PingPayload(id, nowEl)))
        )
    }

    private suspend fun enrolledSessionInfo(endpointId: String, frameMissionId: String): Pair<String, String>? =
        stateMutex.withLock {
            val sess = sessions[endpointId] ?: return@withLock null
            if (sess.stage != PeerAuthStage.ENROLLED) return@withLock null
            val pk = sess.peerKeyId ?: return@withLock null
            val mId = sess.missionId ?: return@withLock null
            if (frameMissionId != mId) return@withLock null
            mId to pk
        }

    private suspend fun findEnrolledMissionForHost(hostKeyId: String): com.cybercodezilla.lastpulse.data.MissionEntity? {
        val candidate = db.missionDao().getCurrentActiveMission() ?: return null
        if (candidate.creatorKeyId != hostKeyId) return null
        return if (db.rosterDao().getMember(candidate.missionId, repository.signer.deviceKeyId) != null) candidate else null
    }

    private suspend fun isMissionSyncPermitted(mission: com.cybercodezilla.lastpulse.data.MissionEntity): Boolean {
        if (mission.isReadOnlyRestored) return false
        if (mission.state != MissionState.ACTIVE && mission.state != MissionState.PAIRING && mission.state != MissionState.DRAFT) {
            return false
        }
        val nowS = clockEpochS()
        if (nowS >= mission.expiresAtEpochS) {
            repository.enforceExpiryIfDue(mission.missionId)
            return false
        }
        if (nowS + 300L < mission.maxSeenWallEpochS) return false
        return true
    }

    private suspend fun flushOutboxOnce(missionId: String) {
        val mission = db.missionDao().getMission(missionId) ?: return
        if (!isMissionSyncPermitted(mission)) return
        val nowS = clockEpochS()

        val due = db.outboxDao().getDuePeerOutbox(missionId, nowS)
        if (due.isEmpty()) return

        // Under ELEVATED cold stress, prioritize CRITICAL and defer STANDARD optional events (R08)
        val isElevatedCold = latestLocalObservation?.state == ColdStressState.ELEVATED
        val critical = due.filter { it.priority == EventPriority.CRITICAL }
        val standard = if (isElevatedCold) emptyList() else due.filter { it.priority == EventPriority.STANDARD }
        val ordered = if (critical.size > Limits.FAIRNESS_CRITICAL_BEFORE_STANDARD && standard.isNotEmpty()) {
            critical.take(Limits.FAIRNESS_CRITICAL_BEFORE_STANDARD) + standard.take(1) + critical.drop(Limits.FAIRNESS_CRITICAL_BEFORE_STANDARD)
        } else {
            critical + standard
        }

        val enrolledSessions = stateMutex.withLock {
            sessions.values.filter { it.stage == PeerAuthStage.ENROLLED && it.missionId == missionId && it.peerKeyId != null }.toList()
        }

        for (item in ordered) {
            val targetKeyId = item.destination.removePrefix("PEER:")
            if (!repository.isEventAuthorizedForPeer(missionId, targetKeyId, item.eventId)) continue
            val sess = enrolledSessions.find { it.peerKeyId == targetKeyId } ?: continue
            val flightKey = "$missionId|${item.eventId}|${item.destination}"
            val claimed = stateMutex.withLock { inFlightSends.add(flightKey) }
            if (!claimed) continue

            try {
                val ev = db.eventDao().getEvent(missionId, item.eventId) ?: continue
                if (ev.isQuarantined) continue
                val sent = transport.sendFrame(
                    sess.endpointId,
                    PeerFrame(type = PeerMessageType.EVENT, missionId = missionId, payloadJson = ev.envelopeJson)
                )
                val nextAttempt = item.attempts + 1
                val backoffS = when {
                    nextAttempt <= Limits.PEER_ACK_TIMERS_S.size -> Limits.PEER_ACK_TIMERS_S[nextAttempt - 1]
                    else -> Limits.PEER_RECONNECT_BACKOFF_S[
                        (nextAttempt - Limits.PEER_ACK_TIMERS_S.size - 1)
                            .coerceIn(0, Limits.PEER_RECONNECT_BACKOFF_S.lastIndex)
                    ]
                }
                db.outboxDao().updateAttemptIfNotVerified(
                    missionId = missionId,
                    eventId = item.eventId,
                    destination = item.destination,
                    state = if (sent) DeliveryState.AWAITING_RECEIPT else DeliveryState.RETRY_WAIT,
                    attempts = nextAttempt,
                    nextAttemptEpochS = nowS + backoffS,
                    lastError = if (sent) null else "SEND_FAILED"
                )
            } finally {
                stateMutex.withLock { inFlightSends.remove(flightKey) }
            }
        }
    }

    private suspend fun sendInventory(missionId: String) {
        val enrolled = stateMutex.withLock {
            sessions.values.filter { it.stage == PeerAuthStage.ENROLLED && it.missionId == missionId && it.peerKeyId != null }
                .map { it.endpointId to it.peerKeyId!! }
        }
        for ((ep, peerKey) in enrolled) {
            sendInventoryForEndpoint(ep, missionId, peerKey)
        }
    }

    private suspend fun sendInventoryForEndpoint(endpointId: String, missionId: String, peerKeyId: String) {
        val mission = db.missionDao().getMission(missionId) ?: return
        if (!isMissionSyncPermitted(mission)) return
        val events = repository.getAuthorizedEventsForPeer(missionId, peerKeyId)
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
                PeerFrame(type = PeerMessageType.INVENTORY, missionId = missionId, payloadJson = json.encodeToString(payload))
            )
        }
    }

    private suspend fun broadcastStatus(missionId: String) {
        val mission = db.missionDao().getMission(missionId) ?: return
        if (!isMissionSyncPermitted(mission)) return
        val obs = latestLocalObservation ?: return
        if (obs.isSynthetic) return
        val activeSessions = stateMutex.withLock {
            sessions.values.filter { it.stage == PeerAuthStage.ENROLLED && it.missionId == missionId }.toList()
        }
        for (sess in activeSessions) {
            val seq = stateMutex.withLock { ++sess.outboundStatusSeq }
            val unsigned = PeerStatusPayload(
                missionId = missionId,
                senderKeyId = repository.signer.deviceKeyId,
                sessionSeq = seq,
                sampleAgeS = obs.sampleAgeS,
                chargePercent = obs.latestChargePercent,
                tempC = obs.latestTempC,
                csiScore = obs.csiScore,
                stressState = obs.state.name,
                quality = obs.quality.name,
                latestRouteRevisionId = null,
                isSynthetic = false,
                signature = ""
            )
            val sig = repository.signer.sign(EnvelopeCodec.canonicalPeerStatusBytes(unsigned))
            val signedPayload = unsigned.copy(signature = sig)
            transport.sendFrame(
                sess.endpointId,
                PeerFrame(type = PeerMessageType.STATUS, missionId = missionId, payloadJson = json.encodeToString(signedPayload))
            )
        }
    }

    private suspend fun sendError(endpointId: String, missionId: String, code: String, msg: String) {
        transport.sendFrame(
            endpointId,
            PeerFrame(type = PeerMessageType.ERROR, missionId = missionId, payloadJson = json.encodeToString(PeerErrorPayload(code, msg)))
        )
    }
}
