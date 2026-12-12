package com.dctcinema

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.JavaScriptReplyProxy
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Only the trusted main frame may request biometric operations. Keys never enter web storage. */
class VaultBiometrics(private val activity: Activity, private val web: WebView) {
    private var pending: CancellationSignal? = null
    private val host = "passshare7-art.github.io"
    private fun trusted(): Boolean {
        val url = Uri.parse(web.url ?: "")
        return url.scheme == "https" && url.host == host &&
            (url.port == -1 || url.port == 443) &&
            (url.path == "/Cinema/" || url.path == "/Cinema/index.html")
    }
    private fun available(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        return activity.getSystemService(BiometricManager::class.java)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
    private fun slot(owner: String, salt: String): String {
        require(UUID.fromString(owner).toString() == owner.lowercase())
        require(salt.length <= 32 && decode(salt).size == 16)
        return MessageDigest.getInstance("SHA-256").digest(("dct-vault-v1:"+owner+":"+salt).toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private fun file(slot: String) = AtomicFile(File(activity.noBackupFilesDir, "dct_vault_"+slot+".json"))
    private fun read(slot: String): JSONObject? = try {
        JSONObject(String(file(slot).readFully(), Charsets.UTF_8))
    } catch (_: Exception) { null }
    private fun aliasValid(alias: String, slot: String) = alias.startsWith("dct_vault_"+slot+"_") && alias.length < 150
    private fun deleteKey(alias: String?, slot: String) {
        if (alias != null && aliasValid(alias, slot)) try { store().deleteEntry(alias) } catch (_: Exception) {}
    }
    fun cancel() { pending?.cancel(); pending = null }
    fun install() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(web, "DctVaultNative", setOf("https://"+host),
            WebViewCompat.WebMessageListener { _, msg, origin, mainFrame, reply ->
                if (!mainFrame || origin.scheme != "https" || origin.host != host || !trusted()) return@WebMessageListener
                val raw = msg.data ?: return@WebMessageListener
                if (raw.length > 2048) return@WebMessageListener
                val body = try { JSONObject(raw) } catch (_: Exception) { return@WebMessageListener }
                val id = body.optString("id")
                if (!id.matches(Regex("[a-fA-F0-9-]{36}"))) return@WebMessageListener
                fun respond(status: String, key: String? = null) {
                    if (!trusted() || activity.isFinishing || activity.isDestroyed) return
                    try { reply.postMessage(JSONObject().put("id",id).put("status",status).apply {
                        if (key != null) put("key",key)
                    }.toString()) } catch (_: Exception) {}
                }
                try {
                    val slot = slot(body.getString("owner"),body.getString("salt"))
                    val op = body.getString("op")
                    if (op == "status") {
                        val saved = read(slot)
                        respond(if (!available()) "unavailable" else if (saved != null) "enabled" else "available")
                        return@WebMessageListener
                    }
                    if (op == "cancel") { cancel(); respond("cancelled"); return@WebMessageListener }
                    if (op == "remove") {
                        if (pending != null) { respond("busy"); return@WebMessageListener }
                        deleteKey(read(slot)?.optString("alias"),slot); file(slot).delete(); respond("removed"); return@WebMessageListener
                    }
                    if (!available()) { respond("unavailable"); return@WebMessageListener }
                    if (pending != null) { respond("busy"); return@WebMessageListener }
                    if (op != "enroll" && op != "unlock") { respond("error"); return@WebMessageListener }
                    val saved = read(slot)
                    val enrolling = op == "enroll"
                    val alias = if (enrolling) "dct_vault_"+slot+"_"+UUID.randomUUID() else saved?.getString("alias") ?: throw IllegalStateException()
                    require(aliasValid(alias,slot))
                    val rawKey = if (enrolling) decode(body.getString("key")) else null
                    require(rawKey == null || rawKey.size == 32)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    try {
                        if (enrolling) {
                            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
                            gen.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .setKeySize(256).setUserAuthenticationRequired(true)
                                .setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)
                                .setInvalidatedByBiometricEnrollment(true).build())
                            cipher.init(Cipher.ENCRYPT_MODE,gen.generateKey())
                        } else {
                            val key = store().getKey(alias,null) as SecretKey
                            cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,decode(saved!!.getString("iv"))))
                        }
                    } catch (_: Exception) {
                        rawKey?.fill(0); if (enrolling) deleteKey(alias,slot)
                        respond("password_required"); return@WebMessageListener
                    }
                    val signal = CancellationSignal()
                    pending = signal
                    fun failed() {
                        if (pending === signal) pending = null
                        rawKey?.fill(0)
                        if (enrolling) deleteKey(alias,slot)
                    }
                    val callback = object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationError(code: Int, message: CharSequence) {
                            failed(); respond("cancelled")
                        }
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (pending !== signal || !trusted() || activity.isFinishing || activity.isDestroyed) { failed(); return }
                            pending = null
                            try {
                                val authenticated = result.cryptoObject?.cipher ?: throw IllegalStateException()
                                authenticated.updateAAD(slot.toByteArray())
                                if (enrolling) {
                                    val ct = authenticated.doFinal(rawKey!!)
                                    val payload = JSONObject().put("alias",alias).put("iv",encode(authenticated.iv)).put("ct",encode(ct))
                                    val target = file(slot)
                                    val stream = target.startWrite()
                                    try { stream.write(payload.toString().toByteArray()); target.finishWrite(stream) }
                                    catch (e: Exception) { target.failWrite(stream); throw e }
                                    deleteKey(saved?.optString("alias"),slot)
                                    respond("enabled")
                                } else {
                                    val key = authenticated.doFinal(decode(saved!!.getString("ct")))
                                    try { require(key.size == 32); respond("unlocked",encode(key)) } finally { key.fill(0) }
                                }
                            } catch (_: Exception) { if (enrolling) deleteKey(alias,slot); respond("password_required") }
                            finally { rawKey?.fill(0) }
                        }
                    }
                    try {
                        BiometricPrompt.Builder(activity)
                            .setTitle(if (enrolling) "Enable biometric vault unlock" else "Unlock gift card vault")
                            .setSubtitle("DCT Cinema")
                            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                            .setNegativeButton("Use vault password", activity.mainExecutor) { _, _ -> signal.cancel() }
                            .build().authenticate(BiometricPrompt.CryptoObject(cipher),signal,activity.mainExecutor,callback)
                    } catch (_: Exception) { failed(); respond("password_required") }
                } catch (_: Exception) { respond("password_required") }
            })
    }
}
