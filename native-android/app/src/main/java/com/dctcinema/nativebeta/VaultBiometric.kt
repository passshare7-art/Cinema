package com.dctcinema.nativebeta

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class VaultBiometric(private val host:FragmentActivity,private val owner:String){
    companion object{
        fun activity(context:Context):FragmentActivity?{
            var c=context
            while(c is ContextWrapper){if(c is FragmentActivity)return c;val next=c.baseContext;if(next===c)break;c=next}
            return c as? FragmentActivity
        }
        fun binding(config:JSONObject):String{
            val p=config.getJSONObject("password")
            return digest(listOf(config.getInt("v").toString(),config.getString("salt"),p.getString("iv"),p.getString("ct")).joinToString(":"))
        }
        private fun digest(s:String)=MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    private val prefs=host.getSharedPreferences("dct_vault_biometric",Context.MODE_PRIVATE)
    private fun alias(binding:String)="dct.bio."+digest(owner+":"+binding)
    private fun store()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    private fun aad(binding:String)=("dct-native-biometric:"+owner+":"+binding).toByteArray(Charsets.UTF_8)
    fun available()=BiometricManager.from(host).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS
    fun enabled(binding:String)=runCatching{prefs.contains(alias(binding))&&store().containsAlias(alias(binding))}.getOrDefault(false)
    fun disable(binding:String){
        val a=alias(binding)
        prefs.edit().remove(a).commit()
        runCatching{store().deleteEntry(a)}
    }
    private fun fresh(binding:String):SecretKey{
        val a=alias(binding)
        val builder=KeyGenParameterSpec.Builder(a,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true)
        if(Build.VERSION.SDK_INT>=30)builder.setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)
        else builder.setUserAuthenticationValidityDurationSeconds(-1)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(builder.build())}.generateKey()
    }
    private suspend fun authorize(cipher:Cipher,title:String):Cipher=suspendCancellableCoroutine{continuation->
        val prompt=BiometricPrompt(host,ContextCompat.getMainExecutor(host),object:BiometricPrompt.AuthenticationCallback(){
            override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){
                val authorized=result.cryptoObject?.cipher
                if(continuation.isActive){if(authorized!=null)continuation.resume(authorized)else continuation.resumeWithException(IllegalStateException("Missing secure biometric authorization"))}
            }
            override fun onAuthenticationError(errorCode:Int,errString:CharSequence){
                if(continuation.isActive)continuation.resumeWithException(IllegalStateException("Biometric authentication cancelled or unavailable"))
            }
        })
        continuation.invokeOnCancellation{host.runOnUiThread{prompt.cancelAuthentication()}}
        if(continuation.isActive)prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle(title).setSubtitle("DCT Cinema Gift Card Vault")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText("Use vault password instead").build(),BiometricPrompt.CryptoObject(cipher))
    }
    suspend fun enable(binding:String,raw:ByteArray){
        require(raw.size==32&&available())
        disable(binding)
        try{
            val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,fresh(binding))}
            val authorized=authorize(cipher,"Enable biometric unlock")
            authorized.updateAAD(aad(binding))
            val ct=authorized.doFinal(raw)
            val record=JSONObject().put("v",1).put("iv",Base64.getEncoder().encodeToString(authorized.iv)).put("ct",Base64.getEncoder().encodeToString(ct))
            check(prefs.edit().putString(alias(binding),record.toString()).commit())
        }catch(e:Throwable){disable(binding);throw e}
    }
    suspend fun unlock(binding:String):ByteArray{
        require(available()&&enabled(binding))
        val a=alias(binding)
        val record=JSONObject(prefs.getString(a,null)?:error("No biometric key"))
        require(record.getInt("v")==1)
        val key=store().getKey(a,null) as? SecretKey?:error("No biometric key")
        val iv=Base64.getDecoder().decode(record.getString("iv"))
        require(iv.size==12)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,iv))}
        val authorized=authorize(cipher,"Unlock gift card vault")
        authorized.updateAAD(aad(binding))
        return authorized.doFinal(Base64.getDecoder().decode(record.getString("ct"))).also{if(it.size!=32){it.fill(0);error("Invalid biometric key")}}
    }
}
