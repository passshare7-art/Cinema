package com.dctcinema.nativeapp

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.crypto.AEADBadTagException

class VaultTest {
    private val x = JSONObject(javaClass.getResource("/vault.json")!!.readText())
    private val owner = x.getString("owner")
    private val id = x.getString("id")
    private val config = x.getJSONObject("config")
    private val data = x.getJSONObject("data")
    private val packet = x.getJSONObject("payload")

    @Test fun passwordAndBothDirections() {
        val key = GiftKey.unlock(owner,config,x.getString("password"))
        key.use {
            assertEquals(canonical(data),canonical(it.decrypt(id,packet)))
            val native = it.encrypt(id,data)
            assertNotEquals(packet.getString("iv"), native.getString("iv"))
            File("build/android-synthetic-envelope.json").writeText(native.toString())
            assertThrows(AEADBadTagException::class.java) { key.decrypt("different-id",packet) }
            val damaged = JSONObject(packet.toString()).put("iv",ByteArray(12).base64())
            assertThrows(AEADBadTagException::class.java) { key.decrypt(id,damaged) }
        }
        assertThrows(IllegalStateException::class.java) { key.decrypt(id,packet) }
    }
    @Test fun recoveryAndOwnerBinding() {
        val code = x.getString("recovery").uppercase().chunked(8).joinToString(" - ")
        GiftKey.unlock(owner,config,code,true).use { assertEquals(canonical(data),canonical(it.decrypt(id,packet))) }
        assertThrows(AEADBadTagException::class.java) { GiftKey.unlock("wrong-owner", config, code, true) }
    }
    @Test fun api23Fallback() {
        val raw = Envelope.deriveLegacy(x.getString("password"),config.getString("salt").bytes64(),600000)
        assertEquals(32,Envelope.open(raw,"dct-wrap-password:$owner",config.getJSONObject("password")).size)
    }
}
