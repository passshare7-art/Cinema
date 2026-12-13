package com.dctcinema.nativebeta

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import org.json.JSONObject
import java.time.*
import java.util.concurrent.TimeUnit

internal object CalendarAlerts{
    private val zone=ZoneId.of("Asia/Kolkata")
    private fun prefs(c:Context,owner:String)=c.getSharedPreferences("dct_alerts_"+owner,Context.MODE_PRIVATE)
    private fun name(owner:String,id:String)="dct-release:"+owner+":"+id
    fun hour(c:Context,o:String)=prefs(c,o).getInt("hour",9)
    fun minute(c:Context,o:String)=prefs(c,o).getInt("minute",0)
    fun list(c:Context,o:String):List<Release> = prefs(c,o).all.filterKeys{it.startsWith("movie:")}.values.mapNotNull{v->runCatching{val j=JSONObject(v as String);Release(j.getString("id"),j.getString("title"),j.getString("date"),"","","")}.getOrNull()}.sortedBy{it.date}
    fun schedule(c:Context,o:String,r:Release):String{
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return "Enable notification permission first."
        val manager=c.getSystemService(NotificationManager::class.java)
        if(!manager.areNotificationsEnabled())return "Notifications are disabled in Android settings."
        val date=runCatching{LocalDate.parse(r.date)}.getOrNull()?:return "Invalid release date."
        val fire=date.minusDays(1).atTime(hour(c,o),minute(c,o)).atZone(zone).toInstant()
        val delay=Duration.between(Instant.now(),fire).toMillis()
        if(delay<=0){remove(c,o,r.id);return "The reminder time has already passed."}
        val data=workDataOf("owner" to o,"id" to r.id,"title" to r.title.take(160),"date" to r.date,"fire" to fire.toEpochMilli())
        val request=OneTimeWorkRequestBuilder<ReleaseReminderWorker>().setInitialDelay(delay,TimeUnit.MILLISECONDS).setInputData(data).addTag("dct-release:"+o).build()
        prefs(c,o).edit().putString("movie:"+r.id,JSONObject().put("id",r.id).put("title",r.title).put("date",r.date).put("fire",fire.toEpochMilli()).toString()).apply()
        WorkManager.getInstance(c).enqueueUniqueWork(name(o,r.id),ExistingWorkPolicy.REPLACE,request)
        return "Reminder requested for one day before release. Delivery may be delayed by Android."
    }
    fun remove(c:Context,o:String,id:String){prefs(c,o).edit().remove("movie:"+id).apply();WorkManager.getInstance(c).cancelUniqueWork(name(o,id));c.getSystemService(NotificationManager::class.java).cancel(name(o,id),1)}
    fun cancelAccount(c:Context,o:String){list(c,o).forEach{remove(c,o,it.id)};WorkManager.getInstance(c).cancelAllWorkByTag("dct-release:"+o)}
    fun setTime(c:Context,o:String,h:Int,m:Int){prefs(c,o).edit().putInt("hour",h).putInt("minute",m).apply();list(c,o).forEach{schedule(c,o,it)}}
    fun reconcile(c:Context,o:String,releases:List<Release>){
        val map=releases.associateBy{it.id}
        list(c,o).forEach{r->val current=map[r.id];if(r.date<LocalDate.now(zone).toString())remove(c,o,r.id)else if(current!=null&&(current.date!=r.date||current.title!=r.title))schedule(c,o,current)}
    }
    fun valid(c:Context,o:String,id:String,fire:Long):Boolean=runCatching{JSONObject(prefs(c,o).getString("movie:"+id,null)?:return false).getLong("fire")==fire}.getOrDefault(false)
    fun delivered(c:Context,o:String,id:String,fire:Long){if(valid(c,o,id,fire))prefs(c,o).edit().remove("movie:"+id).apply()}
}
class ReleaseReminderWorker(context:Context,params:WorkerParameters):Worker(context,params){
    override fun doWork():Result{
        val o=inputData.getString("owner")?:return Result.failure()
        val id=inputData.getString("id")?:return Result.failure()
        val title=inputData.getString("title")?:return Result.failure()
        val date=inputData.getString("date")?:return Result.failure()
        val fire=inputData.getLong("fire",-1)
        val c=applicationContext
        if(!CalendarAlerts.valid(c,o,id,fire))return Result.success()
        if(LocalDate.now(ZoneId.of("Asia/Kolkata"))>=LocalDate.parse(date)){CalendarAlerts.delivered(c,o,id,fire);return Result.success()}
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){CalendarAlerts.delivered(c,o,id,fire);return Result.success()}
        val manager=c.getSystemService(NotificationManager::class.java)
        if(!manager.areNotificationsEnabled()){CalendarAlerts.delivered(c,o,id,fire);return Result.success()}
        manager.createNotificationChannel(NotificationChannel("dct_releases","Cinema release reminders",NotificationManager.IMPORTANCE_DEFAULT))
        val destination=Intent(c,MainActivity::class.java).apply{
            flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data=android.net.Uri.Builder().scheme("dctcinema").authority("release-reminder").appendPath(o).appendPath(id).build()
            putExtra("dct_native_alert_owner",o);putExtra("dct_native_alert_id",id);putExtra("dct_native_alert_date",date);putExtra("dct_native_alert_title",title)
        }
        val intent=PendingIntent.getActivity(c,0,destination,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=NotificationCompat.Builder(c,"dct_releases").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title+" releases tomorrow").setContentText("India theatrical release · "+date).setContentIntent(intent).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        if(CalendarAlerts.valid(c,o,id,fire))manager.notify("dct-release:"+o+":"+id,1,notification)
        CalendarAlerts.delivered(c,o,id,fire)
        return Result.success()
    }
}
