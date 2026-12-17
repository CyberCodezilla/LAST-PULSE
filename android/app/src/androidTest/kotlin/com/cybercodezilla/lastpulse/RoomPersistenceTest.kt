package com.cybercodezilla.lastpulse

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cybercodezilla.lastpulse.crypto.InMemoryKeyWrapper
import com.cybercodezilla.lastpulse.crypto.SoftwareDeviceSigner
import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.protocol.RosterMemberWire
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RoomPersistenceTest {
    private lateinit var db: AppDatabase
    private lateinit var keyDir: File
    private lateinit var repo: MissionRepository

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        keyDir = File(ctx.cacheDir, "test_keys_${System.nanoTime()}").apply { mkdirs() }
        repo = MissionRepository(db, keyDir, SoftwareDeviceSigner.generate(), InMemoryKeyWrapper())
    }

    @After
    fun tearDown() {
        db.close()
        keyDir.deleteRecursively()
    }

    @Test
    fun t01_t05_t24_createEnrollIngestDuplicateAndDeleteLocal() = runBlocking {
        val card = RouteCard("Test Winter Route", "Base Hut", 2000000000L, "UTC", listOf("CP1"))
        val mId = repo.createMission(card, 2, cloudConsentForRoot = false)

        val peerRepoKeyDir = File(keyDir, "peer").apply { mkdirs() }
        val peerSigner = SoftwareDeviceSigner.generate()
        val peerDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).build()
        val peerRepo = MissionRepository(peerDb, peerRepoKeyDir, peerSigner, InMemoryKeyWrapper())
        peerRepo.ensureLocalIdentity("Phone B")

        repo.enrollPeerPendingAck(
            mId,
            RosterMemberWire(peerSigner.deviceKeyId, peerSigner.publicKeySpkiBase64Url, "Phone B", false),
            shareHistory = false
        )
        repo.confirmPeerRosterAck(mId, peerSigner.deviceKeyId)

        val mission = db.missionDao().getMission(mId)!!
        val members = db.rosterDao().getMembers(mId).map {
            RosterMemberWire(it.deviceKeyId, it.publicKeySpki, it.alias, it.shareHistory)
        }
        val keyset = repo.loadMissionKeysetOrNull(mId)!!
        peerRepo.joinMissionFromHostRoster(
            mId, mission.creatorKeyId, mission.creatorPubSpki, mission.rosterVersion,
            mission.createdAtEpochS, mission.expiresAtEpochS, members, keyset
        )

        val eventRow = db.eventDao().getEvents(mId).first()
        val receipt1 = peerRepo.ingestPeerEnvelope(mId, eventRow.envelopeJson).getOrThrow()
        // Resend identical envelope -> idempotent
        val receipt2 = peerRepo.ingestPeerEnvelope(mId, eventRow.envelopeJson).getOrThrow()
        assertEquals(receipt1.envelopeHash, receipt2.envelopeHash)

        assertTrue(repo.recordVerifiedPeerReceipt(receipt1))
        val snap = repo.observeMissionSnapshot(mId).first()
        assertNotNull(snap?.reduced?.activeRouteEvent)
        assertEquals(1, snap?.reduced?.protectionTruth?.verifiedPeerCountForCurrent)

        // Delete removes DB and wrapped keys
        repo.deleteLocalMission(mId)
        assertNull(db.missionDao().getMission(mId))
        assertNull(repo.loadMissionKeysetOrNull(mId))
        peerDb.close()
    }
}
