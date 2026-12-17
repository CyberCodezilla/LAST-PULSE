package com.cybercodezilla.lastpulse.data

import android.content.Context
import com.cybercodezilla.lastpulse.crypto.AndroidKeystoreSigner
import com.cybercodezilla.lastpulse.crypto.AndroidKeystoreWrapper
import com.cybercodezilla.lastpulse.crypto.DeviceIdentitySigner
import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.crypto.KeyWrapper
import com.cybercodezilla.lastpulse.crypto.TinkMissionCrypto
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.EventKind
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.EventReducer
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.MissionEventContent
import com.cybercodezilla.lastpulse.domain.MissionState
import com.cybercodezilla.lastpulse.domain.PeerCopySummary
import com.cybercodezilla.lastpulse.domain.ProtectedRecoveryPayload
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.ReducedMissionState
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.domain.VerifiedMissionEvent
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.BackupHeaderV1
import com.cybercodezilla.lastpulse.protocol.BackupRoutePlaintext
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.PeerEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.PeerReceiptV1
import com.cybercodezilla.lastpulse.protocol.RosterMemberWire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.time.ZoneId
import java.util.UUID

data class MissionSnapshot(
    val mission: MissionEntity,
    val localIdentity: LocalIdentityEntity,
    val roster: List<RosterMemberEntity>,
    val reduced: ReducedMissionState,
    val peerReceipts: List<PeerReceiptEntity>,
    val cloudReceipts: List<CloudReceiptEntity>,
    val outbox: List<OutboxEntity>,
    val roleHint: RoleHintEntity?,
    val clockUncertain: Boolean
)

object SyntheticRouteExamples {
    fun examples(nowEpochS: Long): List<RouteCard> {
        val tz = ZoneId.systemDefault().id
        return listOf(
            RouteCard(
                alias = "Kufri Ridge Day Loop (Synthetic)",
                meetingPoint = "Forest Gate Trailhead Shelter",
                returnTimeEpochS = nowEpochS + 6 * 3600L,
                returnTimeZoneId = tz,
                checkpoints = listOf(
                    "CP1: Cedar Saddle Bench (2,420 m)",
                    "CP2: Firewatch Ridge Marker",
                    "CP3: East Descent Junction"
                ),
                emergencyContactLabel = "Base Check-In Desk (Synthetic)",
                emergencyContactValue = "+91-00000-00001",
                notes = "SYNTHETIC EXAMPLE CARD — not a real route or real emergency contact."
            ),
            RouteCard(
                alias = "Solang Valley Loop (Synthetic)",
                meetingPoint = "North Bridge Timber Hut",
                returnTimeEpochS = nowEpochS + 5 * 3600L,
                returnTimeZoneId = tz,
                checkpoints = listOf(
                    "CP1: Stream Crossing Cairn",
                    "CP2: Meadow Weather Post"
                ),
                emergencyContactLabel = "Camp Coordinator (Synthetic)",
                emergencyContactValue = "+91-00000-00002",
                notes = "SYNTHETIC EXAMPLE CARD — carries independent route backup only."
            )
        )
    }
}

