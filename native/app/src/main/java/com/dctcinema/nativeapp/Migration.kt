package com.dctcinema.nativeapp

import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val MAX_TRANSFER = 16 * 1024 * 1024
private const val ORIGINAL = "7b8487570f578246d41b4fcf4807a40ecbb51350b3dbf0d3e06d0f8c174d2041"

class Media(private val directory: File) {
    fun put(uri: String): String {
        require(uri.startsWith("data:image/jpeg;base64,"))
        val bytes = uri.substringAfter(',').bytes64()
        require(bytes.size in 3..MAX_TRANSFER && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte())
        val name = digest(bytes)
        directory.mkdirs()
        val target = File(directory,name)
        if (!target.exists()) {
            val temp = File.createTempFile("dct", ".part",directory)
            try {
                temp.writeBytes(bytes)
                check(digest(temp.readBytes()) == name)
                check(temp.renameTo(target) || target.exists())
            } finally { temp.delete() }
        }
        check(digest(target.readBytes()) == name)
        return name
    }
    fun file(key: String): File {
        require(key.matches(Regex("[0-9a-f]{64}")))
        return File(directory,key)
    }
    fun export(key: String): String {
        val bytes = file(key).readBytes()
        require(digest(bytes) == key)
        return "data:image/jpeg;base64," + bytes.base64()
    }
    fun storePhotos(memory: JSONObject) {
        val photos = memory.optJSONArray("photos") ?: return
        for (photo in photos.objects()) {
            val id = put(photo.getString("data"))
            photo.remove("data")
            photo.put("file",id)
        }
        if (photos.length() > 0) require(memory.optInt("coverIndex",0) in 0 until photos.length())
    }
}

data class Transfer(
    val owner: String, val visits: List<Visit>, val memories: List<Memory>,
    val settings: List<Preference>, val hidden: Set<Long>, val digest: String
) {
    fun summary() = "${visits.size} screenings · ${memories.size} memories · ${settings.size} settings · ${hidden.size} hidden IDs"
}

object Migration {
    // Read only a strict allowlist. Never assign legacy single-owner keys to a new account.
    fun read(raw: String, owner: String, media: Media): Transfer {
        require(raw.toByteArray().size <= MAX_TRANSFER)
        val doc = JSONObject(raw)
        val key = "mt_movies_v3_$owner"
        val keys = when (doc.getString("app")) {
            "dct-cinema" -> {
                require(owner == GUEST) { "Unscoped diary files can only be previewed as guest" }
                JSONObject().put(key,doc.getJSONArray("visits"))
            }
            "dct-cinema-local-recovery" -> doc.getJSONObject("keys")
            "dct-native-v1" -> {
                require(doc.getString("owner") == owner)
                doc.getJSONObject("keys")
            }
            else -> error("Unsupported DCT file")
        }
        val original = digest(owner.toByteArray()) == ORIGINAL
        val needsLegacy = original && !keys.has("${key}_legacy_migrated")
        val movies = linkedMapOf<Long,Visit>()
        val memories = linkedMapOf<String,Memory>()
        val settings = mutableListOf<Preference>()
        val hidden = mutableSetOf<Long>()
        val suffix = if (owner == GUEST) "local" else owner
        val prefix = "dct_spending_goal_v2_${owner}_"
        val selected = JSONObject()
        for (name in keys.keys().asSequence().sorted()) {
            val value = keys.get(name).toString()
            when {
                name == key || (needsLegacy && name == "mt_movies_v2") -> {
                    for (row in JSONArray(value).objects()) {
                        validateMovie(row)
                        val id = row.getLong("id")
                        require(!row.has("user_id") || row.getString("user_id") == owner)
                        val item = Visit(owner,id,row.toString())
                        val old = movies[id]
                        if (old != null && canonical(old.json) != canonical(row)) {
                            // Keep the account-specific record and retain the legacy version privately.
                            require(original && name == key && !settings.any { it.kind == "legacy" && it.key == id.toString() })
                            settings += Preference(owner,"legacy",id.toString(),old.payload)
                        }
                        movies[id] = item
                    }
                }
                name == "dct_memories_scrapbook_v2_$owner" || (needsLegacy && name == "dct_memories_scrapbook_v2" && !keys.has("dct_memories_scrapbook_v2_$owner")) -> {
                    for (row in JSONArray(value).objects()) {
                        val id = row.getString("id")
                        require(id.isNotBlank())
                        media.storePhotos(row)
                        require(row.toString().toByteArray().size < 700000)
                        val entry = Memory(owner,id,row.toString())
                        require(memories[id] == null || memories[id] == entry) { "Duplicate memory IDs differ" }
                        memories[id] = entry
                    }
                }
                name == "${key}_seed_deleted" || name == "${key}_cloud_deleted_$owner" ||
                    (owner == GUEST && name == "${key}_cloud_deleted_null") ||
                    (original && name in listOf("mt_movies_v2_seed_deleted","mt_movies_v2_cloud_deleted_$owner")) -> {
                    val markers = JSONObject(value)
                    markers.keys().forEach { if (markers.optInt(it) != 0 || markers.optBoolean(it)) hidden.add(it.toLong()) }
                }
                name.startsWith(prefix) || (needsLegacy && name.startsWith("dct_spending_goal_v1_")) -> {
                    val period = valueOfGoal(name, prefix)
                    if (name != prefix+period && keys.has(prefix+period)) continue
                    require(value.toPaise() >= 0)
                    settings += Preference(owner, "limit",period,value)
                }
                name == "dct_profile_avatar_v1_$owner" -> {
                    val src = JSONObject(value).getString("src")
                    require(src.matches(Regex("https://image\\.tmdb\\.org/t/p/(w\\d+|original)/[a-zA-Z0-9_.-]+")) ||
                        (src.startsWith("data:image/jpeg;base64,") && src.length < 350000 && media.put(src).isNotEmpty()))
                    settings += Preference(owner,"avatar","profile",value)
                }
                name == "dct_appearance_v1" -> {
                    require(value in listOf("amoled","glass"))
                    settings += Preference(owner,"theme","appearance",value)
                }
                name == "dct_movie_release_alerts_v1_$suffix" || name == "dct_movie_release_alert_settings_v1_$suffix" ->
                    settings.add(Preference(owner,"alerts",name,JSONObject(value).toString()))
                else -> continue
            }
            selected.put(name,value)
        }
        require(selected.length() > 0)
        // Older diaries stored short memories within each screening. An explicit
        // scrapbook, even an empty one, is authoritative and can reflect deletions.
        if (doc.getString("app") == "dct-cinema-local-recovery" &&
            !keys.has("dct_memories_scrapbook_v2_$owner") &&
            !(needsLegacy && keys.has("dct_memories_scrapbook_v2"))) {
            for (film in movies.values) {
                if (film.id in hidden || film.legacy) continue
                for (record in film.json.optJSONArray("memories")?.objects().orEmpty()) {
                    val id = record.stringOrEmpty("id")
                    if (id.isBlank()) continue
                    val copy = JSONObject(record.toString()).put("id",id).put("movieId",film.id)
                        .put("date",film.date).put("location",film.cinema)
                        .put("title",record.stringOrEmpty("title").ifBlank { film.title })
                        .put("story",record.stringOrEmpty("story").ifBlank { record.stringOrEmpty("highlight") })
                    if (!copy.has("moods")) {
                        val mood = copy.stringOrEmpty("mood")
                        copy.put("moods",if (mood.isBlank()) JSONArray() else JSONArray().put(mood))
                    }
                    media.storePhotos(copy)
                    val entry = Memory(owner,id,copy.toString())
                    require(memories[id] == null || memories[id] == entry) { "Review relinked memory" }
                    memories[id] = entry
                }
            }
        }
        return Transfer(owner,movies.values.toList(),memories.values.toList(),settings,hidden,
            digest(canonical(selected).toByteArray()))
    }

