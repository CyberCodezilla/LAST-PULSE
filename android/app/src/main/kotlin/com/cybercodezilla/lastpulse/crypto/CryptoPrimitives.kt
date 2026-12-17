package com.cybercodezilla.lastpulse.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.google.crypto.tink.Aead
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.TinkJsonProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface DeviceIdentitySigner {
    val deviceKeyId: String
    val publicKeySpkiBase64Url: String
    fun sign(canonicalUnsignedBytes: ByteArray): String
}

interface KeyWrapper {
    fun wrap(missionId: String, plaintext: ByteArray): ByteArray
    fun unwrap(missionId: String, wrapped: ByteArray): ByteArray
    fun deleteAlias(missionId: String)
}

object EcdsaVerifier {
    fun verifyDerSignature(
        publicKeySpkiBase64Url: String,
        canonicalUnsignedBytes: ByteArray,
        signatureBase64Url: String
    ): Boolean {
        return try {
            val spkiBytes = CanonicalJson.base64UrlDecode(publicKeySpkiBase64Url)
            val sigBytes = CanonicalJson.base64UrlDecode(signatureBase64Url)
            val keyFactory = KeyFactory.getInstance("EC")
            val pubKey: PublicKey = keyFactory.generatePublic(X509EncodedKeySpec(spkiBytes))
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(pubKey)
            sig.update(canonicalUnsignedBytes)
            sig.verify(sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    fun fingerprintFromSpkiBase64Url(spkiBase64Url: String): String {
        val spkiBytes = CanonicalJson.base64UrlDecode(spkiBase64Url)
        return CanonicalJson.sha256Hex(spkiBytes)
    }
}

/**
 * Software ECDSA P-256 signer and AES-256-GCM key wrapper for JVM unit tests and deterministic
 * golden vector generation (zero AndroidKeyStore dependency).
 */
class SoftwareDeviceSigner private constructor(
    private val privateKey: PrivateKey,
    override val publicKeySpkiBase64Url: String,
    override val deviceKeyId: String
) : DeviceIdentitySigner {

    override fun sign(canonicalUnsignedBytes: ByteArray): String {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(privateKey)
        sig.update(canonicalUnsignedBytes)
        return CanonicalJson.base64UrlEncode(sig.sign())
    }

    companion object {
        fun generate(): SoftwareDeviceSigner {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
            val kp = kpg.generateKeyPair()
            val spki = kp.public.encoded
            return SoftwareDeviceSigner(
                privateKey = kp.private,
                publicKeySpkiBase64Url = CanonicalJson.base64UrlEncode(spki),
                deviceKeyId = CanonicalJson.sha256Hex(spki)
            )
        }
    }
}

class InMemoryKeyWrapper : KeyWrapper {
    private val keys = mutableMapOf<String, SecretKey>()
    private val rng = SecureRandom()

    override fun wrap(missionId: String, plaintext: ByteArray): ByteArray {
        val key = keys.getOrPut(missionId) {
            val raw = ByteArray(32).also { rng.nextBytes(it) }
            SecretKeySpec(raw, "AES")
        }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + cipher.doFinal(plaintext)
    }

    override fun unwrap(missionId: String, wrapped: ByteArray): ByteArray {
        val key = keys[missionId] ?: throw IllegalStateException("Key alias deleted or missing for $missionId")
        val iv = wrapped.copyOfRange(0, 12)
        val ct = wrapped.copyOfRange(12, wrapped.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    override fun deleteAlias(missionId: String) {
        keys.remove(missionId)
    }
}

/**
 * Android Keystore backed non-exportable ECDSA P-256 signing key and per-mission AES-256-GCM
 * wrapping keys (§17.2).
 */
class AndroidKeystoreSigner(
    private val alias: String = DEFAULT_SIGNING_ALIAS
) : DeviceIdentitySigner {
    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    init {
        if (!keyStore.containsAlias(alias)) {
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            kpg.initialize(spec)
            kpg.generateKeyPair()
        }
    }

    private val entry: KeyStore.PrivateKeyEntry
        get() = keyStore.getEntry(alias, null) as KeyStore.PrivateKeyEntry

    override val publicKeySpkiBase64Url: String by lazy {
        CanonicalJson.base64UrlEncode(entry.certificate.publicKey.encoded)
    }

    override val deviceKeyId: String by lazy {
        CanonicalJson.sha256Hex(entry.certificate.publicKey.encoded)
    }

    override fun sign(canonicalUnsignedBytes: ByteArray): String {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(entry.privateKey)
        sig.update(canonicalUnsignedBytes)
        return CanonicalJson.base64UrlEncode(sig.sign())
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_SIGNING_ALIAS = "lp_device_signing_v1"
    }
}

class AndroidKeystoreWrapper : KeyWrapper {
    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun keyAlias(missionId: String): String = "lp_wrap_${missionId.lowercase()}"

    private fun getOrCreateKey(missionId: String): SecretKey {
        val alias = keyAlias(missionId)
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    override fun wrap(missionId: String, plaintext: ByteArray): ByteArray {
        val key = getOrCreateKey(missionId)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv.size == 12)
        val encrypted = cipher.doFinal(plaintext)
        return iv + encrypted
    }

    override fun unwrap(missionId: String, wrapped: ByteArray): ByteArray {
        val alias = keyAlias(missionId)
        val key = keyStore.getKey(alias, null) as? SecretKey
            ?: throw IllegalStateException("Keystore wrapping key missing for $missionId")
        val iv = wrapped.copyOfRange(0, 12)
        val encrypted = wrapped.copyOfRange(12, wrapped.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted)
    }

    override fun deleteAlias(missionId: String) {
        val alias = keyAlias(missionId)
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}

/**
 * Google Tink AEAD mission keyset manager + independent 256-bit cloud backup cipher (§13.1, §17.2).
 */
object TinkMissionCrypto {
    @Volatile
    private var registered = false

    fun ensureRegistered() {
        if (!registered) {
            synchronized(this) {
                if (!registered) {
                    AeadConfig.register()
                    registered = true
                }
            }
        }
    }

    fun generateMissionKeysetSerialized(): ByteArray {
        ensureRegistered()
        val handle = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM)
        val serialized = TinkJsonProtoKeysetFormat.serializeKeyset(
            handle,
            InsecureSecretKeyAccess.get()
        )
        return serialized.toByteArray(Charsets.UTF_8)
    }

    fun encryptWithKeyset(keysetBytes: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        ensureRegistered()
        val handle = TinkJsonProtoKeysetFormat.parseKeyset(
            keysetBytes.toString(Charsets.UTF_8),
            InsecureSecretKeyAccess.get()
        )
        val aead = handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        return aead.encrypt(plaintext, aad)
    }

    fun decryptWithKeyset(keysetBytes: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray {
        ensureRegistered()
        val handle = TinkJsonProtoKeysetFormat.parseKeyset(
            keysetBytes.toString(Charsets.UTF_8),
            InsecureSecretKeyAccess.get()
        )
        val aead = handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        return aead.decrypt(ciphertext, aad)
    }

    fun persistWrappedKey(dir: File, missionId: String, wrappedBytes: ByteArray) {
        if (!dir.exists()) dir.mkdirs()
        File(dir, "$missionId.key").writeBytes(wrappedBytes)
    }

    fun loadWrappedKey(dir: File, missionId: String): ByteArray? {
        val f = File(dir, "$missionId.key")
        return if (f.exists()) f.readBytes() else null
    }

    fun deleteWrappedKey(dir: File, missionId: String) {
        val f = File(dir, "$missionId.key")
        if (f.exists()) f.delete()
    }
}

object BackupAesGcmCipher {
    private val rng = SecureRandom()

    fun generateBackupKeyBytes(): ByteArray =
        ByteArray(32).also { rng.nextBytes(it) }

    fun encrypt(backupKeyBytes: ByteArray, plaintext: ByteArray, aad: ByteArray): String {
        require(backupKeyBytes.size == 32)
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(backupKeyBytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val sealed = cipher.doFinal(plaintext)
        return CanonicalJson.base64UrlEncode(iv + sealed)
    }

    fun decrypt(backupKeyBytes: ByteArray, encodedCiphertext: String, aad: ByteArray): ByteArray {
        require(backupKeyBytes.size == 32)
        val combined = CanonicalJson.base64UrlDecode(encodedCiphertext)
        require(combined.size > 12 + 16) { "Truncated backup ciphertext" }
        val iv = combined.copyOfRange(0, 12)
        val sealed = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(backupKeyBytes, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(sealed)
    }
}