class MissionRepository(
    private val db: AppDatabase,
    private val keyDir: File,
    val signer: DeviceIdentitySigner,
    private val keyWrapper: KeyWrapper,
    private val clockEpochS: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    private val json = Json { ignoreUnknownKeys = false; isLenient = false; encodeDefaults = true }
    private val secureRandom = SecureRandom()

    companion object {
        fun createDefault(context: Context): MissionRepository {
            val db = AppDatabase.getInstance(context)
            val dir = File(context.filesDir, "mission_keys")
            return MissionRepository(
                db = db,
                keyDir = dir,
                signer = AndroidKeystoreSigner(),
                keyWrapper = AndroidKeystoreWrapper()
            )
        }
    }

    suspend fun ensureLocalIdentity(defaultAlias: String = "Trekker"): LocalIdentityEntity =
        withContext(Dispatchers.IO) {
            val existing = db.identityDao().get()
            if (existing != null) return@withContext existing
            val settings = db.settingsDao().get() ?: SettingsEntity(localAlias = defaultAlias).also {
                db.settingsDao().upsert(it)
            }
            val id = LocalIdentityEntity(
                deviceKeyId = signer.deviceKeyId,
                publicKeySpki = signer.publicKeySpkiBase64Url,
                installId = UUID.randomUUID().toString().lowercase(),
                alias = settings.localAlias,
                createdAtEpochS = clockEpochS()
            )
            db.identityDao().upsert(id)
            id
        }

    fun observeAllMissions(): Flow<List<MissionEntity>> = db.missionDao().observeAll()

    fun observeSettings(): Flow<SettingsEntity?> = db.settingsDao().observe()

    suspend fun updateSettings(alias: String, highContrast: Boolean, reduceMotion: Boolean) =
        withContext(Dispatchers.IO) {
            val current = db.settingsDao().get() ?: SettingsEntity()
            val cleanAlias = alias.trim().take(Limits.MISSION_ALIAS_MAX_CHARS).ifEmpty { "Trekker" }
            db.settingsDao().upsert(
                current.copy(
                    localAlias = cleanAlias,
                    highContrastMode = highContrast,
                    reduceMotionOverride = reduceMotion
                )
            )
            db.identityDao().get()?.let { id ->
                db.identityDao().upsert(id.copy(alias = cleanAlias))
            }
        }

    fun observeMissionSnapshot(missionId: String): Flow<MissionSnapshot?> {
        return combine(
            db.missionDao().observeMission(missionId),
            db.rosterDao().observeMembers(missionId),
            db.eventDao().observeEvents(missionId),
            db.receiptDao().observePeerReceipts(missionId),
            db.receiptDao().observeCloudReceipts(missionId),
            db.outboxDao().observeOutbox(missionId),
            db.roleHintDao().observe(missionId)
        ) { arr ->
            val mission = arr[0] as MissionEntity? ?: return@combine null
            @Suppress("UNCHECKED_CAST")
            val roster = arr[1] as List<RosterMemberEntity>
            @Suppress("UNCHECKED_CAST")
            val events = arr[2] as List<EventEntity>
            @Suppress("UNCHECKED_CAST")
            val peerReceipts = arr[3] as List<PeerReceiptEntity>
            @Suppress("UNCHECKED_CAST")
            val cloudReceipts = arr[4] as List<CloudReceiptEntity>
            @Suppress("UNCHECKED_CAST")
            val outbox = arr[5] as List<OutboxEntity>
            val roleHint = arr[6] as RoleHintEntity?

            val identity = ensureLocalIdentity()
            val nowS = clockEpochS()
            val clockUncertain = nowS + 300L < mission.maxSeenWallEpochS
            val keysetBytes = loadMissionKeysetOrNull(missionId)
            val memberPubs = roster.associate { it.deviceKeyId to it.publicKeySpki }

            val verifiedEvents = if (keysetBytes == null) {
                emptyList()
            } else {
                events.filter { !it.isQuarantined && it.expiresAtEpochS > nowS }.mapNotNull { row ->
                    val pub = memberPubs[row.authorKeyId] ?: return@mapNotNull null
                    runCatching {
                        val (env, content) = EnvelopeCodec.verifyAndDecryptPeerEvent(
                            rawEnvelopeJson = row.envelopeJson,
                            expectedMissionId = missionId,
                            expectedRosterVersion = mission.rosterVersion,
                            authorPubSpkiBase64Url = pub,
                            missionKeysetBytes = keysetBytes
                        )
                        VerifiedMissionEvent(
                            eventId = env.eventId,
                            authorKeyId = env.authorKeyId,
                            envelopeHash = row.envelopeHash,
                            cloudAllowed = env.cloudAllowed,
                            expiresAtEpochS = env.expiresAt,
                            content = content
                        )
                    }.getOrNull()
                }
            }

            // First reduce without peer summary to determine latest active route hash
            val prelim = EventReducer.reduce(
                events = verifiedEvents,
                creatorKeyId = mission.creatorKeyId,
                peerCopies = emptyList(),
                cloudStoredSourceEventIds = cloudReceipts.map { it.sourceEventId }.toSet()
            )
            val latestRev = prelim.activeRouteEvent

            val peerCopies = roster
                .filter { it.deviceKeyId != identity.deviceKeyId }
                .map { member ->
                    val receiptsForPeer = peerReceipts.filter { it.receiverKeyId == member.deviceKeyId }
                    val hasLatest = latestRev != null && receiptsForPeer.any {
                        it.eventId == latestRev.eventId && it.envelopeHash == latestRev.envelopeHash
                    }
                    val lastVerified = receiptsForPeer.maxOfOrNull { it.verifiedAtEpochS }
                    PeerCopySummary(
                        peerKeyId = member.deviceKeyId,
                        peerAlias = member.alias,
                        hasLatestRevision = hasLatest,
                        verifiedAtEpochS = lastVerified,
                        reachable = member.isReachable,
                        lastContactEpochS = member.lastContactEpochS
                    )
                }

            val reduced = EventReducer.reduce(
                events = verifiedEvents,
                creatorKeyId = mission.creatorKeyId,
                peerCopies = peerCopies,
                cloudStoredSourceEventIds = cloudReceipts.map { it.sourceEventId }.toSet()
            )

            MissionSnapshot(
                mission = mission,
                localIdentity = identity,
                roster = roster,
                reduced = reduced,
                peerReceipts = peerReceipts,
                cloudReceipts = cloudReceipts,
                outbox = outbox,
                roleHint = roleHint,
                clockUncertain = clockUncertain
            )
        }.flowOn(Dispatchers.IO)
    }

    suspend fun createMission(
        routeCard: RouteCard,
        retentionDays: Int,
        cloudConsentForRoot: Boolean,
        activateLocalOnlyImmediately: Boolean = false,
        isSyntheticDemo: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val identity = ensureLocalIdentity()
        val errors = routeCard.validate()
        require(errors.isEmpty()) { errors.joinToString("; ") }
        require(retentionDays in Limits.RETENTION_MIN_DAYS..Limits.RETENTION_MAX_DAYS) {
            "Retention must be ${Limits.RETENTION_MIN_DAYS}..${Limits.RETENTION_MAX_DAYS} days"
        }

        val nowS = clockEpochS()
        val expiresAtS = nowS + retentionDays * 86400L
        val missionId = UUID.randomUUID().toString().lowercase()

        // Generate & wrap Tink mission keyset + separate 256-bit cloud backup key
        val missionKeyset = TinkMissionCrypto.generateMissionKeysetSerialized()
        val wrappedMissionKey = keyWrapper.wrap(missionId, missionKeyset)
        TinkMissionCrypto.persistWrappedKey(keyDir, missionId, wrappedMissionKey)

        val backupKeyBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        val wrappedBackupKey = keyWrapper.wrap("${missionId}_bkey", backupKeyBytes)
        File(keyDir, "$missionId.bkey").writeBytes(wrappedBackupKey)

        val mission = MissionEntity(
            missionId = missionId,
            creatorKeyId = identity.deviceKeyId,
            creatorPubSpki = identity.publicKeySpki,
            state = if (activateLocalOnlyImmediately) MissionState.ACTIVE else MissionState.DRAFT,
            rosterVersion = 1,
            createdAtEpochS = nowS,
            expiresAtEpochS = expiresAtS,
            maxSeenWallEpochS = nowS,
            isReadOnlyRestored = false,
            isSyntheticDemo = isSyntheticDemo,
            cloudConsentForRoot = cloudConsentForRoot,
            cloudSyncEnabled = false,
            cloudRecoveryVerified = false,
            cloudState = if (cloudConsentForRoot) CloudBackupState.CONSENTED else CloudBackupState.DISABLED,
            cloudGeneration = 1,
            cloudHeadHash = null,
            cloudEventCount = 0,
            cloudBytesTotal = 0L,
            lastCloudError = null
        )
        db.missionDao().upsert(mission)
        db.rosterDao().upsertAll(
            listOf(
                RosterMemberEntity(
                    missionId = missionId,
                    deviceKeyId = identity.deviceKeyId,
                    publicKeySpki = identity.publicKeySpki,
                    alias = identity.alias,
                    shareHistory = true,
                    isCreator = true,
                    isReachable = true,
                    lastContactEpochS = nowS,
                    lastKnownRevisionId = null,
                    lastCsiScore = null,
                    lastStressState = null,
                    lastTelemetryQuality = null,
                    lastChargePercent = null,
                    lastTempC = null,
                    lastSampleAgeS = null
                )
            )
        )

        val eventId = UUID.randomUUID().toString().lowercase()
        val content = MissionEventContent(
            kind = EventKind.ROUTE_REVISION,
            createdAtEpochS = nowS,
            revisionNumber = 1,
            parentEventIds = emptyList(),
            routeCard = routeCard
        )
        val (env, hash) = EnvelopeCodec.sealAndSignPeerEvent(
            missionId = missionId,
            rosterVersion = 1,
            eventId = eventId,
            priority = EventPriority.CRITICAL,
            cloudAllowed = cloudConsentForRoot,
            expiresAt = expiresAtS,
            content = content,
            missionKeysetBytes = missionKeyset,
            signer = signer
        )
        val entity = EventEntity(
            missionId = missionId,
            eventId = eventId,
            envelopeHash = hash,
            authorKeyId = identity.deviceKeyId,
            priority = EventPriority.CRITICAL,
            cloudAllowed = cloudConsentForRoot,
            expiresAtEpochS = expiresAtS,
            envelopeJson = EnvelopeCodec.serializePeerEnvelope(env),
            committedAtEpochS = nowS
        )
        val outbox = if (cloudConsentForRoot) {
            listOf(
                OutboxEntity(
                    missionId = missionId,
                    eventId = eventId,
                    destination = "CLOUD",
                    priority = EventPriority.CRITICAL,
                    state = DeliveryState.QUEUED,
                    attempts = 0,
                    nextAttemptEpochS = nowS,
                    lastErrorCode = null,
                    envelopeHash = hash
                )
            )
        } else {
            emptyList()
        }
        db.missionTxDao().commitEventWithOutbox(db.eventDao(), db.outboxDao(), entity, outbox)
        missionId
    }

    suspend fun enrollPeerAndLockRoster(
        missionId: String,
        peerMember: RosterMemberWire,
        shareHistory: Boolean
    ) = withContext(Dispatchers.IO) {
        val mission = db.missionDao().getMission(missionId) ?: error("Mission missing")
        require(mission.state == MissionState.DRAFT || mission.state == MissionState.PAIRING) {
            "Roster is already locked (${mission.state})"
        }
        val currentMembers = db.rosterDao().getMembers(missionId)
        require(currentMembers.size < Limits.P0_MAX_DEVICES_PER_MISSION ||
            currentMembers.any { it.deviceKeyId == peerMember.deviceKeyId }
        ) {
            "P0 roster cap (${Limits.P0_MAX_DEVICES_PER_MISSION}) reached"
        }
        val nowS = clockEpochS()
        val existing = currentMembers.find { it.deviceKeyId == peerMember.deviceKeyId }
        if (existing == null) {
            db.rosterDao().upsertAll(
                listOf(
                    RosterMemberEntity(
                        missionId = missionId,
                        deviceKeyId = peerMember.deviceKeyId,
                        publicKeySpki = peerMember.publicKeySpki,
                        alias = peerMember.alias.take(Limits.MISSION_ALIAS_MAX_CHARS),
                        shareHistory = shareHistory,
                        isCreator = false,
                        isReachable = true,
                        lastContactEpochS = nowS,
                        lastKnownRevisionId = null,
                        lastCsiScore = null,
                        lastStressState = null,
                        lastTelemetryQuality = null,
                        lastChargePercent = null,
                        lastTempC = null,
                        lastSampleAgeS = null
                    )
                )
            )
        }
        db.missionDao().updateState(missionId, MissionState.ACTIVE)

        // Enqueue current permitted events to this peer immediately (§11.4 replicate before danger)
        val events = db.eventDao().getEvents(missionId).filter { !it.isQuarantined }
        val toQueue = if (shareHistory) {
            events
        } else {
            events.filter { it.priority == EventPriority.CRITICAL }.takeLast(1)
        }
        val outboxItems = toQueue.map { ev ->
            OutboxEntity(
                missionId = missionId,
                eventId = ev.eventId,
                destination = "PEER:${peerMember.deviceKeyId}",
                priority = ev.priority,
                state = DeliveryState.QUEUED,
                attempts = 0,
                nextAttemptEpochS = nowS,
                lastErrorCode = null,
                envelopeHash = ev.envelopeHash
            )
        }
        if (outboxItems.isNotEmpty()) {
            db.outboxDao().upsertAll(outboxItems)
        }
    }

    suspend fun joinMissionFromHostRoster(
        missionId: String,
        creatorKeyId: String,
        creatorPubSpki: String,
        rosterVersion: Int,
        createdAtEpochS: Long,
        expiresAtEpochS: Long,
        members: List<RosterMemberWire>,
        missionKeysetBytes: ByteArray
    ) = withContext(Dispatchers.IO) {
        val identity = ensureLocalIdentity()
        val wrapped = keyWrapper.wrap(missionId, missionKeysetBytes)
        TinkMissionCrypto.persistWrappedKey(keyDir, missionId, wrapped)

        val nowS = clockEpochS()
        val mission = MissionEntity(
            missionId = missionId,
            creatorKeyId = creatorKeyId,
            creatorPubSpki = creatorPubSpki,
            state = MissionState.ACTIVE,
            rosterVersion = rosterVersion,
            createdAtEpochS = createdAtEpochS,
            expiresAtEpochS = expiresAtEpochS,
            maxSeenWallEpochS = nowS,
            isReadOnlyRestored = false,
            isSyntheticDemo = false,
            cloudConsentForRoot = false,
            cloudSyncEnabled = false,
            cloudRecoveryVerified = false,
            cloudState = CloudBackupState.DISABLED,
            cloudGeneration = 1,
            cloudHeadHash = null,
            cloudEventCount = 0,
            cloudBytesTotal = 0L,
            lastCloudError = null
        )
        db.missionDao().upsert(mission)
        db.rosterDao().upsertAll(
            members.map { m ->
                RosterMemberEntity(
                    missionId = missionId,
                    deviceKeyId = m.deviceKeyId,
                    publicKeySpki = m.publicKeySpki,
                    alias = m.alias,
                    shareHistory = m.shareHistory,
                    isCreator = m.deviceKeyId == creatorKeyId,
                    isReachable = m.deviceKeyId == identity.deviceKeyId || m.deviceKeyId == creatorKeyId,
                    lastContactEpochS = nowS,
                    lastKnownRevisionId = null,
                    lastCsiScore = null,
                    lastStressState = null,
                    lastTelemetryQuality = null,
                    lastChargePercent = null,
                    lastTempC = null,
                    lastSampleAgeS = null
                )
            }
        )
    }

    suspend fun saveUpdatedRouteRevision(
        missionId: String,
        routeCard: RouteCard,
        parentEventIds: List<String>,
        newRevisionNumber: Int,
        cloudAllowed: Boolean
    ): String = withContext(Dispatchers.IO) {
        val mission = assertWritableCreatorMission(missionId)
        val totalCount = db.eventDao().countEvents(missionId)
        require(totalCount < Limits.LOCAL_MISSION_MAX_EVENTS) {
            "Mission event cap (${Limits.LOCAL_MISSION_MAX_EVENTS}) reached; create a new mission"
        }

        val nowS = clockEpochS()
        require(nowS < mission.expiresAtEpochS) { "Mission expired" }
        val keyset = loadMissionKeysetOrNull(missionId) ?: error("Mission key missing")
        val eventId = UUID.randomUUID().toString().lowercase()
        val content = MissionEventContent(
            kind = EventKind.ROUTE_REVISION,
            createdAtEpochS = nowS,
            revisionNumber = newRevisionNumber,
            parentEventIds = parentEventIds,
            routeCard = routeCard
        )
        val (env, hash) = EnvelopeCodec.sealAndSignPeerEvent(
            missionId = missionId,
            rosterVersion = mission.rosterVersion,
            eventId = eventId,
            priority = EventPriority.CRITICAL,
            cloudAllowed = cloudAllowed,
            expiresAt = mission.expiresAtEpochS,
            content = content,
            missionKeysetBytes = keyset,
            signer = signer
        )
        commitLocalEventAndEnqueue(mission, eventId, hash, EventPriority.CRITICAL, cloudAllowed, env, nowS)
        eventId
    }

    suspend fun postCheckIn(
        missionId: String,
        text: String,
        lat: Double? = null,
        lon: Double? = null,
        accuracyMeters: Float? = null
    ): String = withContext(Dispatchers.IO) {
        val mission = assertWritableParticipantMission(missionId)
        val stdCount = db.eventDao().countEventsByPriority(missionId, EventPriority.STANDARD)
        require(stdCount < Limits.LOCAL_STANDARD_EVENT_CAP) {
            "Standard check-in cap (${Limits.LOCAL_STANDARD_EVENT_CAP}) reached (critical slots reserved)"
        }
        val nowS = clockEpochS()
        require(nowS < mission.expiresAtEpochS) { "Mission expired" }
        val keyset = loadMissionKeysetOrNull(missionId) ?: error("Mission key missing")
        val eventId = UUID.randomUUID().toString().lowercase()
        val content = MissionEventContent(
            kind = EventKind.CHECK_IN,
            createdAtEpochS = nowS,
            checkInText = text.trim(),
            checkInLat = lat,
            checkInLon = lon,
            checkInAccuracyMeters = accuracyMeters
        )
        val (env, hash) = EnvelopeCodec.sealAndSignPeerEvent(
            missionId = missionId,
            rosterVersion = mission.rosterVersion,
            eventId = eventId,
            priority = EventPriority.STANDARD,
            cloudAllowed = false,
            expiresAt = mission.expiresAtEpochS,
            content = content,
            missionKeysetBytes = keyset,
            signer = signer
        )
        commitLocalEventAndEnqueue(mission, eventId, hash, EventPriority.STANDARD, false, env, nowS)
        eventId
    }

    suspend fun closeMission(missionId: String, reason: String = "Mission completed") =
        withContext(Dispatchers.IO) {
            val mission = db.missionDao().getMission(missionId) ?: error("Mission missing")
            if (mission.state == MissionState.CLOSED || mission.state == MissionState.PURGED) return@withContext
            val nowS = clockEpochS()
            if (!mission.isReadOnlyRestored && mission.creatorKeyId == signer.deviceKeyId) {
                val keyset = loadMissionKeysetOrNull(missionId)
                if (keyset != null && db.eventDao().countEvents(missionId) < Limits.LOCAL_MISSION_MAX_EVENTS) {
                    val eventId = UUID.randomUUID().toString().lowercase()
                    val content = MissionEventContent(
                        kind = EventKind.MISSION_CLOSE,
                        createdAtEpochS = nowS,
                        closeReason = reason.take(Limits.NOTE_MAX_CHARS)
                    )
                    val (env, hash) = EnvelopeCodec.sealAndSignPeerEvent(
                        missionId = missionId,
                        rosterVersion = mission.rosterVersion,
                        eventId = eventId,
                        priority = EventPriority.CRITICAL,
                        cloudAllowed = false,
                        expiresAt = mission.expiresAtEpochS,
                        content = content,
                        missionKeysetBytes = keyset,
                        signer = signer
                    )
                    commitLocalEventAndEnqueue(mission, eventId, hash, EventPriority.CRITICAL, false, env, nowS)
                }
            }
            db.missionDao().updateState(missionId, MissionState.CLOSED)
        }

    suspend fun setPaused(missionId: String, paused: Boolean) = withContext(Dispatchers.IO) {
        val mission = db.missionDao().getMission(missionId) ?: return@withContext
        if (mission.state == MissionState.ACTIVE && paused) {
            db.missionDao().updateState(missionId, MissionState.PAUSED)
            db.outboxDao().cancelAllPending(missionId)
        } else if (mission.state == MissionState.PAUSED && !paused) {
            db.missionDao().updateState(missionId, MissionState.ACTIVE)
        }
    }

    /**
     * Ingests an incoming PeerEnvelopeV1 from an authenticated peer: validates roster,
     * signature, expiry, AEAD, schema, deduplicates/quarantines conflicts, commits durably
     * to Room BEFORE generating a signed PeerReceiptV1 (T03 / T04 / I2).
     */
    suspend fun ingestPeerEnvelope(
        missionId: String,
        rawEnvelopeJson: String
    ): Result<PeerReceiptV1> = withContext(Dispatchers.IO) {
        runCatching {
            val mission = db.missionDao().getMission(missionId) ?: error("Unknown mission")
            require(mission.state != MissionState.CLOSED &&
                mission.state != MissionState.EXPIRED &&
                mission.state != MissionState.PURGED
            ) {
                "Mission is ${mission.state}"
            }
            val nowS = clockEpochS()
            require(nowS < mission.expiresAtEpochS) { "Mission expired" }
            require(nowS + 300L >= mission.maxSeenWallEpochS) { "Device clock uncertain; sync halted" }
            if (nowS > mission.maxSeenWallEpochS) {
                db.missionDao().updateMaxSeenWall(missionId, nowS)
            }

            val parsedPeek = json.decodeFromString<PeerEnvelopeV1>(rawEnvelopeJson)
            require(parsedPeek.expiresAt > nowS) { "Event expired" }
            val member = db.rosterDao().getMember(missionId, parsedPeek.authorKeyId)
                ?: error("Author not in enrolled roster")
            val keyset = loadMissionKeysetOrNull(missionId) ?: error("Mission key unavailable")

            val (env, content) = EnvelopeCodec.verifyAndDecryptPeerEvent(
                rawEnvelopeJson = rawEnvelopeJson,
                expectedMissionId = missionId,
                expectedRosterVersion = mission.rosterVersion,
                authorPubSpkiBase64Url = member.publicKeySpki,
                missionKeysetBytes = keyset
            )
            if (content.kind == EventKind.ROUTE_REVISION || content.kind == EventKind.MISSION_CLOSE) {
                require(env.authorKeyId == mission.creatorKeyId) {
                    "Only creator may author ${content.kind}"
                }
            }

            val envHash = EnvelopeCodec.peerEnvelopeHash(env)
            val existing = db.eventDao().getEvent(missionId, env.eventId)
            if (existing != null) {
                if (existing.envelopeHash != envHash) {
                    db.eventDao().markQuarantined(missionId, env.eventId)
                    error("Conflicting bytes for eventId ${env.eventId}; quarantined")
                }
                // Idempotent duplicate -> still return valid receipt for durable copy
                return@runCatching EnvelopeCodec.createReceipt(
                    missionId = missionId,
                    rosterVersion = mission.rosterVersion,
                    eventId = env.eventId,
                    envelopeHash = envHash,
                    committedAtEpochS = existing.committedAtEpochS,
                    signer = signer
                )
            }

            val totalCount = db.eventDao().countEvents(missionId)
            if (env.priority == EventPriority.STANDARD) {
                val stdCount = db.eventDao().countEventsByPriority(missionId, EventPriority.STANDARD)
                require(stdCount < Limits.LOCAL_STANDARD_EVENT_CAP) { "Standard event cap reached" }
            }
            require(totalCount < Limits.LOCAL_MISSION_MAX_EVENTS) { "Local mission event cap reached" }

            val row = EventEntity(
                missionId = missionId,
                eventId = env.eventId,
                envelopeHash = envHash,
                authorKeyId = env.authorKeyId,
                priority = env.priority,
                cloudAllowed = env.cloudAllowed,
                expiresAtEpochS = env.expiresAt,
                envelopeJson = EnvelopeCodec.serializePeerEnvelope(env),
                committedAtEpochS = nowS
            )
            db.eventDao().insertStrict(row)
            if (content.kind == EventKind.MISSION_CLOSE) {
                db.missionDao().updateState(missionId, MissionState.CLOSED)
                db.outboxDao().cancelAllPending(missionId)
            }

            EnvelopeCodec.createReceipt(
                missionId = missionId,
                rosterVersion = mission.rosterVersion,
                eventId = env.eventId,
                envelopeHash = envHash,
                committedAtEpochS = nowS,
                signer = signer
            )
        }
    }

    suspend fun recordVerifiedPeerReceipt(receipt: PeerReceiptV1): Boolean =
        withContext(Dispatchers.IO) {
            val mission = db.missionDao().getMission(receipt.missionId) ?: return@withContext false
            if (receipt.rosterVersion != mission.rosterVersion) return@withContext false
            val receiver = db.rosterDao().getMember(receipt.missionId, receipt.receiverKeyId)
                ?: return@withContext false
            if (!EnvelopeCodec.verifyReceipt(receipt, receiver.publicKeySpki)) return@withContext false

            val localEvent = db.eventDao().getEvent(receipt.missionId, receipt.eventId)
                ?: return@withContext false
            // Exact-hash check prevents old receipt from confirming a newer revision (T06 / E83)
            if (localEvent.envelopeHash != receipt.envelopeHash) return@withContext false

            db.receiptDao().upsertPeerReceipt(
                PeerReceiptEntity(
                    missionId = receipt.missionId,
                    eventId = receipt.eventId,
                    receiverKeyId = receipt.receiverKeyId,
                    envelopeHash = receipt.envelopeHash,
                    receiptJson = json.encodeToString(receipt),
                    verifiedAtEpochS = receipt.committedAtEpochS
                )
            )
            db.outboxDao().updateAttempt(
                missionId = receipt.missionId,
                eventId = receipt.eventId,
                destination = "PEER:${receipt.receiverKeyId}",
                state = DeliveryState.VERIFIED,
                attempts = 1,
                nextAttemptEpochS = Long.MAX_VALUE,
                lastError = null
            )
            true
        }

    suspend fun deleteLocalMission(missionId: String) = withContext(Dispatchers.IO) {
        db.outboxDao().cancelAllPending(missionId)
        db.missionDao().deleteMission(missionId)
        TinkMissionCrypto.deleteWrappedKey(keyDir, missionId)
        File(keyDir, "$missionId.bkey").takeIf { it.exists() }?.delete()
        keyWrapper.deleteAlias(missionId)
        keyWrapper.deleteAlias("${missionId}_bkey")
    }

    // ---- Cloud key / recovery helpers (§13 & §16) ----

    fun loadMissionKeysetOrNull(missionId: String): ByteArray? {
        val wrapped = TinkMissionCrypto.loadWrappedKey(keyDir, missionId) ?: return null
        return runCatching { keyWrapper.unwrap(missionId, wrapped) }.getOrNull()
    }

    fun loadBackupKeyOrNull(missionId: String): ByteArray? {
        val f = File(keyDir, "$missionId.bkey")
        if (!f.exists()) return null
        return runCatching { keyWrapper.unwrap("${missionId}_bkey", f.readBytes()) }.getOrNull()
    }

    suspend fun prepareRecoveryBlobAndConfirm(
        missionId: String,
        rawCodeBytes: ByteArray
    ): String = withContext(Dispatchers.IO) {
        val mission = assertWritableCreatorMission(missionId)
        val backupKey = loadBackupKeyOrNull(missionId) ?: error("Backup key missing")
        val payload = ProtectedRecoveryPayload(
            v = 1,
            missionId = mission.missionId,
            backupKey = CanonicalJson.base64UrlEncode(backupKey),
            creatorSignPub = mission.creatorPubSpki,
            protocolVersion = Limits.PROTOCOL_VERSION,
            createdAt = mission.createdAtEpochS,
            expiresAt = mission.expiresAtEpochS
        )
        val blob = RecoveryCode.wrapBackupKey(rawCodeBytes, payload, recoveryVersion = 1)
        db.missionDao().updateCloudRecoveryVerified(
            missionId = missionId,
            verified = true,
            cloudState = CloudBackupState.SETUP_VERIFIED
        )
        blob
    }

    suspend fun setCloudSyncEnabled(missionId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val mission = db.missionDao().getMission(missionId) ?: error("Mission missing")
        if (enabled) {
            require(mission.cloudConsentForRoot) { "Root route cloud consent was not enabled" }
            require(mission.cloudRecoveryVerified) { "Confirm recovery code unwrap test first" }
        }
        val nextState = when {
            !enabled && mission.cloudRegistered -> CloudBackupState.REGISTERED
            !enabled && mission.cloudRecoveryVerified -> CloudBackupState.SETUP_VERIFIED
            !enabled -> CloudBackupState.CONSENTED
            mission.cloudRegistered -> CloudBackupState.REGISTERED
            else -> CloudBackupState.SETUP_VERIFIED
        }
        db.missionDao().updateCloudSync(missionId, enabled, nextState)
    }

    suspend fun buildNextCloudBackupEnvelopes(missionId: String): List<Pair<BackupEnvelopeV1, BackupRoutePlaintext>> =
        withContext(Dispatchers.IO) {
            val mission = db.missionDao().getMission(missionId) ?: return@withContext emptyList()
            if (mission.isReadOnlyRestored || !mission.cloudSyncEnabled || !mission.cloudRecoveryVerified) {
                return@withContext emptyList()
            }
            val keyset = loadMissionKeysetOrNull(missionId) ?: return@withContext emptyList()
            val backupKey = loadBackupKeyOrNull(missionId) ?: return@withContext emptyList()
            val events = db.eventDao().getEvents(missionId).filter { !it.isQuarantined }
            val verifiedRoutes = events.mapNotNull { row ->
                if (row.authorKeyId != mission.creatorKeyId) return@mapNotNull null
                runCatching {
                    val (env, content) = EnvelopeCodec.verifyAndDecryptPeerEvent(
                        rawEnvelopeJson = row.envelopeJson,
                        expectedMissionId = missionId,
                        expectedRosterVersion = mission.rosterVersion,
                        authorPubSpkiBase64Url = mission.creatorPubSpki,
                        missionKeysetBytes = keyset
                    )
                    VerifiedMissionEvent(
                        eventId = env.eventId,
                        authorKeyId = env.authorKeyId,
                        envelopeHash = row.envelopeHash,
                        cloudAllowed = env.cloudAllowed,
                        expiresAtEpochS = env.expiresAt,
                        content = content
                    )
                }.getOrNull()
            }

            val reduced = EventReducer.reduce(
                events = verifiedRoutes,
                creatorKeyId = mission.creatorKeyId,
                peerCopies = emptyList(),
                cloudStoredSourceEventIds = emptySet()
            )
            val alreadyUploaded = db.receiptDao().getCloudReceipts(missionId).associateBy { it.sourceEventId }
            var nextSeq = (alreadyUploaded.values.maxOfOrNull { it.cloudSeq } ?: 0) + 1
            var prevHash = alreadyUploaded.values.maxByOrNull { it.cloudSeq }?.cloudEnvelopeHash
                ?: mission.cloudHeadHash

            val pending = mutableListOf<Pair<BackupEnvelopeV1, BackupRoutePlaintext>>()
            for (ev in reduced.latestCloudEligibleRouteChain) {
                if (ev.eventId in alreadyUploaded) continue
                val route = ev.content.routeCard ?: continue
                val pt = BackupRoutePlaintext(
                    sourceEventId = ev.eventId,
                    sourceHash = ev.envelopeHash,
                    parentIds = ev.content.parentEventIds,
                    revision = ev.content.revisionNumber ?: 1,
                    route = route,
                    createdAt = ev.content.createdAtEpochS
                )
                val header = BackupHeaderV1(
                    v = 1,
                    missionId = missionId,
                    seq = nextSeq,
                    eventId = UUID.randomUUID().toString().lowercase(),
                    prevHash = prevHash,
                    authorKeyId = signer.deviceKeyId,
                    cloudAllowed = true,
                    expiresAt = mission.expiresAtEpochS,
                    recoveryDomain = Limits.RECOVERY_DOMAIN
                )
                val (env, digest) = EnvelopeCodec.sealAndSignBackupEnvelope(
                    header = header,
                    plaintext = pt,
                    backupKeyBytes = backupKey,
                    signer = signer
                )
                pending.add(env to pt)
                prevHash = digest
                nextSeq++
            }
            pending
        }

    suspend fun saveReadOnlyRestoredMission(
        missionId: String,
        creatorPubSpki: String,
        expiresAtEpochS: Long,
        restoredEnvelopes: List<Pair<BackupEnvelopeV1, BackupRoutePlaintext>>,
        backupKeyBytes: ByteArray
    ) = withContext(Dispatchers.IO) {
        val identity = ensureLocalIdentity()
        val nowS = clockEpochS()
        val creatorKeyId = EcdsaVerifier.fingerprintFromSpkiBase64Url(creatorPubSpki)

        // Store local Tink keyset solely to display decrypted read-only cards uniformly
        val localKeyset = TinkMissionCrypto.generateMissionKeysetSerialized()
        TinkMissionCrypto.persistWrappedKey(keyDir, missionId, keyWrapper.wrap(missionId, localKeyset))

        val mission = MissionEntity(
            missionId = missionId,
            creatorKeyId = creatorKeyId,
            creatorPubSpki = creatorPubSpki,
            state = MissionState.ACTIVE,
            rosterVersion = 1,
            createdAtEpochS = restoredEnvelopes.firstOrNull()?.second?.createdAt ?: nowS,
            expiresAtEpochS = expiresAtEpochS,
            maxSeenWallEpochS = nowS,
            isReadOnlyRestored = true,
            isSyntheticDemo = false,
            cloudConsentForRoot = true,
            cloudSyncEnabled = false,
            cloudRecoveryVerified = true,
            cloudState = CloudBackupState.READ_ONLY_RESTORED,
            cloudGeneration = 1,
            cloudHeadHash = restoredEnvelopes.lastOrNull()?.let { EnvelopeCodec.backupEnvelopeDigest(it.first) },
            cloudEventCount = restoredEnvelopes.size,
            cloudBytesTotal = 0L,
            lastCloudError = null
        )
        db.missionDao().upsert(mission)
        db.rosterDao().upsertAll(
            listOf(
                RosterMemberEntity(
                    missionId = missionId,
                    deviceKeyId = identity.deviceKeyId,
                    publicKeySpki = identity.publicKeySpki,
                    alias = "${identity.alias} (Restored Read-Only)",
                    shareHistory = false,
                    isCreator = identity.deviceKeyId == creatorKeyId,
                    isReachable = false,
                    lastContactEpochS = null,
                    lastKnownRevisionId = null,
                    lastCsiScore = null,
                    lastStressState = null,
                    lastTelemetryQuality = null,
                    lastChargePercent = null,
                    lastTempC = null,
                    lastSampleAgeS = null
                )
            )
        )

        // Persist decrypted read-only route revisions into local events table
        restoredEnvelopes.forEach { (cloudEnv, pt) ->
            val content = MissionEventContent(
                kind = EventKind.ROUTE_REVISION,
                createdAtEpochS = pt.createdAt,
                revisionNumber = pt.revision,
                parentEventIds = pt.parentIds,
                routeCard = pt.route
            )
            // Note: sealed with current device signer ONLY for local Room display; isReadOnlyRestored=true blocks writes/uploads
            val (localEnv, hash) = EnvelopeCodec.sealAndSignPeerEvent(
                missionId = missionId,
                rosterVersion = 1,
                eventId = pt.sourceEventId,
                priority = EventPriority.CRITICAL,
                cloudAllowed = true,
                expiresAt = expiresAtEpochS,
                content = content,
                missionKeysetBytes = localKeyset,
                signer = signer
            )
            db.eventDao().insertStrict(
                EventEntity(
                    missionId = missionId,
                    eventId = pt.sourceEventId,
                    envelopeHash = hash,
                    authorKeyId = creatorKeyId,
                    priority = EventPriority.CRITICAL,
                    cloudAllowed = true,
                    expiresAtEpochS = expiresAtEpochS,
                    envelopeJson = EnvelopeCodec.serializePeerEnvelope(localEnv),
                    committedAtEpochS = pt.createdAt
                )
            )
            db.receiptDao().upsertCloudReceipt(
                CloudReceiptEntity(
                    missionId = missionId,
                    sourceEventId = pt.sourceEventId,
                    sourceHash = pt.sourceHash,
                    cloudEventId = cloudEnv.header.eventId,
                    cloudSeq = cloudEnv.header.seq,
                    cloudEnvelopeHash = EnvelopeCodec.backupEnvelopeDigest(cloudEnv),
                    cloudEnvelopeJson = json.encodeToString(cloudEnv),
                    storedAtEpochS = nowS
                )
            )
        }
        // Keep backupKeyBytes unused parameter checked so caller proves unwrap succeeded
        require(backupKeyBytes.size == 32)
    }

    private suspend fun assertWritableCreatorMission(missionId: String): MissionEntity {
        val m = db.missionDao().getMission(missionId) ?: error("Mission missing")
        require(!m.isReadOnlyRestored) { "READ_ONLY_RESTORED: restored device cannot edit or sign" }
        require(m.creatorKeyId == signer.deviceKeyId) { "Only mission creator may edit route" }
        require(m.state != MissionState.CLOSED && m.state != MissionState.EXPIRED && m.state != MissionState.PURGED) {
            "Mission is ${m.state}"
        }
        return m
    }

    private suspend fun assertWritableParticipantMission(missionId: String): MissionEntity {
        val m = db.missionDao().getMission(missionId) ?: error("Mission missing")
        require(!m.isReadOnlyRestored) { "READ_ONLY_RESTORED: restored device is read-only" }
        require(m.state == MissionState.ACTIVE || m.state == MissionState.DRAFT) {
            "Mission is ${m.state}"
        }
        return m
    }

    private suspend fun commitLocalEventAndEnqueue(
        mission: MissionEntity,
        eventId: String,
        hash: String,
        priority: EventPriority,
        cloudAllowed: Boolean,
        env: PeerEnvelopeV1,
        nowS: Long
    ) {
        val row = EventEntity(
            missionId = mission.missionId,
            eventId = eventId,
            envelopeHash = hash,
            authorKeyId = signer.deviceKeyId,
            priority = priority,
            cloudAllowed = cloudAllowed,
            expiresAtEpochS = mission.expiresAtEpochS,
            envelopeJson = EnvelopeCodec.serializePeerEnvelope(env),
            committedAtEpochS = nowS
        )
        val peers = db.rosterDao().getMembers(mission.missionId)
            .filter { it.deviceKeyId != signer.deviceKeyId }
        val outbox = peers.map { p ->
            OutboxEntity(
                missionId = mission.missionId,
                eventId = eventId,
                destination = "PEER:${p.deviceKeyId}",
                priority = priority,
                state = DeliveryState.QUEUED,
                attempts = 0,
                nextAttemptEpochS = nowS,
                lastErrorCode = null,
                envelopeHash = hash
            )
        }.toMutableList()
        if (cloudAllowed && priority == EventPriority.CRITICAL) {
            outbox.add(
                OutboxEntity(
                    missionId = mission.missionId,
                    eventId = eventId,
                    destination = "CLOUD",
                    priority = priority,
                    state = DeliveryState.QUEUED,
                    attempts = 0,
                    nextAttemptEpochS = nowS,
                    lastErrorCode = null,
                    envelopeHash = hash
                )
            )
        }
        db.missionTxDao().commitEventWithOutbox(db.eventDao(), db.outboxDao(), row, outbox)
    }
}
