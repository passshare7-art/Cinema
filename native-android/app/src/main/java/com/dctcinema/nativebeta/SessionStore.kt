package com.dctcinema.nativebeta

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class SessionStore(context:Context){
    private val prefs=context.getSharedPreferences("dct_session_v1",Context.MODE_PRIVATE)
    private val alias="dct.native.session.v1"
    private var generation=0L
    @Synchronized fun generation()=generation
    private fun keyStore()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    private fun key():SecretKey{
        val old=keyStore().getKey(alias,null) as? SecretKey
        if(old!=null)return old
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
    @Synchronized fun save(s:Session,expectedGeneration:Long=generation){
        check(expectedGeneration==generation){"Session was closed"}
        val raw=JSONObject().put("owner",s.id).put("refresh",s.refreshToken).toString().toByteArray(Charsets.UTF_8)
        try{
            val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key());updateAAD(alias.toByteArray(Charsets.UTF_8))}
            val ct=cipher.doFinal(raw)
            check(prefs.edit().putString("session",JSONObject().put("iv",Base64.getEncoder().encodeToString(cipher.iv)).put("ct",Base64.getEncoder().encodeToString(ct)).toString()).commit())
        }finally{raw.fill(0)}
    }
    @Synchronized fun read():Pair<String,String>?{
        val value=prefs.getString("session",null)?:return null
        val j=JSONObject(value)
        val k=keyStore().getKey(alias,null) as? SecretKey?:error("Missing session key")
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,k,GCMParameterSpec(128,Base64.getDecoder().decode(j.getString("iv"))));updateAAD(alias.toByteArray(Charsets.UTF_8))}
        val raw=cipher.doFinal(Base64.getDecoder().decode(j.getString("ct")))
        try{val p=JSONObject(String(raw,Charsets.UTF_8));return p.getString("owner") to p.getString("refresh")}finally{raw.fill(0)}
    }
    @Synchronized fun clear(){
        generation++
        prefs.edit().remove("session").commit()
        runCatching{keyStore().deleteEntry(alias)}
    }
}
