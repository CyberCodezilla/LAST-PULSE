package com.cybercodezilla.lastpulse.protocol

import com.cybercodezilla.lastpulse.crypto.BackupAesGcmCipher
import com.cybercodezilla.lastpulse.crypto.DeviceIdentitySigner
import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.crypto.TinkMissionCrypto
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.MissionEventContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Canonical encoding, AEAD sealing, ECDSA P-256 signing, SHA-256 hashing, and strict
 * validation for both PeerEnvelopeV1 (§11.2) and cloud BackupEnvelopeV1 (§16.1).
 */
object EnvelopeCodec {
    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        encodeDefaults = true
    }

    // ---- PeerEnvelopeV1 ----

    fun canonicalPeerAad(
        version: Int,
        missionId: String,
        rosterVersion: Int,
        authorKeyId: String,
        eventId: String,
        priority: EventPriority,
        cloudAllowed: Boolean,
        expiresAt: Long
    ): ByteArray {
        val obj = buildJsonObject {
            put("authorKeyId", authorKeyId)
            put("cloudAllowed", cloudAllowed)
            put("eventId", eventId)
            put("expiresAt", expiresAt)
            put("missionId", missionId)
            put("priority", priority.name)
            put("rosterVersion", rosterVersion)
            put("version", version)
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun canonicalUnsignedPeerEnvelopeBytes(
        version: Int,
        missionId: String,
        rosterVersion: Int,
        authorKeyId: String,
        eventId: String,
        priority: EventPriority,
        cloudAllowed: Boolean,
        expiresAt: Long,
        ciphertext: String
    ): ByteArray {
        val obj = buildJsonObject {
            put("authorKeyId", authorKeyId)
            put("ciphertext", ciphertext)
            put("cloudAllowed", cloudAllowed)
            put("eventId", eventId)
            put("expiresAt", expiresAt)
            put("missionId", missionId)
            put("priority", priority.name)
            put("rosterVersion", rosterVersion)
            put("version", version)
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun peerEnvelopeHash(env: PeerEnvelopeV1): String {
        val unsigned = canonicalUnsignedPeerEnvelopeBytes(
            version = env.version,
            missionId = env.missionId,
            rosterVersion = env.rosterVersion,
            authorKeyId = env.authorKeyId,
            eventId = env.eventId,
            priority = env.priority,
            cloudAllowed = env.cloudAllowed,
            expiresAt = env.expiresAt,
            ciphertext = env.ciphertext
        )
        return CanonicalJson.sha256Hex(unsigned)
    }

    fun sealAndSignPeerEvent(
        missionId: String,
        rosterVersion: Int,
        eventId: String,
        priority: EventPriority,
        cloudAllowed: Boolean,
        expiresAt: Long,
        content: MissionEventContent,
        missionKeysetBytes: ByteArray,
        signer: DeviceIdentitySigner
    ): Pair<PeerEnvelopeV1, String> {
        val errors = content.validate()
        require(errors.isEmpty()) { "Invalid event content: ${errors.joinToString("; ")}" }

        val plaintextBytes = CanonicalJson.canonicalizeJsonString(
            json.encodeToString(content)
        ).toByteArray(Charsets.UTF_8)
        require(plaintextBytes.size <= Limits.PLAINTEXT_MAX_BYTES) {
            "Plaintext ${plaintextBytes.size}B exceeds ${Limits.PLAINTEXT_MAX_BYTES}B"
        }

        val aad = canonicalPeerAad(
            version = Limits.PROTOCOL_VERSION,
            missionId = missionId,
            rosterVersion = rosterVersion,
            authorKeyId = signer.deviceKeyId,
            eventId = eventId,
            priority = priority,
            cloudAllowed = cloudAllowed,
            expiresAt = expiresAt
        )
        val ctBytes = TinkMissionCrypto.encryptWithKeyset(missionKeysetBytes, plaintextBytes, aad)
        val ciphertextB64 = CanonicalJson.base64UrlEncode(ctBytes)

        val unsigned = canonicalUnsignedPeerEnvelopeBytes(
            version = Limits.PROTOCOL_VERSION,
            missionId = missionId,
            rosterVersion = rosterVersion,
            authorKeyId = signer.deviceKeyId,
            eventId = eventId,
            priority = priority,
            cloudAllowed = cloudAllowed,
            expiresAt = expiresAt,
            ciphertext = ciphertextB64
        )
        val signature = signer.sign(unsigned)
        val envelope = PeerEnvelopeV1(
            version = Limits.PROTOCOL_VERSION,
            missionId = missionId,
            rosterVersion = rosterVersion,
            authorKeyId = signer.deviceKeyId,
            eventId = eventId,
            priority = priority,
            cloudAllowed = cloudAllowed,
            expiresAt = expiresAt,
            ciphertext = ciphertextB64,
            signature = signature
        )
        val wireBytes = serializePeerEnvelope(envelope).toByteArray(Charsets.UTF_8)
        require(wireBytes.size <= Limits.ENVELOPE_MAX_BYTES) {
            "Wire envelope ${wireBytes.size}B exceeds ${Limits.ENVELOPE_MAX_BYTES}B"
        }
        return envelope to CanonicalJson.sha256Hex(unsigned)
    }

    fun verifyAndDecryptPeerEvent(
        rawEnvelopeJson: String,
        expectedMissionId: String,
        expectedRosterVersion: Int,
        authorPubSpkiBase64Url: String,
        missionKeysetBytes: ByteArray
    ): Pair<PeerEnvelopeV1, MissionEventContent> {
        require(rawEnvelopeJson.toByteArray(Charsets.UTF_8).size <= Limits.ENVELOPE_MAX_BYTES) {
            "Envelope exceeds ${Limits.ENVELOPE_MAX_BYTES}B"
        }
        CanonicalJson.parseStrictJson(rawEnvelopeJson)
        val env = json.decodeFromString<PeerEnvelopeV1>(rawEnvelopeJson)
        require(env.version == Limits.PROTOCOL_VERSION) { "Unsupported protocol version ${env.version}" }
        require(env.missionId == expectedMissionId) { "Mission ID mismatch" }
        require(env.rosterVersion == expectedRosterVersion) { "Roster version mismatch" }
        require(EcdsaVerifier.fingerprintFromSpkiBase64Url(authorPubSpkiBase64Url) == env.authorKeyId) {
            "Author key fingerprint mismatch"
        }

        val unsigned = canonicalUnsignedPeerEnvelopeBytes(
            version = env.version,
            missionId = env.missionId,
            rosterVersion = env.rosterVersion,
            authorKeyId = env.authorKeyId,
            eventId = env.eventId,
            priority = env.priority,
            cloudAllowed = env.cloudAllowed,
            expiresAt = env.expiresAt,
            ciphertext = env.ciphertext
        )
        require(EcdsaVerifier.verifyDerSignature(authorPubSpkiBase64Url, unsigned, env.signature)) {
            "Invalid envelope signature"
        }

        val aad = canonicalPeerAad(
            version = env.version,
            missionId = env.missionId,
            rosterVersion = env.rosterVersion,
            authorKeyId = env.authorKeyId,
            eventId = env.eventId,
            priority = env.priority,
            cloudAllowed = env.cloudAllowed,
            expiresAt = env.expiresAt
        )
        val ctBytes = CanonicalJson.base64UrlDecode(env.ciphertext)
        val plaintextBytes = TinkMissionCrypto.decryptWithKeyset(missionKeysetBytes, ctBytes, aad)
        require(plaintextBytes.size <= Limits.PLAINTEXT_MAX_BYTES) { "Decrypted plaintext exceeds limit" }
        val ptStr = plaintextBytes.toString(Charsets.UTF_8)
        CanonicalJson.parseStrictJson(ptStr)
        val content = json.decodeFromString<MissionEventContent>(ptStr)
        val errs = content.validate()
        require(errs.isEmpty()) { "Invalid decrypted schema: ${errs.joinToString("; ")}" }
        return env to content
    }

    fun serializePeerEnvelope(env: PeerEnvelopeV1): String =
        json.encodeToString(env)

    // ---- PeerReceiptV1 ----

    fun canonicalUnsignedReceiptBytes(
        version: Int,
        missionId: String,
        rosterVersion: Int,
        eventId: String,
        envelopeHash: String,
        receiverKeyId: String,
        committedAtEpochS: Long
    ): ByteArray {
        val obj = buildJsonObject {
            put("committedAtEpochS", committedAtEpochS)
            put("envelopeHash", envelopeHash)
            put("eventId", eventId)
            put("missionId", missionId)
            put("receiverKeyId", receiverKeyId)
            put("rosterVersion", rosterVersion)
            put("version", version)
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun createReceipt(
        missionId: String,
        rosterVersion: Int,
        eventId: String,
        envelopeHash: String,
        committedAtEpochS: Long,
        signer: DeviceIdentitySigner
    ): PeerReceiptV1 {
        val unsigned = canonicalUnsignedReceiptBytes(
            version = Limits.PROTOCOL_VERSION,
            missionId = missionId,
            rosterVersion = rosterVersion,
            eventId = eventId,
            envelopeHash = envelopeHash,
            receiverKeyId = signer.deviceKeyId,
            committedAtEpochS = committedAtEpochS
        )
        return PeerReceiptV1(
            version = Limits.PROTOCOL_VERSION,
            missionId = missionId,
            rosterVersion = rosterVersion,
            eventId = eventId,
            envelopeHash = envelopeHash,
            receiverKeyId = signer.deviceKeyId,
            committedAtEpochS = committedAtEpochS,
            signature = signer.sign(unsigned)
        )
    }

    fun verifyReceipt(receipt: PeerReceiptV1, receiverPubSpkiBase64Url: String): Boolean {
        if (receipt.version != Limits.PROTOCOL_VERSION) return false
        if (EcdsaVerifier.fingerprintFromSpkiBase64Url(receiverPubSpkiBase64Url) != receipt.receiverKeyId) {
            return false
        }
        val unsigned = canonicalUnsignedReceiptBytes(
            version = receipt.version,
            missionId = receipt.missionId,
            rosterVersion = receipt.rosterVersion,
            eventId = receipt.eventId,
            envelopeHash = receipt.envelopeHash,
            receiverKeyId = receipt.receiverKeyId,
            committedAtEpochS = receipt.committedAtEpochS
        )
        return EcdsaVerifier.verifyDerSignature(receiverPubSpkiBase64Url, unsigned, receipt.signature)
    }

    // ---- Cloud BackupEnvelopeV1 (§16.1) ----

    fun canonicalBackupHeaderJson(header: BackupHeaderV1): JsonObject = buildJsonObject {
        put("authorKeyId", header.authorKeyId)
        put("cloudAllowed", header.cloudAllowed)
        put("eventId", header.eventId)
        put("expiresAt", header.expiresAt)
        put("missionId", header.missionId)
        if (header.prevHash == null) put("prevHash", JsonNull) else put("prevHash", header.prevHash)
        put("recoveryDomain", header.recoveryDomain)
        put("seq", header.seq)
        put("v", header.v)
    }

    fun canonicalUnsignedBackupBytes(header: BackupHeaderV1, ciphertext: String): ByteArray {
        val obj = buildJsonObject {
            put("ciphertext", ciphertext)
            put("header", canonicalBackupHeaderJson(header))
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun backupEnvelopeDigest(envelope: BackupEnvelopeV1): String =
        CanonicalJson.sha256Hex(canonicalUnsignedBackupBytes(envelope.header, envelope.ciphertext))

    fun sealAndSignBackupEnvelope(
        header: BackupHeaderV1,
        plaintext: BackupRoutePlaintext,
        backupKeyBytes: ByteArray,
        signer: DeviceIdentitySigner
    ): Pair<BackupEnvelopeV1, String> {
        require(header.v == 1 && header.cloudAllowed && header.recoveryDomain == Limits.RECOVERY_DOMAIN)
        require(header.authorKeyId == signer.deviceKeyId)
        val headerAad = CanonicalJson.canonicalBytes(canonicalBackupHeaderJson(header))
        val ptJson = CanonicalJson.canonicalizeJsonString(
            json.encodeToString(plaintext)
        ).toByteArray(Charsets.UTF_8)
        require(ptJson.size <= Limits.PLAINTEXT_MAX_BYTES)
        val ct = BackupAesGcmCipher.encrypt(backupKeyBytes, ptJson, headerAad)
        val unsigned = canonicalUnsignedBackupBytes(header, ct)
        val sig = signer.sign(unsigned)
        val env = BackupEnvelopeV1(header = header, ciphertext = ct, signature = sig)
        return env to CanonicalJson.sha256Hex(unsigned)
    }

    fun verifyAndDecryptBackupEnvelope(
        envelope: BackupEnvelopeV1,
        expectedCreatorPubSpki: String,
        backupKeyBytes: ByteArray
    ): BackupRoutePlaintext {
        require(envelope.header.v == 1 && envelope.header.recoveryDomain == Limits.RECOVERY_DOMAIN)
        require(EcdsaVerifier.fingerprintFromSpkiBase64Url(expectedCreatorPubSpki) == envelope.header.authorKeyId)
        val unsigned = canonicalUnsignedBackupBytes(envelope.header, envelope.ciphertext)
        require(EcdsaVerifier.verifyDerSignature(expectedCreatorPubSpki, unsigned, envelope.signature)) {
            "Backup envelope signature invalid"
        }
        val aad = CanonicalJson.canonicalBytes(canonicalBackupHeaderJson(envelope.header))
        val ptStr = BackupAesGcmCipher.decrypt(backupKeyBytes, envelope.ciphertext, aad).toString(Charsets.UTF_8)
        CanonicalJson.parseStrictJson(ptStr)
        val decoded = json.decodeFromString<BackupRoutePlaintext>(ptStr)
        val errors = decoded.route.validate()
        require(errors.isEmpty()) { "Invalid backup route payload: ${errors.joinToString("; ")}" }
        return decoded
    }

    // ---- Cloud Device Proof (§16.1) ----

    fun canonicalProofSigningBytes(
        challengeId: String,
        nonce: String,
        sub: String,
        missionId: String,
        action: String,
        deviceKeyId: String,
        bodyHash: String,
        expiresAt: Long
    ): ByteArray {
        val obj = buildJsonObject {
            put("action", action)
            put("bodyHash", bodyHash)
            put("challengeId", challengeId)
            put("deviceKeyId", deviceKeyId)
            put("expiresAt", expiresAt)
            put("missionId", missionId)
            put("nonce", nonce)
            put("sub", sub)
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun signDeviceProof(
        challengeId: String,
        nonce: String,
        sub: String,
        missionId: String,
        action: String,
        bodyHash: String,
        expiresAt: Long,
        signer: DeviceIdentitySigner
    ): SignedDeviceProof {
        val bytes = canonicalProofSigningBytes(
            challengeId = challengeId,
            nonce = nonce,
            sub = sub,
            missionId = missionId,
            action = action,
            deviceKeyId = signer.deviceKeyId,
            bodyHash = bodyHash,
            expiresAt = expiresAt
        )
        return SignedDeviceProof(
            challengeId = challengeId,
            nonce = nonce,
            deviceKeyId = signer.deviceKeyId,
            bodyHash = bodyHash,
            signature = signer.sign(bytes)
        )
    }

    // ---- PeerFrame framing ----

    fun encodeFrame(frame: PeerFrame): ByteArray {
        val encoded = json.encodeToString(frame).toByteArray(Charsets.UTF_8)
        require(encoded.size <= Limits.PEER_FRAME_MAX_BYTES) {
            "Peer frame ${encoded.size}B exceeds ${Limits.PEER_FRAME_MAX_BYTES}B"
        }
        return encoded
    }

    fun decodeFrame(bytes: ByteArray): PeerFrame {
        require(bytes.size <= Limits.PEER_FRAME_MAX_BYTES) {
            "Oversized peer frame rejected before parsing (${bytes.size}B)"
        }
        val text = bytes.toString(Charsets.UTF_8)
        CanonicalJson.parseStrictJson(text)
        val frame = json.decodeFromString<PeerFrame>(text)
        require(frame.version == Limits.PROTOCOL_VERSION) {
            "Incompatible protocol version ${frame.version}"
        }
        return frame
    }

    fun canonicalChallengeProofBytes(
        challengeId: String,
        nonce: String,
        missionId: String,
        signerKeyId: String,
        peerKeyId: String,
        protocolVersion: Int
    ): ByteArray {
        val obj = buildJsonObject {
            put("challengeId", challengeId)
            put("missionId", missionId)
            put("nonce", nonce)
            put("peerKeyId", peerKeyId)
            put("protocolVersion", protocolVersion)
            put("signerKeyId", signerKeyId)
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun canonicalRosterAckBytes(
        missionId: String,
        rosterVersion: Int,
        receiverKeyId: String,
        committedAtEpochS: Long
    ): ByteArray {
        val obj = buildJsonObject {
            put("committedAtEpochS", committedAtEpochS)
            put("missionId", missionId)
            put("receiverKeyId", receiverKeyId)
            put("rosterVersion", rosterVersion)
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun canonicalPeerStatusBytes(payload: PeerStatusPayload): ByteArray {
        val obj = buildJsonObject {
            if (payload.chargePercent == null) put("chargePercent", JsonNull) else put("chargePercent", payload.chargePercent)
            if (payload.csiScore == null) put("csiScore", JsonNull) else put("csiScore", payload.csiScore)
            put("isSynthetic", payload.isSynthetic)
            if (payload.latestRouteRevisionId == null) put("latestRouteRevisionId", JsonNull) else put("latestRouteRevisionId", payload.latestRouteRevisionId)
            put("missionId", payload.missionId)
            put("quality", payload.quality)
            put("sampleAgeS", payload.sampleAgeS)
            put("senderKeyId", payload.senderKeyId)
            put("sessionSeq", payload.sessionSeq)
            put("stressState", payload.stressState)
            if (payload.tempC == null) put("tempC", JsonNull) else put("tempC", payload.tempC.toString())
        }
        return CanonicalJson.canonicalBytes(obj)
    }

    fun canonicalRosterSigningBytes(
        version: Int,
        missionId: String,
        rosterVersion: Int,
        creatorKeyId: String,
        createdAtEpochS: Long,
        expiresAtEpochS: Long,
        members: List<RosterMemberWire>
    ): ByteArray {
        val membersArr = JsonArray(members.sortedBy { it.deviceKeyId }.map { m ->
            buildJsonObject {
                put("alias", m.alias)
                put("deviceKeyId", m.deviceKeyId)
                put("publicKeySpki", m.publicKeySpki)
                put("shareHistory", m.shareHistory)
            }
        })
        val obj = buildJsonObject {
            put("createdAtEpochS", createdAtEpochS)
            put("creatorKeyId", creatorKeyId)
            put("expiresAtEpochS", expiresAtEpochS)
            put("members", membersArr)
            put("missionId", missionId)
            put("rosterVersion", rosterVersion)
            put("version", version)
        }
        return CanonicalJson.canonicalBytes(obj)
    }
}
