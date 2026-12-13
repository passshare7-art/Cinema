package com.dctcinema.nativeapp

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

fun anticipated(m: JSONObject): Boolean {
    val title=(m.optString("title")+" "+m.optString("original_title")).lowercase()
    if (listOf("avengers","spider-man","spiderman","batman","superman","wonder woman",
        "justice league","dune","avatar","star wars","mission impossible","jurassic","fast & furious",
        "fast and furious","john wick","deadpool","fantastic four","supergirl","toy story","frozen",
        "incredibles","moana","shrek","puss in boots","minions","despicable me","jumanji","sonic",
        "godzilla","king kong","planet of the apes","conjuring","insidious","now you see me","knives out",
        "pushpa","bahubali","baahubali","kgf","lokah","lokesh","salaar","kalki","war","pathaan","tiger",
        "dhoom","drishyam","stree","dhurandhar","ramayana","mahabharat").any {it in title}) return true
    val (popularity,votes)=when(m.optString("original_language")) {
        "hi" -> return true
        "te","ta","ml","kn" -> 8 to 50
        "bn","mr","pa","gu" -> 10 to 65
        "en" -> 20 to 120
        else -> 14 to 80
    }
    return m.optInt("vote_count")>=votes || m.optDouble("popularity",0.0)>=popularity
}

@Composable fun CalendarScreen() {
    val studio=LocalStudio.current
    val owner=LocalJournal.current.owner
    val scope=rememberCoroutineScope()
    val today=LocalDate.now(ZoneId.of("Asia/Kolkata"))
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    var items by remember { mutableStateOf(emptyList<JSONObject>()) }
    var lang by remember {mutableStateOf("All")}
    var status by remember {mutableStateOf("")}
    var next by remember {mutableIntStateOf(0)}
    var busy by remember {mutableStateOf(false)}
    var time by remember { mutableStateOf("09:00") }
    var pending by remember {mutableStateOf<JSONObject?>(null)}
    val prefs=remember {studio.app.getSharedPreferences("dct_movie_release_alerts",0)}
    var alerts by remember {mutableStateOf(prefs.all.keys.filter {it.startsWith("alert:$owner:")}.toSet())}
    fun schedule(m: JSONObject) {
        val key="$owner:${m.getLong("id")}"
        val alarm=runCatching {LocalTime.parse(time)}.getOrNull()
        if(alarm==null) {studio.notify("Enter a valid time");return}
        val payload=JSONObject().put("key",key).put("movieId",m.getLong("id").toString())
            .put("title",m.optString("title")).put("releaseDate",m.optString("release_date"))
            .put("hour",alarm.hour).put("minute",alarm.minute)
        val result=MovieAlertScheduler.schedule(studio.app,payload)
        if(result=="scheduled") alerts=alerts+"alert:$key"
        studio.notify("Reminder · $result")
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {granted ->
        if (granted) pending?.let {schedule(it)} else studio.notify("Notification permission denied")
        pending=null
    }
    fun load(page: Int) {
        if (owner==GUEST || busy) return
        busy=true
        scope.launch {
            try {
                val from=today.withDayOfMonth(1)
                val json=withContext(Dispatchers.IO) {studio.accounts.api(owner).releases(from.toString(),from.plusDays(365).toString(),page)}
                val rows=json.getJSONArray("results").objects().filter {anticipated(it) && it.optString("release_date")>=today.toString()}
                items=((if(page==1) emptyList() else items)+rows).distinctBy {it.getLong("id")}.sortedBy {it.optString("release_date")}
                next=json.optInt("next_page",0)
                status="${items.size} upcoming releases"
            } catch (_:Exception) {status="Release dates unavailable. Try refreshing."}
            finally {busy=false}
        }
    }
    LaunchedEffect(owner) {load(1)}
    val filtered=items.filter {lang=="All" || it.optString("original_language")==lang}
    Page {
        Display("Cinema Calendar")
        Note("India theatrical releases · TMDB")
        Period(month.label()) {month=month.plusMonths(it);selected=month.atDay(1)}
        Choices(listOf("All","hi","ta","te","ml","kn","en","bn","mr","pa","gu"),lang){lang=it}
        Panel {
            Row { "MTWTFSS".forEach {Note(it.toString(),modifier=Modifier.weight(1f))} }
            val offset=month.atDay(1).dayOfWeek.value-1
            repeat((offset+month.lengthOfMonth()+6)/7) { week ->
                Row {
                    repeat(7) { day ->
                        val n=week*7+day+1-offset
                        if(n !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                        else {
                            val date=month.atDay(n)
                            val count=filtered.count {it.optString("release_date")==date.toString()}
                            Column(Modifier.weight(1f).clickable {selected=date}) {
                                Text(n.toString(),color=if(date==selected) Gold else Paper)
                                Note(if(count>0)"• $count" else if(date==selected)"—" else "",Lilac)
                            }
                        }
                    }
                }
            }
        }
        TextButton({month=YearMonth.from(today);selected=today}) {Text("Today")}
        if(owner==GUEST) Note("Connect an isolated test account to see TMDB releases and schedule reminders.")
        else {
            Line("Next release",filtered.firstOrNull()?.optString("release_date") ?: "—")
            Note(status)
            Row {
                TextButton({load(1)},enabled=!busy) {Text("Refresh")}
                if(next>0) TextButton({load(next)},enabled=!busy) {Text("Load more")}
            }
            Field("One day before · HH:mm IST",time) {time=it}
            for (m in filtered.filter {it.optString("release_date")==selected.toString()}) {
                Panel {
                    Artwork(m.stringOrEmpty("poster_path"),m.optString("title"),Modifier.size(100.dp,150.dp))
                    Display(m.optString("title"),26)
                    Note(m.optString("overview"))
                    val key="$owner:${m.getLong("id")}"
                    val enabled="alert:$key" in alerts
                    OutlinedButton({
                        if(enabled) {MovieAlertScheduler.cancel(studio.app,key);alerts=alerts-"alert:$key"}
                        else if(Build.VERSION.SDK_INT>=33) {pending=m;permission.launch(Manifest.permission.POST_NOTIFICATIONS)}
                        else schedule(m)
                    }) {Text(if(enabled)"Remove reminder" else "Remind me")}
                }
            }
        }
    }
}

@Composable fun Wallet() {
    Page {
        Kicker("Private · Version 1")
        Display("Gift card vault",38)
        Panel(tint=Gold) {
            Display("Vault locked",28)
            Note("Gift card access is disabled in this development build. Keep using your existing vault. Do not enter real codes, PINs or recovery secrets here.")
        }
        Note("The separate vault password or recovery code is needed for encrypted data. Account password resets do not recover a vault.")
    }
}
