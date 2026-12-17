package com.cybercodezilla.lastpulse

import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.crypto.SoftwareDeviceSigner
import com.cybercodezilla.lastpulse.crypto.TinkMissionCrypto
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.EventKind
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.MissionEventContent
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.PeerFrame
import com.cybercodezilla.lastpulse.protocol.PeerMessageType
import com.cybercodezilla.lastpulse.protocol.SignedDeviceProof
import com.cybercodezilla.lastpulse.transport.FakePeerTransport
import com.cybercodezilla.lastpulse.transport.TransportEvent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class FakeTransportAndVectorsTest {

    @Test
    fun fakeTransportPairingDropAndRetryDeliversExactHash() = runTest {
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

        nodeA.dropNextSend = true
        assertTrue(nodeA.sendFrame("PhoneB", frame))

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

    /**
     * Read-only verification of frozen contracts/vectors/public_vectors.json (R14).
     * Never writes to or mutates tracked fixtures during normal unit tests.
     */
    @Test
    fun r14_frozenPublicVectorsVerifyReadOnlyWithoutMutatingTrackedFiles() {
        val repoRoot = File(System.getProperty("user.dir") ?: ".").let { cwd ->
            when (cwd.name) {
                "app" -> cwd.parentFile?.parentFile ?: cwd
                "android" -> cwd.parentFile ?: cwd
                else -> cwd
            }
        }
        val vecFile = File(repoRoot, "contracts/vectors/public_vectors.json")
        assertTrue("Missing frozen fixture: ${vecFile.absolutePath}", vecFile.exists())
        val raw = vecFile.readText(Charsets.UTF_8)
        val json = Json { ignoreUnknownKeys = false; isLenient = false }
        val doc = CanonicalJson.parseStrictJson(raw).jsonObject

        val pubSpki = doc.getValue("publicKeySpkiBase64Url").jsonPrimitive.content
        val expectedKeyId = doc.getValue("deviceKeyIdSha256Hex").jsonPrimitive.content
        assertEquals(expectedKeyId, EcdsaVerifier.fingerprintFromSpkiBase64Url(pubSpki))

        val envUnsignedUtf8 = doc.getValue("backupEnvelopeCanonicalUnsignedUtf8").jsonPrimitive.content
        val expectedDigest = doc.getValue("backupEnvelopeDigestSha256Hex").jsonPrimitive.content
        val envSig = doc.getValue("backupEnvelopeSignatureDerBase64Url").jsonPrimitive.content
        val wireEnv = json.decodeFromString<BackupEnvelopeV1>(doc.getValue("backupEnvelopeWireJson").toString())

        assertEquals(expectedDigest, CanonicalJson.sha256Hex(envUnsignedUtf8.toByteArray(Charsets.UTF_8)))
        assertEquals(expectedDigest, EnvelopeCodec.backupEnvelopeDigest(wireEnv))
        assertTrue(EcdsaVerifier.verifyDerSignature(pubSpki, envUnsignedUtf8.toByteArray(Charsets.UTF_8), envSig))

        val proofUnsignedUtf8 = doc.getValue("deviceProofCanonicalUnsignedUtf8").jsonPrimitive.content
        val proofSig = doc.getValue("deviceProofSignatureDerBase64Url").jsonPrimitive.content
        val wireProof = json.decodeFromString<SignedDeviceProof>(doc.getValue("deviceProofWireJson").toString())
        assertEquals(proofSig, wireProof.signature)
        assertTrue(EcdsaVerifier.verifyDerSignature(pubSpki, proofUnsignedUtf8.toByteArray(Charsets.UTF_8), proofSig))
    }
}
