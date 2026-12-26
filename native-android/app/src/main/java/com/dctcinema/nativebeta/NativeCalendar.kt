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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    if(manage)AlertDialog(onDismissRequest={manage=false},title={Text("My movie alerts")},text={
        Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Reminder one day before release · IST · approximate delivery",color=soft,fontSize=12.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(hour,{hour=it.filter{c->c.isDigit()}.take(2)},label={Text("Hour")},modifier=Modifier.weight(1f));OutlinedTextField(minute,{minute=it.filter{c->c.isDigit()}.take(2)},label={Text("Minute")},modifier=Modifier.weight(1f))}
            if(alerts.isEmpty())Text("No reminders enabled.",color=soft)
            alerts.forEach{r->Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(r.title);Text(r.date,fontSize=11.sp,color=soft)};TextButton(onClick={CalendarAlerts.remove(context,session.id,r.id);alerts=CalendarAlerts.list(context,session.id)}){Text("Turn off")}}}
        }
    },confirmButton={TextButton(onClick={val h=hour.toIntOrNull();val m=minute.toIntOrNull();if(h!=null&&m!=null&&h in 0..23&&m in 0..59){CalendarAlerts.setTime(context,session.id,h,m);alerts=CalendarAlerts.list(context,session.id);manage=false;notice="Reminder time updated."}else notice="Enter a valid time (00–23 and 00–59)."} ){Text("Save time")}},dismissButton={TextButton(onClick={manage=false}){Text("Close")}})
    detail?.let{r->AlertDialog(onDismissRequest={detail=null},title={Text(r.title)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){if(r.poster.isNotBlank())AsyncImage(model=r.poster,contentDescription=null,modifier=Modifier.width(110.dp).height(165.dp).align(Alignment.CenterHorizontally),contentScale=ContentScale.Crop);Text(r.date+" · India theatrical release");Text(language(r.language),color=soft);Text(r.overview.ifBlank{"No synopsis available."});Text("Source: TMDB. Dates may change.",fontSize=10.sp,color=soft)}},confirmButton={TextButton(onClick={detail=null}){Text("Close")}})}
    val syncedAt = cacheTime?.let {
        Instant.ofEpochMilli(it).atZone(indianZone).format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
    }
    val cacheNotice = if (cached) "Saved release information · " + (syncedAt ?: "previously loaded") +
        ". Tap Refresh for current dates." else ""
    CalendarContent(
        CalendarView(today, month, day, lang, releases, films.filter { !it.legacy && it.date <= today.toString() }.map { it.date }.toSet(),
            alerts.map { it.id }.toSet(), busy, loaded, syncedAt, cacheNotice, error, notice, next != null),
        onMonth = { month = it; day = it.atDay(1) },
        onDay = { day = it },
        onToday = { month = YearMonth.from(today); day = today },
        onLanguage = { lang = it },
        onRefresh = { fetch(1) },
        onManage = { manage = true },
        onRelease = { detail = it },
        onAlert = ::toggle,
        onMore = { next?.let { fetch(it) } }
    )
}

internal data class CalendarView(
    val today: LocalDate, val month: YearMonth, val day: LocalDate, val language: String,
    val releases: List<Release>, val watched: Set<String>, val reminders: Set<String>,
    val busy: Boolean = false, val loaded: Boolean = true, val syncedAt: String? = null,
    val cacheNotice: String = "", val error: String = "", val notice: String = "", val hasMore: Boolean = false
)

private val calendarLilac = Color(0xFFC7C5FF)
private val calendarEdge = Color(0x29BEBEFF)
private val calendarDate = DateTimeFormatter.ofPattern("EEE, d MMMM yyyy", Locale.ENGLISH)
private val calendarMonth = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val selectedCalendarDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)

