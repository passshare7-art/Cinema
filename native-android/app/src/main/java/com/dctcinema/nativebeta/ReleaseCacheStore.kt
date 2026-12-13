package com.dctcinema.nativebeta

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

internal data class ReleaseCache(val releases:List<Release>,val next:Int?,val savedAt:Long)
internal object ReleaseCacheStore{
    private const val DAY=86400000L
    fun age(now:Long,saved:Long):Long?=(now-saved).takeIf{saved>0&&it in 0..7*DAY}
    fun fresh(now:Long,saved:Long)=age(now,saved)?.let{it<DAY}==true
    private fun prefs(context:Context)=context.getSharedPreferences("dct_release_cache_v1",Context.MODE_PRIVATE)
    private fun month()=LocalDate.now(ZoneId.of("Asia/Kolkata")).withDayOfMonth(1).toString()
    fun read(context:Context,owner:String):ReleaseCache?=runCatching{
        val j=JSONObject(prefs(context).getString(owner,null)?:return null)
        val saved=j.getLong("savedAt")
        if(j.getString("month")!=month()||age(System.currentTimeMillis(),saved)==null)return null
        val rows=j.getJSONArray("releases")
        require(rows.length()<=1500)
        val records=(0 until rows.length()).map{i->val r=rows.getJSONObject(i);Release(r.getString("id"),r.getString("title"),r.getString("date"),r.getString("language"),r.getString("poster"),r.getString("overview"))}
        ReleaseCache(records,j.optInt("next",0).takeIf{it>0},saved)
    }.getOrNull()
    fun write(context:Context,owner:String,cache:ReleaseCache){
        if(cache.releases.size>1500)return
        val rows=JSONArray()
        cache.releases.forEach{r->rows.put(JSONObject().put("id",r.id).put("title",r.title).put("date",r.date).put("language",r.language).put("poster",r.poster).put("overview",r.overview))}
        val json=JSONObject().put("month",month()).put("savedAt",cache.savedAt).put("next",cache.next?:0).put("releases",rows).toString()
        if(json.length<=4_000_000)prefs(context).edit().putString(owner,json).apply()
    }
}
internal data class ReminderDestination(val owner:String,val id:String,val date:String,val title:String){
    companion object{
        fun parse(intent:android.content.Intent?):ReminderDestination?{
            val o=intent?.getStringExtra("dct_native_alert_owner")?:return null
            val id=intent.getStringExtra("dct_native_alert_id")?:return null
            val date=intent.getStringExtra("dct_native_alert_date")?:return null
            val title=intent.getStringExtra("dct_native_alert_title")?:return null
            if(!o.matches(Regex("[a-fA-F0-9-]{36}"))||!id.matches(Regex("[0-9]{1,20}"))||title.isBlank()||title.length>160||runCatching{LocalDate.parse(date)}.isFailure)return null
            return ReminderDestination(o,id,date,title)
        }
    }
}