    private fun valueOfGoal(name: String, prefix: String): String {
        val key = name.removePrefix(prefix).removePrefix("dct_spending_goal_v1_")
        require(key.matches(Regex("m_\\d{4}-(0[1-9]|1[0-2])|y_\\d{4}")))
        return key
    }

    // Old device-only deletion lists hide records locally. They never authorize
    // deleting server data. Server tombstones are retrieved separately by sync.
    suspend fun apply(db: JournalDb, plan: Transfer): Int = db.withTransaction {
        val dao = db.diary()
        val owner = plan.owner
        if (dao.imported(owner,plan.digest)) return@withTransaction 0
        var added = 0
        for (id in plan.hidden) {
            val before = dao.get(owner,id)
            require(before == null || !before.visible) { "Hidden movie conflicts with an existing visit" }
            if (before == null) dao.insert(Visit(owner,id,"{}",DELETED))
        }
        for (visit in plan.visits) {
            require(visit.owner == owner && visit.id == visit.json.getLong("id"))
            val before = dao.get(owner,visit.id)
            when {
                before == null -> {
                    dao.insert(visit)
                    check(dao.get(owner,visit.id) == visit)
                    added++
                }
                !before.visible -> Unit
                canonical(visit.json) != canonical(before.json) -> error("A screening differs. No changes saved.")
            }
        }
        for (memory in plan.memories) {
            require(memory.owner == owner)
            val old = dao.memory(owner,memory.id)
            require(old == null || old == memory) { "Memory conflict" }
            if (old == null) { dao.save(memory); added++ }
            check(dao.memory(owner,memory.id) == memory)
        }
        for (setting in plan.settings) {
            require(setting.owner == owner)
            val old = dao.preference(owner,setting.kind,setting.key)
            require(old == null || old == setting) { "Setting conflict" }
            if (old == null) { dao.save(setting); added++ }
            check(dao.preference(owner,setting.kind,setting.key) == setting)
        }
        dao.receipt(ImportReceipt(owner,plan.digest,System.currentTimeMillis()))
        added
    }
}
