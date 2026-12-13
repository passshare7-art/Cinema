package com.dctcinema.nativebeta

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Night = Color(0xFF090A13)
private val Glass = Color(0xFF191A29)
private val Lilac = Color(0xFFC8B8FF)
private val Muted = Color(0xFFB0AEC5)

data class Session(val id: String, val email: String, val token: String)
data class Screening(val id: String, val title: String, val date: String, val cinema: String, val format: String, val poster: String, val masterpiece: Boolean, val paid: Double?, val saved: Double?, val legacy: Boolean, val rating: Double?, val genre: String, val time: String, val seats: String, val bookingId: String, val platform: String)
private fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key, "")
private fun JSONObject.amount(key: String): Double? = if (isNull(key) || string(key).isBlank()) null else optDouble(key).takeIf { it.isFinite() && it >= 0 }
private fun rupees(n: Double) = NumberFormat.getCurrencyInstance(Locale("en", "IN")).format(n)

private object Backend {
    private const val BASE = "https://gjkofwebsbfvlmsrtelm.supabase.co"
    private const val PUBLIC_KEY = "sb_publishable_WC5gGcKzmd-c2ZN_joRzuw_femTTnrd"
    private suspend fun call(path: String, token: String? = null, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("apikey", PUBLIC_KEY)
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer " + token)
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException(when(code) {
                400 -> "Check your email, password or email verification."
                401 -> "Sign in again. Your session may have expired."
                403 -> "Access denied by your account permissions."
                429 -> "Too many requests. Try again later."
                else -> "Service unavailable (HTTP " + code + "). Try again."
            })
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }
    suspend fun signIn(email: String, password: String): Session {
        val j = JSONObject(call("/auth/v1/token?grant_type=password", body = JSONObject().put("email", email).put("password", password)))
        val user = j.getJSONObject("user")
        val id = user.getString("id")
        require(Regex("^[a-fA-F0-9-]{36}$").matches(id))
        return Session(id, user.string("email"), j.getString("access_token"))
    }
    suspend fun register(email: String, password: String) {
        call("/auth/v1/signup", body = JSONObject().put("email", email).put("password", password))
    }
    suspend fun movies(s: Session): List<Screening> {
        val deleted = mutableSetOf<String>()
        var offset = 0
        while (true) {
            val rows = JSONArray(call("/rest/v1/movie_deletions?select=movie_id&user_id=eq."+s.id+"&order=movie_id.asc&limit=200&offset="+offset,s.token))
            for (i in 0 until rows.length()) deleted.add(rows.getJSONObject(i).getString("movie_id"))
            if (rows.length() < 200) break
            offset += rows.length()
        }
        val result = linkedMapOf<String,Screening>()
        offset = 0
        while (true) {
            val rows = JSONArray(call("/rest/v1/movies?select=id,data&user_id=eq."+s.id+"&order=id.asc&limit=200&offset="+offset,s.token))
            for (i in 0 until rows.length()) {
                val row=rows.getJSONObject(i)
                val id=row.getString("id")
                if (id in deleted) continue
                val m=row.optJSONObject("data") ?: continue
                if (m.string("title").isBlank()) continue
                val date=m.string("date")
                if (runCatching { LocalDate.parse(date) }.isFailure) continue
                val raw=m.string("img").ifBlank { m.string("poster").ifBlank { m.string("poster_path") } }
                val poster=when {
                    raw.startsWith("/")&&!raw.startsWith("//") -> "https://image.tmdb.org/t/p/w342"+raw
                    raw.startsWith("https://image.tmdb.org/") -> raw
                    else -> ""
                }
                result[id]=Screening(id,m.string("title"),date,m.string("cin"),m.string("fmt"),poster,m.optBoolean("masterpiece",false),m.amount("price"),m.amount("disc"),m.optBoolean("releaseEntry",false),m.amount("rating")?.takeIf{it>0&&it<=5},m.string("g"),m.string("time"),m.string("seats"),m.string("bookingId"),m.string("ticketPlatform"))
            }
            if(rows.length()<200) break
            offset += rows.length()
        }
        return result.values.sortedWith(compareByDescending<Screening>{it.date}.thenByDescending{it.id.toLongOrNull() ?: 0L})
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary=Lilac, onPrimary=Night, background=Night, surface=Glass, onSurface=Color.White, onBackground=Color.White, secondary=Color(0xFF8BDECD))) {
                CinemaApp()
            }
        }
    }
}

