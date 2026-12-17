package com.cybercodezilla.lastpulse

import com.cybercodezilla.lastpulse.crypto.BackupAesGcmCipher
import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.crypto.SoftwareDeviceSigner
import com.cybercodezilla.lastpulse.crypto.TinkMissionCrypto
import com.cybercodezilla.lastpulse.domain.BatteryHealthFlag
import com.cybercodezilla.lastpulse.domain.BatterySample
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.ColdStressEngine
import com.cybercodezilla.lastpulse.domain.ColdStressState
import com.cybercodezilla.lastpulse.domain.EventKind
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.EventReducer
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.LinkProbeSample
import com.cybercodezilla.lastpulse.domain.MissionEventContent
import com.cybercodezilla.lastpulse.domain.PeerCopySummary
import com.cybercodezilla.lastpulse.domain.ProtectedRecoveryPayload
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.RecoveryUnwrapCooldown
import com.cybercodezilla.lastpulse.domain.RoleCandidateInput
import com.cybercodezilla.lastpulse.domain.RoleScheduler
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.domain.TelemetryQuality
import com.cybercodezilla.lastpulse.domain.VerifiedMissionEvent
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.BackupHeaderV1
import com.cybercodezilla.lastpulse.protocol.BackupRoutePlaintext
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.PeerFrame
import com.cybercodezilla.lastpulse.protocol.PeerMessageType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.UUID
import kotlin.random.Random

class DomainAndCryptoTest {

