package com.dctcinema.nativebeta

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate

internal data class BackupPlan(val eligible:List<Long>,val existing:Int,val deleted:Int)
internal object BackupRules{
    fun plan(ids:Collection<Long>,existing:Set<Long>,deleted:Set<Long>):BackupPlan{
        val unique=ids.distinct()
        return BackupPlan(unique.filter{it !in existing&&it !in deleted},unique.count{it in existing&&it !in deleted},unique.count{it in deleted})
    }
    fun validId(id:Long)=id in 1..9007199254740991L
}
internal data class BackupFile(val records:Map<Long,String>,val duplicates:Int,val invalid:Int)
internal data class BackupPreview(val ownerId: String, val file: BackupFile, val plan: BackupPlan)
internal data class BackupResult(val inserted: Int, val skipped: Int, val unconfirmed: Int = 0) {
    val interrupted: Boolean get() = unconfirmed > 0
}
internal object DiaryBackup{
    suspend fun read(context:Context,uri:Uri):BackupFile=withContext(Dispatchers.IO){
        val raw=context.contentResolver.openInputStream(uri)?.use{input->
            val out=ByteArrayOutputStream();val b=ByteArray(8192);var total=0
            while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=30*1024*1024){"Backup exceeds 30 MB"};out.write(b,0,n)}
            out.toString("UTF-8")
        }?:error("Backup unavailable")
        val root=JSONObject(raw)
        require(root.optString("app")=="dct-cinema")
        val visits=root.getJSONArray("visits")
        require(visits.length()<=1000)
        val entries=linkedMapOf<Long,String>()
        var duplicates=0;var invalid=0
        for(i in 0 until visits.length()){
            val item=visits.optJSONObject(i)
            val id=item?.optString("id")?.toLongOrNull()
            if(item==null||id==null||!BackupRules.validId(id)||item.optString("title").isBlank()||item.optString("title").length>300||runCatching{LocalDate.parse(item.optString("date"))}.isFailure||item.toString().length>900000){invalid++;continue}
            if(id in entries){duplicates++;continue}
            entries[id]=JSONObject(item.toString()).put("id",id).toString()
        }
        BackupFile(entries,duplicates,invalid)
    }
}

internal class BackupImporter(
    private val request: suspend (Session, String, JSONObject?, String?) -> String
) {
    companion object {
        val Default = BackupImporter { session, path, body, prefer ->
            Backend.call(path, session.token, body, prefer = prefer)
        }
    }

    private suspend fun ids(s:Session,table:String,column:String):Set<Long>{
        require((table=="movies"&&column=="id")||(table=="movie_deletions"&&column=="movie_id"))
        val result=mutableSetOf<Long>();var offset=0
        while(true){
            currentCoroutineContext().ensureActive()
            val path = "/rest/v1/$table?select=$column&user_id=eq.${s.id}&order=$column.asc&limit=200&offset=$offset"
            val rows = JSONArray(request(s, path, null, null))
            for(i in 0 until rows.length())result+=rows.getJSONObject(i).getLong(column)
            if(rows.length()<200)break
            offset+=rows.length()
        }
        return result
    }
    suspend fun preview(s:Session,file:BackupFile):BackupPreview{
        val existing=ids(s,"movies","id")
        val deleted=ids(s,"movie_deletions","movie_id")
        return BackupPreview(s.id, file, BackupRules.plan(file.records.keys, existing, deleted))
    }
    suspend fun apply(s:Session,preview:BackupPreview):BackupResult{
        require(preview.ownerId == s.id) { "Backup preview belongs to a different account" }
        // Re-read server state before any insert. Restrictive RLS independently rejects tombstoned IDs.
        // Only consider the exact IDs shown as eligible in the preview; never upsert existing data.
        val allowed=preview(s,preview.file).plan.eligible.toSet()
        var inserted=0;var skipped=0
        for ((index, id) in preview.plan.eligible.withIndex()) {
            currentCoroutineContext().ensureActive()
            if(id !in allowed){skipped++;continue}
            try{
                val deletions = "/rest/v1/movie_deletions?select=movie_id&user_id=eq.${s.id}&movie_id=eq.$id&limit=1"
                val tombstone = JSONArray(request(s, deletions, null, null))
                if(tombstone.length()>0){skipped++;continue}
                val body=JSONObject().put("id",id).put("user_id",s.id).put("data",JSONObject(preview.file.records.getValue(id))).put("updated_at",Instant.now().toString())
                val response = JSONArray(request(s, "/rest/v1/movies?on_conflict=user_id,id", body,
                    "resolution=ignore-duplicates,return=representation"))
                if(response.length()==1)inserted++ else if(response.length()==0)skipped++ else error("Unexpected insert response")
            }catch(e:CancellationException){throw e}catch(e:Exception){
                // Network interruptions may happen after a successful write. Stop rather than retry blindly.
                return BackupResult(inserted, skipped, preview.plan.eligible.size - index)
            }
        }
        return BackupResult(inserted, skipped)
    }
}