@Composable private fun CinemaApp() {
    var session by remember { mutableStateOf<Session?>(null) }
    var films by remember { mutableStateOf<List<Screening>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Home") }
    var menu by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(YearMonth.now(ZoneId.of("Asia/Kolkata"))) }
    var details by remember { mutableStateOf<Screening?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun refresh(s: Session) {
        if (busy) return
        busy=true; status=""
        scope.launch {
            try { val found=Backend.movies(s); if(session==s){films=found;loaded=true} }
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(session==s) status=e.message?.takeIf { it.startsWith("Service") || it.startsWith("Sign in") || it.startsWith("Access denied") } ?: "Could not load your diary. Retry."}
            finally { busy=false }
        }
    }
    val current=session
    if(current==null){
        AuthScreen(busy,status){email,password,register ->
            if(!busy){
                busy=true;status=""
                scope.launch {
                    try {
                        if(register){Backend.register(email,password);status="If registration is available for this address, check your email and confirm before signing in."}
                        else {
                            val s=Backend.signIn(email,password);session=s;tab="Home";busy=false;refresh(s)
                        }
                    } catch(e:CancellationException){throw e}
                    catch(e:Exception){status=e.message?.takeIf{it.startsWith("Check your")||it.startsWith("Too many")||it.startsWith("Service")} ?: "Unable to connect. Try again."}
                    finally { if(session==null) busy=false }
                }
            }
        }
        return
    }
    val now=YearMonth.now(ZoneId.of("Asia/Kolkata"))
    val selectedDetails=details
    if(selectedDetails!=null) MovieDetails(selectedDetails){details=null}
    if(addMenu) AlertDialog(onDismissRequest={addMenu=false},title={Text("Add a movie")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Ticket Scanner",fontWeight=FontWeight.Bold);Text("Native scanner not connected yet.",color=Muted,fontSize=12.sp)
            HorizontalDivider()
            Text("Manual entry",fontWeight=FontWeight.Bold);Text("Saving is disabled until native sync and deletion tests pass.",color=Muted,fontSize=12.sp)
        }
    },confirmButton={TextButton(onClick={addMenu=false}){Text("Close")}})
    Scaffold(containerColor=Night,bottomBar={
        Surface(color=Glass.copy(alpha=.96f),shape=RoundedCornerShape(32.dp),modifier=Modifier.padding(horizontal=12.dp,vertical=5.dp).navigationBarsPadding().border(1.dp,Color.White.copy(alpha=.10f),RoundedCornerShape(32.dp))){
            Row(Modifier.fillMaxWidth().padding(4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                listOf("Home","Add","Masterpiece","Gift Cards","Insights").forEach{item->
                    val active=tab==item
                    Column(Modifier.weight(1f).height(55.dp).clip(RoundedCornerShape(27.dp)).background(if(active) Lilac.copy(alpha=.17f) else Color.Transparent).clickable{if(item=="Add")addMenu=true else tab=item},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        Text(when(item){"Home"->"⌂";"Add"->"＋";"Masterpiece"->"♛";"Gift Cards"->"▣";else->"▥"},color=if(active||item=="Add") Lilac else Muted,fontSize=24.sp,lineHeight=26.sp)
                        if(item!="Add") Text(item,fontSize=9.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(active)Color.White else Muted)
                    }
                }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal=16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Box {
                    TextButton(onClick={menu=true},contentPadding=PaddingValues(0.dp)){Column{Text("◉ DCT CINEMA",fontWeight=FontWeight.ExtraBold,letterSpacing=1.sp,color=Lilac,fontSize=15.sp);Text(if(tab=="Home")"Every film. Every memory." else tab,fontSize=10.sp,color=Muted)}}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text("Cinema Calendar · pending")},onClick={},enabled=false)
                        DropdownMenuItem(text={Text("Cinema Wrapped · Coming soon")},onClick={},enabled=false)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(period.format(DateTimeFormatter.ofPattern("MMM yyyy",Locale.ENGLISH)),fontSize=11.sp,color=Muted)
                Box {
                    TextButton(onClick={accountMenu=true}){Text("◉",fontSize=21.sp,color=Lilac)}
                    DropdownMenu(expanded=accountMenu,onDismissRequest={accountMenu=false}){
                        DropdownMenuItem(text={Text("Signed in")},onClick={},enabled=false)
                        DropdownMenuItem(text={Text("Sign out")},enabled=!busy,onClick={accountMenu=false;details=null;session=null;films=emptyList();loaded=false;status="";tab="Home"})
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank()) {Text(status,color=Muted,fontSize=12.sp);TextButton(enabled=!busy,onClick={refresh(current)}){Text("Retry")}}
            if (!loaded && !busy && status.isBlank()) TextButton(onClick={refresh(current)}){Text("Load diary")}
            if(loaded) when(tab){
                "Home" -> Diary(films,period,now,{period=it},{refresh(current)},busy,{details=it},{addMenu=true},{tab="Gift Cards"})
                "Masterpiece" -> Masterpieces(films.filter{it.masterpiece},{details=it},{tab="Home"})
                "Gift Cards" -> PendingVault()
                else -> Insights(films,period,{period=it})
            }
        }
    }
}

@Composable private fun AuthScreen(busy:Boolean,status:String,submit:(String,String,Boolean)->Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(26.dp),verticalArrangement=Arrangement.Center) {
        Text("◉  DCT CINEMA",color=Lilac,fontWeight=FontWeight.ExtraBold,letterSpacing=3.sp)
        Spacer(Modifier.height(32.dp))
        Text("Every film.\nEvery memory.",fontWeight=FontWeight.ExtraBold,fontSize=43.sp,lineHeight=48.sp)
        Text("Your personal theatrical diary.",color=Muted,modifier=Modifier.padding(vertical=12.dp))
        Spacer(Modifier.height(22.dp))
        Text(if(register)"Create your account" else "Welcome back",fontWeight=FontWeight.Bold,fontSize=22.sp)
        OutlinedTextField(email,{email=it},label={Text("Email")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
        OutlinedTextField(password,{password=it},label={Text("Password")},singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!busy,modifier=Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Button(onClick={val secret=password;password="";submit(email.trim(),secret,register)},enabled=!busy&&email.contains("@")&&password.isNotEmpty(),modifier=Modifier.fillMaxWidth().height(52.dp)){Text(if(busy)"Connecting…" else if(register)"Create account" else "Sign in")}
        TextButton(onClick={register=!register;password=""},enabled=!busy){Text(if(register)"Already have an account? Sign in" else "New here? Create an account")}
        if(status.isNotBlank()) Text(status,color=Muted)
        Text("Native beta · read-only diary · sign in each time for now.",fontSize=11.sp,color=Muted,modifier=Modifier.padding(top=20.dp))
    }
}

private val monthShort=DateTimeFormatter.ofPattern("MMM",Locale.ENGLISH)
private val monthLong=DateTimeFormatter.ofPattern("MMMM",Locale.ENGLISH)
private fun paid(rows:List<Screening>)=rows.mapNotNull{it.paid}.sum()
private fun saved(rows:List<Screening>)=rows.mapNotNull{it.saved}.sum()
private fun original(rows:List<Screening>)=paid(rows)+saved(rows)
private fun savingFraction(rows:List<Screening>)=if(original(rows)>0)(saved(rows)/original(rows)).coerceIn(0.0,1.0).toFloat() else 0f
private fun monthRows(rows:List<Screening>,period:YearMonth)=rows.filter{it.date.startsWith(period.toString())}
private fun yearRows(rows:List<Screening>,year:Int)=rows.filter{it.date.startsWith(year.toString().padStart(4,'0')+"-")}
private fun readableDate(date:String)=runCatching{LocalDate.parse(date).format(DateTimeFormatter.ofPattern("d MMM yyyy",Locale.ENGLISH))}.getOrDefault(date)
private fun compactMoney(v:Double)="₹"+NumberFormat.getNumberInstance(Locale("en","IN")).apply{maximumFractionDigits=2}.format(v)

@Composable private fun Compare(count:Int,label:String){
    val color=if(count>0) Color(0xFF8BDEAD) else if(count<0) Color(0xFFFF97AD) else Muted
    Text((if(count>0)"↗ +" else if(count<0)"↘ " else "— ")+count+" vs "+label,fontSize=10.sp,color=color)
}
@Composable private fun GlassPanel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp)).background(Glass).border(1.dp,Color.White.copy(alpha=.09f),RoundedCornerShape(23.dp)).padding(16.dp),content=content)
}
@Composable private fun SummaryCard(label:String,main:String,sub:String,comparison:Int,compareLabel:String,rows:List<Screening>,chips:List<Pair<String,String>>,annualLabel:String="",annualCompare:Int=0,annualCompareLabel:String=""){
    GlassPanel(Modifier.heightIn(min=187.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
            Column(Modifier.weight(1f)){Text(label,fontSize=12.sp,color=Muted);Text(main,fontSize=34.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=(-1.2).sp);if(sub.isNotBlank())Text(sub,fontSize=11.sp,color=Muted)}
            Column(horizontalAlignment=Alignment.End){Compare(comparison,compareLabel);if(annualLabel.isNotBlank()){Text(annualLabel,fontSize=11.sp,color=Muted);Compare(annualCompare,annualCompareLabel)}}
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){chips.forEach{pair->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha=.05f)).padding(9.dp)){Text(pair.first,fontSize=10.sp,color=Muted);Text(pair.second,fontSize=12.sp,maxLines=2,fontWeight=FontWeight.Bold,color=if(pair.first=="Saved") Color(0xFF8BDEAD) else Color.White)}
        }}
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Saved of original value",fontSize=10.sp,color=Muted);Text((savingFraction(rows)*100).toInt().toString()+"%",fontSize=10.sp,color=Muted)}
        Spacer(Modifier.height(5.dp))
        LinearProgressIndicator(progress={savingFraction(rows)},modifier=Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),color=Color(0xFF8BDEAD),trackColor=Color.White.copy(alpha=.10f))
    }
}

