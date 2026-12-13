package com.dctcinema.nativeapp

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Room
import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class CinemaApplication : Application() {
    val db by lazy { Room.databaseBuilder(this, JournalDb::class.java, "dct-dev.db").build() }
    val accounts by lazy { Accounts(this) }
    override fun onCreate() {
        super.onCreate()
        SyncWorker.enqueue(this, accounts.owner.value)
    }
}

class ApiError(val status: Int) : IOException(when (status) {
    401, 403 -> "Please sign in again"
    429 -> "Request limit reached. Try later."
    else -> "Service request failed ($status)"
})

class Rest(private val root: String, private val key: String, private val token: () -> String? = { null }) {
    companion object {
        private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    }
    fun call(path: String, method: String = "GET", body: JSONObject? = null,
             query: Map<String,String> = emptyMap(), returning: Boolean = false): String {
        val url = "$root/$path".toHttpUrl().newBuilder()
        query.forEach { (k,v) -> url.addQueryParameter(k, v) }
        val request = Request.Builder().url(url.build()).header("apikey", key)
        token()?.let { request.header("Authorization","Bearer $it") }
        if (returning) request.header("Prefer", "return=representation")
        val data = body?.toString()?.toRequestBody("application/json".toMediaType())
        http.newCall(request.method(method, data).build()).execute().use { response ->
            if (!response.isSuccessful) throw ApiError(response.code)
            return response.body?.string().orEmpty()
        }
    }
}

