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
import com.cybercodezilla.lastpulse.domain.CloudRouteV1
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
import java.util.concurrent.ConcurrentHashMap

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

data class RestoredRevisionView(
    val cloudSeq: Int,
    val revision: Int,
    val sourceEventId: String,
    val sourceHash: String,
    val cloudDigest: String,
    val route: CloudRouteV1,
    val createdAtEpochS: Long
)

data class RestoredMissionSnapshot(
    val mission: RestoredMissionEntity,
    val revisions: List<RestoredRevisionView>,
    val latestRevision: RestoredRevisionView?,
    val isExpired: Boolean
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
    private val restoredKeyDir = File(keyDir.parentFile ?: keyDir, "restored_keys")

    private data class VerifiedCacheKey(
        val missionId: String,
        val rosterVersion: Int,
        val rowCount: Int,
        val lastHashConcat: String
    )
    private val verifiedEventCache = ConcurrentHashMap<VerifiedCacheKey, List<VerifiedMissionEvent>>()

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

    fun observeAllRestoredMissions(): Flow<List<RestoredMissionEntity>> = db.restoredMissionDao().observeAll()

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

            val nonQuarantined = events.filter { !it.isQuarantined && it.expiresAtEpochS > nowS }
            val cacheKey = VerifiedCacheKey(
                missionId = missionId,
                rosterVersion = mission.rosterVersion,
                rowCount = nonQuarantined.size,
                lastHashConcat = nonQuarantined.lastOrNull()?.envelopeHash.orEmpty()
            )
            val verifiedEvents = verifiedEventCache[cacheKey] ?: run {
                val keysetBytes = loadMissionKeysetOrNull(missionId)
                val memberPubs = roster.associate { it.deviceKeyId to it.publicKeySpki }
                val computed = if (keysetBytes == null) {
                    emptyList()
                } else {
                    nonQuarantined.mapNotNull { row ->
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
                if (verifiedEventCache.size > 32) verifiedEventCache.clear()
                verifiedEventCache[cacheKey] = computed
                computed
            }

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
        }.flowOn(Dispatchers.Default)
    }

    /**
     * Observes an isolated read-only cloud-restored mission without touching live writable missions (R02).
     */
    fun observeRestoredSnapshot(missionId: String): Flow<RestoredMissionSnapshot?> {
        return combine(
            db.restoredMissionDao().observe(missionId),
            db.restoredMissionDao().observeRevisions(missionId)
        ) { mission, revisions ->
            if (mission == null) return@combine null
            val backupKey = loadRestoredBackupKeyOrNull(missionId) ?: return@combine null
            val decodedViews = revisions.mapNotNull { rev ->
                runCatching {
                    val env = json.decodeFromString<BackupEnvelopeV1>(rev.envelopeJson)
                    val pt = EnvelopeCodec.verifyAndDecryptBackupEnvelope(
                        envelope = env,
                        expectedCreatorPubSpki = mission.creatorPubSpki,
                        backupKeyBytes = backupKey
                    )
                    RestoredRevisionView(
                        cloudSeq = rev.cloudSeq,
                        revision = pt.revision,
                        sourceEventId = pt.sourceEventId,
                        sourceHash = pt.sourceHash,
                        cloudDigest = rev.cloudDigest,
                        route = pt.route,
                        createdAtEpochS = pt.createdAt
                    )
                }.getOrNull()
            }
            val nowS = clockEpochS()
            RestoredMissionSnapshot(
                mission = mission,
                revisions = decodedViews,
                latestRevision = decodedViews.lastOrNull(),
                isExpired = nowS >= mission.expiresAtEpochS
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

        val missionKeyset = TinkMissionCrypto.generateMissionKeysetSerialized()
        val wrappedMissionKey = keyWrapper.wrap(missionId, missionKeyset)
        persistFileAtomically(File(keyDir, "$missionId.key"), wrappedMissionKey)

        val backupKeyBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        val wrappedBackupKey = keyWrapper.wrap("${missionId}_bkey", backupKeyBytes)
        persistFileAtomically(File(keyDir, "$missionId.bkey"), wrappedBackupKey)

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
            cloudRegistered = false,
            cloudState = if (cloudConsentForRoot) CloudBackupState.CONSENTED else CloudBackupState.DISABLED,
            cloudGeneration = 1,
            cloudHeadHash = null,
            cloudEventCount = 0,
            cloudBytesTotal = 0L,
            lastCloudError = null
        )
        db.missionDao().insertStrict(mission)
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
        db.missionTxDao().commitEventWithOutbox(
            db.eventDao(),
            db.peerEventGrantDao(),
            db.outboxDao(),
            entity,
            emptyList(),
            outbox
        )
        missionId
    }

    /**
     * Enrolls a peer with strict per-peer event grants (R03) and keeps state in PAIRING until
     * the peer sends ROSTER_ACK (R05). When shareHistory == false, mints a clean root snapshot
     * if prior drafts/check-ins exist so private ancestors or prior events are never disclosed.
     */
    suspend fun enrollPeerPendingAck(
        missionId: String,
        peerMember: RosterMemberWire,
        shareHistory: Boolean
    ) = withContext(Dispatchers.IO) {
        val mission = db.missionDao().getMission(missionId) ?: error("Mission missing")
        require(mission.state == MissionState.DRAFT || mission.state == MissionState.PAIRING) {
            "Roster is already locked (${mission.state})"
        }
        require(peerMember.deviceKeyId != signer.deviceKeyId) { "Cannot enroll self as remote peer" }
        require(EcdsaVerifier.fingerprintFromSpkiBase64Url(peerMember.publicKeySpki) == peerMember.deviceKeyId) {
            "Peer public key fingerprint mismatch"
        }

        val currentMembers = db.rosterDao().getMembers(missionId)
        require(
            currentMembers.size < Limits.P0_MAX_DEVICES_PER_MISSION ||
                currentMembers.any { it.deviceKeyId == peerMember.deviceKeyId }
        ) {
            "P0 roster cap (${Limits.P0_MAX_DEVICES_PER_MISSION}) reached"
        }
        val nowS = clockEpochS()
        if (currentMembers.none { it.deviceKeyId == peerMember.deviceKeyId }) {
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
        // Stay in PAIRING until ROSTER_ACK arrives from peer
        db.missionDao().updateState(missionId, MissionState.PAIRING)

        val events = db.eventDao().getEvents(missionId).filter { !it.isQuarantined }
        val keyset = loadMissionKeysetOrNull(missionId) ?: error("Mission key missing")

        val authorizedRows: List<EventEntity> = if (shareHistory) {
            events
        } else {
            // Reduce verified route events through EventReducer so DAG head (not UUID sort order) selects active route
            val verifiedRoutePairs = events.mapNotNull { row ->
                if (row.authorKeyId != mission.creatorKeyId) return@mapNotNull null
                runCatching {
                    val (env, content) = EnvelopeCodec.verifyAndDecryptPeerEvent(
                        row.envelopeJson, missionId, mission.rosterVersion, mission.creatorPubSpki, keyset
                    )
                    if (content.kind == EventKind.ROUTE_REVISION) {
                        row to VerifiedMissionEvent(
                            eventId = env.eventId,
                            authorKeyId = env.authorKeyId,
                            envelopeHash = row.envelopeHash,
                            cloudAllowed = env.cloudAllowed,
                            expiresAtEpochS = env.expiresAt,
                            content = content
                        )
                    } else null
                }.getOrNull()
            }
            val reducedHeadId = EventReducer.reduce(
                events = verifiedRoutePairs.map { it.second },
                creatorKeyId = mission.creatorKeyId,
                peerCopies = emptyList(),
                cloudStoredSourceEventIds = emptySet()
            ).activeRouteEvent?.eventId
            val latest = verifiedRoutePairs.firstOrNull { it.second.eventId == reducedHeadId }?.let {
                it.first to it.second.content
            }
            if (latest == null) {
                emptyList()
            } else if (latest.second.parentEventIds.isEmpty() && events.size == 1) {
                listOf(latest.first)
            } else {
                // Mint a fresh root snapshot (no private ancestors!) for history-off peer
                val snapId = UUID.randomUUID().toString().lowercase()
                val snapContent = MissionEventContent(
                    kind = EventKind.ROUTE_REVISION,
                    createdAtEpochS = nowS,
                    revisionNumber = (latest.second.revisionNumber ?: 1) + 1,
                    parentEventIds = emptyList(),
                    routeCard = latest.second.routeCard
                )
                val (env, hash) = EnvelopeCodec.sealAndSignPeerEvent(
                    missionId = missionId,
                    rosterVersion = mission.rosterVersion,
                    eventId = snapId,
                    priority = EventPriority.CRITICAL,
                    cloudAllowed = latest.first.cloudAllowed,
                    expiresAt = mission.expiresAtEpochS,
                    content = snapContent,
                    missionKeysetBytes = keyset,
                    signer = signer
                )
                val snapRow = EventEntity(
                    missionId = missionId,
                    eventId = snapId,
                    envelopeHash = hash,
                    authorKeyId = signer.deviceKeyId,
                    priority = EventPriority.CRITICAL,
                    cloudAllowed = latest.first.cloudAllowed,
                    expiresAtEpochS = mission.expiresAtEpochS,
                    envelopeJson = EnvelopeCodec.serializePeerEnvelope(env),
                    committedAtEpochS = nowS
                )
                db.eventDao().insertStrict(snapRow)
                verifiedEventCache.clear()
                listOf(snapRow)
            }
        }

        val grants = authorizedRows.map { ev ->
            PeerEventGrantEntity(missionId, peerMember.deviceKeyId, ev.eventId, nowS)
        }
        if (grants.isNotEmpty()) {
            db.peerEventGrantDao().grantAll(grants)
        }
        val outboxItems = authorizedRows.map { ev ->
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

    suspend fun confirmPeerRosterAck(missionId: String, peerKeyId: String) =
        withContext(Dispatchers.IO) {
            val mission = db.missionDao().getMission(missionId) ?: return@withContext
            val existing = mission.rosterConfirmedByPeersCsv
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            existing.add(peerKeyId)
            val nextState = if (mission.state == MissionState.PAIRING || mission.state == MissionState.DRAFT) {
                MissionState.ACTIVE
            } else {
                mission.state
            }
            db.missionDao().updateRosterConfirmed(missionId, existing.sorted().joinToString(","), nextState)
        }

    suspend fun getAuthorizedEventsForPeer(missionId: String, peerKeyId: String): List<EventEntity> =
        withContext(Dispatchers.IO) {
            val allowedIds = db.peerEventGrantDao().getAuthorizedEventIds(missionId, peerKeyId).toSet()
            if (allowedIds.isEmpty()) return@withContext emptyList()
            db.eventDao().getEvents(missionId).filter { !it.isQuarantined && it.eventId in allowedIds }
        }

    suspend fun isEventAuthorizedForPeer(missionId: String, peerKeyId: String, eventId: String): Boolean =
        withContext(Dispatchers.IO) {
            db.peerEventGrantDao().isAuthorized(missionId, peerKeyId, eventId)
        }

    /**
     * Enrolls the joining device strictly without overwriting an existing enrolled mission (R04/R05).
     */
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
        val nowS = clockEpochS()
        require(expiresAtEpochS > nowS) { "Cannot enroll into an expired mission" }
        require(EcdsaVerifier.fingerprintFromSpkiBase64Url(creatorPubSpki) == creatorKeyId) {
            "Creator key fingerprint mismatch"
        }
        val distinctIds = members.map { it.deviceKeyId }.toSet()
        require(distinctIds.size == members.size) { "Duplicate member keys in roster" }
        require(identity.deviceKeyId in distinctIds) { "Local device missing from signed roster" }
        require(creatorKeyId in distinctIds) { "Creator missing from signed roster" }

        val existing = db.missionDao().getMission(missionId)
        if (existing != null) {
            require(
                existing.creatorKeyId == creatorKeyId &&
                    existing.rosterVersion == rosterVersion &&
                    existing.state != MissionState.CLOSED &&
                    existing.state != MissionState.PURGED
            ) {
                "Refused to overwrite existing local mission with mismatched or closed roster"
            }
            // Existing matching enrollment: preserve local state & keyset (do not overwrite!)
            return@withContext
        }

        // Validate keyset is parseable before persisting
        TinkMissionCrypto.encryptWithKeyset(missionKeysetBytes, byteArrayOf(1), byteArrayOf(1))
        val wrapped = keyWrapper.wrap(missionId, missionKeysetBytes)
        persistFileAtomically(File(keyDir, "$missionId.key"), wrapped)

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
            cloudRegistered = false,
            cloudState = CloudBackupState.DISABLED,
            cloudGeneration = 1,
            cloudHeadHash = null,
            cloudEventCount = 0,
            cloudBytesTotal = 0L,
            lastCloudError = null
        )
        db.missionDao().insertStrict(mission)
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
        val nowS = clockEpochS()
        if (nowS >= mission.expiresAtEpochS) {
            db.missionDao().updateState(missionId, MissionState.EXPIRED)
            db.outboxDao().cancelAllPending(missionId)
            return@withContext
        }
        if (mission.state == MissionState.ACTIVE && paused) {
            db.missionDao().updateState(missionId, MissionState.PAUSED)
            db.outboxDao().deferPendingPeerOnPause(missionId)
            db.outboxDao().deferCloudOnPause(missionId)
        } else if (mission.state == MissionState.PAUSED && !paused) {
            db.missionDao().updateState(missionId, MissionState.ACTIVE)
            db.outboxDao().requeueDeferredPeerOnResume(missionId, nowS)
            db.outboxDao().requeueDeferredCloudOnResume(missionId, nowS)
        }
    }

    suspend fun enforceExpiryIfDue(missionId: String): Boolean = withContext(Dispatchers.IO) {
        val mission = db.missionDao().getMission(missionId) ?: return@withContext false
        val nowS = clockEpochS()
        if (nowS >= mission.expiresAtEpochS && mission.state != MissionState.EXPIRED && mission.state != MissionState.PURGED) {
            db.missionDao().updateState(missionId, MissionState.EXPIRED)
            db.outboxDao().cancelAllPending(missionId)
            return@withContext true
        }
        mission.state == MissionState.EXPIRED
    }

    suspend fun ingestPeerEnvelope(
        missionId: String,
        rawEnvelopeJson: String
    ): Result<PeerReceiptV1> = withContext(Dispatchers.IO) {
        runCatching {
            val mission = db.missionDao().getMission(missionId) ?: error("Unknown mission")
            require(
                mission.state != MissionState.CLOSED &&
                    mission.state != MissionState.PAUSED &&
                    mission.state != MissionState.EXPIRED &&
                    mission.state != MissionState.PURGED
            ) {
                "Mission is ${mission.state}"
            }
            val nowS = clockEpochS()
            if (nowS >= mission.expiresAtEpochS) {
                db.missionDao().updateState(missionId, MissionState.EXPIRED)
                error("Mission expired")
            }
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
                    // Never lose or overwrite original verified event; surface protocol conflict (R05)
                    error("Conflicting bytes for eventId ${env.eventId}; original preserved")
                }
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

            // Grant newly ingested event to enrolled peers
            val peers = db.rosterDao().getMembers(missionId)
                .filter { it.deviceKeyId != signer.deviceKeyId && it.deviceKeyId != env.authorKeyId }
            if (peers.isNotEmpty()) {
                db.peerEventGrantDao().grantAll(
                    peers.map { PeerEventGrantEntity(missionId, it.deviceKeyId, env.eventId, nowS) }
                )
            }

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
            if (localEvent.envelopeHash != receipt.envelopeHash) return@withContext false

            db.missionTxDao().commitPeerReceiptAndVerifyOutbox(
                db.receiptDao(),
                db.outboxDao(),
                PeerReceiptEntity(
                    missionId = receipt.missionId,
                    eventId = receipt.eventId,
                    receiverKeyId = receipt.receiverKeyId,
                    envelopeHash = receipt.envelopeHash,
                    receiptJson = json.encodeToString(receipt),
                    verifiedAtEpochS = receipt.committedAtEpochS
                )
            )
            true
        }

    suspend fun deleteLocalMission(missionId: String) = withContext(Dispatchers.IO) {
        db.outboxDao().cancelAllPending(missionId)
        db.missionDao().deleteMission(missionId)
        verifiedEventCache.keys.removeIf { it.missionId == missionId }
        TinkMissionCrypto.deleteWrappedKey(keyDir, missionId)
        File(keyDir, "$missionId.bkey").takeIf { it.exists() }?.delete()
        keyWrapper.deleteAlias(missionId)
        keyWrapper.deleteAlias("${missionId}_bkey")
    }

    suspend fun deleteRestoredMission(missionId: String) = withContext(Dispatchers.IO) {
        db.restoredMissionDao().deleteRestoredMission(missionId)
        db.restoreStagingDao().delete(missionId)
        File(restoredKeyDir, "$missionId.rkey").takeIf { it.exists() }?.delete()
        File(restoredKeyDir, "$missionId.rkey.tmp").takeIf { it.exists() }?.delete()
        keyWrapper.deleteAlias("restored_$missionId")
    }

    fun loadMissionKeysetOrNull(missionId: String): ByteArray? {
        val wrapped = TinkMissionCrypto.loadWrappedKey(keyDir, missionId) ?: return null
        return runCatching { keyWrapper.unwrap(missionId, wrapped) }.getOrNull()
    }

    fun loadBackupKeyOrNull(missionId: String): ByteArray? {
        val f = File(keyDir, "$missionId.bkey")
        if (!f.exists()) return null
        return runCatching { keyWrapper.unwrap("${missionId}_bkey", f.readBytes()) }.getOrNull()
    }

    private fun loadRestoredBackupKeyOrNull(missionId: String): ByteArray? {
        val f = File(restoredKeyDir, "$missionId.rkey")
        if (!f.exists()) return null
        return runCatching { keyWrapper.unwrap("restored_$missionId", f.readBytes()) }.getOrNull()
    }

    /**
     * Wraps backup key, verifies unwrap & metadata match, and persists both verified status
     * and the protected recovery blob atomically so process kill before registration never loses it (R10).
     */
    suspend fun prepareRecoveryBlobAndConfirm(
        missionId: String,
        rawCodeBytes: ByteArray
    ): String = withContext(Dispatchers.IO) {
        val mission = assertWritableCreatorMission(missionId)
        val backupKey = loadBackupKeyOrNull(missionId) ?: error("Backup key missing")
        val expectedB64 = CanonicalJson.base64UrlEncode(backupKey)
        val payload = ProtectedRecoveryPayload(
            v = 1,
            missionId = mission.missionId,
            backupKey = expectedB64,
            creatorSignPub = mission.creatorPubSpki,
            protocolVersion = Limits.PROTOCOL_VERSION,
            createdAt = mission.createdAtEpochS,
            expiresAt = mission.expiresAtEpochS
        )
        val blob = RecoveryCode.wrapBackupKey(rawCodeBytes, payload, recoveryVersion = 1)
        val unwrapped = RecoveryCode.unwrapBackupKey(rawCodeBytes, missionId, blob, 1)
        require(unwrapped.backupKey == expectedB64) { "Unwrapped backup key mismatch" }
        require(unwrapped.creatorSignPub == mission.creatorPubSpki) { "Unwrapped creator key mismatch" }
        require(unwrapped.missionId == missionId) { "Unwrapped mission ID mismatch" }
        require(unwrapped.expiresAt == mission.expiresAtEpochS) { "Unwrapped expiry mismatch" }

        db.missionDao().updateCloudRecoveryVerified(
            missionId = missionId,
            verified = true,
            blob = blob,
            cloudState = CloudBackupState.SETUP_VERIFIED
        )
        blob
    }

    suspend fun setCloudSyncEnabled(missionId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val mission = db.missionDao().getMission(missionId) ?: error("Mission missing")
        if (enabled) {
            require(mission.cloudConsentForRoot) { "Root route cloud consent was not enabled" }
            require(mission.cloudRecoveryVerified && !mission.pendingRecoveryBlob.isNullOrBlank()) {
                "Confirm recovery code unwrap test first"
            }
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

    /**
     * Stages deterministic serialized BackupEnvelopeV1 bytes in Room BEFORE upload (R07) and
     * projects strictly via RouteCard.toCloudRouteV1() (R06). Retries reuse exact staged bytes.
     */
    suspend fun buildAndStageCloudBackupEnvelopes(missionId: String): List<PendingCloudEnvelopeEntity> =
        withContext(Dispatchers.IO) {
            val mission = db.missionDao().getMission(missionId) ?: return@withContext emptyList()
            if (mission.isReadOnlyRestored || !mission.cloudSyncEnabled || !mission.cloudRecoveryVerified) {
                return@withContext emptyList()
            }
            if (mission.state != MissionState.ACTIVE && mission.state != MissionState.DRAFT && mission.state != MissionState.PAIRING) {
                return@withContext emptyList()
            }
            val nowS = clockEpochS()
            if (nowS >= mission.expiresAtEpochS || nowS + 300L < mission.maxSeenWallEpochS) {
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

            val existingStaged = db.pendingCloudEnvelopeDao().getAll(missionId).associateBy { it.sourceEventId }
            val alreadyReceipted = db.receiptDao().getCloudReceipts(missionId).associateBy { it.sourceEventId }

            var nextSeq = (existingStaged.values.maxOfOrNull { it.cloudSeq }
                ?: alreadyReceipted.values.maxOfOrNull { it.cloudSeq } ?: 0) + 1
            var prevHash = existingStaged.values.maxByOrNull { it.cloudSeq }?.envelopeDigest
                ?: alreadyReceipted.values.maxByOrNull { it.cloudSeq }?.cloudEnvelopeHash
                ?: mission.cloudHeadHash

            val newlyStaged = mutableListOf<PendingCloudEnvelopeEntity>()
            for (ev in reduced.latestCloudEligibleRouteChain) {
                if (ev.eventId in existingStaged || ev.eventId in alreadyReceipted) continue
                val route = ev.content.routeCard ?: continue
                val pt = BackupRoutePlaintext(
                    sourceEventId = ev.eventId,
                    sourceHash = ev.envelopeHash,
                    parentIds = ev.content.parentEventIds,
                    revision = ev.content.revisionNumber ?: 1,
                    route = route.toCloudRouteV1(),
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
                val envJson = json.encodeToString(env)
                newlyStaged.add(
                    PendingCloudEnvelopeEntity(
                        missionId = missionId,
                        sourceEventId = ev.eventId,
                        sourceHash = ev.envelopeHash,
                        cloudSeq = nextSeq,
                        cloudEventId = header.eventId,
                        prevHash = prevHash,
                        envelopeDigest = digest,
                        envelopeJson = envJson,
                        status = "PENDING"
                    )
                )
                prevHash = digest
                nextSeq++
            }
            if (newlyStaged.isNotEmpty()) {
                db.pendingCloudEnvelopeDao().insertIfAbsent(newlyStaged)
            }
            db.pendingCloudEnvelopeDao().getPending(missionId)
        }

    /**
     * Stores verified cloud recovery envelopes into the isolated read-only store (R02),
     * staging key files atomically and never touching live writable missions.
     */
    suspend fun saveReadOnlyRestoredMission(
        missionId: String,
        creatorPubSpki: String,
        expiresAtEpochS: Long,
        cloudGeneration: Int,
        cloudHeadHash: String?,
        isCompleteChain: Boolean,
        restoredEnvelopes: List<Pair<BackupEnvelopeV1, BackupRoutePlaintext>>,
        backupKeyBytes: ByteArray
    ) = withContext(Dispatchers.IO) {
        require(backupKeyBytes.size == 32) { "Backup key must be 32 bytes" }
        val nowS = clockEpochS()
        val creatorKeyId = EcdsaVerifier.fingerprintFromSpkiBase64Url(creatorPubSpki)

        val wrappedRestoredKey = keyWrapper.wrap("restored_$missionId", backupKeyBytes)
        val targetFile = File(restoredKeyDir, "$missionId.rkey")
        persistFileAtomically(targetFile, wrappedRestoredKey)

        val restoredMission = RestoredMissionEntity(
            missionId = missionId,
            creatorKeyId = creatorKeyId,
            creatorPubSpki = creatorPubSpki,
            createdAtEpochS = restoredEnvelopes.firstOrNull()?.second?.createdAt ?: nowS,
            expiresAtEpochS = expiresAtEpochS,
            cloudHeadHash = cloudHeadHash,
            cloudGeneration = cloudGeneration,
            cloudEventCount = restoredEnvelopes.size,
            isCompleteChain = isCompleteChain,
            restoredAtEpochS = nowS
        )
        val revRows = restoredEnvelopes.map { (env, pt) ->
            RestoredRevisionEntity(
                missionId = missionId,
                cloudSeq = env.header.seq,
                sourceEventId = pt.sourceEventId,
                sourceHash = pt.sourceHash,
                cloudDigest = EnvelopeCodec.backupEnvelopeDigest(env),
                envelopeJson = json.encodeToString(env),
                parentIdsCsv = pt.parentIds.joinToString(","),
                revision = pt.revision,
                createdAtEpochS = pt.createdAt
            )
        }
        db.missionTxDao().commitRestoredMissionAtomically(
            db.restoredMissionDao(),
            db.restoreStagingDao(),
            restoredMission,
            revRows
        )
    }

    private fun persistFileAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            tmp.writeBytes(bytes)
            if (target.exists() && !target.delete()) {
                // On Windows if delete fails, overwrite cleanly
                target.writeBytes(bytes)
                tmp.delete()
            } else if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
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
        require(m.state == MissionState.ACTIVE || m.state == MissionState.DRAFT || m.state == MissionState.PAIRING) {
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
        val grants = peers.map { p ->
            PeerEventGrantEntity(mission.missionId, p.deviceKeyId, eventId, nowS)
        }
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
        db.missionTxDao().commitEventWithOutbox(
            db.eventDao(),
            db.peerEventGrantDao(),
            db.outboxDao(),
            row,
            grants,
            outbox
        )
    }
}
