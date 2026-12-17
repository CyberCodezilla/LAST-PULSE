package com.cybercodezilla.lastpulse.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class ProtectedRecoveryPayload(
    val v: Int = 1,
    val missionId: String,
    val backupKey: String, // unpadded base64url of 32-byte AES-256 key
    val creatorSignPub: String, // unpadded base64url of DER SPKI P-256 public key
    val protocolVersion: Int = Limits.PROTOCOL_VERSION,
    val createdAt: Long,
    val expiresAt: Long
)

/**
 * Recovery code generation, Crockford Base32 validation with SHA-256 domain checksum,
 * RFC 5869 HKDF-SHA256 derivation, and AES-256-GCM key wrapping (§13.2).
 */
object RecoveryCode {
    private const val CROCKFORD_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val CROCKFORD_MAP: Map<Char, Int> = CROCKFORD_ALPHABET
        .mapIndexed { idx, c -> c to idx }
        .toMap()
    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = false; isLenient = false }

    data class GeneratedCode(
        val rawBytes: ByteArray,
        val formatted: String // 8x4 groups + 2 checksum chars separated by hyphens
    ) {
        fun groups(): List<String> = formatted.split("-")
    }

    sealed class ValidationResult {
        data class Valid(val rawBytes: ByteArray, val normalized: String) : ValidationResult()
        data class Invalid(val reason: String) : ValidationResult()
    }

    fun generate(): GeneratedCode {
        val raw = ByteArray(Limits.RECOVERY_CODE_RAW_BYTES)
        secureRandom.nextBytes(raw)
        val formatted = formatFromBytes(raw)
        return GeneratedCode(rawBytes = raw, formatted = formatted)
    }

    fun formatFromBytes(raw: ByteArray): String {
        require(raw.size == Limits.RECOVERY_CODE_RAW_BYTES) {
            "Recovery code requires exactly ${Limits.RECOVERY_CODE_RAW_BYTES} bytes"
        }
        val body = encodeCrockford32(raw) // 160 bits = exactly 32 base32 chars
        val checksum = computeChecksum(raw)
        val groups = body.chunked(Limits.RECOVERY_CODE_GROUP_CHARS)
        return (groups + checksum).joinToString("-")
    }

    /**
     * Normalizes whitespace/hyphens and uppercase, strictly rejecting invalid alphabet,
     * length, or domain-separated SHA-256 checksum locally with zero network calls (T32).
     */
    fun validate(input: String): ValidationResult {
        val cleaned = input.replace("-", "").replace(" ", "").trim().uppercase()
        val expectedLen = Limits.RECOVERY_CODE_GROUPS * Limits.RECOVERY_CODE_GROUP_CHARS +
            Limits.RECOVERY_CODE_CHECKSUM_CHARS
        if (cleaned.length != expectedLen) {
            return ValidationResult.Invalid("Recovery code must be $expectedLen characters (excluding hyphens)")
        }
        for (ch in cleaned) {
            if (ch !in CROCKFORD_MAP) {
                return ValidationResult.Invalid("Invalid character '$ch' (check I/L/O/U typos)")
            }
        }
        val bodyStr = cleaned.substring(0, Limits.RECOVERY_CODE_GROUPS * Limits.RECOVERY_CODE_GROUP_CHARS)
        val checkStr = cleaned.substring(Limits.RECOVERY_CODE_GROUPS * Limits.RECOVERY_CODE_GROUP_CHARS)
        val raw = decodeCrockford32(bodyStr)
        val expectedCheck = computeChecksum(raw)
        if (!MessageDigest.isEqual(checkStr.toByteArray(Charsets.US_ASCII), expectedCheck.toByteArray(Charsets.US_ASCII))) {
            return ValidationResult.Invalid("Recovery code checksum mismatch")
        }
        return ValidationResult.Valid(rawBytes = raw, normalized = cleaned)
    }

    fun deriveWrappingKey(rawCodeBytes: ByteArray, missionId: String): ByteArray {
        require(rawCodeBytes.size == Limits.RECOVERY_CODE_RAW_BYTES)
        val salt = missionId.lowercase().toByteArray(Charsets.UTF_8)
        val info = Limits.RECOVERY_HKDF_INFO.toByteArray(Charsets.UTF_8)
        return hkdfSha256(ikm = rawCodeBytes, salt = salt, info = info, length = 32)
    }

    fun wrapBackupKey(
        rawCodeBytes: ByteArray,
        payload: ProtectedRecoveryPayload,
        recoveryVersion: Int = 1
    ): String {
        val kek = deriveWrappingKey(rawCodeBytes, payload.missionId)
        val canonicalPlaintext = CanonicalJson.canonicalizeJsonString(
            json.encodeToString(payload)
        ).toByteArray(Charsets.UTF_8)
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val aad = "${Limits.RECOVERY_WRAP_AAD_PREFIX}|${payload.missionId.lowercase()}|$recoveryVersion"
            .toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val sealed = cipher.doFinal(canonicalPlaintext) // ciphertext || 16B tag
        val combined = iv + sealed
        val encoded = CanonicalJson.base64UrlEncode(combined)
        require(encoded.length <= Limits.RECOVERY_BLOB_ENCODED_MAX_BYTES) {
            "Recovery blob exceeds ${Limits.RECOVERY_BLOB_ENCODED_MAX_BYTES} bytes"
        }
        return encoded
    }

    fun unwrapBackupKey(
        rawCodeBytes: ByteArray,
        missionId: String,
        encodedBlob: String,
        recoveryVersion: Int
    ): ProtectedRecoveryPayload {
        val combined = CanonicalJson.base64UrlDecode(encodedBlob)
        require(combined.size > 12 + 16) { "Truncated recovery blob" }
        val iv = combined.copyOfRange(0, 12)
        val sealed = combined.copyOfRange(12, combined.size)
        val kek = deriveWrappingKey(rawCodeBytes, missionId)
        val aad = "${Limits.RECOVERY_WRAP_AAD_PREFIX}|${missionId.lowercase()}|$recoveryVersion"
            .toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(sealed).toString(Charsets.UTF_8)
        CanonicalJson.parseStrictJson(plaintext)
        val payload = json.decodeFromString<ProtectedRecoveryPayload>(plaintext)
        require(payload.missionId.equals(missionId, ignoreCase = true)) {
            "Wrapped missionId mismatch"
        }
        require(payload.v == 1 && payload.protocolVersion == Limits.PROTOCOL_VERSION) {
            "Unsupported recovery payload version"
        }
        return payload
    }

    private fun computeChecksum(raw: ByteArray): String {
        val domain = Limits.RECOVERY_CODE_DOMAIN.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").run {
            update(domain)
            update(raw)
            digest()
        }
        return encodeCrockford32(digest).substring(0, Limits.RECOVERY_CODE_CHECKSUM_CHARS)
    }

    private fun encodeCrockford32(bytes: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bitsLeft = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val idx = (buffer shr (bitsLeft - 5)) and 0x1F
                out.append(CROCKFORD_ALPHABET[idx])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val idx = (buffer shl (5 - bitsLeft)) and 0x1F
            out.append(CROCKFORD_ALPHABET[idx])
        }
        return out.toString()
    }

    private fun decodeCrockford32(chars: String): ByteArray {
        val out = ByteArray((chars.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        var pos = 0
        for (ch in chars) {
            val value = CROCKFORD_MAP[ch] ?: throw IllegalArgumentException("Invalid Crockford char $ch")
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out[pos++] = ((buffer shr (bitsLeft - 8)) and 0xFF).toByte()
                bitsLeft -= 8
            }
        }
        return out
    }

    /**
     * RFC 5869 HKDF-SHA256.
     */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val macAlg = "HmacSHA256"
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = Mac.getInstance(macAlg).run {
            init(SecretKeySpec(effectiveSalt, macAlg))
            doFinal(ikm)
        }
        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance(macAlg)
            mac.init(SecretKeySpec(prk, macAlg))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }
}

