package com.dctcinema.nativebeta

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class Release(val id:String,val title:String,val date:String,val language:String,val poster:String,val overview:String)
private data class CalendarPage(val releases:List<Release>,val next:Int?)
internal object ReleaseRules{
    private val franchises=listOf("avengers","spider-man","spiderman","batman","superman","wonder woman","justice league","dune","avatar","star wars","mission impossible","jurassic","fast & furious","fast and furious","john wick","deadpool","fantastic four","supergirl","toy story","frozen","incredibles","moana","shrek","puss in boots","minions","despicable me","jumanji","sonic","godzilla","king kong","planet of the apes","conjuring","insidious","now you see me","knives out","pushpa","bahubali","baahubali","kgf","lokah","lokesh","salaar","kalki","war","pathaan","tiger","dhoom","drishyam","stree","dhurandhar","ramayana","mahabharat")
    fun include(title:String,lang:String,popularity:Double,votes:Int,adult:Boolean):Boolean{
        if(adult)return false
        if(franchises.any{title.contains(it,true)}||lang=="hi")return true
        return when(lang){
            "te","ta","ml","kn"->popularity>=8||votes>=50
            "bn","mr","pa","gu"->popularity>=10||votes>=65
            "en"->popularity>=20||votes>=120
            else->popularity>=14||votes>=80
        }
    }
}
private val indianZone=ZoneId.of("Asia/Kolkata")
private val languageNames=linkedMapOf("all" to "All languages","hi" to "Hindi · Bollywood","te" to "Telugu · Tollywood","ta" to "Tamil","ml" to "Malayalam","kn" to "Kannada","en" to "English","bn" to "Bengali","mr" to "Marathi","pa" to "Punjabi","gu" to "Gujarati")
private val soft=Color(0xFFB0AEC5)
private val gold=Color(0xFFF0D08A)
private fun language(v:String)=languageNames[v]?:v.uppercase(Locale.ROOT)
private suspend fun loadReleases(s:Session,page:Int):CalendarPage{
    val from=LocalDate.now(indianZone).withDayOfMonth(1)
    val body=JSONObject().put("from",from.toString()).put("to",from.plusDays(365).toString()).put("pages",5).put("start_page",page)
    val obj=JSONObject(Backend.call("/functions/v1/tmdb-calendar",s.token,body))
    if(obj.has("error")&&!obj.isNull("error"))error("Release service failed")
    val a=obj.getJSONArray("results")
    val rows=(0 until a.length()).mapNotNull{i->
        val m=a.optJSONObject(i)?:return@mapNotNull null
        val date=m.optString("release_date")
        if(runCatching{LocalDate.parse(date)}.isFailure)return@mapNotNull null
        val title=m.optString("title").ifBlank{m.optString("original_title")}
        val id=m.optString("id");val lang=m.optString("original_language").lowercase(Locale.ROOT)
        if(title.isBlank()||!id.matches(Regex("[0-9]+"))||!ReleaseRules.include(title+" "+m.optString("original_title"),lang,m.optDouble("popularity",0.0),m.optInt("vote_count"),m.optBoolean("adult")))return@mapNotNull null
        val p=m.optString("poster_path")
        Release(id,title,date,lang,if(p.startsWith("/")&&!p.startsWith("//"))"https://image.tmdb.org/t/p/w185"+p else if(p.startsWith("https://image.tmdb.org/"))p else "",m.optString("overview"))
    }
    val next=obj.optInt("next_page",0).takeIf{obj.optBoolean("has_more")&&it>page}
    return CalendarPage(rows,next)
}
@Composable internal fun NativeCalendar(session:Session,films:List<Screening>,destination:ReminderDestination?=null,onDestinationConsumed:()->Unit={}){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val today=LocalDate.now(indianZone)
    var month by remember{mutableStateOf(YearMonth.from(today))}
    var day by remember{mutableStateOf(today)}
    var lang by remember{mutableStateOf("all")}
    var dropdown by remember{mutableStateOf(false)}
    var releases by remember{mutableStateOf<List<Release>>(emptyList())}
    var next by remember{mutableStateOf<Int?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var loaded by remember{mutableStateOf(false)}
    var cacheTime by remember{mutableStateOf<Long?>(null)}
    var cached by remember{mutableStateOf(false)}
    var detail by remember{mutableStateOf<Release?>(null)}
    var alerts by remember{mutableStateOf(CalendarAlerts.list(context,session.id))}
    var manage by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<Release?>(null)}
    var notice by remember{mutableStateOf("")}
    var hour by remember{mutableStateOf(CalendarAlerts.hour(context,session.id).toString().padStart(2,'0'))}
    var minute by remember{mutableStateOf(CalendarAlerts.minute(context,session.id).toString().padStart(2,'0'))}
    fun schedule(r:Release){notice=CalendarAlerts.schedule(context,session.id,r);alerts=CalendarAlerts.list(context,session.id)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        val movie=pending;pending=null
        if(granted&&movie!=null)schedule(movie)else notice="Notifications not enabled."
    }
    fun toggle(r:Release){
        if(alerts.any{it.id==r.id}){CalendarAlerts.remove(context,session.id,r.id);alerts=CalendarAlerts.list(context,session.id);notice="Reminder turned off."}
        else if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){pending=r;permission.launch(Manifest.permission.POST_NOTIFICATIONS)}
        else schedule(r)
    }
    fun fetch(page:Int){
        if(busy)return
        busy=true;error=""
        scope.launch{
            try{val r=loadReleases(session,page);releases=(if(page==1)r.releases else releases+r.releases).associateBy{it.id}.values.sortedWith(compareBy<Release>{it.date}.thenBy{it.title});next=r.next;loaded=true
                val saved=if(page==1)System.currentTimeMillis() else cacheTime?:System.currentTimeMillis()
                cacheTime=saved;cached=false
                withContext(Dispatchers.IO){ReleaseCacheStore.write(context,session.id,ReleaseCache(releases,next,saved))}
                CalendarAlerts.reconcile(context,session.id,releases);alerts=CalendarAlerts.list(context,session.id)
            }catch(e:CancellationException){throw e}catch(e:Exception){error=if(loaded)"Could not refresh. Showing previously loaded releases; dates may have changed." else "Could not load India theatrical releases. Retry.";if(loaded)cached=true}finally{busy=false}
        }
    }
    LaunchedEffect(session.id){
        val stored=withContext(Dispatchers.IO){ReleaseCacheStore.read(context,session.id)}
        if(stored!=null){releases=stored.releases;next=stored.next;cacheTime=stored.savedAt;loaded=true;cached=true}
        if(stored==null||!ReleaseCacheStore.fresh(System.currentTimeMillis(),stored.savedAt))fetch(1)
    }
    LaunchedEffect(destination,loaded,busy){
        val target=destination?:return@LaunchedEffect
        if(target.owner!=session.id){onDestinationConsumed();return@LaunchedEffect}
        if(!loaded&&busy)return@LaunchedEffect
        val movie=releases.firstOrNull{it.id==target.id}
        val date=LocalDate.parse(movie?.date?:target.date)
        month=YearMonth.from(date);day=date;lang="all"
        if(movie!=null)detail=movie
        else notice=target.title+" · "+target.date+" (reminder's saved date; refresh to check current listing)"
        onDestinationConsumed()
    }
    val upcoming=releases.filter{it.date>=today.toString()&&(lang=="all"||it.language==lang)}
    val byDate=upcoming.groupBy{it.date}
    val nearest=upcoming.firstOrNull()?.date
    val watched=films.filter{!it.legacy&&it.date<=today.toString()}.map{it.date}.toSet()
    val selected=byDate[day.toString()].orEmpty()
    if(manage)AlertDialog(onDismissRequest={manage=false},title={Text("My movie alerts")},text={
        Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Reminder one day before release · IST · approximate delivery",color=soft,fontSize=12.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(hour,{hour=it.filter{c->c.isDigit()}.take(2)},label={Text("Hour")},modifier=Modifier.weight(1f));OutlinedTextField(minute,{minute=it.filter{c->c.isDigit()}.take(2)},label={Text("Minute")},modifier=Modifier.weight(1f))}
            if(alerts.isEmpty())Text("No reminders enabled.",color=soft)
            alerts.forEach{r->Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(r.title);Text(r.date,fontSize=11.sp,color=soft)};TextButton(onClick={CalendarAlerts.remove(context,session.id,r.id);alerts=CalendarAlerts.list(context,session.id)}){Text("Turn off")}}}
        }
    },confirmButton={TextButton(onClick={val h=hour.toIntOrNull();val m=minute.toIntOrNull();if(h!=null&&m!=null&&h in 0..23&&m in 0..59){CalendarAlerts.setTime(context,session.id,h,m);alerts=CalendarAlerts.list(context,session.id);manage=false;notice="Reminder time updated."}else notice="Enter a valid time (00–23 and 00–59)."} ){Text("Save time")}},dismissButton={TextButton(onClick={manage=false}){Text("Close")}})
    detail?.let{r->AlertDialog(onDismissRequest={detail=null},title={Text(r.title)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){if(r.poster.isNotBlank())AsyncImage(model=r.poster,contentDescription=null,modifier=Modifier.width(110.dp).height(165.dp).align(Alignment.CenterHorizontally),contentScale=ContentScale.Crop);Text(r.date+" · India theatrical release");Text(language(r.language),color=soft);Text(r.overview.ifBlank{"No synopsis available."});Text("Source: TMDB. Dates may change.",fontSize=10.sp,color=soft)}},confirmButton={TextButton(onClick={detail=null}){Text("Close")}})}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(11.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item{Row(verticalAlignment=Alignment.CenterVertically){Text("Calendar",fontSize=30.sp,fontWeight=FontWeight.ExtraBold);Spacer(Modifier.weight(1f));TextButton(enabled=!busy,onClick={fetch(1)}){Text("↻ Refresh")}}}
        item{Row(verticalAlignment=Alignment.CenterVertically){Box{TextButton(onClick={dropdown=true}){Text(language(lang)+" ▾",fontSize=12.sp)};DropdownMenu(dropdown,{dropdown=false}){languageNames.forEach{(k,v)->DropdownMenuItem(text={Text(v)},onClick={lang=k;dropdown=false})}}};Spacer(Modifier.weight(1f));TextButton(onClick={manage=true}){Text("My alerts · "+alerts.size,fontSize=12.sp)}}}
        item{Surface(shape=RoundedCornerShape(19.dp),color=MaterialTheme.colorScheme.surface){Row(Modifier.fillMaxWidth().padding(15.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("NEXT RELEASE DAY",fontSize=10.sp,color=soft);Text(nearest?.let{LocalDate.parse(it).format(DateTimeFormatter.ofPattern("EEE, d MMM",Locale.ENGLISH))}?:"No releases found",fontWeight=FontWeight.Bold,fontSize=18.sp);if(nearest!=null)Text(byDate[nearest].orEmpty().size.toString()+" films releasing",fontSize=12.sp,color=soft)};if(nearest!=null)Column(horizontalAlignment=Alignment.CenterHorizontally){Text(ChronoUnit.DAYS.between(today,LocalDate.parse(nearest)).toString(),fontSize=30.sp,color=gold,fontWeight=FontWeight.Bold);Text("DAYS LEFT",fontSize=9.sp,color=soft)}}}}
        item{Surface(shape=RoundedCornerShape(19.dp),color=MaterialTheme.colorScheme.surface){Column(Modifier.padding(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={month=month.minusMonths(1);day=month.atDay(1)}){Text("‹")};Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.ENGLISH)),modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=14.sp);TextButton(onClick={month=month.plusMonths(1);day=month.atDay(1)}){Text("›")};TextButton(onClick={month=YearMonth.from(today);day=today}){Text("Today",fontSize=11.sp)}}
            Row{listOf("M","T","W","T","F","S","S").forEach{Text(it,Modifier.weight(1f),fontSize=10.sp,color=soft,textAlign=androidx.compose.ui.text.style.TextAlign.Center)}}
            val offset=month.atDay(1).dayOfWeek.value-1
            val weeks=(offset+month.lengthOfMonth()+6)/7
            repeat(weeks){w->Row{repeat(7){col->val d=w*7+col-offset+1
                if(d !in 1..month.lengthOfMonth())Spacer(Modifier.weight(1f).height(42.dp))
                else{val dt=month.atDay(d);val count=byDate[dt.toString()].orEmpty().size
                    Column(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(if(dt==day)Color(0xFF51436D)else Color.Transparent).clickable{day=dt},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){Text(d.toString(),fontSize=12.sp);Row(horizontalArrangement=Arrangement.spacedBy(3.dp)){if(count>0)Text(count.toString(),color=gold,fontSize=9.sp);if(dt.toString() in watched)Text("•",color=Color(0xFF8BDEAD),fontSize=10.sp)}}
                }
            }}}
            Text("Gold: releases · Green: watched",fontSize=10.sp,color=soft,modifier=Modifier.padding(5.dp))
        }}}
        item{Text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",Locale.ENGLISH)),fontSize=18.sp,fontWeight=FontWeight.Bold)}
        if(cached)item{Text("Saved release information · "+(cacheTime?.let{Instant.ofEpochMilli(it).atZone(indianZone).format(DateTimeFormatter.ofPattern("d MMM, h:mm a",Locale.ENGLISH))}?:"previously loaded")+". Tap Refresh for current dates.",fontSize=11.sp,color=soft)}
        if(busy)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        if(error.isNotBlank())item{Text(error,color=Color(0xFFFF97AD))}
        if(notice.isNotBlank())item{Text(notice,color=soft,fontSize=12.sp)}
        if(loaded&&selected.isEmpty())item{Text("No upcoming releases loaded for this date.",fontSize=13.sp,color=soft)}
        items(selected,key={it.id}){r->Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surface){Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically){if(r.poster.isNotBlank())AsyncImage(model=r.poster,contentDescription=null,modifier=Modifier.width(51.dp).height(76.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop);Column(Modifier.weight(1f).clickable{detail=r}.padding(9.dp)){Text(r.title,fontWeight=FontWeight.Bold);Text(language(r.language),fontSize=11.sp,color=soft);Text(r.date,fontSize=10.sp,color=soft)};IconButton(onClick={toggle(r)}){val enabled=alerts.any{it.id==r.id};Icon(Icons.Filled.Notifications,contentDescription=if(enabled)"Turn off reminder for "+r.title else "Set reminder for "+r.title,tint=if(enabled)gold else soft.copy(alpha=.55f))}}}}
        if(next!=null)item{Button(enabled=!busy,onClick={next?.let{fetch(it)}},modifier=Modifier.fillMaxWidth()){Text("Load more releases")}}
        item{Text("Hindi releases and high-anticipation South Indian/global titles, using the existing India theatrical feed. Release dates are not confirmed local showtimes. Alerts are stored on this device.",fontSize=11.sp,color=soft)}
    }
}