@Composable
internal fun CalendarContent(
    view: CalendarView, onMonth: (YearMonth) -> Unit, onDay: (LocalDate) -> Unit, onToday: () -> Unit,
    onLanguage: (String) -> Unit, onRefresh: () -> Unit, onManage: () -> Unit, onRelease: (Release) -> Unit,
    onAlert: (Release) -> Unit, onMore: () -> Unit
) {
    var dropdown by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    val upcoming = remember(view.releases, view.today, view.language) {
        view.releases.filter { it.date >= view.today.toString() && (view.language == "all" || it.language == view.language) }
    }
    val byDate = remember(upcoming) { upcoming.groupBy(Release::date) }
    val nearest = byDate.keys.minOrNull()?.let(LocalDate::parse)
    val selected = byDate[view.day.toString()].orEmpty()
    LazyColumn(Modifier.fillMaxSize().testTag("release-calendar"), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xB80E0E16))
                .border(1.dp, calendarEdge, RoundedCornerShape(16.dp)).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Calendar", fontSize = 23.sp, lineHeight = 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.7).sp)
                    Text(view.syncedAt?.let { "Updated $it" } ?: "Not synced yet", color = soft, fontSize = 9.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.widthIn(max = 119.dp)) {
                    CalendarControl(language(view.language) + " ▾", "Filter releases by language") { dropdown = true }
                    DropdownMenu(dropdown, { dropdown = false }) {
                        languageNames.forEach { (code, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { dropdown = false; onLanguage(code) })
                        }
                    }
                }
                CalendarControl("↻", "Refresh releases", enabled = !view.busy, onClick = onRefresh)
            }
        }
        item {
            val shape = RoundedCornerShape(16.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(
                Color(0x30756FDC), Color(0x1A485BAA), Color(0x09FFFFFF)))).border(1.dp, calendarEdge, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("NEXT RELEASE DAY", color = calendarLilac, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp)
                    Text(nearest?.format(calendarDate) ?: "No upcoming releases found", fontSize = 13.sp,
                        lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold)
                    val count = nearest?.let { byDate[it.toString()]?.size } ?: 0
                    Text(if (nearest == null) "Try refreshing to check for updates" else "$count ${if (count == 1) "film" else "films"} releasing",
                        color = soft, fontSize = 9.sp)
                }
                val days = nearest?.let { ChronoUnit.DAYS.between(view.today, it) }
                Column(Modifier.widthIn(min = 53.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x219791FF))
                    .border(1.dp, calendarEdge, RoundedCornerShape(14.dp)).padding(horizontal = 7.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(days?.toString() ?: "—", color = calendarLilac, fontSize = 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold)
                    Text(when (days) { null -> "days"; 0L -> "TODAY"; 1L -> "DAY LEFT"; else -> "DAYS LEFT" },
                        color = calendarLilac, fontSize = 7.sp, letterSpacing = .6.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item { CalendarMonthGrid(view, byDate.mapValues { it.value.size }, onMonth, onDay, onToday) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("SELECTED DATE", color = calendarLilac, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp)
                    Text(view.day.format(selectedCalendarDate), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                CalendarControl("My alerts · " + view.reminders.size, "My movie alerts", onClick = onManage)
                CalendarControl("i", "Calendar rules and information", expanded = showRules) { showRules = !showRules }
            }
        }
        if (showRules) item {
            val shape = RoundedCornerShape(13.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(Color(0x29575591))
                .border(1.dp, calendarEdge, shape).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Calendar rules", color = calendarLilac, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("The India theatrical feed includes Hindi releases. South Indian and international titles must meet anticipation thresholds or qualify as major franchises.",
                    color = soft, fontSize = 11.sp, lineHeight = 15.sp)
                Text("Release dates may change. The calendar caches results for 24 hours, and reminder delivery depends on Android notification permission.",
                    color = soft, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
        if (view.cacheNotice.isNotBlank()) item { Text(view.cacheNotice, fontSize = 11.sp, color = soft) }
        if (view.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (view.error.isNotBlank()) item { Text(view.error, color = Color(0xFFFF97AD)) }
        if (view.notice.isNotBlank()) item { Text(view.notice, color = soft, fontSize = 12.sp) }
        if (view.loaded && selected.isEmpty()) item { Text("No upcoming releases on this date", fontSize = 13.sp, color = soft) }
        if (selected.isNotEmpty()) item {
            Text("India theatrical releases · ${selected.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        items(selected, key = Release::id) { release ->
            val shape = RoundedCornerShape(14.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(Color(0x0DFFFFFF)).border(1.dp, calendarEdge, shape).padding(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(role = Role.Button) { onRelease(release) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(44.dp).height(62.dp).clip(RoundedCornerShape(8.dp))
                        .background(Color(0x219791FF)), contentAlignment = Alignment.Center) {
                        if (release.poster.isNotBlank()) AsyncImage(release.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Text("🎬", fontSize = 16.sp)
                    }
                    Column(Modifier.padding(horizontal = 9.dp)) {
                        Text(release.title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(language(release.language), fontSize = 10.sp, color = soft)
                        Text(release.date, fontSize = 9.sp, color = soft)
                    }
                }
                val enabled = release.id in view.reminders
                IconButton(onClick = { onAlert(release) }) {
                    Icon(Icons.Filled.Notifications,
                        contentDescription = if (enabled) "Turn off reminder for ${release.title}" else "Set reminder for ${release.title}",
                        tint = if (enabled) gold else soft.copy(alpha = .55f))
                }
            }
        }
        if (view.hasMore) item { Button(enabled = !view.busy, onClick = onMore, modifier = Modifier.fillMaxWidth()) { Text("Load more releases") } }
        item {
            Text("Hindi releases and high-anticipation South Indian/global titles, using the existing India theatrical feed. Release dates are not confirmed local showtimes. Alerts are stored on this device.",
                fontSize = 11.sp, color = soft)
        }
    }
}

@Composable
private fun CalendarControl(label: String, description: String, enabled: Boolean = true,
    expanded: Boolean? = null, onClick: () -> Unit) {
    val shape = CircleShape
    Box(Modifier.heightIn(min = 32.dp).widthIn(min = 30.dp).clip(shape).background(Color(0x13FFFFFF))
        .border(1.dp, calendarEdge, shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics {
            contentDescription = description
            if (expanded != null) stateDescription = if (expanded) "Expanded" else "Collapsed"
        }.padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 11.sp, color = if (enabled) calendarLilac else soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CalendarMonthGrid(view: CalendarView, counts: Map<String, Int>, onMonth: (YearMonth) -> Unit,
    onDay: (LocalDate) -> Unit, onToday: () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    Column(Modifier.fillMaxWidth().testTag("release-calendar-month").clip(shape).background(Brush.linearGradient(listOf(
        Color(0x16FFFFFF), Color(0x06FFFFFF), Color(0x0E716FCA)))).border(1.dp, calendarEdge, shape)
        .padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            CalendarControl("‹", "Previous month") { onMonth(view.month.minusMonths(1)) }
            Text(view.month.format(calendarMonth), Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            CalendarControl("›", "Next month") { onMonth(view.month.plusMonths(1)) }
            CalendarControl("Today", "Today", onClick = onToday)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(it, fontSize = 8.sp, color = soft) }
            }
        }
        val offset = view.month.atDay(1).dayOfWeek.value - 1
        val weeks = (offset + view.month.lengthOfMonth() + 6) / 7
        repeat(weeks) { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(7) { col ->
                    val n = week * 7 + col - offset + 1
                    if (n !in 1..view.month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(31.dp))
                    else {
                        val date = view.month.atDay(n)
                        val count = counts[date.toString()] ?: 0
                        val watched = date.toString() in view.watched
                        val selected = view.day == date
                        val tile = CircleShape
                        val fill = when {
                            selected -> Color(0x61938FFF)
                            count > 0 -> Color(0x217F7DE8)
                            else -> Color(0x09FFFFFF)
                        }
                        val edge = when {
                            selected -> Color(0xB8BEBCFF)
                            count > 0 -> calendarEdge
                            watched -> Color(0x2580D9B0)
                            else -> Color.Transparent
                        }
                        Column(Modifier.weight(1f).height(31.dp).clip(tile).background(fill).border(1.dp, edge, tile)
                            .selectable(selected, role = Role.Button) { onDay(date) }
                            .semantics {
                                val unit = if (count == 1) "release" else "releases"
                                contentDescription = "$date, $count upcoming $unit" + if (watched) ", watched" else ""
                            },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(n.toString(), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.height(9.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (count > 0) Text(count.toString(), fontSize = 8.sp, lineHeight = 9.sp, color = calendarLilac)
                                if (watched) Box(Modifier.size(4.dp).background(Color(0xFF80D9B0), CircleShape))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            CalendarLegend("Upcoming releases", calendarLilac)
            CalendarLegend("Watched", Color(0xFF80D9B0))
        }
    }
}

@Composable
private fun CalendarLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(5.dp).background(color, CircleShape))
        Text(label, fontSize = 9.sp, color = soft)
    }
}