    @Test
    fun t14_canonicalJson_sortsKeysAndRejectsDuplicates() {
        val obj = buildJsonObject {
            put("z", 1)
            put("a", "hello\nworld")
            put("m", true)
        }
        assertEquals("{\"a\":\"hello\\nworld\",\"m\":true,\"z\":1}", CanonicalJson.canonicalize(obj))

        val dupJson = "{\"a\":1,\"a\":2}"
        try {
            CanonicalJson.parseStrictJson(dupJson)
            fail("Duplicate JSON key must be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun t09_t10_csiEngine_matchesWorkedExampleAndHandlesMissingAndHealthWarnings() {
        val engineA = ColdStressEngine()
        engineA.observeBroadcast(
            BatterySample(36, 5.2, 3900, false, BatteryHealthFlag.GOOD, "b1", 10_000L, 1766000000L),
            10_000L
        )
        engineA.observeBroadcast(
            BatterySample(34, 3.0, 3820, false, BatteryHealthFlag.GOOD, "b1", 75_000L, 1766000065L),
            75_000L
        )
        val obsA = engineA.observeBroadcast(
            BatterySample(34, 3.0, 3760, false, BatteryHealthFlag.GOOD, "b1", 90_000L, 1766000080L),
            90_000L
        )
        assertEquals(ColdStressState.ELEVATED, obsA.state)
        assertEquals(TelemetryQuality.COMPLETE, obsA.quality)
        assertTrue((obsA.csiScore ?: 0) >= 50)

        // Overheat forces elevated & distinguishes from cold (E23)
        val heatEngine = ColdStressEngine()
        val heatObs = heatEngine.observeBroadcast(
            BatterySample(80, 46.0, 4100, false, BatteryHealthFlag.OVERHEAT, "b2", 10_000L, 1766000000L),
            10_000L
        )
        assertEquals(ColdStressState.ELEVATED, heatObs.state)
        assertTrue(heatObs.reasons.any { it.contains("OVERHEAT") })

        // Missing temperature -> UNKNOWN, never false NORMAL
        val missingEngine = ColdStressEngine()
        val missObs = missingEngine.observeBroadcast(
            BatterySample(74, null, 3900, false, BatteryHealthFlag.UNKNOWN, "b3", 10_000L, 1766000000L),
            10_000L
        )
        assertEquals(ColdStressState.UNKNOWN, missObs.state)
        assertEquals(TelemetryQuality.UNKNOWN, missObs.quality)
    }

    @Test
    fun t47_pollingAloneNeverRefreshesSensorFreshness() {
        val engine = ColdStressEngine()
        engine.observeBroadcast(
            BatterySample(70, 15.0, 4000, false, BatteryHealthFlag.GOOD, "b1", 1_000L, 1766000000L),
            1_000L
        )
        // Poll every 15s for 180s without new broadcast -> must turn UNKNOWN after 120s
        var obs = engine.recordPollOnly(16_000L)
        assertEquals(ColdStressState.NORMAL, obs.state)
        obs = engine.recordPollOnly(181_000L)
        assertEquals(TelemetryQuality.UNKNOWN, obs.quality)
        assertEquals(ColdStressState.UNKNOWN, obs.state)

        // Independent equal-value broadcast refreshes freshness
        obs = engine.observeBroadcast(
            BatterySample(70, 15.0, 4000, false, BatteryHealthFlag.GOOD, "b1", 182_000L, 1766000181L),
            182_000L
        )
        assertEquals(ColdStressState.NORMAL, obs.state)
    }

    @Test
    fun t11_csiHysteresisPreventsFlapping() {
        val engine = ColdStressEngine()
        // Initial normal
        var obs = engine.observeBroadcast(
            BatterySample(60, 15.0, 4000, false, BatteryHealthFlag.GOOD, "b1", 1_000L, 1766000000L),
            1_000L
        )
        assertEquals(ColdStressState.NORMAL, obs.state)

        // Single WATCH sample (temp 8C => 15 + charge 30% => 10 = 25) -> stays NORMAL until 2nd consecutive
        obs = engine.observeBroadcast(
            BatterySample(30, 8.0, 3950, false, BatteryHealthFlag.GOOD, "b1", 16_000L, 1766000015L),
            16_000L
        )
        assertEquals(ColdStressState.NORMAL, obs.state)
        obs = engine.observeBroadcast(
            BatterySample(30, 8.0, 3950, false, BatteryHealthFlag.GOOD, "b1", 31_000L, 1766000030L),
            31_000L
        )
        assertEquals(ColdStressState.WATCH, obs.state)
    }

    @Test
    fun t40_rankPolicy2_matchesTableAndProperties() {
        val nowMs = 200_000L
        val probes = listOf(
            LinkProbeSample(0.0, nowMs - 3000L),
            LinkProbeSample(0.0, nowMs - 2000L),
            LinkProbeSample(0.0, nowMs - 1000L)
        )
        val uB = RoleScheduler.computeUtility(0, 48, 18.0, 1.0, TelemetryQuality.COMPLETE, 0.0)
        val uC = RoleScheduler.computeUtility(15, 82, 8.0, 1.0, TelemetryQuality.LIMITED, 0.0)
        assertEquals(0.793, uB, 0.002)
        assertEquals(0.685, uC, 0.002)
        assertTrue(uB - uC >= Limits.RANK_MIN_SWITCH_MARGIN)

        // Property checks on headroom bounds
        assertEquals(0.40 + 0.0 + 0.0 + 0.30, RoleScheduler.computeUtility(0, 35, 10.0, 1.0, TelemetryQuality.COMPLETE, 0.0), 1e-6)
        assertEquals(0.40 + 0.20 + 0.10 + 0.30, RoleScheduler.computeUtility(0, 100, 25.0, 1.0, TelemetryQuality.COMPLETE, 0.0), 1e-6)
        assertEquals(0.40 + 0.20 + 0.10 + 0.30, RoleScheduler.computeUtility(0, 100, 32.0, 1.0, TelemetryQuality.COMPLETE, 0.0), 1e-6)

        // Non-decreasing monotonicity in charge and temperature
        var prevU = -1.0
        for (chg in listOf(10, 25, 35, 50, 80, 100)) {
            val u = RoleScheduler.computeUtility(20, chg, 15.0, 0.9, TelemetryQuality.COMPLETE, 0.0)
            assertTrue(u >= prevU - 1e-9)
            prevU = u
        }

        // Recommendation test with A ineligible, B selected over C
        val obsA = ColdStressEngine().run {
            observeBroadcast(BatterySample(34, 3.0, 3700, false, BatteryHealthFlag.GOOD, "b", 1000L, 1766000000L), 1000L)
            observeBroadcast(BatterySample(34, 3.0, 3700, false, BatteryHealthFlag.GOOD, "b", 2000L, 1766000001L), 2000L)
        }
        val obsB = ColdStressEngine().run {
            observeBroadcast(BatterySample(48, 18.0, 3900, false, BatteryHealthFlag.GOOD, "b", 1000L, 1766000000L), 1000L)
            observeBroadcast(BatterySample(48, 18.0, 3900, false, BatteryHealthFlag.GOOD, "b", 70_000L, 1766000070L), 70_000L)
        }
        val obsC = ColdStressEngine().observeBroadcast(
            BatterySample(82, 8.0, 4000, false, BatteryHealthFlag.GOOD, "b", nowMs, 1766000200L),
            nowMs
        )
        val rec = RoleScheduler.recommend(
            candidates = listOf(
                RoleCandidateInput("a", "Phone A", true, true, true, false, false, obsA, probes),
                RoleCandidateInput("b", "Phone B", true, true, true, false, false, obsB, probes),
                RoleCandidateInput("c", "Phone C", true, true, true, false, false, obsC, probes)
            ),
            currentHolderKeyId = "a",
            currentHolderSinceElapsedMs = 0L,
            nowElapsedMs = nowMs
        )
        assertEquals("b", rec.suggestedDeviceKeyId)
        assertTrue(rec.reasonCodes.contains(Limits.RANKING_POLICY_VERSION))
    }

    @Test
    fun t07_t39_reducerConvergesAcrossRandomOrderingsAndDetectsPrivateAncestors() {
        val creator = "creator-key-1"
        val route1 = RouteCard("Trek", "Gate", 1766100000L, "UTC", listOf("CP1"))
        val route2 = RouteCard("Trek", "Upper Gate", 1766103600L, "UTC", listOf("CP1", "CP2"))
        val route3 = RouteCard("Trek", "Summit Gate", 1766107200L, "UTC", listOf("CP1", "CP2", "CP3"))

        val e1 = VerifiedMissionEvent("ev-1", creator, "h1", cloudAllowed = true, 1766200000L, MissionEventContent(EventKind.ROUTE_REVISION, 100L, 1, emptyList(), route1))
        val e2 = VerifiedMissionEvent("ev-2", creator, "h2", cloudAllowed = false, 1766200000L, MissionEventContent(EventKind.ROUTE_REVISION, 200L, 2, listOf("ev-1"), route2))
        val e3 = VerifiedMissionEvent("ev-3", creator, "h3", cloudAllowed = true, 1766200000L, MissionEventContent(EventKind.ROUTE_REVISION, 300L, 3, listOf("ev-2"), route3))
        val c1 = VerifiedMissionEvent("ci-1", "peer-key", "hc1", cloudAllowed = false, 1766200000L, MissionEventContent(EventKind.CHECK_IN, 250L, checkInText = "At CP1"))

        val baseline = EventReducer.reduce(listOf(e1, e2, e3, c1), creator, listOf(PeerCopySummary("peer-key", "B", true, 310L, true, 310L)), emptySet())
        assertEquals("ev-3", baseline.activeRouteEvent?.eventId)
        assertTrue(baseline.hasPrivateAncestorOnHead)
        assertEquals(listOf("ev-1"), baseline.latestCloudEligibleRouteChain.map { it.eventId })

        // 100 random shuffles yield identical active route and check-ins
        val rng = Random(42)
        repeat(100) {
            val shuffled = listOf(e1, e2, e3, c1).shuffled(rng)
            val r = EventReducer.reduce(shuffled, creator, listOf(PeerCopySummary("peer-key", "B", true, 310L, true, 310L)), emptySet())
            assertEquals(baseline.activeRouteEvent?.eventId, r.activeRouteEvent?.eventId)
            assertEquals(baseline.latestCloudEligibleRouteChain.map { it.eventId }, r.latestCloudEligibleRouteChain.map { it.eventId })
            assertEquals(baseline.checkIns, r.checkIns)
        }
    }

    @Test
    fun t32_recoveryCodeValidationWrapUnwrapAndCooldown() {
        val code = RecoveryCode.generate()
        assertTrue(RecoveryCode.validate(code.formatted) is RecoveryCode.ValidationResult.Valid)
        // Lowercase + missing hyphens still valid after normalization
        val strippedLower = code.formatted.replace("-", "").lowercase()
        assertTrue(RecoveryCode.validate(strippedLower) is RecoveryCode.ValidationResult.Valid)

        // Typo rejected locally
        val badChar = "I" + code.formatted.drop(1)
        assertTrue(RecoveryCode.validate(badChar) is RecoveryCode.ValidationResult.Invalid)
        val flippedLast = code.formatted.dropLast(1) + if (code.formatted.last() == '0') '1' else '0'
        assertTrue(RecoveryCode.validate(flippedLast) is RecoveryCode.ValidationResult.Invalid)

        val missionId = UUID.randomUUID().toString().lowercase()
        val backupKey = BackupAesGcmCipher.generateBackupKeyBytes()
        val signer = SoftwareDeviceSigner.generate()
        val payload = ProtectedRecoveryPayload(
            v = 1,
            missionId = missionId,
            backupKey = CanonicalJson.base64UrlEncode(backupKey),
            creatorSignPub = signer.publicKeySpkiBase64Url,
            protocolVersion = Limits.PROTOCOL_VERSION,
            createdAt = 1766000000L,
            expiresAt = 1766100000L
        )
        val blob = RecoveryCode.wrapBackupKey(code.rawBytes, payload, 1)
        val unwrapped = RecoveryCode.unwrapBackupKey(code.rawBytes, missionId, blob, 1)
        assertEquals(payload.backupKey, unwrapped.backupKey)

        // Wrong well-formed code fails AEAD unwrap & triggers cooldown after 5 failures
        val otherCode = RecoveryCode.generate()
        val cooldown = RecoveryUnwrapCooldown()
        for (i in 1..4) {
            assertEquals(0L, cooldown.recordFailure(i * 1000L))
        }
        assertEquals(30L, cooldown.recordFailure(5000L))
        assertEquals(60L, cooldown.recordFailure(6000L))
        assertTrue(cooldown.remainingCooldownSeconds(7000L) > 0L)
        try {
            RecoveryCode.unwrapBackupKey(otherCode.rawBytes, missionId, blob, 1)
            fail("Wrong recovery code must fail GCM unwrap")
        } catch (_: Exception) {
            // expected
        }
    }

    @Test
    fun t06_t14_peerAndBackupEnvelopeCryptographicChecks() {
        val alice = SoftwareDeviceSigner.generate()
        val bob = SoftwareDeviceSigner.generate()
        val missionId = UUID.randomUUID().toString().lowercase()
        val keyset = TinkMissionCrypto.generateMissionKeysetSerialized()

        val route1 = RouteCard("Winter Loop", "Gate A", 1766100000L, "UTC", listOf("CP1"))
        val ev1Id = UUID.randomUUID().toString().lowercase()
        val (env1, hash1) = EnvelopeCodec.sealAndSignPeerEvent(
            missionId, 1, ev1Id, EventPriority.CRITICAL, true, 1766200000L,
            MissionEventContent(EventKind.ROUTE_REVISION, 1766000000L, 1, emptyList(), route1),
            keyset, alice
        )
        val receipt1 = EnvelopeCodec.createReceipt(missionId, 1, ev1Id, hash1, 1766000010L, bob)
        assertTrue(EnvelopeCodec.verifyReceipt(receipt1, bob.publicKeySpkiBase64Url))

        // Revision 2 with different hash is NOT confirmed by receipt1 (T06)
        val ev2Id = UUID.randomUUID().toString().lowercase()
        val (env2, hash2) = EnvelopeCodec.sealAndSignPeerEvent(
            missionId, 1, ev2Id, EventPriority.CRITICAL, true, 1766200000L,
            MissionEventContent(EventKind.ROUTE_REVISION, 1766000100L, 2, listOf(ev1Id), route1.copy(meetingPoint = "Gate B")),
            keyset, alice
        )
        assertFalse(hash1 == hash2)
        assertFalse(receipt1.envelopeHash == hash2)

        // Oversized frame rejected before parsing (T14)
        val oversized = ByteArray(Limits.PEER_FRAME_MAX_BYTES + 1) { 'x'.code.toByte() }
        try {
            EnvelopeCodec.decodeFrame(oversized)
            fail("Oversized frame must be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // Tampered signature rejected
        val tampered = env1.copy(ciphertext = env1.ciphertext.dropLast(1) + "Z")
        try {
            EnvelopeCodec.verifyAndDecryptPeerEvent(
                EnvelopeCodec.serializePeerEnvelope(tampered),
                missionId, 1, alice.publicKeySpkiBase64Url, keyset
            )
            fail("Tampered envelope must fail verification")
        } catch (_: Exception) {
            // expected
        }

        // BackupEnvelopeV1 roundtrip
        val bKey = BackupAesGcmCipher.generateBackupKeyBytes()
        val header = BackupHeaderV1(
            v = 1,
            missionId = missionId,
            seq = 1,
            eventId = UUID.randomUUID().toString().lowercase(),
            prevHash = null,
            authorKeyId = alice.deviceKeyId,
            cloudAllowed = true,
            expiresAt = 1766200000L,
            recoveryDomain = Limits.RECOVERY_DOMAIN
        )
        val pt = BackupRoutePlaintext(ev1Id, hash1, emptyList(), 1, route1.toCloudRouteV1(), 1766000000L)
        val (bEnv, bDigest) = EnvelopeCodec.sealAndSignBackupEnvelope(header, pt, bKey, alice)
        val dec = EnvelopeCodec.verifyAndDecryptBackupEnvelope(bEnv, alice.publicKeySpkiBase64Url, bKey)
        assertEquals(pt, dec)
        assertEquals(64, bDigest.length)
        assertTrue(EcdsaVerifier.verifyDerSignature(
            alice.publicKeySpkiBase64Url,
            EnvelopeCodec.canonicalUnsignedBackupBytes(bEnv.header, bEnv.ciphertext),
            bEnv.signature
        ))
    }
}
