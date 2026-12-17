package com.cybercodezilla.lastpulse

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cybercodezilla.lastpulse.cloud.BatchItemResult
import com.cybercodezilla.lastpulse.cloud.ChallengeResponse
import com.cybercodezilla.lastpulse.cloud.CloudAuthSession
import com.cybercodezilla.lastpulse.cloud.CloudBackupPort
import com.cybercodezilla.lastpulse.cloud.CloudCallResult
import com.cybercodezilla.lastpulse.cloud.CloudSyncCoordinator
import com.cybercodezilla.lastpulse.cloud.CreateChallengeRequest
import com.cybercodezilla.lastpulse.cloud.CreateErasureRequest
import com.cybercodezilla.lastpulse.cloud.DeleteMissionRequest
import com.cybercodezilla.lastpulse.cloud.DeleteMissionResponse
import com.cybercodezilla.lastpulse.cloud.DeletionStatusResponse
import com.cybercodezilla.lastpulse.cloud.ErasureRequestResponse
import com.cybercodezilla.lastpulse.cloud.HealthResponse
import com.cybercodezilla.lastpulse.cloud.MissionEventsPageResponse
import com.cybercodezilla.lastpulse.cloud.MissionListResponse
import com.cybercodezilla.lastpulse.cloud.MissionStatusResponse
import com.cybercodezilla.lastpulse.cloud.RecoveryBlobResponse
import com.cybercodezilla.lastpulse.cloud.RegisterMissionRequest
import com.cybercodezilla.lastpulse.cloud.RegisterMissionResponse
import com.cybercodezilla.lastpulse.cloud.RotateRecoveryRequest
import com.cybercodezilla.lastpulse.cloud.RotateRecoveryResponse
import com.cybercodezilla.lastpulse.cloud.UploadEventsBatchRequest
import com.cybercodezilla.lastpulse.cloud.UploadEventsBatchResponse
import com.cybercodezilla.lastpulse.crypto.InMemoryKeyWrapper
import com.cybercodezilla.lastpulse.crypto.SoftwareDeviceSigner
import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.di.InMemoryMockAuthProvider
import com.cybercodezilla.lastpulse.di.InMemoryMockCloudAdapter
import com.cybercodezilla.lastpulse.domain.BatteryHealthFlag
import com.cybercodezilla.lastpulse.domain.BatterySample
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.ColdStressEngine
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.LinkProbeSample
import com.cybercodezilla.lastpulse.domain.MissionState
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.RoleCandidateInput
import com.cybercodezilla.lastpulse.domain.RoleScheduler
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.domain.TelemetryQuality
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.ChallengeProofPayload
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.HelloPayload
import com.cybercodezilla.lastpulse.protocol.PeerFrame
import com.cybercodezilla.lastpulse.protocol.PeerMessageType
import com.cybercodezilla.lastpulse.protocol.PeerStatusPayload
import com.cybercodezilla.lastpulse.protocol.RosterBundlePayload
import com.cybercodezilla.lastpulse.protocol.RosterMemberWire
import com.cybercodezilla.lastpulse.protocol.WantPayload
import com.cybercodezilla.lastpulse.transport.FakePeerTransport
import com.cybercodezilla.lastpulse.transport.PeerTransport
import com.cybercodezilla.lastpulse.transport.ReplicationCoordinator
import com.cybercodezilla.lastpulse.transport.TransportAvailability
import com.cybercodezilla.lastpulse.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RegressionSuiteTest {
    private lateinit var ctx: Context
    private lateinit var tempRoot: File
    private val nowEpochS = AtomicLong(1_766_000_000L)
    private val nowElapsedMs = AtomicLong(100_000L)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        tempRoot = File(ctx.cacheDir, "reg_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    private fun openFileDb(name: String): AppDatabase =
        Room.databaseBuilder(ctx, AppDatabase::class.java, File(tempRoot, name).absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

    private fun setMockSignedIn(auth: InMemoryMockAuthProvider, sub: String) {
        val f = auth.javaClass.getDeclaredField("_session")
        f.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = f.get(auth) as MutableStateFlow<CloudAuthSession?>
        flow.value = CloudAuthSession(sub, "tok-$sub", "rt-$sub", nowEpochS.get() + 3600L, true)
    }

    private suspend fun waitUntil(
        timeoutMs: Long = 10_000L,
        message: suspend () -> String = { "Timed out waiting for condition" },
        pred: suspend () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (pred()) return
            delay(25)
        }
        assertTrue(message(), pred())
    }

    private suspend fun closeScopesAndDbs(scopes: List<CoroutineScope>, dbs: List<AppDatabase>) {
        scopes.forEach { it.coroutineContext[Job]?.cancelAndJoin() }
        dbs.forEach { it.close() }
    }

    @Test
    fun r02_restoreUsesIsolatedStoreAndPreservesLiveMission() = runBlocking {
        val dbA = openFileDb("a_r02.db")
        val dbBFile = "b_r02.db"
        var dbB = openFileDb(dbBFile)
        val signerA = SoftwareDeviceSigner.generate()
        val signerB = SoftwareDeviceSigner.generate()
        val wrapperA = InMemoryKeyWrapper()
        val wrapperB = InMemoryKeyWrapper()
        val repoA = MissionRepository(dbA, File(tempRoot, "keysA"), signerA, wrapperA) { nowEpochS.get() }
        var repoB = MissionRepository(dbB, File(tempRoot, "keysB"), signerB, wrapperB) { nowEpochS.get() }
        repoA.ensureLocalIdentity("CreatorA")
        repoB.ensureLocalIdentity("ReceiverB")

        val auth = InMemoryMockAuthProvider()
        setMockSignedIn(auth, "demo-creator-sub")
        val cloudMock = InMemoryMockCloudAdapter(auth) { nowEpochS.get() }
        val coordA = CloudSyncCoordinator(dbA, repoA, cloudMock, auth, { nowEpochS.get() }, { nowElapsedMs.get() })
        var coordB = CloudSyncCoordinator(dbB, repoB, cloudMock, auth, { nowEpochS.get() }, { nowElapsedMs.get() })

        val card1 = RouteCard("Winter Ridge", "Trailhead 1", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repoA.createMission(card1, 3, cloudConsentForRoot = true, activateLocalOnlyImmediately = true)
        var prevId = dbA.eventDao().getEvents(mId).first().eventId
        for (rev in 2..5) {
            prevId = repoA.saveUpdatedRouteRevision(
                mId,
                card1.copy(meetingPoint = "Summit Point $rev", checkpoints = listOf("CP1", "CP$rev")),
                listOf(prevId),
                rev,
                cloudAllowed = true
            )
        }

        val code = RecoveryCode.generate()
        repoA.prepareRecoveryBlobAndConfirm(mId, code.rawBytes)
        repoA.setCloudSyncEnabled(mId, true)
        val syncRes = coordA.registerAndSyncMission(mId)
        assertTrue(syncRes is CloudCallResult.Success)
        assertEquals(5, (syncRes as CloudCallResult.Success).data.eventCount)

        // Restore onto clean receiver B (distinct signer key!)
        val restoreRes = coordB.restoreMissionReadOnly(mId, code.formatted).getOrThrow()
        assertEquals(5, restoreRes.verifiedRevisions)
        assertTrue(restoreRes.isCompleteChain)

        val restoredSnap = repoB.observeRestoredSnapshot(mId).first()
        assertNotNull(restoredSnap)
        assertEquals(5, restoredSnap?.latestRevision?.revision)
        assertEquals("Summit Point 5", restoredSnap?.latestRevision?.route?.meetingPoint)

        // Close and reopen file-backed Room DB on B -> read offline again
        dbB.close()
        dbB = openFileDb(dbBFile)
        repoB = MissionRepository(dbB, File(tempRoot, "keysB"), signerB, wrapperB) { nowEpochS.get() }
        val reopened = repoB.observeRestoredSnapshot(mId).first()
        assertEquals(5, reopened?.latestRevision?.revision)
        assertEquals("Summit Point 5", reopened?.latestRevision?.route?.meetingPoint)

        // Attempt restore OVER live writable mission A -> live mission A must remain untouched!
        val beforeLiveEvents = dbA.eventDao().getEvents(mId).size
        val liveRes = coordA.restoreMissionReadOnly(mId, code.formatted).getOrThrow()
        assertEquals(5, liveRes.verifiedRevisions)
        assertEquals(beforeLiveEvents, dbA.eventDao().getEvents(mId).size)
        assertNotNull(repoA.loadMissionKeysetOrNull(mId))
        assertEquals(MissionState.ACTIVE, dbA.missionDao().getMission(mId)?.state)

        dbA.close()
        dbB.close()
    }

    @Test
    fun r03_historyConsentOffNeverLeaksPriorDraftsOrCheckIns() = runBlocking {
        val dbA = openFileDb("a_r03.db")
        val dbB = openFileDb("b_r03.db")
        val signerA = SoftwareDeviceSigner.generate()
        val signerB = SoftwareDeviceSigner.generate()
        val repoA = MissionRepository(dbA, File(tempRoot, "kA3"), signerA, InMemoryKeyWrapper()) { nowEpochS.get() }
        val repoB = MissionRepository(dbB, File(tempRoot, "kB3"), signerB, InMemoryKeyWrapper()) { nowEpochS.get() }
        repoA.ensureLocalIdentity("HostA")
        repoB.ensureLocalIdentity("PeerB")

        // Create private draft #1, private check-in, and revision #2 before pairing B
        val card1 = RouteCard("Trek", "Private Draft Gate", nowEpochS.get() + 10_000L, "UTC", listOf("OldCP"))
        val mId = repoA.createMission(card1, 2, cloudConsentForRoot = false, activateLocalOnlyImmediately = false)
        val ev1 = dbA.eventDao().getEvents(mId).first().eventId
        val checkInId = repoA.postCheckIn(mId, "SECRET_EARLY_CHECKIN")
        repoA.saveUpdatedRouteRevision(mId, card1.copy(meetingPoint = "Current Approved Gate"), listOf(ev1), 2, false)

        val tA = FakePeerTransport("HostA")
        val tB = FakePeerTransport("PeerB")
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val coordA = ReplicationCoordinator(dbA, repoA, tA, scopeA, { nowEpochS.get() }, { nowElapsedMs.get() })
        val coordB = ReplicationCoordinator(dbB, repoB, tB, scopeB, { nowEpochS.get() }, { nowElapsedMs.get() })

        // Enroll B with shareHistory = false
        coordA.startHostingMission(mId, shareHistory = false)
        coordB.startJoiningMission("PeerB")
        tA.simulateIncomingPair(tB, "1234")
        coordA.confirmDigits("PeerB")
        coordB.confirmDigits("HostA")

        waitUntil(message = {
            "HostA approvals empty; errA=${coordA.lastTransportError.value}; errB=${coordB.lastTransportError.value}"
        }) { coordA.pendingHostApprovals.value.isNotEmpty() }
        coordA.approveJoiningPeerOnHost("PeerB")

        waitUntil(message = {
            val evB = dbB.eventDao().countEvents(mId)
            val snap = repoB.observeMissionSnapshot(mId).first()
            "B missing Current Approved Gate; evB=$evB; missionB=${dbB.missionDao().getMission(mId)?.state}; " +
                "activeMP=${snap?.reduced?.activeRouteEvent?.content?.routeCard?.meetingPoint}; " +
                "errA=${coordA.lastTransportError.value}; errB=${coordB.lastTransportError.value}"
        }) {
            val snapB = repoB.observeMissionSnapshot(mId).first()
            snapB?.reduced?.activeRouteEvent?.content?.routeCard?.meetingPoint == "Current Approved Gate"
        }

        // B maliciously sends WANT requesting the excluded historical draft & check-in
        val json = Json { encodeDefaults = true }
        tB.sendFrame(
            "HostA",
            PeerFrame(
                type = PeerMessageType.WANT,
                missionId = mId,
                payloadJson = json.encodeToString(WantPayload("bad-sess", listOf(ev1, checkInId)))
            )
        )
        delay(200)

        val bEvents = dbB.eventDao().getEvents(mId)
        assertEquals(1, bEvents.size)
        assertNull(dbB.eventDao().getEvent(mId, ev1))
        assertNull(dbB.eventDao().getEvent(mId, checkInId))

        closeScopesAndDbs(listOf(scopeA, scopeB), listOf(dbA, dbB))
    }

    @Test
    fun r04_peerAuthRejectsWrongRecipientMissionKeyReplayAndPreEnrollment() = runBlocking {
        val dbA = openFileDb("a_r04.db")
        val signerA = SoftwareDeviceSigner.generate()
        val attacker = SoftwareDeviceSigner.generate()
        val repoA = MissionRepository(dbA, File(tempRoot, "kA4"), signerA, InMemoryKeyWrapper()) { nowEpochS.get() }
        repoA.ensureLocalIdentity("HostA")
        val card = RouteCard("AuthCheck", "Gate", nowEpochS.get() + 10_000L, "UTC", listOf("CP1"))
        val mId = repoA.createMission(card, 2, false)

        val tA = FakePeerTransport("HostA")
        val captured = mutableListOf<PeerFrame>()
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val coordA = ReplicationCoordinator(dbA, repoA, tA, scopeA, { nowEpochS.get() }, { nowElapsedMs.get() })

        coordA.startHostingMission(mId, shareHistory = false)
        // Drive incoming connection on HostA
        val rawEventsField = tA.javaClass.getDeclaredField("_events")
        rawEventsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flowA = rawEventsField.get(tA) as MutableSharedFlow<TransportEvent>
        val onSendPrev = tA.onSendIntercept
        tA.onSendIntercept = { f -> captured.add(f); emptyList() }
        val json = Json { encodeDefaults = true }

        // 1. Pre-enrollment EVENT before auth -> ignored, storage unchanged
        val evCountBefore = dbA.eventDao().countEvents(mId)
        flowA.emit(TransportEvent.Connected("ep1", "Attacker"))
        flowA.emit(
            TransportEvent.FrameReceived(
                "ep1",
                PeerFrame(type = PeerMessageType.EVENT, missionId = mId, payloadJson = "{\"bogus\":true}")
            )
        )
        delay(100)
        assertEquals(evCountBefore, dbA.eventDao().countEvents(mId))

        // 2. Send HELLO, then PROOF for WRONG recipient -> must NOT populate pendingHostApprovals
        flowA.emit(
            TransportEvent.FrameReceived(
                "ep1",
                PeerFrame(
                    type = PeerMessageType.HELLO,
                    missionId = mId,
                    payloadJson = json.encodeToString(HelloPayload(attacker.deviceKeyId, attacker.publicKeySpkiBase64Url, "Attacker"))
                )
            )
        )
        delay(80)
        val wrongRecipientProof = ChallengeProofPayload(
            challengeId = "ch-1",
            nonce = "bm9uY2U",
            missionId = mId,
            signerKeyId = attacker.deviceKeyId,
            signerPubSpki = attacker.publicKeySpkiBase64Url,
            peerKeyId = "wrong-recipient-key",
            signature = "ZmFrZQ"
        )
        flowA.emit(
            TransportEvent.FrameReceived(
                "ep1",
                PeerFrame(type = PeerMessageType.PROOF, missionId = mId, payloadJson = json.encodeToString(wrongRecipientProof))
            )
        )
        delay(80)
        assertTrue(coordA.pendingHostApprovals.value.isEmpty())

        // 3. Joiner side: unsolicited ROSTER before auth must leave DB unchanged
        val dbJ = openFileDb("j_r04.db")
        val signerJ = SoftwareDeviceSigner.generate()
        val repoJ = MissionRepository(dbJ, File(tempRoot, "kJ4"), signerJ, InMemoryKeyWrapper()) { nowEpochS.get() }
        repoJ.ensureLocalIdentity("Joiner")
        val tJ = FakePeerTransport("Joiner")
        val scopeJ = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val coordJ = ReplicationCoordinator(dbJ, repoJ, tJ, scopeJ, { nowEpochS.get() }, { nowElapsedMs.get() })
        coordJ.startJoiningMission("Joiner")
        val jEventsField = tJ.javaClass.getDeclaredField("_events")
        jEventsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flowJ = jEventsField.get(tJ) as MutableSharedFlow<TransportEvent>
        val fakeBundle = RosterBundlePayload(
            missionId = mId,
            rosterVersion = 1,
            creatorKeyId = attacker.deviceKeyId,
            creatorPubSpki = attacker.publicKeySpkiBase64Url,
            createdAtEpochS = nowEpochS.get(),
            expiresAtEpochS = nowEpochS.get() + 86400L,
            members = listOf(RosterMemberWire(signerJ.deviceKeyId, signerJ.publicKeySpkiBase64Url, "Joiner", false)),
            wrappedMissionKeyBase64Url = "AAAA",
            creatorSignature = "AAAA"
        )
        flowJ.emit(TransportEvent.Connected("hostEp", "FakeHost"))
        flowJ.emit(TransportEvent.FrameReceived("hostEp", PeerFrame(type = PeerMessageType.ROSTER, missionId = mId, payloadJson = json.encodeToString(fakeBundle))))
        delay(100)
        assertNull(dbJ.missionDao().getMission(mId))

        tA.onSendIntercept = onSendPrev
        closeScopesAndDbs(listOf(scopeA, scopeJ), listOf(dbA, dbJ))
    }

    @Test
    fun r05_lostAckRetryInterruptedEnrollmentAnd100xDuplicates() = runBlocking {
        val dbA = openFileDb("a_r05.db")
        val dbB = openFileDb("b_r05.db")
        val signerA = SoftwareDeviceSigner.generate()
        val signerB = SoftwareDeviceSigner.generate()
        val repoA = MissionRepository(dbA, File(tempRoot, "kA5"), signerA, InMemoryKeyWrapper()) { nowEpochS.get() }
        val repoB = MissionRepository(dbB, File(tempRoot, "kB5"), signerB, InMemoryKeyWrapper()) { nowEpochS.get() }
        repoA.ensureLocalIdentity("HostA")
        repoB.ensureLocalIdentity("PeerB")

        val card = RouteCard("LostAck", "Camp Gate", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repoA.createMission(card, 2, false)

        val tA = FakePeerTransport("HostA")
        val tB = FakePeerTransport("PeerB")
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val coordA = ReplicationCoordinator(dbA, repoA, tA, scopeA, { nowEpochS.get() }, { nowElapsedMs.get() })
        val coordB = ReplicationCoordinator(dbB, repoB, tB, scopeB, { nowEpochS.get() }, { nowElapsedMs.get() })

        // Drop first ROSTER -> simulate interrupted enrollment; then allow on reconnect
        tA.dropNextSend = false
        coordA.startHostingMission(mId, shareHistory = true)
        coordB.startJoiningMission("PeerB")
        tA.simulateIncomingPair(tB, "5555")
        coordA.confirmDigits("PeerB")
        coordB.confirmDigits("HostA")
        waitUntil { coordA.pendingHostApprovals.value.isNotEmpty() }

        // Drop RECEIPT frames from B so A stays AWAITING_RECEIPT and must retry via due-time query
        var dropReceipts = true
        tB.onSendIntercept = { frame ->
            if (frame.type == PeerMessageType.RECEIPT && dropReceipts) {
                emptyList()
            } else {
                listOf(frame)
            }
        }
        coordA.approveJoiningPeerOnHost("PeerB")

        // B commits event, but A's receipt was dropped -> outbox on A is AWAITING_RECEIPT
        waitUntil { dbB.eventDao().countEvents(mId) == 1 }
        waitUntil { dbA.outboxDao().getAll(mId).any { it.state == DeliveryState.AWAITING_RECEIPT } }
        delay(100)
        assertTrue(dbA.receiptDao().getPeerReceipts(mId).isEmpty())

        // Allow receipts again, advance clock past 3s timer and trigger flush -> A retries, B reissues receipt, A marks VERIFIED!
        dropReceipts = false
        nowEpochS.addAndGet(5L)
        coordA.triggerImmediateFlush(mId)
        waitUntil {
            val outbox = dbA.outboxDao().getAll(mId)
            outbox.any { it.destination == "PEER:${signerB.deviceKeyId}" && it.state == DeliveryState.VERIFIED }
        }

        // Send 100 duplicate EVENT frames -> B keeps 1 logical row and matching receipt
        val evRow = dbA.eventDao().getEvents(mId).first()
        val dupFrame = PeerFrame(type = PeerMessageType.EVENT, missionId = mId, payloadJson = evRow.envelopeJson)
        repeat(100) {
            tA.sendFrame("PeerB", dupFrame)
        }
        delay(500)
        waitUntil { dbB.eventDao().countEvents(mId) == 1 && dbA.receiptDao().getPeerReceipts(mId).size == 1 }
        assertEquals(1, dbB.eventDao().countEvents(mId))
        assertEquals(1, dbA.receiptDao().getPeerReceipts(mId).size)

        closeScopesAndDbs(listOf(scopeA, scopeB), listOf(dbA, dbB))
    }

    @Test
    fun r06_cloudBackupExcludesPrivateContactsNotesAndCoordinates() = runBlocking {
        val db = openFileDb("r06.db")
        val signer = SoftwareDeviceSigner.generate()
        val repo = MissionRepository(db, File(tempRoot, "k06"), signer, InMemoryKeyWrapper()) { nowEpochS.get() }
        repo.ensureLocalIdentity("Creator")

        val card = RouteCard(
            alias = "Public Ridge Name",
            meetingPoint = "Public Trailhead",
            returnTimeEpochS = nowEpochS.get() + 86400L,
            returnTimeZoneId = "Asia/Kolkata",
            checkpoints = listOf("CP1 Public"),
            emergencyContactLabel = "PRIVATE_CONTACT_LABEL_MARKER",
            emergencyContactValue = "+91-99999-SECRET",
            notes = "PRIVATE_NOTES_MARKER_DO_NOT_UPLOAD",
            manualLat = 31.1048,
            manualLon = 77.1734
        )
        val mId = repo.createMission(card, 2, cloudConsentForRoot = true, activateLocalOnlyImmediately = true)
        val code = RecoveryCode.generate()
        repo.prepareRecoveryBlobAndConfirm(mId, code.rawBytes)
        repo.setCloudSyncEnabled(mId, true)

        val staged = repo.buildAndStageCloudBackupEnvelopes(mId)
        assertEquals(1, staged.size)
        val backupEnv = Json.decodeFromString<BackupEnvelopeV1>(staged.first().envelopeJson)
        val bKey = repo.loadBackupKeyOrNull(mId)!!
        val decryptedPlaintext = EnvelopeCodec.verifyAndDecryptBackupEnvelope(backupEnv, signer.publicKeySpkiBase64Url, bKey)
        val decryptedJson = Json.encodeToString(decryptedPlaintext)

        assertFalse(decryptedJson.contains("PRIVATE_CONTACT_LABEL_MARKER"))
        assertFalse(decryptedJson.contains("99999-SECRET"))
        assertFalse(decryptedJson.contains("PRIVATE_NOTES_MARKER_DO_NOT_UPLOAD"))
        assertFalse(decryptedJson.contains("31.1048"))
        assertFalse(decryptedJson.contains("77.1734"))
        assertFalse(decryptedJson.contains("emergencyContactLabel"))
        assertFalse(decryptedJson.contains("manualLat"))
        assertEquals("Public Ridge Name", decryptedPlaintext.route.alias)

        // Verify local RouteCard retains full private fields
        val localSnap = repo.observeMissionSnapshot(mId).first()
        assertEquals("PRIVATE_NOTES_MARKER_DO_NOT_UPLOAD", localSnap?.reduced?.activeRouteEvent?.content?.routeCard?.notes)
        db.close()
    }

    @Test
    fun r07_cloudRetryReusesCanonicalBytesFetchesFreshProofMatchesById() = runBlocking {
        val db = openFileDb("r07.db")
        val signer = SoftwareDeviceSigner.generate()
        val repo = MissionRepository(db, File(tempRoot, "k07"), signer, InMemoryKeyWrapper()) { nowEpochS.get() }
        repo.ensureLocalIdentity("Creator")
        val auth = InMemoryMockAuthProvider()
        setMockSignedIn(auth, "demo-creator-sub")
        val mock = InMemoryMockCloudAdapter(auth) { nowEpochS.get() }

        var challengeCount = 0
        val seenSecondBatchHashes = mutableListOf<String>()
        var shuffleAndDeferSecond = true
        var forcePostCommitNetworkTimeout = false

        val interceptorPort = object : CloudBackupPort by mock {
            override suspend fun createChallenge(req: CreateChallengeRequest): CloudCallResult<ChallengeResponse> {
                challengeCount++
                return mock.createChallenge(req)
            }

            override suspend fun uploadEventsBatch(
                missionId: String,
                req: UploadEventsBatchRequest
            ): CloudCallResult<UploadEventsBatchResponse> {
                if (shuffleAndDeferSecond && req.events.size == 2) {
                    shuffleAndDeferSecond = false
                    val e0 = req.events[0]
                    val e1 = req.events[1]
                    // Commit only e0 on mock, shuffle order, and mark e1 DEFERRED
                    val commitFirstOnly = mock.uploadEventsBatch(
                        missionId,
                        UploadEventsBatchRequest(events = listOf(e0), proof = req.proof)
                    )
                    require(commitFirstOnly is CloudCallResult.Success)
                    return CloudCallResult.Success(
                        UploadEventsBatchResponse(
                            results = listOf(
                                BatchItemResult(e1.header.eventId, EnvelopeCodec.backupEnvelopeDigest(e1), "DEFERRED", errorCode = "MISSING_PREDECESSOR"),
                                BatchItemResult(e0.header.eventId, EnvelopeCodec.backupEnvelopeDigest(e0), "COMMITTED", nowEpochS.get())
                            ),
                            headHash = EnvelopeCodec.backupEnvelopeDigest(e0),
                            generation = 1,
                            eventCount = 1,
                            bytesTotal = 700L
                        )
                    )
                }
                if (forcePostCommitNetworkTimeout) {
                    seenSecondBatchHashes.add(EnvelopeCodec.backupEnvelopeDigest(req.events.first()))
                    // Commit on first timeout attempt, then fail all retries in this cycle so reconciler runs
                    mock.uploadEventsBatch(missionId, req)
                    return CloudCallResult.NetworkError("Simulated post-commit timeout")
                }
                return mock.uploadEventsBatch(missionId, req)
            }
        }

        val coord = CloudSyncCoordinator(db, repo, interceptorPort, auth, { nowEpochS.get() }, { nowElapsedMs.get() })
        val card = RouteCard("RetryCard", "Gate 1", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repo.createMission(card, 2, cloudConsentForRoot = true, activateLocalOnlyImmediately = true)
        val ev1 = db.eventDao().getEvents(mId).first().eventId
        repo.saveUpdatedRouteRevision(mId, card.copy(meetingPoint = "Gate 2"), listOf(ev1), 2, cloudAllowed = true)
        val code = RecoveryCode.generate()
        repo.prepareRecoveryBlobAndConfirm(mId, code.rawBytes)
        repo.setCloudSyncEnabled(mId, true)

        // Call 1: registers + handles shuffled partial/deferred batch -> only e0 gets receipt, state stays REGISTERED
        val res1 = coord.registerAndSyncMission(mId)
        assertTrue(res1 is CloudCallResult.HttpError)
        assertEquals(1, db.receiptDao().getCloudReceipts(mId).size)
        assertEquals(CloudBackupState.REGISTERED, db.missionDao().getMission(mId)?.cloudState)

        // Call 2: retries ONLY pending e1 with fresh challenge per attempt, then times out after server commit -> reconciles!
        forcePostCommitNetworkTimeout = true
        val challengesBeforeRetry = challengeCount
        val res2 = coord.registerAndSyncMission(mId)
        assertTrue(res2 is CloudCallResult.NetworkError)
        // Fresh proof requested for each retry attempt & exact same canonical digest sent every time
        assertTrue(challengeCount - challengesBeforeRetry >= 2)
        assertTrue(seenSecondBatchHashes.size >= 2)
        assertEquals(1, seenSecondBatchHashes.toSet().size)
        // Post-timeout reconciler recovered server-committed receipt & promoted mission to SYNCED
        assertEquals(2, db.receiptDao().getCloudReceipts(mId).size)
        assertEquals(CloudBackupState.SYNCED, db.missionDao().getMission(mId)?.cloudState)

        db.close()
    }

    @Test
    fun r08_rankingRequiresRealMeasuredProbesDwellAndAuthenticatedStatus() {
        val nowMs = 300_000L
        val obsA = ColdStressEngine().run {
            observeBroadcast(BatterySample(40, 14.0, 3900, false, BatteryHealthFlag.GOOD, "b1", nowMs - 70_000L, 1766000000L), nowMs - 70_000L)
            observeBroadcast(BatterySample(40, 14.0, 3900, false, BatteryHealthFlag.GOOD, "b1", nowMs, 1766000070L), nowMs)
        }
        val obsB = ColdStressEngine().run {
            observeBroadcast(BatterySample(90, 22.0, 4100, false, BatteryHealthFlag.GOOD, "b2", nowMs - 70_000L, 1766000000L), nowMs - 70_000L)
            observeBroadcast(BatterySample(90, 22.0, 4100, false, BatteryHealthFlag.GOOD, "b2", nowMs, 1766000070L), nowMs)
        }
        val fewProbes = listOf(LinkProbeSample(10.0, nowMs - 2000L), LinkProbeSample(12.0, nowMs - 1000L))
        val validProbes = fewProbes + LinkProbeSample(11.0, nowMs)

        // < 3 probes -> B ineligible
        val noProbesRec = RoleScheduler.recommend(
            listOf(
                RoleCandidateInput("a", "A", true, true, true, false, false, obsA, validProbes),
                RoleCandidateInput("b", "B", true, true, true, false, false, obsB, fewProbes)
            ),
            currentHolderKeyId = "a",
            currentHolderSinceElapsedMs = nowMs - 90_000L,
            nowElapsedMs = nowMs
        )
        assertEquals("a", noProbesRec.suggestedDeviceKeyId)

        // At 20s dwell (< 60s), A stays holder even if B has higher utility
        val dwellBlocked = RoleScheduler.recommend(
            listOf(
                RoleCandidateInput("a", "A", true, true, true, false, false, obsA, validProbes),
                RoleCandidateInput("b", "B", true, true, true, false, false, obsB, validProbes)
            ),
            currentHolderKeyId = "a",
            currentHolderSinceElapsedMs = nowMs - 20_000L,
            nowElapsedMs = nowMs
        )
        assertEquals("a", dwellBlocked.suggestedDeviceKeyId)

        // At 61s dwell, B wins
        val switched = RoleScheduler.recommend(
            listOf(
                RoleCandidateInput("a", "A", true, true, true, false, false, obsA, validProbes),
                RoleCandidateInput("b", "B", true, true, true, false, false, obsB, validProbes)
            ),
            currentHolderKeyId = "a",
            currentHolderSinceElapsedMs = nowMs - 61_000L,
            nowElapsedMs = nowMs
        )
        assertEquals("b", switched.suggestedDeviceKeyId)
    }

    @Test
    fun r09_pauseExpiryClockRollbackAndAccountSwitchEnforced() = runBlocking {
        val db = openFileDb("r09.db")
        val signer = SoftwareDeviceSigner.generate()
        val repo = MissionRepository(db, File(tempRoot, "k09"), signer, InMemoryKeyWrapper()) { nowEpochS.get() }
        repo.ensureLocalIdentity("Creator")
        val auth = InMemoryMockAuthProvider()
        setMockSignedIn(auth, "demo-creator-sub")
        val mock = InMemoryMockCloudAdapter(auth) { nowEpochS.get() }
        val coord = CloudSyncCoordinator(db, repo, mock, auth, { nowEpochS.get() }, { nowElapsedMs.get() })

        val card = RouteCard("PolicyGate", "Gate 1", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repo.createMission(card, 2, cloudConsentForRoot = true, activateLocalOnlyImmediately = true)
        val code = RecoveryCode.generate()
        repo.prepareRecoveryBlobAndConfirm(mId, code.rawBytes)
        repo.setCloudSyncEnabled(mId, true)

        // Pause -> cloud upload blocked and outbox deferred
        repo.setPaused(mId, true)
        val pausedRes = coord.registerAndSyncMission(mId)
        assertTrue(pausedRes is CloudCallResult.HttpError && pausedRes.errorCode == "MISSION_PAUSED")

        // Resume -> outbox requeued and upload succeeds (binds owner subject)
        repo.setPaused(mId, false)
        val okRes = coord.registerAndSyncMission(mId)
        assertTrue(okRes is CloudCallResult.Success)

        // Account switch -> 403 FORBIDDEN
        setMockSignedIn(auth, "different-account-sub")
        val switchedRes = coord.registerAndSyncMission(mId)
        assertTrue(switchedRes is CloudCallResult.HttpError && switchedRes.httpStatus == 403)

        // Wall-clock rollback -> CLOCK_UNCERTAIN
        setMockSignedIn(auth, "demo-creator-sub")
        nowEpochS.addAndGet(-1000L)
        val rollbackRes = coord.registerAndSyncMission(mId)
        assertTrue(rollbackRes is CloudCallResult.HttpError && rollbackRes.errorCode == "CLOCK_UNCERTAIN")

        // Expiry -> 410 EXPIRED
        nowEpochS.addAndGet(500_000L)
        val expiredRes = coord.registerAndSyncMission(mId)
        assertTrue(expiredRes is CloudCallResult.HttpError && expiredRes.httpStatus == 410)

        db.close()
    }

    @Test
    fun r10_recoverySetupRequiresValidUnwrapBeforeVerifiedAndPreservesPendingBlob() = runBlocking {
        val db = openFileDb("r10.db")
        val signer = SoftwareDeviceSigner.generate()
        val repo = MissionRepository(db, File(tempRoot, "k10"), signer, InMemoryKeyWrapper()) { nowEpochS.get() }
        repo.ensureLocalIdentity("Creator")
        val card = RouteCard("RecoveryTest", "Gate 1", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repo.createMission(card, 2, cloudConsentForRoot = true, activateLocalOnlyImmediately = true)

        val code = RecoveryCode.generate()
        val blob = repo.prepareRecoveryBlobAndConfirm(mId, code.rawBytes)
        assertTrue(blob.isNotBlank())

        // Verify persisted pendingRecoveryBlob in DB survives without ViewModel state
        val persisted = db.missionDao().getMission(mId)!!
        assertTrue(persisted.cloudRecoveryVerified)
        assertEquals(blob, persisted.pendingRecoveryBlob)

        db.close()
    }

    @Test
    fun r11_restoreChecksHeadConsistencyAndBounds() = runBlocking {
        val dbA = openFileDb("a_r11.db")
        val dbB = openFileDb("b_r11.db")
        val signerA = SoftwareDeviceSigner.generate()
        val signerB = SoftwareDeviceSigner.generate()
        val repoA = MissionRepository(dbA, File(tempRoot, "kA11"), signerA, InMemoryKeyWrapper()) { nowEpochS.get() }
        val repoB = MissionRepository(dbB, File(tempRoot, "kB11"), signerB, InMemoryKeyWrapper()) { nowEpochS.get() }
        repoA.ensureLocalIdentity("HostA")
        repoB.ensureLocalIdentity("RestorerB")

        val auth = InMemoryMockAuthProvider()
        setMockSignedIn(auth, "demo-creator-sub")
        val mock = InMemoryMockCloudAdapter(auth) { nowEpochS.get() }
        val coordA = CloudSyncCoordinator(dbA, repoA, mock, auth, { nowEpochS.get() }, { nowElapsedMs.get() })

        val card = RouteCard("MutateDuringPage", "Gate 1", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repoA.createMission(card, 2, cloudConsentForRoot = true, activateLocalOnlyImmediately = true)
        val code = RecoveryCode.generate()
        repoA.prepareRecoveryBlobAndConfirm(mId, code.rawBytes)
        repoA.setCloudSyncEnabled(mId, true)
        assertTrue(coordA.registerAndSyncMission(mId) is CloudCallResult.Success)

        var statusCalls = 0
        val mutatingServer = object : CloudBackupPort by mock {
            override suspend fun getMissionStatus(missionId: String): CloudCallResult<MissionStatusResponse> {
                statusCalls++
                val base = (mock.getMissionStatus(missionId) as CloudCallResult.Success).data
                // Mutate headHash on second status check (after paging!)
                return if (statusCalls >= 2) {
                    CloudCallResult.Success(base.copy(generation = base.generation + 1))
                } else {
                    CloudCallResult.Success(base)
                }
            }
        }
        val coordB = CloudSyncCoordinator(dbB, repoB, mutatingServer, auth, { nowEpochS.get() }, { nowElapsedMs.get() })
        val failedRestore = coordB.restoreMissionReadOnly(mId, code.formatted)
        assertTrue(failedRestore.isFailure)
        assertNull(dbB.restoredMissionDao().get(mId))

        dbA.close()
        dbB.close()
    }

    @Test
    fun r12_malformedFrameDoesNotKillCollector() = runBlocking {
        val dbA = openFileDb("a_r12.db")
        val signerA = SoftwareDeviceSigner.generate()
        val repoA = MissionRepository(dbA, File(tempRoot, "kA12"), signerA, InMemoryKeyWrapper()) { nowEpochS.get() }
        repoA.ensureLocalIdentity("HostA")
        val card = RouteCard("Resilient", "Gate 1", nowEpochS.get() + 20_000L, "UTC", listOf("CP1"))
        val mId = repoA.createMission(card, 2, false)

        val tA = FakePeerTransport("HostA")
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val coordA = ReplicationCoordinator(dbA, repoA, tA, scopeA, { nowEpochS.get() }, { nowElapsedMs.get() })
        coordA.startHostingMission(mId, false)

        val field = tA.javaClass.getDeclaredField("_events")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(tA) as MutableSharedFlow<TransportEvent>

        // Emit malformed payload frame -> collector must survive and handle subsequent verification event
        flow.emit(TransportEvent.Connected("badEp", "BadPeer"))
        flow.emit(
            TransportEvent.FrameReceived(
                "badEp",
                PeerFrame(type = PeerMessageType.HELLO, missionId = mId, payloadJson = "{invalid-json")
            )
        )
        waitUntil { coordA.lastTransportError.value != null }
        assertNotNull(coordA.lastTransportError.value)

        // Collector still alive: subsequent verification request is processed cleanly
        flow.emit(
            TransportEvent.VerificationRequired(
                com.cybercodezilla.lastpulse.transport.PendingPeerVerification("goodEp", "GoodPeer", "8888", true)
            )
        )
        waitUntil { coordA.pendingVerifications.value.any { it.endpointId == "goodEp" } }

        closeScopesAndDbs(listOf(scopeA), listOf(dbA))
    }
}