@Composable private fun Diary(all:List<Screening>,period:YearMonth,now:YearMonth,onPeriod:(YearMonth)->Unit,refresh:()->Unit,busy:Boolean,onDetails:(Screening)->Unit,onAdd:()->Unit,onVault:()->Unit){
    var query by remember { mutableStateOf("") }
    var breakdown by remember { mutableStateOf(false) }
    val pager=rememberPagerState(pageCount={2})
    val scope=rememberCoroutineScope()
    val yr=yearRows(all,period.year)
    val mo=monthRows(all,period)
    val previous=period.minusMonths(1)
    val prevYear=yearRows(all,period.year-1)
    val shown=if(query.isBlank())mo else all.filter{listOf(it.title,it.cinema,it.format,it.date).any{v->v.contains(query.trim(),true)}}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item{OutlinedTextField(query,{query=it},placeholder={Text("Search your diary")},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(30.dp),trailingIcon={if(query.isNotBlank())TextButton(onClick={query=""}){Text("×")}})}
        item{Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={onPeriod(period.minusYears(1));query=""}){Text("‹")}
            Text(period.year.toString(),fontSize=27.sp,fontWeight=FontWeight.ExtraBold)
            TextButton(onClick={onPeriod(period.plusYears(1));query=""}){Text("›")}
            Spacer(Modifier.weight(1f))
            if(period!=now)TextButton(onClick={onPeriod(now);query=""}){Text("This month",fontSize=11.sp)}
            TextButton(onClick=refresh,enabled=!busy){Text("↻",fontSize=20.sp)}
        }}
        item{LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            items((1..12).toList()){m->val p=YearMonth.of(period.year,m);val active=p==period
                Column(Modifier.width(50.dp).clip(RoundedCornerShape(15.dp)).background(if(active)Lilac.copy(alpha=.20f)else Glass).clickable{onPeriod(p);query="";scope.launch{pager.scrollToPage(0)}}.padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Text(p.format(monthShort),fontSize=12.sp,fontWeight=FontWeight.Bold,color=if(active)Lilac else Muted)
                    Text(monthRows(yr,p).size.toString(),fontSize=11.sp,color=Color.White)
                }
            }
        }}
        item{
            HorizontalPager(state=pager,pageSpacing=16.dp,verticalAlignment=Alignment.Top){page->
                if(page==0)SummaryCard("Movies in "+period.format(monthLong),mo.size.toString(),"",mo.size-monthRows(all,previous).size,previous.format(monthShort),mo,listOf("Original" to compactMoney(original(mo)),"Saved" to compactMoney(saved(mo)),"Paid" to compactMoney(paid(mo))),yr.size.toString()+" in "+period.year,yr.size-prevYear.size,(period.year-1).toString())
                else SummaryCard(period.year.toString()+" · January – December",compactMoney(paid(yr)),"total paid",yr.size-prevYear.size,(period.year-1).toString(),yr,listOf("Movies" to yr.size.toString(),"Saved" to compactMoney(saved(yr)),"Original" to compactMoney(original(yr))))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center){(0..1).forEach{p->TextButton(onClick={scope.launch{pager.animateScrollToPage(p)}}){Text("●",fontSize=10.sp,color=if(pager.currentPage==p)Lilac else Muted.copy(alpha=.4f))}}}
        }
        if(yr.any{it.legacy})item{Text("Includes "+yr.count{it.legacy}+" previously imported diary entries with release dates.",fontSize=10.sp,color=Muted)}
        item{Row(verticalAlignment=Alignment.CenterVertically){Text(if(query.isBlank())period.format(monthLong)+" visits" else "Search results",fontSize=20.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.weight(1f));TextButton(onClick=onAdd){Text("＋ Add movie",fontSize=12.sp)}}}
        if(shown.isEmpty())item{GlassPanel{Text(if(query.isBlank())"No screenings this month" else "No matching screenings",fontWeight=FontWeight.Bold);Text("Your diary will appear here.",color=Muted,fontSize=12.sp)}}
        items(shown,key={it.id}){FilmCard(it){onDetails(it)}}
        item{GlassPanel(Modifier.clickable(onClick=onVault)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("▣  Gift card vault",fontWeight=FontWeight.Bold);Text("›",color=Lilac)}}}
        item{GlassPanel{Row(Modifier.fillMaxWidth().clickable{breakdown=!breakdown},horizontalArrangement=Arrangement.SpaceBetween){Text("Full year breakdown · "+period.year,fontWeight=FontWeight.Bold,fontSize=13.sp);Text(if(breakdown)"⌃" else "⌄")}
            if(breakdown)(1..12).forEach{m->val p=YearMonth.of(period.year,m);val rows=monthRows(yr,p);Row(Modifier.fillMaxWidth().clickable{onPeriod(p);query=""}.padding(vertical=9.dp),horizontalArrangement=Arrangement.SpaceBetween){Text(p.format(monthLong)+" · "+rows.size+" movies",fontSize=12.sp);Text(compactMoney(paid(rows)),fontSize=12.sp,color=Lilac)}}}}
    }
}
@Composable private fun Poster(f:Screening,modifier:Modifier=Modifier){
    Box(modifier.clip(RoundedCornerShape(11.dp)).background(Color(0xFF30264D)),contentAlignment=Alignment.Center){
        Text("◉",fontSize=24.sp,color=Lilac)
        if(f.poster.isNotBlank())AsyncImage(model=f.poster,contentDescription=f.title+" poster",contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize())
    }
}
@Composable private fun Rating(f:Screening){
    f.rating?.let{Text("★ "+String.format(Locale.US,"%.1f",it),fontSize=11.sp,color=Color(0xFFF0D08A),fontWeight=FontWeight.Bold)}
}
@Composable private fun FilmCard(f:Screening,onClick:()->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Glass).clickable(onClick=onClick).padding(10.dp),verticalAlignment=Alignment.CenterVertically){
        Poster(f,Modifier.width(63.dp).height(94.dp))
        Column(Modifier.weight(1f).padding(horizontal=10.dp)){
            Text(f.title,fontWeight=FontWeight.Bold,fontSize=15.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
            Text(listOf(f.cinema,f.format).filter{it.isNotBlank()}.joinToString(" · ").ifBlank{"Cinema not set"},color=Muted,fontSize=11.sp)
            Text(readableDate(f.date)+(if(f.legacy)" · Imported date" else "")+(if(f.time.isNotBlank())" · "+f.time else ""),color=Muted,fontSize=10.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){Rating(f);if(f.masterpiece)Text("♛ Masterpiece",color=Lilac,fontSize=10.sp)}
        }
        Column(horizontalAlignment=Alignment.End){Text(compactMoney(f.paid?:0.0),fontSize=13.sp,color=Color.White,fontWeight=FontWeight.Bold);if((f.saved?:0.0)>0)Text("saved "+compactMoney(f.saved?:0.0),fontSize=9.sp,color=Color(0xFF8BDEAD))}
    }
}
@Composable private fun Masterpieces(films:List<Screening>,onDetails:(Screening)->Unit,onBrowse:()->Unit){
    var filter by remember{mutableStateOf("All")}
    val genres=films.filter{it.genre.isNotBlank()}.groupingBy{it.genre}.eachCount().toList().sortedByDescending{it.second}.take(3)
    val shown=when(filter){"All"->films;"Highest Rated"->films.sortedByDescending{it.rating?:0.0};else->films.filter{it.genre==filter}}
    LazyVerticalGrid(columns=GridCells.Fixed(3),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item(span={GridItemSpan(maxLineSpan)}){GlassPanel{
            Text("✦  PERSONAL COLLECTION",fontSize=10.sp,color=Color(0xFFF0D08A),letterSpacing=1.sp)
            Text("Masterpiece",fontSize=33.sp,fontWeight=FontWeight.ExtraBold,color=Color(0xFFF0D08A))
            Text("Your personal collection · chosen by you",fontSize=12.sp,color=Muted)
            Spacer(Modifier.height(14.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Total Masterpieces",fontWeight=FontWeight.Bold);Text(films.size.toString(),color=Lilac,fontWeight=FontWeight.Bold)}
            Spacer(Modifier.height(10.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Masterpiece Savings",fontSize=12.sp,color=Muted);Text(compactMoney(saved(films)),fontSize=12.sp,color=Color(0xFF8BDEAD))}
        }}
        item(span={GridItemSpan(maxLineSpan)}){LazyRow(horizontalArrangement=Arrangement.spacedBy(7.dp)){items(listOf("All")+genres.map{it.first}+listOf("Highest Rated")){g->FilterChip(selected=filter==g,onClick={filter=g},label={Text(g,fontSize=11.sp)})}}}
        if(shown.isEmpty())item(span={GridItemSpan(maxLineSpan)}){GlassPanel{Text("Your Masterpiece shelf is empty",fontWeight=FontWeight.Bold);Text("Only films you choose belong here.",color=Muted,fontSize=12.sp)}}
        items(shown,key={it.id}){f->Column(Modifier.fillMaxWidth().clickable{onDetails(f)}){
            Poster(f,Modifier.fillMaxWidth().aspectRatio(2f/3f));Spacer(Modifier.height(5.dp))
            Text(f.title,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(f.genre.isNotBlank())Text(f.genre,color=Lilac,fontSize=10.sp,maxLines=1)
            Text(readableDate(f.date),fontSize=9.sp,color=Muted);Rating(f)
        }}
        item(span={GridItemSpan(maxLineSpan)}){GlassPanel{Text("Your personal hall of fame",fontWeight=FontWeight.Bold);Text("Only films you choose belong in this collection.",fontSize=12.sp,color=Muted);TextButton(onClick=onBrowse){Text("Browse All Screenings")}}}
    }
}
@Composable private fun MovieDetails(f:Screening,onClose:()->Unit){
    AlertDialog(onDismissRequest=onClose,title={Text(f.title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){Poster(f,Modifier.width(77.dp).height(115.dp));Column(Modifier.padding(start=12.dp)){Text(readableDate(f.date));Text(f.cinema,color=Muted);Text(listOf(f.genre,f.format).filter{it.isNotBlank()}.joinToString(" · "),fontSize=12.sp,color=Lilac);Rating(f)}}
            HorizontalDivider()
            listOf("Booking Paid" to compactMoney(f.paid?:0.0),"Original Ticket" to compactMoney((f.paid?:0.0)+(f.saved?:0.0)),"You saved" to compactMoney(f.saved?:0.0),"Show time" to f.time,"Seat(s)" to f.seats,"Platform" to f.platform,"Booking ID" to f.bookingId).filter{it.second.isNotBlank()}.forEach{(k,v)->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(k,color=Muted,fontSize=12.sp);Text(v,fontSize=12.sp,modifier=Modifier.padding(start=10.dp))}}
            Text("Editing, masterpiece changes and deletion are not enabled in this read-only beta.",color=Muted,fontSize=11.sp)
        }
    },confirmButton={TextButton(onClick=onClose){Text("Close")}})
}
@Composable private fun PendingVault(){
    GlassPanel{Text("Gift card vault",fontSize=24.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(10.dp));Text("Native vault integration is pending encryption and biometric compatibility testing. No gift card data is accessed or modified by this beta.",color=Muted,fontSize=13.sp)}
}
@Composable private fun Insights(all:List<Screening>,period:YearMonth,onPeriod:(YearMonth)->Unit){
    var allTime by remember{mutableStateOf(false)}
    var yearMenu by remember{mutableStateOf(false)}
    val years=(all.mapNotNull{it.date.take(4).toIntOrNull()}+period.year).distinct().sortedDescending()
    val films=if(allTime)all else yearRows(all,period.year)
    fun group(key:(Screening)->String)=films.filter{key(it).isNotBlank()}.groupBy(key).toList().sortedByDescending{it.second.size}
    val genres=group{it.genre};val cinemas=group{it.cinema};val formats=group{it.format}
    val counts=(1..12).map{m->films.count{it.date.substring(5,7).toIntOrNull()==m}}
    val max=counts.maxOrNull()?.coerceAtLeast(1)?:1
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item{Text("YOUR CINEMA, IN NUMBERS",fontSize=10.sp,color=Lilac,letterSpacing=1.sp);Text("Insights",fontSize=33.sp,fontWeight=FontWeight.ExtraBold)}
        item{Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Box{TextButton(onClick={yearMenu=true}){Text(period.year.toString()+" ▾")};DropdownMenu(expanded=yearMenu,onDismissRequest={yearMenu=false}){years.forEach{y->DropdownMenuItem(text={Text(y.toString())},onClick={onPeriod(period.withYear(y));allTime=false;yearMenu=false})}}};FilterChip(selected=!allTime,onClick={allTime=false},label={Text("Year")});FilterChip(selected=allTime,onClick={allTime=true},label={Text("All Time")})}}
        item{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MiniStat("Screenings",films.size.toString(),Modifier.weight(1f));MiniStat("Total paid",compactMoney(paid(films)),Modifier.weight(1f))};Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MiniStat("Total saved",compactMoney(saved(films)),Modifier.weight(1f));MiniStat("Average ticket",compactMoney(if(films.isEmpty())0.0 else paid(films)/films.size),Modifier.weight(1f))}}}
        if(films.isNotEmpty())item{GlassPanel{Text("TOP GENRE",fontSize=10.sp,color=Muted);Text(genres.firstOrNull()?.first?:"No genre",fontSize=28.sp,fontWeight=FontWeight.Bold,color=Lilac);Text((genres.firstOrNull()?.second?.size?:0).toString()+" of "+films.size+" screenings",fontSize=12.sp,color=Muted)}}
        item{GlassPanel{Text("Movies Per Month",fontWeight=FontWeight.Bold);Spacer(Modifier.height(12.dp));Row(Modifier.fillMaxWidth().height(100.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.Bottom){counts.forEachIndexed{i,n->Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Bottom){Text(n.toString(),fontSize=8.sp,color=Muted);Box(Modifier.width(12.dp).height((if(n==0)3f else 64f*n/max).dp).clip(RoundedCornerShape(4.dp)).background(Lilac));Text("JFMAMJJASOND"[i].toString(),fontSize=9.sp,color=Muted)}}}}}
        listOf("Genres Breakdown" to genres,"Cinemas" to cinemas,"Viewing formats" to formats).forEach{(title,groups)->if(groups.isNotEmpty())item{GlassPanel{Text(title,fontSize=18.sp,fontWeight=FontWeight.Bold);groups.forEach{(name,rows)->Spacer(Modifier.height(12.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(name,fontSize=12.sp,modifier=Modifier.weight(1f));Text(rows.size.toString()+" · "+compactMoney(paid(rows)),fontSize=11.sp,color=Muted)};LinearProgressIndicator(progress={rows.size.toFloat()/groups.first().second.size},modifier=Modifier.fillMaxWidth().padding(top=5.dp).height(5.dp).clip(RoundedCornerShape(4.dp)),color=Lilac,trackColor=Color.White.copy(alpha=.08f))}}}}
    }
}
@Composable private fun MiniStat(label:String,value:String,modifier:Modifier){
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Glass).padding(13.dp)){Text(label,color=Muted,fontSize=11.sp);Text(value,color=Lilac,fontSize=20.sp,fontWeight=FontWeight.Bold,maxLines=2)}
}
