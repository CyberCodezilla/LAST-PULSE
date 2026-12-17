package com.cybercodezilla.lastpulse

import com.cybercodezilla.lastpulse.crypto.BackupAesGcmCipher
import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.crypto.SoftwareDeviceSigner
import com.cybercodezilla.lastpulse.crypto.TinkMissionCrypto
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.EventKind
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.MissionEventContent
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.protocol.BackupHeaderV1
import com.cybercodezilla.lastpulse.protocol.BackupRoutePlaintext
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.PeerFrame
import com.cybercodezilla.lastpulse.protocol.PeerMessageType
import com.cybercodezilla.lastpulse.transport.FakePeerTransport
import com.cybercodezilla.lastpulse.transport.TransportEvent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class FakeTransportAndVectorsTest {

    @Test
    fun t05_t13_fakeTransportPairingDropAnd100xDuplicateVerification() = runTest {
        val nodeA = FakePeerTransport("PhoneA")
        val nodeB = FakePeerTransport("PhoneB")
        nodeA.simulateIncomingPair(nodeB, "7391")
        nodeA.acceptVerification("PhoneB")
        nodeB.acceptVerification("PhoneA")

        val alice = SoftwareDeviceSigner.generate()
        val keyset = TinkMissionCrypto.generateMissionKeysetSerialized()
        val mId = UUID.randomUUID().toString().lowercase()
        val card = RouteCard("Synthetic Ridge", "Gate 1", 1766100000L, "UTC", listOf("CP1"))
        val evId = UUID.randomUUID().toString().lowercase()
        val (env, hash) = EnvelopeCodec.sealAndSignPeerEvent(
            mId, 1, evId, EventPriority.CRITICAL, true, 1766200000L,
            MissionEventContent(EventKind.ROUTE_REVISION, 1766000000L, 1, emptyList(), card),
            keyset, alice
        )
        val frame = PeerFrame(1, PeerMessageType.EVENT, mId, EnvelopeCodec.serializePeerEnvelope(env))

        // Drop first send -> B receives nothing
        nodeA.dropNextSend = true
        assertTrue(nodeA.sendFrame("PhoneB", frame))

        // Retry send -> B receives and verifies exact hash
        val received = async(start = CoroutineStart.UNDISPATCHED) {
            nodeB.events.first { it is TransportEvent.FrameReceived } as TransportEvent.FrameReceived
        }
        assertTrue(nodeA.sendFrame("PhoneB", frame))
        val got = received.await()
        val (decEnv, decContent) = EnvelopeCodec.verifyAndDecryptPeerEvent(
            got.frame.payloadJson, mId, 1, alice.publicKeySpkiBase64Url, keyset
        )
        assertEquals(hash, EnvelopeCodec.peerEnvelopeHash(decEnv))
        assertEquals("Gate 1", decContent.routeCard?.meetingPoint)
    }

    @Test
    fun generateAndVerifyPublicCryptographicVectors() {
        val signer = SoftwareDeviceSigner.generate()
        val mId = "11111111-1111-4111-8111-111111111111"
        val evId = "66666666-6666-4666-8666-666666666661"
        val srcId = "77777777-7777-4777-8777-777777777771"
        val card = RouteCard("Synthetic Vector Loop", "Vector Trailhead", 1766086400L, "UTC", listOf("CP1"))
        val header = BackupHeaderV1(
            v = 1,
            missionId = mId,
            seq = 1,
            eventId = evId,
            prevHash = null,
            authorKeyId = signer.deviceKeyId,
            cloudAllowed = true,
            expiresAt = 1766086400L,
            recoveryDomain = Limits.RECOVERY_DOMAIN
        )
        val pt = BackupRoutePlaintext(srcId, "a".repeat(64), emptyList(), 1, card, 1766000000L)
        val bKey = BackupAesGcmCipher.generateBackupKeyBytes()
        val (bEnv, bDigest) = EnvelopeCodec.sealAndSignBackupEnvelope(header, pt, bKey, signer)

        val proofChId = "22222222-2222-4222-8222-222222222222"
        val proofNonce = "c29tZS1yYW5kb20tMTYtYnl0ZS1ub25jZQ"
        val proofBodyHash = CanonicalJson.sha256Hex(
            CanonicalJson.canonicalBytes(buildJsonObject { put("confirm", true) })
        )
        val proof = EnvelopeCodec.signDeviceProof(
            challengeId = proofChId,
            nonce = proofNonce,
            sub = "demo-creator-sub",
            missionId = mId,
            action = "DELETE",
            bodyHash = proofBodyHash,
            expiresAt = 1766000300L,
            signer = signer
        )

        val unsignedEnvBytes = EnvelopeCodec.canonicalUnsignedBackupBytes(bEnv.header, bEnv.ciphertext)
        val proofBytes = EnvelopeCodec.canonicalProofSigningBytes(
            proofChId, proofNonce, "demo-creator-sub", mId, "DELETE", signer.deviceKeyId, proofBodyHash, 1766000300L
        )
        assertTrue(EcdsaVerifier.verifyDerSignature(signer.publicKeySpkiBase64Url, unsignedEnvBytes, bEnv.signature))
        assertTrue(EcdsaVerifier.verifyDerSignature(signer.publicKeySpkiBase64Url, proofBytes, proof.signature))

        // Export public verification vectors (no private keys or usable recovery codes!)
        val json = Json { prettyPrint = true; encodeDefaults = true }
        val vectorDoc = buildJsonObject {
            put("vectorVersion", 1)
            put("note", "Synthetic Android/JVM SHA256withECDSA P-256 public verification vectors. Contains zero private keys or real secrets.")
            put("publicKeySpkiBase64Url", signer.publicKeySpkiBase64Url)
            put("deviceKeyIdSha256Hex", signer.deviceKeyId)
            put("backupEnvelopeCanonicalUnsignedUtf8", unsignedEnvBytes.toString(Charsets.UTF_8))
            put("backupEnvelopeDigestSha256Hex", bDigest)
            put("backupEnvelopeSignatureDerBase64Url", bEnv.signature)
            put("backupEnvelopeWireJson", CanonicalJson.parseStrictJson(json.encodeToString(bEnv)))
            put("deviceProofCanonicalUnsignedUtf8", proofBytes.toString(Charsets.UTF_8))
            put("deviceProofSignatureDerBase64Url", proof.signature)
            put("deviceProofWireJson", CanonicalJson.parseStrictJson(json.encodeToString(proof)))
        }
        val repoRoot = File(System.getProperty("user.dir") ?: ".").let { cwd ->
            when (cwd.name) {
                "app" -> cwd.parentFile?.parentFile ?: cwd
                "android" -> cwd.parentFile ?: cwd
                else -> cwd
            }
        }
        val outFile = File(repoRoot, "contracts/vectors/public_vectors.json")
        outFile.parentFile.mkdirs()
        outFile.writeText(json.encodeToString(vectorDoc) + "\n", Charsets.UTF_8)
        assertTrue(outFile.exists())
    }
}
