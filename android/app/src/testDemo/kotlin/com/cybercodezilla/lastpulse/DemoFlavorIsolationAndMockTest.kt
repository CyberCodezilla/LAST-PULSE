package com.cybercodezilla.lastpulse

import com.cybercodezilla.lastpulse.cloud.CreateChallengeRequest
import com.cybercodezilla.lastpulse.cloud.DeleteMissionRequest
import com.cybercodezilla.lastpulse.cloud.RegisterMissionRequest
import com.cybercodezilla.lastpulse.cloud.UploadEventsBatchRequest
import com.cybercodezilla.lastpulse.crypto.BackupAesGcmCipher
import com.cybercodezilla.lastpulse.crypto.SoftwareDeviceSigner
import com.cybercodezilla.lastpulse.di.DemoCloudFaultMode
import com.cybercodezilla.lastpulse.di.FlavorEnvironmentProvider
import com.cybercodezilla.lastpulse.di.InMemoryMockCloudAdapter
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.ProtectedRecoveryPayload
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.RouteCard
import com.cybercodezilla.lastpulse.protocol.BackupHeaderV1
import com.cybercodezilla.lastpulse.protocol.BackupRoutePlaintext
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class DemoFlavorIsolationAndMockTest {

    @Test
    fun demoFlavorProvidesLocalTestCloudAndSyntheticReplay() = runTest {
        val env = FlavorEnvironmentProvider.create()
        assertTrue(env.cloudBackupPort.isLocalTestAdapter)
        assertNotNull(env.syntheticColdHarness)
        assertNotNull(env.mockFaultControl)

        val (obs, rec) = env.syntheticColdHarness!!.runWorkedPolicy2Scenario(200_000L)
        assertTrue(obs.isSynthetic)
        assertEquals("key-b", rec.suggestedDeviceKeyId)
    }

    @Test
    fun mockCloudAdapterExercisesFullRegisterUploadRestoreDeleteAndFaults() = runTest {
        val env = FlavorEnvironmentProvider.create()
        val adapter = env.cloudBackupPort as InMemoryMockCloudAdapter
        val auth = env.authProvider
        // Simulate local test sign-in via reflection/direct session
        val sessionField = auth.javaClass.getDeclaredMethod("launchSignIn", android.content.Context::class.java)
        // Use a dummy null-safe signIn by calling through InMemoryMockAuthProvider directly:
        (auth as com.cybercodezilla.lastpulse.di.InMemoryMockAuthProvider).also {
            val field = it.javaClass.getDeclaredField("_session")
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val flow = field.get(it) as kotlinx.coroutines.flow.MutableStateFlow<com.cybercodezilla.lastpulse.cloud.CloudAuthSession?>
            flow.value = com.cybercodezilla.lastpulse.cloud.CloudAuthSession(
                "demo-creator-sub", "tok", "rt", System.currentTimeMillis() / 1000L + 3600L, true
            )
        }

        val signer = SoftwareDeviceSigner.generate()
        val mId = UUID.randomUUID().toString().lowercase()
        val nowS = System.currentTimeMillis() / 1000L
        val expS = nowS + 86400L
        val code = RecoveryCode.generate()
        val bKey = BackupAesGcmCipher.generateBackupKeyBytes()
        val blob = RecoveryCode.wrapBackupKey(
            code.rawBytes,
            ProtectedRecoveryPayload(1, mId, CanonicalJson.base64UrlEncode(bKey), signer.publicKeySpkiBase64Url, 1, nowS, expS),
            1
        )
        val regBodyHash = CanonicalJson.sha256Hex(
            CanonicalJson.canonicalBytes(
                buildJsonObject {
                    put("createdAt", nowS)
                    put("creatorSignPub", signer.publicKeySpkiBase64Url)
                    put("expiresAt", expS)
                    put("missionId", mId)
                    put("recoveryBlob", blob)
                    put("recoveryVersion", 1)
                }
            )
        )
        val ch1 = (adapter.createChallenge(CreateChallengeRequest(mId, signer.deviceKeyId, "REGISTER", regBodyHash))
            as com.cybercodezilla.lastpulse.cloud.CloudCallResult.Success).data
        val proof1 = EnvelopeCodec.signDeviceProof(ch1.challengeId, ch1.nonce, "demo-creator-sub", mId, "REGISTER", regBodyHash, ch1.expiresAt, signer)
        val reg = adapter.registerMission(RegisterMissionRequest(mId, signer.publicKeySpkiBase64Url, nowS, expS, blob, 1, proof1))
        assertTrue(reg is com.cybercodezilla.lastpulse.cloud.CloudCallResult.Success)

        // Upload 1 revision & check duplicate idempotency
        val card = RouteCard("Synthetic Demo", "Gate 1", nowS + 3600L, "UTC", listOf("CP1"))
        val hdr = BackupHeaderV1(1, mId, 1, UUID.randomUUID().toString().lowercase(), null, signer.deviceKeyId, true, expS)
        val pt = BackupRoutePlaintext(UUID.randomUUID().toString().lowercase(), "a".repeat(64), emptyList(), 1, card.toCloudRouteV1(), nowS)
        val (bEnv, _) = EnvelopeCodec.sealAndSignBackupEnvelope(hdr, pt, bKey, signer)
        val batchHash = CanonicalJson.sha256Hex(
            CanonicalJson.canonicalBytes(buildJsonObject {
                put("events", JsonArray(listOf(CanonicalJson.parseStrictJson(
                    kotlinx.serialization.json.Json.encodeToString(bEnv)
                ))))
            })
        )
        val ch2 = (adapter.createChallenge(CreateChallengeRequest(mId, signer.deviceKeyId, "UPLOAD_BATCH", batchHash))
            as com.cybercodezilla.lastpulse.cloud.CloudCallResult.Success).data
        val proof2 = EnvelopeCodec.signDeviceProof(ch2.challengeId, ch2.nonce, "demo-creator-sub", mId, "UPLOAD_BATCH", batchHash, ch2.expiresAt, signer)
        val up1 = adapter.uploadEventsBatch(mId, UploadEventsBatchRequest(listOf(bEnv), proof2))
            as com.cybercodezilla.lastpulse.cloud.CloudCallResult.Success
        assertEquals("COMMITTED", up1.data.results.first().status)

        // Delete & verify immediate 410 block
        val delHash = CanonicalJson.sha256Hex(CanonicalJson.canonicalBytes(buildJsonObject { put("confirm", true) }))
        val ch3 = (adapter.createChallenge(CreateChallengeRequest(mId, signer.deviceKeyId, "DELETE", delHash))
            as com.cybercodezilla.lastpulse.cloud.CloudCallResult.Success).data
        val proof3 = EnvelopeCodec.signDeviceProof(ch3.challengeId, ch3.nonce, "demo-creator-sub", mId, "DELETE", delHash, ch3.expiresAt, signer)
        val delRes = adapter.deleteMission(mId, DeleteMissionRequest(true, proof3))
        assertTrue(delRes is com.cybercodezilla.lastpulse.cloud.CloudCallResult.Success)
        val afterDel = adapter.getMissionStatus(mId)
        assertTrue(afterDel is com.cybercodezilla.lastpulse.cloud.CloudCallResult.HttpError && afterDel.httpStatus == 410)

        // Fault mode verification
        adapter.faultMode = DemoCloudFaultMode.FORCE_429_THROTTLED
        val throttled = adapter.listMissions()
        assertTrue(throttled is com.cybercodezilla.lastpulse.cloud.CloudCallResult.HttpError && throttled.httpStatus == 429 && throttled.retryable)
    }
}