// Only refresh tokens are persisted. The wrapping key never leaves Android Keystore.
private class DeviceSession(context: Context) {
    private val prefs = context.getSharedPreferences("test_session", Context.MODE_PRIVATE)
    private val alias = "dct_native_test_session"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun owner() = prefs.getString("owner", null)
    fun save(owner: String, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(owner.toByteArray())
        val sealed = cipher.iv + cipher.doFinal(token.toByteArray())
        check(prefs.edit().putString("owner",owner).putString("refresh",Base64.encodeToString(sealed,Base64.NO_WRAP)).commit())
    }
    fun read(owner: String): String {
        require(owner == owner())
        val sealed = Base64.decode(requireNotNull(prefs.getString("refresh",null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,sealed,0,12))
        cipher.updateAAD(owner.toByteArray())
        return String(cipher.doFinal(sealed,12,sealed.size - 12), Charsets.UTF_8)
    }
    fun clear() { check(prefs.edit().clear().commit()) }
}

internal class TestProjectAuth(private val client: Rest) {
    fun password(email: String, password: String): JSONObject {
        val body = JSONObject().put("email",email.trim()).put("password",password)
        return JSONObject(client.call("auth/v1/token","POST",body,mapOf("grant_type" to "password")))
    }
    fun signup(name: String, email: String, password: String): JSONObject {
        val body = JSONObject().put("email",email.trim()).put("password",password)
            .put("data",JSONObject().put("display_name",name))
        return JSONObject(client.call("auth/v1/signup","POST",body))
    }
    fun email(email: String, resend: Boolean) {
        val body = JSONObject().put("email",email.trim())
        if (resend) body.put("type","signup")
        client.call(if (resend) "auth/v1/resend" else "auth/v1/recover","POST",body)
    }
    fun refresh(token: String): JSONObject {
        val body = JSONObject().put("refresh_token",token)
        return JSONObject(client.call("auth/v1/token","POST",body,mapOf("grant_type" to "refresh_token")))
    }
}

class Accounts(private val context: Context) {
    val configured = BuildConfig.TEST_PROJECT.isNotBlank() && BuildConfig.TEST_KEY.isNotBlank()
    private val root = "https://${BuildConfig.TEST_PROJECT}.supabase.co"
    private val local = DeviceSession(context)
    private val current = MutableStateFlow(if (configured) local.owner() ?: GUEST else GUEST)
    val owner = current.asStateFlow()
    private var access: String? = null
    private var expiry = 0L
    private fun publicApi(): TestProjectAuth {
        check(configured) { "This build uses local test data" }
        return TestProjectAuth(Rest(root, BuildConfig.TEST_KEY))
    }
    private fun accept(result: JSONObject, expected: String? = null) {
        val account = UUID.fromString(result.getJSONObject("user").getString("id")).toString()
        check(expected == null || account == expected)
        local.save(account, result.getString("refresh_token"))
        access = result.getString("access_token")
        expiry = System.currentTimeMillis() + (result.getLong("expires_in") - 60) * 1000
        current.value = account
    }
    @Synchronized fun signIn(email: String, password: String) {
        accept(publicApi().password(email,password))
        SyncWorker.enqueue(context,current.value)
    }
    @Synchronized fun register(name: String, email: String, password: String) {
        val result = publicApi().signup(name,email,password)
        if (result.has("access_token")) {
            accept(result)
            SyncWorker.enqueue(context,current.value)
        }
    }
    fun email(email: String, resend: Boolean) {
        publicApi().email(email,resend)
    }
    @Synchronized private fun token(expected: String): String {
        check(expected != GUEST && expected == current.value)
        if (access == null || expiry <= System.currentTimeMillis()) {
            accept(publicApi().refresh(local.read(expected)),expected)
        }
        return requireNotNull(access)
    }
    fun api(owner: String): Supabase {
        check(configured && owner != GUEST && current.value == owner)
        return Supabase(owner, Rest(root, BuildConfig.TEST_KEY) { token(owner) })
    }
    @Synchronized fun logout() {
        val account = current.value
        WorkManager.getInstance(context).cancelUniqueWork("diary-$account")
        try {
            val bearer = token(account)
            Rest(root, BuildConfig.TEST_KEY) { bearer }.call("auth/v1/logout","POST",JSONObject(),mapOf("scope" to "local"))
        } finally {
            local.clear()
            access = null
            current.value = GUEST
        }
    }
}

fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

class Supabase(private val owner: String, private val client: Rest) : MovieApi {
    private val scope = mapOf("user_id" to "eq.$owner")
    private fun rows(table: String, select: String, order: String): List<JSONObject> {
        val all = mutableListOf<JSONObject>()
        var after: Long? = null
        while (true) {
            val params = scope + mapOf("select" to select, "order" to "$order.asc","limit" to "250") +
                (after?.let { mapOf(order to "gt.$it") } ?: emptyMap())
            val page = JSONArray(client.call("rest/v1/$table",query=params)).objects()
            if (page.isEmpty()) break
            for (row in page) {
                val id = row.getLong(order)
                check(id > (after ?: Long.MIN_VALUE))
                after = id
                all += row
            }
        }
        return all
    }
    private fun decode(row: JSONObject): CloudMovie {
        val id = row.getLong("id")
        require(row.getString("user_id") == owner)
        val data = row.getJSONObject("data")
        require(!data.has("id") || data.getLong("id") == id)
        require(!data.has("user_id") || data.getString("user_id") == owner)
        data.put("id",id)
        validateMovie(data)
        return CloudMovie(id, data.toString(),row.getString("updated_at"))
    }
    override fun movies() = rows("movies","id,user_id,data,updated_at","id").map(::decode)
    override fun deleted() = rows("movie_deletions","movie_id,user_id","movie_id").map {
        require(it.getString("user_id") == owner)
        it.getLong("movie_id")
    }.toSet()
    override fun change(item: Visit): CloudMovie? {
        require(item.owner == owner && item.state == DIRTY)
        val body = JSONObject().put("data",item.json).put("updated_at", Instant.now().toString())
        val params = if (item.base == null) {
            body.put("user_id",owner).put("id",item.id)
            emptyMap()
        } else scope + mapOf("id" to "eq.${item.id}", "updated_at" to "eq.${item.base}")
        val raw = client.call("rest/v1/movies",if (item.base == null) "POST" else "PATCH",body,params,true)
        return JSONArray(raw).objects().singleOrNull()?.let(::decode)?.also { check(it.id == item.id) }
    }
    override fun delete(id: Long) {
        client.call("rest/v1/rpc/dct_delete_movies","POST",JSONObject().put("p_ids",JSONArray().put(id)))
    }
    private fun function(name: String, body: JSONObject): JSONObject {
        val json = JSONObject(client.call("functions/v1/$name","POST",body))
        if (json.has("error")) throw IOException("Movie service unavailable")
        return json
    }
    fun search(query: String) = function("tmdb-search",JSONObject().put("query",query)).getJSONArray("results").objects()
    fun artwork(id: Long) = function("tmdb-profile-artwork",JSONObject().put("movie_id",id))
    fun releases(from: String, to: String, page: Int) = function("tmdb-calendar", JSONObject()
        .put("from",from).put("to",to).put("pages",5).put("start_page",page))
    fun support(category: String, message: String) {
        client.call("rest/v1/dct_support_requests","POST",JSONObject().put("user_id",owner)
            .put("category",category).put("message",message))
    }
}
