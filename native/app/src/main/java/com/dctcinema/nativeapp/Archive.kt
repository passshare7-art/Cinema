package com.dctcinema.nativeapp

import org.json.JSONArray
import org.json.JSONObject

/** Portable local diary archive. Vault data, authentication and API keys are always excluded. */
object Archive {
    private const val name = "dct-native-encrypted-v1"
    private fun aad(owner: String) = "$name:$owner"

    fun pack(journal: Journal, media: Media, secret: String): String {
        require(secret.length >= 12)
        require(journal.visits.none { it.state == CONFLICT || it.state == DELETING })
        val owner = journal.owner
        val prefix = "mt_movies_v3_$owner"
        val movies = JSONArray()
        val hidden = JSONObject()
        val memories = JSONArray()
        val keys = JSONObject()
        journal.visits.forEach {
            require(it.owner == owner)
            if (it.visible) movies.put(it.json) else hidden.put(it.id.toString(),1)
        }
        keys.put(prefix,movies).put("${prefix}_seed_deleted",hidden)
        journal.memories.forEach {
            require(it.owner == owner)
            val record = JSONObject(it.payload)
            record.optJSONArray("photos")?.objects()?.forEach { photo ->
                photo.put("data",media.export(photo.getString("file")))
                photo.remove("file")
            }
            memories.put(record)
        }
        keys.put("dct_memories_scrapbook_v2_$owner",memories)
        journal.settings.forEach {
            require(it.owner == owner)
            when (it.kind) {
                "avatar" -> if (JSONObject(it.value).has("src")) keys.put("dct_profile_avatar_v1_$owner",it.value)
                "theme" -> keys.put("dct_appearance_v1",it.value)
                "limit" -> keys.put("dct_spending_goal_v2_${owner}_${it.key}",it.value)
                "alerts" -> keys.put(it.key,it.value)
                else -> error("Resolve any legacy conflicts before export")
            }
        }
        val inner = JSONObject().put("app","dct-native-v1").put("owner",owner).put("keys",keys)
        val bytes = inner.toString().toByteArray()
        require(bytes.size <= MAX_TRANSFER)
        val salt = Envelope.bytes(16)
        val key = Envelope.derive(secret,salt)
        try {
            val body = Envelope.seal(key,aad(owner),bytes)
            check(Envelope.open(key,aad(owner),body).contentEquals(bytes))
            val output = JSONObject().put("app",name).put("salt",salt.base64()).put("payload",body).toString()
            require(output.toByteArray().size <= MAX_TRANSFER)
            return output
        } finally { key.fill(0); bytes.fill(0) }
    }

    fun unpack(raw: String, owner: String, media: Media, secret: String): Transfer {
        require(raw.toByteArray().size <= MAX_TRANSFER)
        val doc = JSONObject(raw)
        if (doc.getString("app") != name) return Migration.read(raw,owner,media)
        val key = Envelope.derive(secret,doc.getString("salt").bytes64())
        try {
            val bytes = Envelope.open(key,aad(owner),doc.getJSONObject("payload"))
            return try { Migration.read(String(bytes,Charsets.UTF_8),owner,media) } finally {bytes.fill(0)}
        } finally { key.fill(0) }
    }
}
