package com.dctcinema.nativeapp

import android.content.Context
import androidx.room.withTransaction
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CloudMovie(val id: Long, val data: String, val stamp: String)
interface MovieApi {
    fun deleted(): Set<Long>
    fun movies(): List<CloudMovie>
    fun change(item: Visit): CloudMovie?
    fun delete(id: Long)
}

fun canonical(value: Any?): String = when (value) {
    is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{","}") {
        JSONObject.quote(it) + ":" + canonical(value.get(it))
    }
    is JSONArray -> (0 until value.length()).joinToString(",", "[","]") { canonical(value.get(it)) }
    is String -> JSONObject.quote(value)
    is Number -> value.toString().toBigDecimal().stripTrailingZeros().toPlainString()
    else -> value.toString()
}

// An absence in a partial result is never evidence of deletion. A tombstone wins
// even if another client uploads an old snapshot while the request is in flight.
fun reconcile(owner: String, local: Visit?, cloud: CloudMovie?, id: Long, removed: Boolean): Visit? {
    require(local == null || (local.owner == owner && local.id == id))
    require(cloud == null || cloud.id == id)
    if (local?.state == DELETED) return local
    if (removed) return (local ?: Visit(owner, id, "{}")).let {
        it.copy(state = DELETED, revision = it.revision + 1)
    }
    if (cloud == null || local?.state == DELETING) return local
    val next = (local?.revision ?: 0L) + 1
    if (local != null && local.state != CLEAN) {
        if (canonical(local.json) == canonical(JSONObject(cloud.data))) {
            return local.copy(state = CLEAN, base = cloud.stamp, remote = null, revision = next)
        }
        if (local.base == cloud.stamp && local.state == DIRTY) return local
        return local.copy(state = CONFLICT, base = cloud.stamp, remote = cloud.data, revision = next)
    }
    if (local != null && local.base == cloud.stamp && local.payload == cloud.data) return local
    return Visit(owner, id, cloud.data, CLEAN, cloud.stamp, revision = next)
}

class Synchronizer(private val db: JournalDb, private val api: MovieApi, private val owner: String) {
    private val dao = db.diary()
    suspend fun run() {
        require(owner != GUEST)
        val removed = api.deleted()
        val rows = api.movies()
        check(rows.distinctBy { it.id }.size == rows.size)
        db.withTransaction {
            for (id in removed) merge(id, null, true)
            for (row in rows) if (row.id !in removed) merge(row.id, row, false)
        }
        for (pending in dao.list(owner)) {
            when (pending.state) {
                DELETING -> {
                    api.delete(pending.id)
                    db.withTransaction { merge(pending.id, null, true) }
                }
                DIRTY -> {
                    // A conditional PATCH or INSERT. Never upsert over a different screening.
                    val saved = api.change(pending) ?: throw StaleCloud()
                    db.withTransaction {
                        val current = dao.get(owner, pending.id) ?: return@withTransaction
                        if (current.state == DIRTY && current.base == pending.base) {
                            // A second edit during upload needs another push based on this acknowledgement.
                            dao.update(current.copy(
                                state = if (current == pending) CLEAN else DIRTY,
                                base = saved.stamp, revision = current.revision + 1
                            ))
                        }
                    }
                }
            }
        }
    }
    private suspend fun merge(id: Long, row: CloudMovie?, deleted: Boolean) {
        val old = dao.get(owner, id)
        val resolved = reconcile(owner, old, row, id, deleted) ?: return
        if (old == null) dao.insert(resolved) else if (old != resolved) dao.update(resolved)
    }
}

class StaleCloud : Exception()

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as CinemaApplication
        val owner = inputData.getString("owner") ?: return@withContext Result.failure()
        if (owner == GUEST || app.accounts.owner.value != owner) return@withContext Result.success()
        try {
            Synchronizer(app.db, app.accounts.api(owner), owner).run()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 6) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun enqueue(context: Context, owner: String) {
            if (owner == GUEST) return
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setInputData(workDataOf("owner" to owner))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "diary-$owner", ExistingWorkPolicy.APPEND_OR_REPLACE, work
            )
        }
    }
}
