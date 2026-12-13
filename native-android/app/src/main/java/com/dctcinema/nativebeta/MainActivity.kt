package com.dctcinema.nativebeta

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import java.util.Locale

private val Night = Color(0xFF090A13)
private val Glass = Color(0xFF191A29)
private val Lilac = Color(0xFFC8B8FF)
private val Muted = Color(0xFFB0AEC5)

data class Session(val id: String, val email: String, val token: String)
data class Screening(val id: String, val title: String, val date: String, val cinema: String, val format: String, val poster: String, val masterpiece: Boolean, val paid: Double?, val saved: Double?, val legacy: Boolean)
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
                result[id]=Screening(id,m.string("title"),date,m.string("cin"),m.string("fmt"),poster,m.optBoolean("masterpiece",false),m.amount("price"),m.amount("disc"),m.optBoolean("releaseEntry",false))
            }
            if(rows.length()<200) break
            offset += rows.length()
        }
        return result.values.sortedByDescending { it.date }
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
    val now=LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()
    val watched=films.filter{!it.legacy && it.date<=now}
    val year=now.take(4)
    val annual=watched.filter{it.date.startsWith(year)}
    Scaffold(containerColor=Night, bottomBar={
        NavigationBar(containerColor=Glass){
            listOf("Home","Masterpiece","Insights").forEach { item ->
                NavigationBarItem(selected=tab==item,onClick={tab=item},icon={Text(when(item){"Home"->"◉";"Masterpiece"->"✦";else->"▥"},fontSize=22.sp)},label={Text(item,fontSize=11.sp)})
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal=18.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Box {
                    TextButton(onClick={menu=true},contentPadding=PaddingValues(0.dp)){Text("◉ DCT CINEMA",fontWeight=FontWeight.ExtraBold,letterSpacing=1.5.sp,color=Lilac)}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        DropdownMenuItem(text={Text("Cinema Calendar · pending")},onClick={},enabled=false)
                        DropdownMenuItem(text={Text("Cinema Wrapped · Coming soon")},onClick={},enabled=false)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(enabled=!busy,onClick={session=null;films=emptyList();loaded=false;status="";tab="Home"}){Text("Sign out")}
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank()) {Text(status,color=Muted,fontSize=12.sp);TextButton(enabled=!busy,onClick={refresh(current)}){Text("Retry")}}
            if (!loaded && !busy && status.isBlank()) TextButton(onClick={refresh(current)}){Text("Load diary")}
            if(loaded) when(tab){
                "Home" -> Diary(annual,films,year,now, {refresh(current)},busy)
                "Masterpiece" -> FilmList(watched.filter{it.masterpiece},"Your masterpieces","The films that stayed with you.")
                else -> Insights(annual,year)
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

@Composable private fun Diary(annual:List<Screening>,all:List<Screening>,year:String,now:String,refresh:()->Unit,busy:Boolean){
    var query by remember { mutableStateOf("") }
    var month by remember { mutableStateOf(now.take(7)) }
    val shown=all.filter{it.date.startsWith(month)&&(query.isBlank()||listOf(it.title,it.cinema,it.format).any{value->value.contains(query,true)})}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(Color(0xFF30264D),Color(0xFF151827)))).padding(22.dp)){
                Text("YOUR YEAR ON THE BIG SCREEN",fontSize=10.sp,color=Lilac,letterSpacing=2.sp,fontWeight=FontWeight.Bold)
                Text(year,fontSize=48.sp,fontWeight=FontWeight.ExtraBold)
                Text(annual.size.toString()+" recorded visits",fontSize=25.sp,fontWeight=FontWeight.Bold)
                Text("Recorded paid · "+rupees(annual.mapNotNull{it.paid}.sum()),color=Muted)
                Text("Recorded savings · "+rupees(annual.mapNotNull{it.saved}.sum()),color=Lilac)
            }
        }
        item { Row(verticalAlignment=Alignment.CenterVertically){Text("Your diary",fontSize=25.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.weight(1f));TextButton(onClick=refresh,enabled=!busy){Text("Refresh")}} }
        item { Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={month=java.time.YearMonth.parse(month).minusMonths(1).toString()}){Text("‹")};Text(month,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold);TextButton(onClick={month=java.time.YearMonth.parse(month).plusMonths(1).toString()}){Text("›")}} }
        item { OutlinedTextField(query,{query=it},label={Text("Search this month")},singleLine=true,modifier=Modifier.fillMaxWidth()) }
        if(shown.isEmpty()) item{Text("No screenings recorded for this month.",color=Muted)}
        items(shown,key={it.id}){FilmCard(it)}
        item{Text("Imported release-date records and future bookings are not counted in the annual watched total.",fontSize=11.sp,color=Muted)}
    }
}

@Composable private fun FilmCard(f:Screening){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Glass).padding(10.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.width(70.dp).height(104.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF30264D)),contentAlignment=Alignment.Center){
            if(f.poster.isNotBlank()) AsyncImage(model=f.poster,contentDescription=f.title+" poster",contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize()) else Text("◉",fontSize=24.sp,color=Lilac)
        }
        Column(Modifier.weight(1f).padding(horizontal=12.dp)){
            Text(f.title,fontWeight=FontWeight.Bold,fontSize=16.sp)
            Text(listOf(f.cinema,f.format).filter{it.isNotBlank()}.joinToString(" · "),color=Muted,fontSize=12.sp)
            Text(f.date+(if(f.legacy)" · Imported date" else ""),color=Muted,fontSize=11.sp)
            if(f.masterpiece) Text("✦ MASTERPIECE",color=Lilac,fontSize=10.sp,fontWeight=FontWeight.Bold)
        }
        Text(f.paid?.let{rupees(it)}?:"—",fontSize=13.sp,color=Lilac)
    }
}

@Composable private fun FilmList(films:List<Screening>,title:String,subtitle:String){
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item{Text(title,fontSize=30.sp,fontWeight=FontWeight.ExtraBold);Text(subtitle,color=Muted)}
        if(films.isEmpty())item{Text("No records yet.",color=Muted)}
        items(films,key={it.id}){FilmCard(it)}
    }
}
@Composable private fun Insights(films:List<Screening>,year:String){
    val cinemas=films.filter{it.cinema.isNotBlank()}.groupingBy{it.cinema}.eachCount().toList().sortedByDescending{it.second}
    val formats=films.filter{it.format.isNotBlank()}.groupingBy{it.format}.eachCount().toList().sortedByDescending{it.second}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item{Text("Your cinema year",fontSize=30.sp,fontWeight=FontWeight.ExtraBold);Text(year+" · watched records only",color=Muted)}
        item{Stat("Theatrical visits",films.size.toString())}
        item{Stat("Recorded paid",rupees(films.mapNotNull{it.paid}.sum())+" · "+films.count{it.paid!=null}+" priced visits")}
        item{Stat("Recorded savings",rupees(films.mapNotNull{it.saved}.sum()))}
        item{Text("Cinema visits",fontWeight=FontWeight.Bold,fontSize=20.sp)}
        items(cinemas){Stat(it.first,it.second.toString())}
        item{Text("Viewing formats",fontWeight=FontWeight.Bold,fontSize=20.sp)}
        items(formats){Stat(it.first,it.second.toString())}
    }
}
@Composable private fun Stat(label:String,value:String){
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Glass).padding(18.dp)){
        Text(label,color=Muted,fontSize=12.sp)
        Text(value,color=Lilac,fontSize=24.sp,fontWeight=FontWeight.Bold)
    }
}
