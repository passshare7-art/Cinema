package com.dctcinema.nativeapp

import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

fun String.bytes64() = requireNotNull(decodeBase64()).toByteArray()
fun ByteArray.base64() = toByteString().base64()
fun digest(bytes: ByteArray) = bytes.toByteString().sha256().hex()

object Envelope {
    private val random = SecureRandom()
    fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)
    fun derive(secret: String, salt: ByteArray): ByteArray {
        require(salt.size == 16 && secret.isNotEmpty())
        val factory = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        } catch (_: java.security.NoSuchAlgorithmException) {
            return deriveLegacy(secret,salt,600000)
        }
        val spec = PBEKeySpec(secret.toCharArray(),salt,600000,256)
        return try { factory.generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    // Android 6 and 7 may lack a SHA-256 PBKDF2 SecretKeyFactory. One 32-byte
    // output block as specified by RFC 8018, with the same UTF-8 octets as Web Crypto.
    internal fun deriveLegacy(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        val encoded = secret.toByteArray()
        try { mac.init(SecretKeySpec(encoded,"HmacSHA256")) } finally { encoded.fill(0) }
        val block = mac.doFinal(salt + byteArrayOf(0,0,0,1))
        val result = block.copyOf()
        repeat(iterations-1) {
            mac.update(block)
            mac.doFinal(block,0)
            for (i in result.indices) result[i] = (result[i].toInt() xor block[i].toInt()).toByte()
        }
        block.fill(0)
        return result
    }
    private fun cipher(key: ByteArray, iv: ByteArray, aad: String, mode: Int): Cipher {
        require(key.size == 32 && iv.size == 12)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(aad.toByteArray())
        }
    }
    fun seal(key: ByteArray, aad: String, data: ByteArray): JSONObject {
        val iv = bytes(12)
        val ct = cipher(key,iv,aad,Cipher.ENCRYPT_MODE).doFinal(data)
        return JSONObject().put("v",1).put("iv",iv.base64()).put("ct",ct.base64())
    }
    fun open(key: ByteArray, aad: String, packet: JSONObject): ByteArray {
        require(packet.getInt("v") == 1)
        val iv = packet.getString("iv").bytes64()
        return cipher(key,iv,aad,Cipher.DECRYPT_MODE).doFinal(packet.getString("ct").bytes64())
    }
}

class GiftKey private constructor(private val owner: String, private val raw: ByteArray) : AutoCloseable {
    private var closed = false
    companion object {
        fun unlock(owner: String, config: JSONObject, secret: String, recovery: Boolean = false): GiftKey {
            require(config.getInt("v") == 1)
            val kind = if (recovery) "recovery" else "password"
            val input = if (recovery) secret.replace(Regex("[\\s-]"),"").lowercase() else secret
            val salt = config.getString(if (recovery) "rsalt" else "salt").bytes64()
            val wrap = Envelope.derive(input,salt)
            try {
                val key = Envelope.open(wrap,"dct-wrap-$kind:$owner",config.getJSONObject(kind))
                require(key.size == 32)
                return GiftKey(owner,key)
            } finally { wrap.fill(0) }
        }
    }
    @Synchronized fun encrypt(id: String, fields: JSONObject): JSONObject {
        check(!closed)
        return Envelope.seal(raw,"dct-card-v1:$owner:$id",fields.toString().toByteArray())
    }
    @Synchronized fun decrypt(id: String, packet: JSONObject): JSONObject {
        check(!closed)
        val bytes = Envelope.open(raw,"dct-card-v1:$owner:$id",packet)
        return try { JSONObject(String(bytes,Charsets.UTF_8)) } finally { bytes.fill(0) }
    }
    @Synchronized override fun close() { closed = true; raw.fill(0) }
}
