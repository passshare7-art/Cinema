package com.dctcinema.nativebeta

import java.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object VaultCrypto{
    private val random=SecureRandom()
    private fun decode(s:String)=Base64.getDecoder().decode(s)
    private fun encode(b:ByteArray)=Base64.getEncoder().encodeToString(b)
    fun derive(secret:String,salt:String):ByteArray{
        val bytes=decode(salt)
        require(bytes.size==16)
        val spec=PBEKeySpec(secret.toCharArray(),bytes,600000,256)
        return try{SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded}finally{spec.clearPassword()}
    }
    fun open(key:ByteArray,iv:String,ct:String,aad:String):ByteArray{
        val nonce=decode(iv);require(key.size==32&&nonce.size==12)
        return Cipher.getInstance("AES/GCM/NoPadding").apply{
            init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce))
            updateAAD(aad.toByteArray(Charsets.UTF_8))
        }.doFinal(decode(ct))
    }
    fun seal(key:ByteArray,plain:ByteArray,aad:String):Pair<String,String>{
        require(key.size==32)
        val nonce=ByteArray(12).also{random.nextBytes(it)}
        val ct=Cipher.getInstance("AES/GCM/NoPadding").apply{
            init(Cipher.ENCRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce))
            updateAAD(aad.toByteArray(Charsets.UTF_8))
        }.doFinal(plain)
        return encode(nonce) to encode(ct)
    }
    fun randomKey()=ByteArray(32).also{random.nextBytes(it)}
    fun salt()=encode(ByteArray(16).also{random.nextBytes(it)})
    fun recovery()=ByteArray(24).also{random.nextBytes(it)}.joinToString(""){ "%02x".format(it.toInt() and 255) }
}
