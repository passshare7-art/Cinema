package com.dctcinema.nativeapp

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

const val GUEST = "guest"
const val DIRTY = "changed"
const val CLEAN = "clean"
const val DELETING = "deleting"
const val DELETED = "deleted"
const val CONFLICT = "conflict"

// Keep the wire document intact. In particular, do not drop nested reviews, legacy
// memory fields or future website properties when changing a single diary field.
@Entity(primaryKeys = ["owner", "id"])
data class Visit(
    val owner: String, val id: Long, val payload: String,
    val state: String = DIRTY, val base: String? = null,
    val remote: String? = null, val revision: Long = 1
) {
    @delegate:Ignore val json: JSONObject by lazy { JSONObject(payload) }
    val title get() = json.optString("title")
    val date get() = json.optString("date")
    val cinema get() = json.optString("cin")
    val format get() = json.optString("fmt")
    val genre get() = json.stringOrEmpty("g")
    val poster get() = json.stringOrEmpty("img").ifEmpty { json.stringOrEmpty("poster") }
    val rating get() = json.optDouble("rating", 0.0)
    val pinned get() = json.optBoolean("masterpiece")
    val legacy get() = json.optBoolean("releaseEntry")
    val paid get() = json.money("price")
    val saving get() = json.money("disc")
    val original get() = paid + saving
    val visible get() = state != DELETED && state != DELETING
    fun edited(change: JSONObject.() -> Unit): Visit {
        require(visible && state != CONFLICT) { "Resolve this conflict before editing" }
        val next = JSONObject(payload).apply(change).put("id", id)
        validateMovie(next)
        return copy(payload = next.toString(), state = DIRTY, revision = revision + 1)
    }
}

fun JSONObject.stringOrEmpty(field: String) = if (isNull(field)) "" else optString(field)
fun JSONObject.money(field: String): Long = (stringOrEmpty(field).ifBlank { "0" }).toPaise()
fun String.toPaise() = BigDecimal(trim()).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
fun Long.decimal() = BigDecimal.valueOf(this, 2).stripTrailingZeros().toPlainString()
fun rupees(value: Long) = "₹" + java.text.NumberFormat.getNumberInstance(Locale("en","IN"))
    .apply { maximumFractionDigits = 2 }.format(BigDecimal.valueOf(value, 2))

fun validateMovie(row: JSONObject) {
    require(row.getString("title").isNotBlank())
    LocalDate.parse(row.getString("date"))
    require(row.money("price") >= 0 && Math.addExact(row.money("price"), row.money("disc")) >= 0)
    require(row.get("id").toString().toLong() > 0)
}

@Entity(primaryKeys = ["owner", "kind", "key"])
data class Preference(val owner: String, val kind: String, val key: String, val value: String)

@Entity(primaryKeys = ["owner","id"])
data class Memory(val owner: String, val id: String, val payload: String)

// Keep large photographs out of SQLite cursor rows. Order, cover and captions
// live in Memory, where each image references a content-addressed private file.
@Entity(primaryKeys = ["owner","digest"])
data class ImportReceipt(val owner: String, val digest: String, val timestamp: Long)

@Dao
interface Diary {
    @Query("SELECT * FROM Visit WHERE owner=:owner")
    fun watch(owner: String): Flow<List<Visit>>
    @Query("SELECT * FROM Visit WHERE owner=:owner")
    suspend fun list(owner: String): List<Visit>
    @Query("SELECT * FROM Visit WHERE owner=:owner AND id=:id")
    suspend fun get(owner: String, id: Long): Visit?
    @Insert suspend fun insert(item: Visit)
    @Update suspend fun update(item: Visit)
    @Transaction
    suspend fun commit(before: Visit?, after: Visit) {
        check(get(after.owner, after.id) == before) { "Screening changed. Reopen it to review both versions." }
        if (before == null) insert(after) else update(after)
    }
    @Query("SELECT * FROM Preference WHERE owner=:owner")
    fun settings(owner: String): Flow<List<Preference>>
    @Query("SELECT * FROM Preference WHERE owner=:owner AND kind=:kind AND `key`=:key")
    suspend fun preference(owner: String, kind: String, key: String): Preference?
    @Upsert suspend fun save(value: Preference)
    @Query("SELECT * FROM Memory WHERE owner=:owner")
    fun memories(owner: String): Flow<List<Memory>>
    @Query("SELECT * FROM Memory WHERE owner=:owner AND id=:id")
    suspend fun memory(owner: String, id: String): Memory?
    @Upsert suspend fun save(value: Memory)
    @Delete suspend fun remove(value: Memory)
    @Query("SELECT EXISTS(SELECT 1 FROM ImportReceipt WHERE owner=:owner AND digest=:digest)")
    suspend fun imported(owner: String, digest: String): Boolean
    @Insert suspend fun receipt(value: ImportReceipt)
}

@Database(entities = [Visit::class, Preference::class, Memory::class, ImportReceipt::class], version = 1)
abstract class JournalDb : RoomDatabase() {
    abstract fun diary(): Diary
}