/**
 * Local brute-force delay for repeated well-formed wrong recovery codes (§13.2, T32 / E109).
 */
class RecoveryUnwrapCooldown {
    private var consecutiveFailures = 0
    private var unlockAtElapsedMs = 0L

    fun remainingCooldownSeconds(nowElapsedMs: Long): Long {
        val remMs = unlockAtElapsedMs - nowElapsedMs
        return if (remMs > 0L) (remMs + 999L) / 1000L else 0L
    }

    fun recordFailure(nowElapsedMs: Long): Long {
        consecutiveFailures++
        if (consecutiveFailures >= Limits.RECOVERY_MAX_FAILURES_BEFORE_COOLDOWN) {
            val exp = (consecutiveFailures - Limits.RECOVERY_MAX_FAILURES_BEFORE_COOLDOWN).coerceAtMost(5)
            val delayS = (Limits.RECOVERY_UNWRAP_BASE_DELAY_S shl exp)
                .coerceAtMost(Limits.RECOVERY_UNWRAP_MAX_DELAY_S)
            unlockAtElapsedMs = nowElapsedMs + delayS * 1000L
            return delayS
        }
        return 0L
    }

    fun recordSuccess() {
        consecutiveFailures = 0
        unlockAtElapsedMs = 0L
    }
}
