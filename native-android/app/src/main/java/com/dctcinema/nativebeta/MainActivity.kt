package com.dctcinema.nativebeta

import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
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
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.math.BigDecimal
import java.math.RoundingMode
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Night = DctBackground
private val Glass = DctSurface
private val Lilac = DctPrimary
private val Muted = DctMuted
private val DctAmber=DctGold
private val DctInk=DctForeground

class Session(val id:String,val email:String,@Volatile var token:String,@Volatile var refreshToken:String,@Volatile var expiresAt:Long)
data class Screening(val id: String, val title: String, val date: String, val cinema: String, val format: String, val poster: String, val masterpiece: Boolean, val paid: Double?, val saved: Double?, val legacy: Boolean, val rating: Double?, val genre: String, val time: String, val seats: String, val bookingId: String, val platform: String, val raw: String, val updatedAt: String)
private fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key, "")
private fun JSONObject.amount(key: String): Double? = if (isNull(key) || string(key).isBlank()) null else optDouble(key).takeIf { it.isFinite() && it >= 0 }
private fun rupees(n: Double) = NumberFormat.getCurrencyInstance(Locale("en", "IN")).format(n)

internal object Backend {
    private const val BASE = "https://gjkofwebsbfvlmsrtelm.supabase.co"
    private const val PUBLIC_KEY = "sb_publishable_WC5gGcKzmd-c2ZN_joRzuw_femTTnrd"
    internal suspend fun call(path: String, token: String? = null, body: JSONObject? = null, method:String=if(body==null) "GET" else "POST", prefer:String?=null): String = withContext(Dispatchers.IO) {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("apikey", PUBLIC_KEY)
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer " + token)
            conn.requestMethod = method
            if(prefer!=null)conn.setRequestProperty("Prefer",prefer)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException(when(code) {
                400 -> "Check your email, password or email verification."
                401 -> "Sign in again. Your session may have expired."
                403 -> "Access denied by your account permissions."
                409 -> "Record conflict. Refresh your diary before retrying."
                429 -> "Too many requests. Try again later."
                else -> "Service unavailable (HTTP " + code + "). Try again."
            })
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }
    private fun parseSession(j:JSONObject):Session {
        val user = j.getJSONObject("user")
        val id = user.getString("id")
        require(Regex("^[a-fA-F0-9-]{36}$").matches(id))
        return Session(id,user.string("email"),j.getString("access_token"),j.getString("refresh_token"),System.currentTimeMillis()/1000+j.getLong("expires_in"))
    }
    suspend fun signIn(email:String,password:String)=parseSession(JSONObject(call("/auth/v1/token?grant_type=password",body=JSONObject().put("email",email).put("password",password))))
    suspend fun renew(refresh:String)=parseSession(JSONObject(call("/auth/v1/token?grant_type=refresh_token",body=JSONObject().put("refresh_token",refresh))))
    suspend fun register(email:String,password:String,name:String){
        call("/auth/v1/signup?redirect_to=https%3A%2F%2Fdct-cinema.github.io%2F",body=JSONObject().put("email",email).put("password",password).put("data",JSONObject().put("display_name",name)))
    }
    suspend fun recover(email:String){
        call("/auth/v1/recover?redirect_to=https%3A%2F%2Fdct-cinema.github.io%2F",body=JSONObject().put("email",email))
    }
    suspend fun logout(token:String){call("/auth/v1/logout?scope=local",token,JSONObject())}
    private fun enc(v:String)=URLEncoder.encode(v,"UTF-8")
    suspend fun search(s:Session,query:String):List<MovieHit>{
        val j=JSONObject(call("/functions/v1/tmdb-search",s.token,JSONObject().put("query",query)))
        val a=j.optJSONArray("results")?:JSONArray()
        val genres=mapOf(28 to "Action",12 to "Adventure",16 to "Animation",35 to "Comedy",80 to "Crime",18 to "Drama",14 to "Fantasy",27 to "Horror",10749 to "Romance",878 to "Sci-Fi",53 to "Thriller")
        return (0 until minOf(a.length(),6)).mapNotNull{i->
            val m=a.optJSONObject(i)?:return@mapNotNull null
            val title=m.string("title");if(title.isBlank())return@mapNotNull null
            val p=m.string("poster_path")
            val ids=m.optJSONArray("genre_ids")?:JSONArray()
            val g=(0 until ids.length()).mapNotNull{genres[ids.optInt(it)]}.firstOrNull().orEmpty()
            MovieHit(title,m.string("release_date").take(4),if(p.startsWith("/")&&!p.startsWith("//"))"https://image.tmdb.org/t/p/w342"+p else "",g)
        }
    }
    suspend fun save(s:Session,previous:Screening?,id:Long,draft:MovieDraft){
        val m=if(previous==null)JSONObject().put("id",id) else JSONObject(previous.raw)
        val changed=previous!=null&&!previous.title.equals(draft.title,true)
        m.put("title",draft.title).put("date",draft.date).put("fmt",draft.format).put("cin",draft.cinema)
            .put("rating",draft.rating?:JSONObject.NULL).put("masterpiece",draft.masterpiece)
            .put("price",draft.paid).put("disc",draft.original.subtract(draft.paid).setScale(2,RoundingMode.HALF_UP))
            .put("time",draft.time).put("seats",draft.seats).put("bookingId",draft.bookingId).put("ticketPlatform",draft.platform)
        if(draft.genre.isNotBlank())m.put("g",draft.genre) else if(changed||previous==null)m.put("g",JSONObject.NULL)
        if(draft.posterChanged||previous==null)m.put("img",draft.poster.takeIf{it.isNotBlank()}?:JSONObject.NULL)
        if(changed&&draft.poster.isBlank())listOf("c1","c2","em","tg").forEach{m.put(it,JSONObject.NULL)}
        val body=JSONObject().put("data",m).put("updated_at",Instant.now().toString())
        val response=if(previous==null){
            body.put("id",id).put("user_id",s.id)
            call("/rest/v1/movies",s.token,body,prefer="return=representation")
        }else{
            require(previous.id==id.toString())
            call("/rest/v1/movies?id=eq."+id+"&user_id=eq."+s.id+"&updated_at=eq."+enc(previous.updatedAt),s.token,body,"PATCH","return=representation")
        }
        if(JSONArray(response).length()!=1)throw IllegalStateException("Record changed elsewhere. Refresh before editing again.")
    }
    suspend fun saveReview(s:Session,f:Screening,review:JSONObject){
        val data=JSONObject(f.raw).put("review",review)
        val body=JSONObject().put("data",data).put("updated_at",Instant.now().toString())
        val response=call("/rest/v1/movies?id=eq."+f.id.toLong()+"&user_id=eq."+s.id+"&updated_at=eq."+enc(f.updatedAt),s.token,body,"PATCH","return=representation")
        if(JSONArray(response).length()!=1)throw IllegalStateException("Record changed elsewhere. Refresh before editing again.")
    }
    suspend fun delete(s:Session,f:Screening){
        val id=f.id.toLong()
        val n=call("/rest/v1/rpc/dct_delete_movies",s.token,JSONObject().put("p_ids",JSONArray().put(id))).trim().toIntOrNull()
        if(n==null||n<0)throw IllegalStateException("Deletion was not confirmed.")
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
            val rows = JSONArray(call("/rest/v1/movies?select=id,data,updated_at&user_id=eq."+s.id+"&order=id.asc&limit=200&offset="+offset,s.token))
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
                    raw.length<=750000&&raw.startsWith("data:image/")&&Regex("^data:image/(jpeg|png|webp);base64,",RegexOption.IGNORE_CASE).containsMatchIn(raw) -> raw
                    else -> ""
                }
                result[id]=Screening(id,m.string("title"),date,m.string("cin"),m.string("fmt"),poster,m.optBoolean("masterpiece",false),m.amount("price"),m.string("disc").toDoubleOrNull()?.takeIf{it.isFinite()},m.optBoolean("releaseEntry",false),m.amount("rating")?.takeIf{it>0&&it<=5},m.string("g"),m.string("time"),m.string("seats"),m.string("bookingId"),m.string("ticketPlatform"),m.toString(),row.getString("updated_at"))
            }
            if(rows.length()<200) break
            offset += rows.length()
        }
        return result.values.sortedWith(compareByDescending<Screening>{it.date}.thenByDescending{it.id.toLongOrNull() ?: 0L})
    }
}

class MainActivity : FragmentActivity() {
    private var reminderDestination by mutableStateOf<ReminderDestination?>(null)
    override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent);setIntent(intent);reminderDestination=ReminderDestination.parse(intent)}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reminderDestination=ReminderDestination.parse(intent)
        enableEdgeToEdge()
        setContent {
            val prefs=remember{getSharedPreferences("dct_appearance",MODE_PRIVATE)}
            var amoled by remember{mutableStateOf(prefs.getBoolean("amoled",false))}
            MaterialTheme(colorScheme=dctColorScheme(amoled),typography=DctTypography){
                CompositionLocalProvider(LocalContentColor provides DctInk){CinemaApp(amoled,reminderDestination,{reminderDestination=null}){value->amoled=value;prefs.edit().putBoolean("amoled",value).apply()}}
            }
        }
    }
}

@Composable private fun CinemaApp(amoled:Boolean,reminder:ReminderDestination?,consumeReminder:()->Unit,onAppearance:(Boolean)->Unit) {
    var session by remember { mutableStateOf<Session?>(null) }
    var films by remember { mutableStateOf<List<Screening>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Home") }
    var calendarDestination by remember { mutableStateOf<ReminderDestination?>(null) }
    var menu by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(YearMonth.now(ZoneId.of("Asia/Kolkata"))) }
    var details by remember { mutableStateOf<Screening?>(null) }
    var addMenu by remember { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }
    var settingsOpen by remember{mutableStateOf(false)}
    var profilePhoto by remember{mutableStateOf<String?>(null)}
    var profileOwner by remember{mutableStateOf<String?>(null)}
    var signoutConfirm by remember{mutableStateOf(false)}
    var editor by remember { mutableStateOf(false) }
    var scanOnOpen by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Screening?>(null) }
    var mutationBusy by remember { mutableStateOf(false) }
    var mutationError by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Screening?>(null) }
    var reviewTarget by remember { mutableStateOf<Screening?>(null) }
    val scope=rememberCoroutineScope()
    val thisContext=LocalContext.current
    val store=remember(thisContext){SessionStore(thisContext.applicationContext)}
    var restoring by remember{mutableStateOf(true)}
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
    LaunchedEffect(Unit){
        try{
            val stored=withContext(Dispatchers.IO){store.read()}
            if(stored!=null){
                val restored=Backend.renew(stored.second)
                if(restored.id!=stored.first)error("Account mismatch")
                withContext(Dispatchers.IO){store.save(restored)}
                session=restored;refresh(restored)
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){status="Could not restore your session. Sign in again."}
        finally{restoring=false}
    }
    val current=session
    LaunchedEffect(current){
        if(current!=null)while(kotlinx.coroutines.currentCoroutineContext().isActive){
            kotlinx.coroutines.delay(30000)
            if(session!==current)break
            if(current.expiresAt<=System.currentTimeMillis()/1000+120&&!busy&&!mutationBusy){
                try{
                    val generation=store.generation()
                    val next=Backend.renew(current.refreshToken)
                    if(next.id!=current.id)error("Account mismatch")
                    if(session===current){
                        withContext(Dispatchers.IO){store.save(next,generation)}
                        if(session===current){current.token=next.token;current.refreshToken=next.refreshToken;current.expiresAt=next.expiresAt}
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){
                    if(current.expiresAt<=System.currentTimeMillis()/1000&&session===current)status="Session renewal failed. Check your connection or sign in again."
                }
            }
        }
    }
    if(current==null){
        if(restoring){Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),verticalArrangement=Arrangement.Center){Text("DCT CINEMA",fontWeight=FontWeight.Bold,color=Lilac);Spacer(Modifier.height(16.dp));LinearProgressIndicator(Modifier.fillMaxWidth());Text("Restoring your account…",color=Muted)};return}
        AuthScreen(busy,status){email,password,mode,name ->
            if(!busy){
                busy=true;status=""
                scope.launch {
                    try {
                        if(mode=="register"){Backend.register(email,password,name);status="If registration is available for this address, check your email and confirm before signing in."}
                        else if(mode=="recover"){Backend.recover(email);status="If the account exists, a recovery email will be sent. Open the link to reset your password."}
                        else {
                            val s=Backend.signIn(email,password)
                            withContext(Dispatchers.IO){store.save(s)}
                            session=s;tab="Home";busy=false;refresh(s)
                        }
                    } catch(e:CancellationException){throw e}
                    catch(e:Exception){status=e.message?.takeIf{it.startsWith("Check your")||it.startsWith("Too many")||it.startsWith("Service")} ?: "Unable to connect. Try again."}
                    finally { if(session==null) busy=false }
                }
            }
        }
        return
    }
    LaunchedEffect(current.id,reminder,loaded){
        if(loaded&&reminder!=null){
            if(reminder.owner==current.id){calendarDestination=reminder;tab="Calendar"}
            consumeReminder()
        }
    }
    LaunchedEffect(current.id){profilePhoto=ProfilePhoto.load(thisContext,current.id);profileOwner=current.id}
    if(settingsOpen)key(current.id){NativeSettings(current,amoled,onAppearance,profilePhoto.takeIf{profileOwner==current.id},{profilePhoto=it;profileOwner=current.id},{refresh(current)},{settingsOpen=false},{settingsOpen=false;signoutConfirm=true})}
    if(signoutConfirm)AlertDialog(onDismissRequest={signoutConfirm=false},title={Text("Sign out?")},text={Text("Your cloud records remain saved. Local reminders on this device will be cancelled.")},confirmButton={TextButton(enabled=!busy&&!mutationBusy,onClick={signoutConfirm=false;settingsOpen=false;CalendarAlerts.cancelAccount(thisContext,current.id);store.clear();accountMenu=false;details=null;editor=false;deleteTarget=null;reviewTarget=null;calendarDestination=null;consumeReminder();session=null;films=emptyList();loaded=false;status="";tab="Home";scope.launch{try{Backend.logout(current.token)}catch(e:CancellationException){throw e}catch(_:Exception){}}}){Text("Sign out")}},dismissButton={TextButton(onClick={signoutConfirm=false}){Text("Cancel")}})
    val now=YearMonth.now(ZoneId.of("Asia/Kolkata"))
    fun openEditor(f:Screening?,scan:Boolean=false){if(busy||mutationBusy)return;details=null;addMenu=false;editTarget=f;scanOnOpen=scan;mutationError="";editor=true}
    fun mutationMessage(e:Exception)=e.message?.takeIf{it.startsWith("Record")||it.startsWith("Sign in")||it.startsWith("Access denied")||it.startsWith("Service")||it.startsWith("Too many")} ?: "The operation could not be confirmed. Refresh before retrying."
    fun mutate(work:suspend ()->Unit,onSuccess:()->Unit){
        if(busy||mutationBusy)return
        mutationBusy=true;mutationError=""
        scope.launch{
            try{
                work()
                if(session==current){
                    onSuccess()
                    mutationBusy=false
                    refresh(current)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(session==current)mutationError=mutationMessage(e)}
            finally{mutationBusy=false}
        }
    }
    val selectedDetails=details
    if(selectedDetails!=null) MovieDetails(selectedDetails,{details=null},{openEditor(selectedDetails)},{details=null;mutationError="";deleteTarget=selectedDetails},{details=null;mutationError="";reviewTarget=selectedDetails})
    reviewTarget?.let{f->key(f.id){NativeReview(f,mutationBusy,mutationError,{if(!mutationBusy)reviewTarget=null},{r->mutate({Backend.saveReview(current,f,r)},{reviewTarget=null})})}}
    val deleting=deleteTarget
    if(deleting!=null) AlertDialog(onDismissRequest={if(!mutationBusy)deleteTarget=null},title={Text("Delete screening?")},text={Column{Text("Delete "+deleting.title+" from your diary? This uses the existing cloud deletion markers.");if(mutationError.isNotBlank())Text(mutationError,color=DctDestructive,fontSize=12.sp)}},confirmButton={TextButton(enabled=!mutationBusy&&!busy,onClick={mutate({Backend.delete(current,deleting)},{deleteTarget=null;films=films.filter{it.id!=deleting.id};status="Screening deleted."})}){Text(if(mutationBusy)"Deleting…" else "Delete",color=DctDestructive)}},dismissButton={TextButton(enabled=!mutationBusy,onClick={deleteTarget=null}){Text("Cancel")}})
    if(editor) key(editTarget?.id?: "new"){
        MovieEditor(current,editTarget,period,mutationBusy,mutationError,scanOnOpen,{if(!mutationBusy){editor=false;editTarget=null;mutationError=""}},{draft,id->
            val previous=editTarget
            mutate({Backend.save(current,previous,id,draft)},{editor=false;editTarget=null;period=YearMonth.from(LocalDate.parse(draft.date));tab="Home";status="Saved to your account."})
        })
    }
    if(addMenu) AddScreeningSheet(enabled=!busy&&!mutationBusy,close={addMenu=false},scan={openEditor(null,true)},manual={openEditor(null)})
    var monthPicker by remember{mutableStateOf(false)}
    if(monthPicker)MonthChooser(period,{monthPicker=false},{p->period=p;monthPicker=false})
    Scaffold(modifier=Modifier.dctBackdrop(amoled),containerColor=Color.Transparent,contentColor=DctInk,
        contentWindowInsets=WindowInsets.safeDrawing,
        bottomBar={CinemaTabBar(tab,amoled,{item->if(item=="Add")addMenu=true else tab=item})}
    ){padding->
        Column(Modifier.fillMaxSize().padding(padding)){
            Surface(color=Color.Transparent,contentColor=DctInk){
                Column(Modifier.fillMaxWidth()){
                    Row(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=12.dp),verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.weight(1f)){
                            Row(Modifier.clickable(onClick={menu=true},role=Role.Button).semantics{contentDescription="Open Cinema Hub"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                val headerPhoto=profilePhoto.takeIf{profileOwner==current.id}
                                if(headerPhoto==null)CinemaEmblem(Modifier.size(40.dp)) else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(12.dp))){NativePosterImage(headerPhoto,"",Modifier.fillMaxSize())}
                                Column(Modifier.weight(1f,fill=false)){Text("DCT CINEMA",fontWeight=FontWeight.Normal,letterSpacing=2.2.sp,color=Muted,fontSize=11.sp,lineHeight=16.sp,maxLines=1);Text(if(tab=="Home")"Every film. Every memory." else tab,fontFamily=DctSerif,fontWeight=FontWeight.Normal,fontSize=if(tab=="Home")22.sp else 24.sp,lineHeight=if(tab=="Home")24.sp else 28.sp,color=DctInk,maxLines=if(tab=="Home")2 else 1,overflow=TextOverflow.Ellipsis)}
                            }
                            DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                                DropdownMenuItem(text={Text("Cinema Calendar")},onClick={menu=false;tab="Calendar"})
                                DropdownMenuItem(text={Text("Cinema Wrapped · Coming soon")},onClick={},enabled=false)
                            }
                        }
                        if(tab=="Home"){
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha=.06f)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(20.dp)).clickable(onClick={tab="Gift Cards"},role=Role.Button).semantics{contentDescription="Gift card vault"},contentAlignment=Alignment.Center){CinemaTabIcon("Gift Cards",DctInk,Modifier.size(20.dp))}
                            Spacer(Modifier.width(10.dp))
                        }
                        Box{
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(dctGlass(amoled)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(20.dp)).clickable(onClick={settingsOpen=true},role=Role.Button).semantics{contentDescription="Settings"},contentAlignment=Alignment.Center){CinemaSettingsIcon(DctInk,Modifier.size(20.dp))}
                            DropdownMenu(expanded=accountMenu,onDismissRequest={accountMenu=false}){
                                DropdownMenuItem(text={Text(current.email)},onClick={},enabled=false)
                                DropdownMenuItem(text={Text("Settings")},onClick={accountMenu=false;settingsOpen=true})
                                DropdownMenuItem(text={Text("Sign out")},enabled=!busy&&!mutationBusy,onClick={accountMenu=false;signoutConfirm=true})
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank())Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){Text(status,Modifier.weight(1f),color=Muted,fontSize=12.sp);TextButton(enabled=!busy,onClick={refresh(current)}){Text("Retry")}}
            if(!loaded&&!busy&&status.isBlank())TextButton(onClick={refresh(current)}){Text("Load diary")}
            if(loaded)Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal=16.dp)){
                key(tab){when(tab){
                    "Home"->Diary(films,period,now,{period=it},{refresh(current)},busy,{details=it},{addMenu=true},{tab="Gift Cards"})
                    "Masterpiece"->Masterpieces(films.filter{it.masterpiece},{details=it},{tab="Home"})
                    "Gift Cards"->key(current.id){NativeVault(current)}
                    "Calendar"->key(current.id){NativeCalendar(current,films,calendarDestination){calendarDestination=null}}
                    else->Insights(films,period,{period=it})
                }}
            }
        }
    }
}

@Composable private fun AuthScreen(busy:Boolean,status:String,submit:(String,String,String,String)->Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("signin") }
    var name by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val register=mode=="register"
    val recover=mode=="recover"
    val context=LocalContext.current
    val production=context.packageName=="com.dctcinema"
    val bg=MaterialTheme.colorScheme.background
    val amoled=bg==Color.Black
    val ink=Color(0xFFF5F4F7)
    val quiet=Color(0xFFA5A3B0)
    val edge=Color.White.copy(alpha=.12f)
    val shape=RoundedCornerShape(28.dp)
    fun changeMode(value:String){mode=value;password="";showPassword=false}
    BoxWithConstraints(Modifier.fillMaxSize().dctBackdrop(amoled).safeDrawingPadding().imePadding()){
        val viewport=maxHeight
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=viewport).padding(horizontal=20.dp,vertical=28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
            CinemaEmblem(Modifier.size(64.dp))
            Spacer(Modifier.height(20.dp))
            Text("DCT Cinema",fontFamily=DctSerif,fontWeight=FontWeight.Normal,fontSize=36.sp,lineHeight=40.sp,color=ink,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text("Every film. Every memory.",fontSize=14.sp,lineHeight=20.sp,color=quiet,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            Column(Modifier.widthIn(max=384.dp).fillMaxWidth().clip(shape).background(dctGlass(amoled,strong=true)).border(1.dp,edge,shape).padding(24.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(if(register)"Create your account" else if(recover)"Reset your password" else "Sign in",Modifier.testTag("auth-title"),fontWeight=FontWeight.SemiBold,fontSize=18.sp,lineHeight=28.sp,color=ink)
                if(register)DctAuthField("Your name",name,{name=it.take(80)},!busy,KeyboardType.Text,"Your name")
                DctAuthField("Email",email,{email=it.take(254)},!busy,KeyboardType.Email,"")
                if(!recover){
                    DctAuthField("Password",password,{password=it},!busy,KeyboardType.Password,if(register)"At least 8 characters" else "Your password",!showPassword,showPassword,{showPassword=!showPassword})
                }
                Spacer(Modifier.height(4.dp))
                Button(onClick={val secret=password;password="";showPassword=false;submit(email.trim(),secret,mode,name.trim())},
                    enabled=!busy&&email.contains("@")&&(recover||if(register)password.length>=8&&name.isNotBlank() else password.isNotEmpty()),
                    colors=ButtonDefaults.buttonColors(containerColor=ink,contentColor=Color(0xFF17151C),disabledContainerColor=ink.copy(alpha=.54f),disabledContentColor=Color(0xFF17151C).copy(alpha=.8f)),
                    shape=RoundedCornerShape(28.dp),modifier=Modifier.fillMaxWidth().height(48.dp).testTag("auth-submit")){
                    Text(if(busy)"Connecting securely…" else if(register)"Create account" else if(recover)"Send reset link" else "Sign in",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                }
                if(status.isNotBlank())Text(status,color=quiet,fontSize=12.sp,lineHeight=17.sp)
                if(mode=="signin"){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                        TextButton(enabled=!busy,onClick={changeMode("register")},contentPadding=PaddingValues(0.dp)){Text("Create account",fontSize=13.sp,color=quiet)}
                        TextButton(enabled=!busy,onClick={changeMode("recover")},contentPadding=PaddingValues(0.dp)){Text("Forgot password?",fontSize=13.sp,color=quiet)}
                    }
                }else TextButton(enabled=!busy,onClick={changeMode("signin")},modifier=Modifier.align(Alignment.CenterHorizontally),contentPadding=PaddingValues(0.dp)){Text("Back to sign in",fontSize=14.sp,color=quiet)}
            }
            Spacer(Modifier.height(24.dp))
            Text("Your diary, tickets and gift cards are private to your account.",Modifier.widthIn(max=384.dp),fontSize=12.sp,lineHeight=17.sp,color=quiet,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            if(production&&mode=="signin"){
                Spacer(Modifier.height(12.dp))
                // Preserve upgrade warnings without cluttering the main form.
                var showUpgrade by remember{mutableStateOf(false)}
                TextButton(onClick={showUpgrade=true}){Text("Updating from the previous app?",fontSize=12.sp,color=quiet)}
                if(showUpgrade)AlertDialog(onDismissRequest={showUpgrade=false},title={Text("Already use DCT Cinema?")},text={Text("Sign in with your existing account to load synced screenings and encrypted gift cards. Your vault password or recovery code is unchanged. You may need to enable fingerprint unlock again. Device-only preferences, unsynced records and old reminders are not automatically imported. Keep your existing backups.")},confirmButton={TextButton(onClick={showUpgrade=false}){Text("OK")}},dismissButton={TextButton(onClick={runCatching{context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://dct-cinema.github.io/")))}}){Text("Open web account")}})
            }
        }
    }
}

@Composable private fun DctAuthField(label:String,value:String,onValue:(String)->Unit,enabled:Boolean,type:KeyboardType,hint:String,hide:Boolean=false,shown:Boolean=false,toggle:(()->Unit)?=null){
    val quiet=Color(0xFFA5A3B0)
    val ink=Color(0xFFF5F4F7)
    val shape=RoundedCornerShape(24.dp)
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text(label,fontSize=12.sp,lineHeight=16.sp,letterSpacing=.6.sp,color=quiet,fontWeight=FontWeight.Medium)
        Row(Modifier.fillMaxWidth().height(44.dp).clip(shape).background(Color.White.copy(alpha=.06f)).border(1.dp,Color.White.copy(alpha=.12f),shape).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
            androidx.compose.foundation.text.BasicTextField(value=value,onValueChange=onValue,enabled=enabled,singleLine=true,
                modifier=Modifier.weight(1f).testTag("auth-field-"+label.lowercase(Locale.ROOT)).semantics{contentDescription=label},
                textStyle=androidx.compose.ui.text.TextStyle(color=ink,fontFamily=DctInter,fontSize=15.sp),
                cursorBrush=androidx.compose.ui.graphics.SolidColor(Lilac),
                keyboardOptions=KeyboardOptions(keyboardType=type,autoCorrectEnabled=false),
                visualTransformation=if(hide)PasswordVisualTransformation()else androidx.compose.ui.text.input.VisualTransformation.None,
                decorationBox={inner->Box{if(value.isEmpty()&&hint.isNotBlank())Text(hint,fontSize=15.sp,color=quiet.copy(alpha=.75f));inner()}})
            if(toggle!=null)Text(if(shown)"Hide"else"Show",Modifier.clickable(enabled=enabled,onClick=toggle).padding(start=8.dp,top=8.dp,bottom=8.dp),fontSize=12.sp,color=quiet)
        }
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
    val color=if(count>0) DctSuccess else if(count<0) DctDestructive else Muted
    Text((if(count>0)"↗ +" else if(count<0)"↘ " else "— ")+count+" vs "+label,Modifier.clip(RoundedCornerShape(99.dp)).background(color.copy(alpha=.15f)).padding(horizontal=9.dp,vertical=4.dp),fontSize=11.sp,lineHeight=14.sp,color=color,fontWeight=FontWeight.Medium)
}
@Composable private fun GlassPanel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp,Color.White.copy(alpha=.09f),RoundedCornerShape(23.dp)).padding(16.dp),content=content)
}
@Composable private fun SummaryCard(label:String,main:String,sub:String,comparison:Int,compareLabel:String,rows:List<Screening>,chips:List<Pair<String,String>>,annualLabel:String="",annualCompare:Int=0,annualCompareLabel:String=""){
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(28.dp)).padding(18.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
            Column(Modifier.weight(1f)){Text(label,fontSize=12.sp,color=Muted);Text(main,fontFamily=DctSerif,fontSize=if(sub.isBlank())54.sp else 36.sp,lineHeight=if(sub.isBlank())56.sp else 39.sp,fontWeight=FontWeight.Normal);if(sub.isNotBlank())Text(sub,fontSize=11.sp,color=Muted)}
            Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(4.dp)){Compare(comparison,compareLabel);if(annualLabel.isNotBlank()){Text(annualLabel,fontSize=11.sp,color=Muted);Compare(annualCompare,annualCompareLabel)}}
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){chips.forEach{pair->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha=.05f)).padding(horizontal=9.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(pair.first,fontSize=11.sp,lineHeight=14.sp,color=Muted);Text(pair.second,fontSize=14.sp,lineHeight=20.sp,maxLines=2,fontWeight=FontWeight.SemiBold,color=if(pair.first=="Saved") DctSuccess else DctInk)}
        }}
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Saved of original value",fontSize=10.sp,color=Muted);Text((savingFraction(rows)*100).toInt().toString()+"%",fontSize=10.sp,color=Muted)}
        Spacer(Modifier.height(5.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha=.10f))){Box(Modifier.fillMaxWidth(savingFraction(rows)).fillMaxHeight().background(DctSuccess))}
    }
}

@Composable private fun DiarySearch(query:String,onQuery:(String)->Unit){
    val shape=RoundedCornerShape(99.dp)
    Row(Modifier.fillMaxWidth().height(44.dp).clip(shape).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),shape).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Canvas(Modifier.size(18.dp)){val r=size.width*.30f;val center=androidx.compose.ui.geometry.Offset(r+1f,r+1f);drawCircle(Muted,r,center,style=Stroke(1.6.dp.toPx()));drawLine(Muted,androidx.compose.ui.geometry.Offset(center.x+r*.73f,center.y+r*.73f),androidx.compose.ui.geometry.Offset(size.width*.90f,size.height*.90f),1.6.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)}
        androidx.compose.foundation.text.BasicTextField(query,onQuery,singleLine=true,modifier=Modifier.weight(1f).testTag("diary-search").semantics{contentDescription="Search your diary"},textStyle=androidx.compose.ui.text.TextStyle(fontFamily=DctInter,color=DctInk,fontSize=15.sp,lineHeight=20.sp),cursorBrush=androidx.compose.ui.graphics.SolidColor(Lilac),decorationBox={inner->Box{if(query.isBlank())Text("Search your diary",fontSize=15.sp,lineHeight=20.sp,color=Muted);inner()}})
        if(query.isNotBlank())Box(Modifier.size(24.dp).clickable{onQuery("")},contentAlignment=Alignment.Center){Text("×",fontSize=20.sp,color=Muted)}
    }
}
@Composable internal fun Diary(all:List<Screening>,period:YearMonth,now:YearMonth,onPeriod:(YearMonth)->Unit,refresh:()->Unit,busy:Boolean,onDetails:(Screening)->Unit,onAdd:()->Unit,onVault:()->Unit){
    var query by remember { mutableStateOf("") }
    val pager=rememberPagerState(pageCount={2})
    val scope=rememberCoroutineScope()
    val homeScroll=rememberLazyListState()
    val yearScroll=rememberLazyListState()
    val monthScroll=rememberLazyListState(initialFirstVisibleItemIndex=(period.monthValue-3).coerceIn(0,11))
    val yr=yearRows(all,period.year)
    val mo=monthRows(all,period)
    val previous=period.minusMonths(1)
    val prevYear=yearRows(all,period.year-1)
    val shown=if(query.isBlank())mo else all.filter{listOf(it.title,it.cinema,it.format,it.date).any{v->v.contains(query.trim(),true)}}
    fun choose(p:YearMonth){onPeriod(p);query="";scope.launch{pager.animateScrollToPage(0);homeScroll.scrollToItem(0)}}
    LaunchedEffect(period){monthScroll.scrollToItem((period.monthValue-3).coerceIn(0,11))}
    LaunchedEffect(pager.settledPage){if(pager.settledPage==0)homeScroll.scrollToItem(0) else yearScroll.scrollToItem(0)}
    Column(Modifier.fillMaxSize()){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center){listOf("Monthly diary","Full year overview").forEachIndexed{i,label->
            val selected=pager.currentPage==i
            TextButton(onClick={scope.launch{pager.animateScrollToPage(i)}}){Text(label,fontSize=11.sp,fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal,color=if(selected)Lilac else Muted)}
        }}
        HorizontalPager(state=pager,pageSpacing=16.dp,verticalAlignment=Alignment.Top,modifier=Modifier.weight(1f).fillMaxWidth()){page->
            if(page==0)LazyColumn(state=homeScroll,modifier=Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=4.dp,bottom=24.dp)){
                item{DiarySearch(query,{query=it})}
                if(query.isBlank())item{Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Row(Modifier.height(42.dp).clip(RoundedCornerShape(99.dp)).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(99.dp)).padding(4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        Box(Modifier.size(32.dp).clickable(enabled=period.year>1900){choose(period.minusYears(1))},contentAlignment=Alignment.Center){Text("‹",fontSize=20.sp,color=DctInk)}
                        Text(period.year.toString(),Modifier.width(48.dp),fontSize=15.sp,fontWeight=FontWeight.SemiBold,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        Box(Modifier.size(32.dp).clickable(enabled=period.year<9999){choose(period.plusYears(1))},contentAlignment=Alignment.Center){Text("›",fontSize=20.sp,color=DctInk)}
                    }
                    Spacer(Modifier.weight(1f))
                    if(period!=now)TextButton(onClick={choose(now)},contentPadding=PaddingValues(horizontal=4.dp)){Text("Back to this month",fontSize=11.sp)}
                    TextButton(onClick=refresh,enabled=!busy,contentPadding=PaddingValues(horizontal=4.dp)){Text("↻",fontSize=18.sp)}
                }}
                if(query.isBlank())item{LazyRow(state=monthScroll,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    items((1..12).toList()){m->val p=YearMonth.of(period.year,m);val active=p==period
                        Column(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(if(active)DctInk else MaterialTheme.colorScheme.surface).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(16.dp)).clickable{choose(p)},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                            Text(p.format(monthShort),fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=if(active)Night else Muted)
                            Text(monthRows(yr,p).size.toString(),fontSize=12.sp,lineHeight=16.sp,color=if(active)Night else DctInk)
                        }
                    }
                }}
                if(query.isBlank())item{SummaryCard("Movies in "+period.format(monthLong),mo.size.toString(),"",mo.size-monthRows(all,previous).size,previous.format(monthShort),mo,listOf("Original" to compactMoney(original(mo)),"Saved" to compactMoney(saved(mo)),"Paid" to compactMoney(paid(mo))),yr.size.toString()+" in "+period.year,yr.size-prevYear.size,(period.year-1).toString())}
                if(query.isBlank()&&yr.any{it.legacy})item{Text("Includes "+yr.count{it.legacy}+" previously imported diary entries with release dates.",fontSize=10.sp,color=Muted)}
                item{Row(verticalAlignment=Alignment.CenterVertically){Text(if(query.isBlank())period.format(monthLong)+" visits" else "Search results",fontSize=18.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));if(query.isBlank())Box(Modifier.height(36.dp).clip(RoundedCornerShape(99.dp)).background(DctAmber).clickable(onClick=onAdd).padding(horizontal=14.dp),contentAlignment=Alignment.Center){Text("＋ Add movie",fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=Night)}}}
                if(shown.isEmpty())item{GlassPanel{Text(if(query.isBlank())"No screenings this month" else "No matching screenings",fontWeight=FontWeight.Bold);Text("Scan a ticket or add one manually.",color=Muted,fontSize=12.sp)}}
                items(shown,key={it.id}){FilmCard(it){onDetails(it)}}
                if(query.isBlank())item{GlassPanel(Modifier.clickable(onClick=onVault)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("▣  Gift card vault",fontWeight=FontWeight.Bold);Text("›",color=Lilac)}}}
            }
            else LazyColumn(state=yearScroll,modifier=Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=4.dp,bottom=24.dp)){
                item{Row(verticalAlignment=Alignment.CenterVertically){TextButton(enabled=period.year>1900,onClick={onPeriod(period.minusYears(1))}){Text("‹")};Text(period.year.toString(),fontSize=29.sp,fontWeight=FontWeight.ExtraBold);TextButton(enabled=period.year<9999,onClick={onPeriod(period.plusYears(1))}){Text("›")};Spacer(Modifier.weight(1f));TextButton(onClick={choose(now)}){Text("Today",fontSize=12.sp)}}}
                item{SummaryCard(period.year.toString()+" · January – December",compactMoney(paid(yr)),"total paid",yr.size-prevYear.size,(period.year-1).toString(),yr,listOf("Movies" to yr.size.toString(),"Saved" to compactMoney(saved(yr)),"Original" to compactMoney(original(yr))))}
                item{Text("Full year breakdown",fontSize=20.sp,fontWeight=FontWeight.Bold)}
                items((1..12).toList()){m->val p=YearMonth.of(period.year,m);val rows=monthRows(yr,p)
                    GlassPanel(Modifier.clickable{choose(p)}){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(p.format(monthLong),fontWeight=FontWeight.Bold);Text(rows.size.toString()+" movies",fontSize=11.sp,color=Muted)};Column(horizontalAlignment=Alignment.End){Text(compactMoney(paid(rows)),fontWeight=FontWeight.Bold,color=Lilac);Text("Saved "+compactMoney(saved(rows)),fontSize=10.sp,color=DctSuccess)};Spacer(Modifier.width(8.dp));Text("›",color=Muted)}
                    }
                }
            }
        }
    }
}
@Composable private fun Poster(f:Screening,modifier:Modifier=Modifier){
    Box(modifier.clip(RoundedCornerShape(11.dp)).background(Color(0xFF30264D)),contentAlignment=Alignment.Center){
        Text("◉",fontSize=24.sp,color=Lilac)
        if(f.poster.isNotBlank())NativePosterImage(f.poster,f.title+" poster",Modifier.fillMaxSize())
    }
}
@Composable private fun Rating(f:Screening){
    f.rating?.let{Text("★ "+String.format(Locale.US,"%.1f",it),fontSize=11.sp,color=Color(0xFFF0D08A),fontWeight=FontWeight.Bold)}
}
@Composable private fun FilmCard(f:Screening,onClick:()->Unit){
    val shape=RoundedCornerShape(16.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),shape).clickable(onClick=onClick)){
        val compact=maxWidth<=328.dp
        Row(Modifier.fillMaxWidth().padding(start=10.dp,top=10.dp,end=16.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(compact)9.dp else 12.dp)){
            Poster(f,Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)){
                Text(f.title,fontWeight=FontWeight.SemiBold,fontSize=if(compact)14.sp else 16.sp,lineHeight=21.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(listOf(f.cinema,f.format).filter{it.isNotBlank()}.joinToString(" · ").ifBlank{"Cinema not set"},color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(readableDate(f.date)+(if(f.legacy)" · Imported date" else "")+(if(f.time.isNotBlank())" · "+f.time else ""),color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(f.rating!=null||f.masterpiece)Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Rating(f)
                    if(f.masterpiece)Text("♛ Masterpiece",color=Color(0xFFEAB66C),fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.widthIn(max=100.dp),horizontalAlignment=Alignment.End){
                Text(compactMoney(f.paid?:0.0),fontSize=16.sp,lineHeight=21.sp,color=DctInk,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                if((f.saved?:0.0)>0)Text("saved "+compactMoney(f.saved?:0.0),fontSize=11.sp,lineHeight=15.sp,color=DctSuccess,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable internal fun Masterpieces(films:List<Screening>,onDetails:(Screening)->Unit,onBrowse:()->Unit){
    var filter by remember{mutableStateOf("All")}
    val genres=films.filter{it.genre.isNotBlank()}.groupingBy{it.genre}.eachCount().toList().sortedByDescending{it.second}.take(3)
    val shown=when(filter){"All"->films;"Highest Rated"->films.sortedByDescending{it.rating?:0.0};else->films.filter{it.genre==filter}}
    LazyVerticalGrid(columns=GridCells.Fixed(3),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item(span={GridItemSpan(maxLineSpan)}){GlassPanel{
            val gold=Color(0xFFE8C881)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                Text("✦  PERSONAL COLLECTION",fontSize=10.sp,lineHeight=14.sp,color=gold,letterSpacing=.8.sp)
                Text("VIP VAULT",Modifier.clip(RoundedCornerShape(99.dp)).background(gold.copy(alpha=.12f)).padding(horizontal=9.dp,vertical=4.dp),fontSize=10.sp,color=gold,fontWeight=FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text("Masterpiece",fontFamily=DctSerif,fontSize=36.sp,lineHeight=37.44.sp,letterSpacing=(-.75).sp,fontWeight=FontWeight.Normal,color=Color.White)
            Text("Your personal collection · chosen by you",fontSize=12.sp,lineHeight=18.sp,color=Muted)
            Spacer(Modifier.height(16.dp))
            val shape=RoundedCornerShape(20.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(Brush.horizontalGradient(listOf(gold.copy(alpha=.075f),gold.copy(alpha=.02f)))).border(1.dp,gold.copy(alpha=.31f),shape).padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(gold.copy(alpha=.07f)).border(1.dp,gold.copy(alpha=.27f),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){Text("☆",fontSize=27.sp,color=gold)}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Total Masterpieces",fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=gold);Text("Films chosen by you",fontSize=11.sp,lineHeight=15.sp,color=Muted)}
                Text(films.size.toString(),fontFamily=DctSerif,fontSize=44.sp,lineHeight=44.sp,color=Color(0xFFF1D493))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha=.18f)).padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("Masterpiece Savings",fontSize=12.sp,color=DctInk);Text(compactMoney(saved(films))+" Saved",fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=DctSuccess)}
        }}
        item(span={GridItemSpan(maxLineSpan)}){LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp),contentPadding=PaddingValues(vertical=2.dp)){
            items(listOf("All")+genres.map{it.first}+listOf("Highest Rated")){g->
                val active=filter==g
                val shape=RoundedCornerShape(99.dp)
                val label=when(g){"All"->"All ("+films.size+")";"Highest Rated"->g;else->g+" ("+(genres.firstOrNull{it.first==g}?.second?:0)+")"}
                Row(Modifier.clip(shape).background(if(active)Color.White.copy(alpha=.16f) else Color.White.copy(alpha=.055f)).border(1.dp,Color.White.copy(alpha=if(active).20f else .08f),shape).clickable(role=Role.Button){filter=g}.semantics{selected=active}.padding(horizontal=14.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(if(g=="All")"✦" else if(g=="Highest Rated")"★" else "▣",fontSize=14.sp,color=if(active)DctInk else Muted)
                    Text(label,fontSize=12.sp,lineHeight=16.sp,color=if(active)DctInk else Muted)
                }
            }
        }}
        if(shown.isEmpty())item(span={GridItemSpan(maxLineSpan)}){GlassPanel{Text("Your Masterpiece shelf is empty",fontWeight=FontWeight.Bold);Text("Only films you choose belong here.",color=Muted,fontSize=12.sp)}}
        items(shown,key={it.id}){f->Column(Modifier.fillMaxWidth().clickable{onDetails(f)}){
            Poster(f,Modifier.fillMaxWidth().aspectRatio(2f/3f));Spacer(Modifier.height(5.dp))
            Text(f.title,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(f.genre.isNotBlank())Text(f.genre,color=Lilac,fontSize=10.sp,maxLines=1)
            Text(readableDate(f.date),fontSize=9.sp,color=Muted);Rating(f)
        }}
        item(span={GridItemSpan(maxLineSpan)}){GlassPanel{
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha=.08f)),contentAlignment=Alignment.Center){Text("＋",fontSize=24.sp,color=Lilac)}
                Text("Your personal hall of fame",fontWeight=FontWeight.Bold,fontSize=16.sp)
                Text("Only films you choose belong in this collection. Your rating stays personal.",fontSize=12.sp,color=Muted,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                TextButton(onClick=onBrowse){Text("Browse All Screenings",fontSize=12.sp)}
            }
        }}
    }
}
@Composable private fun MovieDetails(f:Screening,onClose:()->Unit,onEdit:()->Unit,onDelete:()->Unit,onReview:()->Unit){
    AlertDialog(onDismissRequest=onClose,title={Text(f.title)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){Poster(f,Modifier.width(77.dp).height(115.dp));Column(Modifier.padding(start=12.dp)){Text(readableDate(f.date));Text(f.cinema,color=Muted);Text(listOf(f.genre,f.format).filter{it.isNotBlank()}.joinToString(" · "),fontSize=12.sp,color=Lilac);Rating(f)}}
            HorizontalDivider()
            listOf("Booking Paid" to compactMoney(f.paid?:0.0),"Original Ticket" to compactMoney((f.paid?:0.0)+(f.saved?:0.0)),"You saved" to compactMoney(f.saved?:0.0),"Show time" to f.time,"Seat(s)" to f.seats,"Platform" to f.platform,"Booking ID" to f.bookingId).filter{it.second.isNotBlank()}.forEach{(k,v)->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(k,color=Muted,fontSize=12.sp);Text(v,fontSize=12.sp,modifier=Modifier.padding(start=10.dp))}}
            OutlinedButton(onClick=onEdit,modifier=Modifier.fillMaxWidth()){Text("Edit movie / Masterpiece")}
            OutlinedButton(onClick=onReview,modifier=Modifier.fillMaxWidth()){Text(if((JSONObject(f.raw).optJSONObject("review")?.optDouble("overall",0.0)?:0.0)>0)"Open / edit review" else "Write a review")}
            TextButton(onClick=onDelete,modifier=Modifier.fillMaxWidth()){Text("Delete movie",color=DctDestructive)}
        }
    },confirmButton={TextButton(onClick=onClose){Text("Close")}})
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
        item{Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("YOUR CINEMA, IN NUMBERS",Modifier.weight(1f),fontSize=10.sp,lineHeight=14.sp,color=Muted,letterSpacing=.7.sp);Row(Modifier.clip(RoundedCornerShape(99.dp)).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black,true)).padding(4.dp)){listOf(period.year.toString(), "All Time").forEachIndexed{i,label->val selected=if(i==0)!allTime else allTime;Box(Modifier.clip(RoundedCornerShape(99.dp)).background(if(selected)Color.White.copy(alpha=.12f)else Color.Transparent).clickable{allTime=i==1}.padding(horizontal=10.dp,vertical=7.dp),contentAlignment=Alignment.Center){Text(label,fontSize=11.sp,color=if(selected)DctInk else Muted)}}}};Spacer(Modifier.height(12.dp));Text("Insights",fontFamily=DctSerif,fontSize=36.sp,lineHeight=40.sp,fontWeight=FontWeight.Normal)}
        item{Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            Text("Viewing year",fontSize=12.sp,color=Muted)
            Box{
                Box(Modifier.height(36.dp).widthIn(min=92.dp).clip(RoundedCornerShape(12.dp)).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(12.dp)).clickable{yearMenu=true}.padding(horizontal=12.dp),contentAlignment=Alignment.Center){Text(period.year.toString()+" ▾",fontSize=13.sp,color=DctInk)}
                DropdownMenu(expanded=yearMenu,onDismissRequest={yearMenu=false}){years.forEach{y->DropdownMenuItem(text={Text(y.toString())},onClick={onPeriod(period.withYear(y));allTime=false;yearMenu=false})}}
            }
        }}
        item{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MiniStat("Screenings",films.size.toString(),Modifier.weight(1f));MiniStat("Total paid",compactMoney(paid(films)),Modifier.weight(1f))};Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MiniStat("Total saved",compactMoney(saved(films)),Modifier.weight(1f));MiniStat("Average ticket",compactMoney(if(films.isEmpty())0.0 else paid(films)/films.size),Modifier.weight(1f))}}}
        if(films.isNotEmpty())item{GlassPanel{
            val top=genres.firstOrNull()
            val count=top?.second?.size?:0
            val percentage=kotlin.math.round(100.0*count/films.size).toInt()
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("TOP GENRE "+if(allTime)"ALL TIME" else period.year.toString(),fontSize=10.sp,color=Lilac,fontWeight=FontWeight.SemiBold,letterSpacing=.5.sp);Text("Peak Craving",Modifier.clip(RoundedCornerShape(99.dp)).background(DctAmber.copy(alpha=.15f)).padding(horizontal=8.dp,vertical=4.dp),fontSize=10.sp,color=DctAmber)}
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom){Text(top?.first?:"No genre",Modifier.weight(1f),fontFamily=DctSerif,fontSize=34.sp,lineHeight=38.sp,color=Lilac);Column(horizontalAlignment=Alignment.End){Text(percentage.toString()+"%",fontSize=20.sp,fontWeight=FontWeight.Bold);Text("of total films",fontSize=10.sp,color=Muted)}}
            Spacer(Modifier.height(6.dp));Text(count.toString()+" of "+films.size+" screenings in your diary",fontSize=12.sp,lineHeight=16.sp,color=Muted)
            Spacer(Modifier.height(10.dp));Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)).background(Color.White.copy(alpha=.08f))){Box(Modifier.fillMaxWidth(count.toFloat()/films.size).fillMaxHeight().background(Brush.horizontalGradient(listOf(Lilac,DctSuccess))))}
        }}
        item{GlassPanel{Text("Movies Per Month",fontWeight=FontWeight.Bold);Spacer(Modifier.height(12.dp));Row(Modifier.fillMaxWidth().height(108.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.Bottom){counts.forEachIndexed{i,n->Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){Box(Modifier.height(88.dp),contentAlignment=Alignment.BottomCenter){Column(horizontalAlignment=Alignment.CenterHorizontally){Text(n.toString(),fontSize=9.sp,lineHeight=12.sp,color=Muted);Box(Modifier.width(12.dp).height((if(n==0)3f else 64f*n/max).dp).clip(RoundedCornerShape(4.dp)).background(Lilac))}};Spacer(Modifier.height(4.dp));Text("JFMAMJJASOND"[i].toString(),fontSize=9.sp,lineHeight=12.sp,color=Muted)}}}}}
        listOf("Genres Breakdown" to genres,"Cinemas" to cinemas,"Viewing formats" to formats).forEach{(title,groups)->if(groups.isNotEmpty())item{GlassPanel{Text(title,fontSize=18.sp,fontWeight=FontWeight.Bold);groups.forEach{(name,rows)->Spacer(Modifier.height(12.dp));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(name,fontSize=12.sp,modifier=Modifier.weight(1f));Text(rows.size.toString()+" · "+kotlin.math.round(100.0*rows.size/films.size).toInt()+"% · "+compactMoney(paid(rows)),fontSize=10.sp,color=Muted)};LinearProgressIndicator(progress={rows.size.toFloat()/groups.first().second.size},modifier=Modifier.fillMaxWidth().padding(top=5.dp).height(5.dp).clip(RoundedCornerShape(4.dp)),color=Lilac,trackColor=Color.White.copy(alpha=.08f))}}}}
    }
}
@Composable private fun MiniStat(label:String,value:String,modifier:Modifier){
    Column(modifier.clip(RoundedCornerShape(23.dp)).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(23.dp)).padding(15.dp)){Text(label,color=Muted,fontSize=12.sp,lineHeight=16.sp);Spacer(Modifier.height(4.dp));Text(value,color=DctInk,fontSize=22.sp,lineHeight=27.sp,fontWeight=FontWeight.SemiBold,maxLines=2)}
}

internal data class MovieHit(val title:String,val year:String,val poster:String,val genre:String)
internal data class MovieDraft(val title:String,val date:String,val cinema:String,val format:String,val poster:String,val posterChanged:Boolean,val genre:String,val rating:Double?,val masterpiece:Boolean,val original:BigDecimal,val paid:BigDecimal,val time:String,val seats:String,val bookingId:String,val platform:String)
private val formatsList=listOf("Standard","IMAX","Premium","4DX","Dolby","Recliner")
private val genresList=listOf("Action","Adventure","Animation","Comedy","Crime","Drama","Fantasy","Horror","Romance","Sci-Fi","Thriller","Biopic","Other")
@Composable private fun MovieEditor(session:Session,previous:Screening?,period:YearMonth,busy:Boolean,serverError:String,scanOnOpen:Boolean,onClose:()->Unit,onSave:(MovieDraft,Long)->Unit){
    val scope=rememberCoroutineScope()
    val id=remember{previous?.id?.toLongOrNull()?:System.currentTimeMillis()}
    var title by remember{mutableStateOf(previous?.title.orEmpty())}
    var date by remember{mutableStateOf(previous?.date?:if(period==YearMonth.now(ZoneId.of("Asia/Kolkata")))LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()else period.atDay(1).toString())}
    var cinema by remember{mutableStateOf(previous?.cinema.orEmpty())}
    var format by remember{mutableStateOf(previous?.format?.ifBlank{"Standard"}?:"Standard")}
    var genre by remember{mutableStateOf(previous?.genre.orEmpty())}
    var rating by remember{mutableStateOf(previous?.rating)}
    var masterpiece by remember{mutableStateOf(previous?.masterpiece?:false)}
    var originalText by remember{mutableStateOf(previous?.let{BigDecimal.valueOf((it.paid?:0.0)+(it.saved?:0.0)).setScale(2,RoundingMode.HALF_UP).toPlainString()}.orEmpty())}
    var paidText by remember{mutableStateOf(previous?.paid?.toString().orEmpty())}
    var time by remember{mutableStateOf(previous?.time.orEmpty())}
    var seats by remember{mutableStateOf(previous?.seats.orEmpty())}
    var booking by remember{mutableStateOf(previous?.bookingId.orEmpty())}
    var platform by remember{mutableStateOf(previous?.platform.orEmpty())}
    var poster by remember{mutableStateOf(previous?.poster.orEmpty())}
    var posterChanged by remember{mutableStateOf(false)}
    var hits by remember{mutableStateOf<List<MovieHit>>(emptyList())}
    var searching by remember{mutableStateOf(false)}
    var searchMessage by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    val context=LocalContext.current
    var posterLoading by remember{mutableStateOf(false)}
    var posterMessage by remember{mutableStateOf("")}
    val posterPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&!busy&&!posterLoading){posterLoading=true;scope.launch{try{poster=NativePoster.read(context,uri);posterChanged=true;posterMessage="Custom poster selected."}catch(e:CancellationException){throw e}catch(e:Exception){posterMessage="Could not open the image. Use a supported image under 10 MB."}finally{posterLoading=false}}}
    }
    var scanning by remember{mutableStateOf(false)}
    var scanMessage by remember{mutableStateOf("")}
    var scanned by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&!busy&&!scanning){
            scanning=true;scanMessage="Reading ticket on your device…"
            scope.launch{
                try{
                    val t=NativeTicketScanner.read(context,uri)
                    if(t.fieldsCount()==0){scanMessage="No reliable ticket fields found. Try a clearer file or enter the details manually."}
                    else{
                        scanned=true
                        t.title?.let{if(!it.equals(title,true)){poster="";posterChanged=true;genre=""};title=it.take(80)}
                        t.cinema?.let{cinema=it.take(80)}
                        t.format?.let{format=it}
                        t.date?.let{date=it}
                        t.time?.let{time=it}
                        t.seats?.let{seats=it.take(80)}
                        t.bookingId?.let{booking=it.take(100)}
                        t.platform?.let{platform=it}
                        t.original?.let{originalText=it.toPlainString()}
                        t.paid?.let{paidText=it.toPlainString()}
                        scanMessage="Read "+t.fieldsCount()+" fields. Verify every field and choose the correct poster before saving."
                        val q=t.title
                        if(q!=null){
                            searching=true;hits=emptyList()
                            try{val matches=Backend.search(session,q);if(title==q.take(80)){hits=matches;searchMessage=if(matches.isEmpty())"No poster matches." else "Choose the correct film and poster."}}
                            catch(e:CancellationException){throw e}catch(e:Exception){searchMessage="Poster search unavailable. Try manually."}
                            finally{searching=false}
                        }
                    }
                }catch(e:CancellationException){throw e}
                catch(e:Exception){scanMessage="Could not scan this file. Try a clear image or a PDF under 20 MB."}
                finally{scanning=false}
            }
        }
    }
    LaunchedEffect(Unit){if(scanOnOpen)picker.launch(arrayOf("image/*","application/pdf"))}
    val o=originalText.toBigDecimalOrNull()
    val p=paidText.ifBlank{"0"}.toBigDecimalOrNull()
    val scroll=rememberScrollState()
    AlertDialog(onDismissRequest={if(!busy)onClose()},title={Text(if(previous==null)"Add a screening" else "Edit screening")},text={
        Column(Modifier.fillMaxWidth().heightIn(max=540.dp).verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(10.dp)){
            OutlinedButton(enabled=!busy&&!scanning&&!searching,onClick={picker.launch(arrayOf("image/*","application/pdf"))},modifier=Modifier.fillMaxWidth()){Text(if(scanning)"Scanning…"else"Upload Ticket / Scan Now")}
            if(scanMessage.isNotBlank())Text(scanMessage,fontSize=11.sp,color=Muted)
            Text("MOVIE TITLE",fontSize=10.sp,color=Lilac)
            EditorField("Movie title",title,{title=it.take(80);hits=emptyList()},busy)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                if(poster.isNotBlank())NativePosterImage(poster,"Selected poster",Modifier.width(61.dp).height(91.dp).clip(RoundedCornerShape(8.dp)))
                TextButton(enabled=!busy&&!searching&&title.trim().length>=2,onClick={
                    val q=title.trim();searching=true;searchMessage="";hits=emptyList()
                    scope.launch{try{val result=Backend.search(session,q);if(title.trim()==q){hits=result;searchMessage=if(result.isEmpty())"No movie matches. Enter details manually." else "Choose the correct film."}}catch(e:CancellationException){throw e}catch(e:Exception){searchMessage="Poster search unavailable. You can still enter details manually."}finally{searching=false}}
                }){Text(if(searching)"Searching…"else"Find movie / poster")}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){TextButton(enabled=!busy&&!posterLoading&&!scanning,onClick={posterPicker.launch(arrayOf("image/*"))}){Text(if(posterLoading)"Loading…" else "Choose Poster")};if(poster.isNotBlank())TextButton(enabled=!busy&&!posterLoading&&!scanning,onClick={poster="";posterChanged=true}){Text("Remove poster")}}
            if(posterMessage.isNotBlank())Text(posterMessage,fontSize=11.sp,color=Muted)
            if(searchMessage.isNotBlank())Text(searchMessage,fontSize=11.sp,color=Muted)
            hits.forEach{hit->Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface).clickable(enabled=!busy){title=hit.title;poster=hit.poster;posterChanged=true;if(hit.genre.isNotBlank())genre=hit.genre;hits=emptyList();searchMessage=""}.padding(7.dp),verticalAlignment=Alignment.CenterVertically){
                if(hit.poster.isNotBlank())AsyncImage(model=hit.poster,contentDescription=null,modifier=Modifier.width(34.dp).height(51.dp),contentScale=ContentScale.Crop)
                Column(Modifier.padding(start=8.dp)){Text(hit.title,fontSize=13.sp);Text(hit.year,fontSize=11.sp,color=Muted)}
            }}
            Text("PROJECTION FORMAT",fontSize=10.sp,color=Lilac)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(5.dp)){items((formatsList+format).distinct()){v->FilterChip(selected=v==format,enabled=!busy,onClick={format=v},label={Text(if(v=="Standard")"Digital"else v,fontSize=11.sp)})}}
            EditorField("Cinema auditorium",cinema,{cinema=it.take(80)},busy)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){items(listOf("PVR IMAX","Inox Luxe","Cinepolis VIP")){v->AssistChip(enabled=!busy,onClick={cinema=v},label={Text(v,fontSize=10.sp)})}}
            EditorField("Date watched (YYYY-MM-DD)",date,{date=it.take(10)},busy)
            EditorField("Show time (HH:mm)",time,{time=it.take(5)},busy)
            EditorField("Seat(s)",seats,{seats=it.take(80)},busy)
            EditorField("Booking ID / Reference",booking,{booking=it.take(100)},busy)
            EditorField("Ticket platform",platform,{platform=it.take(60)},busy)
            Text("TICKET ECONOMICS",fontSize=10.sp,color=Lilac)
            EditorField("Original ticket price (₹)",originalText,{originalText=it.take(14)},busy,true)
            EditorField("Actual paid (₹)",paidText,{paidText=it.take(14)},busy,true)
            if(o!=null&&p!=null)Text("Your savings: "+compactMoney(o.subtract(p).toDouble()),color=DctSuccess,fontWeight=FontWeight.Bold)
            Text("GENRE",fontSize=10.sp,color=Lilac)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){items((listOf("")+genresList+genre).distinct()){g->FilterChip(selected=g==genre,enabled=!busy,onClick={genre=g},label={Text(g.ifBlank{"Auto / unset"},fontSize=11.sp)})}}
            Text("PERSONAL RATING · "+(rating?.let{String.format(Locale.US,"%.1f / 5.0",it)}?:"Not rated"),fontSize=10.sp,color=Lilac)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){items((0..10).toList()){n->FilterChip(selected=if(n==0)rating==null else rating==n/2.0,enabled=!busy,onClick={rating=if(n==0)null else n/2.0},label={Text(if(n==0)"None"else (n/2.0).toString(),fontSize=11.sp)})}}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Masterpiece Vault",fontWeight=FontWeight.Bold);Text("Pin to your personal collection",fontSize=11.sp,color=Muted)};Switch(checked=masterpiece,onCheckedChange={masterpiece=it},enabled=!busy)}
            if(error.isNotBlank()||serverError.isNotBlank())Text(error.ifBlank{serverError},color=DctDestructive,fontSize=12.sp)
            Text("Beta: changes are saved directly to your signed-in cloud account. No offline write queue.",fontSize=10.sp,color=Muted)
        }
    },confirmButton={TextButton(enabled=!busy&&!scanning&&!posterLoading,onClick={
        error=when{
            scanned&&paidText.isBlank()->"Enter actual amount paid (use 0 only if free)."
            title.isBlank()->"Enter the movie name."
            runCatching{LocalDate.parse(date)}.isFailure->"Enter a valid date (YYYY-MM-DD)."
            time.isNotBlank()&&!Regex("^(?:[01][0-9]|2[0-3]):[0-5][0-9]$").matches(time)->"Enter a valid 24-hour show time."
            o==null||o.signum()<0||o>BigDecimal("10000000")->"Enter a valid original ticket price."
            p==null||p.signum()<0||p>BigDecimal("10000000")->"Enter a valid actual amount paid."
            else->""
        }
        if(error.isBlank()&&o!=null&&p!=null)onSave(MovieDraft(title.trim(),date,cinema.trim(),format,poster,posterChanged,genre,rating,masterpiece,o.setScale(2,RoundingMode.HALF_UP),p.setScale(2,RoundingMode.HALF_UP),time,seats.trim(),booking.trim(),platform.trim()),id)
    }){Text(if(busy)"Saving…"else if(previous==null)"Log & Add Movie"else"Save Changes")}},dismissButton={TextButton(enabled=!busy,onClick=onClose){Text("Cancel")}})
}
@Composable private fun EditorField(label:String,value:String,onChange:(String)->Unit,busy:Boolean,numeric:Boolean=false){
    OutlinedTextField(value,onChange,label={Text(label)},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth(),keyboardOptions=KeyboardOptions(keyboardType=if(numeric)KeyboardType.Decimal else KeyboardType.Text))
}

@Composable private fun CinemaEmblem(modifier:Modifier){
    // Native drawing of the website's 64-unit filmstrip mark and gradient outline.
    val gradient=Brush.linearGradient(0f to Color(0xFFA78BFA),.55f to Color(0xFF60A5FA),1f to Color(0xFFF472B6))
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center){
        Canvas(Modifier.fillMaxSize()){
            val u=size.width/64f
            val v=size.height/64f
            val corner=androidx.compose.ui.geometry.CornerRadius(16*u,16*v)
            val top=androidx.compose.ui.geometry.Offset(2*u,2*v)
            val bounds=androidx.compose.ui.geometry.Size(60*u,60*v)
            drawRoundRect(Color(0xFF14141F),topLeft=top,size=bounds,cornerRadius=corner)
            drawRoundRect(gradient,topLeft=top,size=bounds,cornerRadius=corner,style=Stroke(2*u))
            for(y in listOf(10f,22f,34f,46f))for(x in listOf(7f,52f)){
                drawRoundRect(Color.White.copy(alpha=.22f),topLeft=androidx.compose.ui.geometry.Offset(x*u,y*v),size=androidx.compose.ui.geometry.Size(5*u,7*v),cornerRadius=androidx.compose.ui.geometry.CornerRadius(1.5f*u,1.5f*v))
            }
        }
        Text("DT",style=androidx.compose.ui.text.TextStyle(brush=gradient,fontFamily=DctInter,fontSize=(maxWidth.value*24f/64f).sp,fontWeight=FontWeight.ExtraBold,letterSpacing=(-maxWidth.value/64f).sp))
    }
}
@Composable private fun CinemaSettingsIcon(color:Color,modifier:Modifier){
    Canvas(modifier){
        val r=size.minDimension/2f
        val cx=size.width/2f;val cy=size.height/2f
        val path=androidx.compose.ui.graphics.Path()
        // Eight teeth and an open center, drawn at native vector resolution.
        for(i in 0 until 32){
            val angle=(i*2.0*Math.PI/32.0)-Math.PI/2
            val radius=r*(if(i%4==1||i%4==2).91f else .68f)
            val x=cx+kotlin.math.cos(angle).toFloat()*radius
            val y=cy+kotlin.math.sin(angle).toFloat()*radius
            if(i==0)path.moveTo(x,y)else path.lineTo(x,y)
        }
        path.close()
        drawPath(path,color,style=Stroke(1.45.dp.toPx(),join=androidx.compose.ui.graphics.StrokeJoin.Round))
        drawCircle(color,r*.30f,style=Stroke(1.45.dp.toPx()))
    }
}
@Composable internal fun CinemaTabBar(tab:String,amoled:Boolean,onTab:(String)->Unit){
    // The current website has four slots; Gift Cards remains accessible from Home's wallet.
    val tabs=listOf("Home","Add","Masterpiece","Insights")
    val selected=tabs.indexOf(tab)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=16.dp,vertical=12.dp),contentAlignment=Alignment.Center){
        BoxWithConstraints(Modifier.widthIn(max=384.dp).fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp))
            .background(dctGlass(amoled,strong=true))
            .border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(32.dp)).padding(6.dp)){
            val cell=maxWidth/4
            val offset by animateDpAsState(cell*selected.coerceAtLeast(0).toFloat(),androidx.compose.animation.core.tween(200,easing=androidx.compose.animation.core.LinearOutSlowInEasing),label="Tab lens")
            val opacity by animateFloatAsState(if(selected<0)0f else 1f,label="Lens visibility")
            Box(Modifier.offset(x=offset).width(cell).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha=.12f*opacity)).border(1.dp,Color.White.copy(alpha=.10f*opacity),RoundedCornerShape(26.dp)))
            Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically){
                tabs.forEach{item->
                    val color=if(tab==item)DctInk else Muted
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp)).clickable(role=if(item=="Add")Role.Button else Role.Tab,onClick={onTab(item)}).semantics{contentDescription=if(item=="Add")"Add movie" else item},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        if(item=="Add"){Box(Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(DctAmber),contentAlignment=Alignment.Center){CinemaTabIcon(item,DctGoldInk,Modifier.size(20.dp))}}
                        else{CinemaTabIcon(item,color,Modifier.size(20.dp));Spacer(Modifier.height(2.dp));Text(item,fontSize=11.sp,lineHeight=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis,color=color)}
                    }
                }
            }
        }
    }
}
@Composable private fun CinemaTabIcon(name:String,color:Color,modifier:Modifier){
    Canvas(modifier){
        val w=size.width;val h=size.height;val stroke=w*.09f
        fun p(x:Float,y:Float)=androidx.compose.ui.geometry.Offset(w*x,h*y)
        fun line(x:Float,y:Float,u:Float,v:Float){drawLine(color,p(x,y),p(u,v),stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round)}
        fun path(points:List<Pair<Float,Float>>,close:Boolean=false){
            val shape=androidx.compose.ui.graphics.Path();points.forEachIndexed{i,(x,y)->if(i==0)shape.moveTo(w*x,h*y)else shape.lineTo(w*x,h*y)}
            if(close)shape.close();drawPath(shape,color,style=Stroke(stroke,cap=androidx.compose.ui.graphics.StrokeCap.Round,join=androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        when(name){
            "Home"->{path(listOf(.10f to .43f,.5f to .12f,.90f to .43f,.80f to .43f,.80f to .87f,.60f to .87f,.60f to .61f,.40f to .61f,.40f to .87f,.20f to .87f,.20f to .43f),true)}
            "Add"->{line(.5f,.208f,.5f,.792f);line(.208f,.5f,.792f,.5f)}
            "Masterpiece"->{path(listOf(.083f to .333f,.292f to .5f,.5f to .167f,.708f to .5f,.917f to .333f,.792f to .792f,.208f to .792f),true);line(.208f,.917f,.792f,.917f)}
            "Gift Cards"->{drawRoundRect(color,topLeft=p(.1f,.25f),size=androidx.compose.ui.geometry.Size(w*.8f,h*.60f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(w*.11f),style=Stroke(stroke));line(.10f,.45f,.90f,.45f);line(.24f,.66f,.44f,.66f)}
            else->{path(listOf(.125f to .125f,.125f to .875f,.875f to .875f));line(.333f,.667f,.333f,.542f);line(.542f,.667f,.542f,.333f);line(.75f,.667f,.75f,.208f)}
        }
    }
}
@Composable private fun MonthChooser(period:YearMonth,close:()->Unit,choose:(YearMonth)->Unit){
    var year by remember{mutableStateOf(period.year)}
    AlertDialog(onDismissRequest=close,title={Text("Choose viewing month")},text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){TextButton(enabled=year>1900,onClick={year--}){Text("‹")};Text(year.toString(),Modifier.weight(1f),fontSize=24.sp,fontWeight=FontWeight.Bold,textAlign=androidx.compose.ui.text.style.TextAlign.Center);TextButton(enabled=year<9999,onClick={year++}){Text("›")}}
            (0..3).forEach{r->Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){(1..3).forEach{c->val p=YearMonth.of(year,r*3+c);FilterChip(selected=p==period,onClick={choose(p)},label={Text(p.format(DateTimeFormatter.ofPattern("MMM",Locale.ENGLISH)))},modifier=Modifier.weight(1f))}}}
        }
    },confirmButton={TextButton(onClick={choose(YearMonth.now(ZoneId.of("Asia/Kolkata")))}){Text("This month")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AddScreeningSheet(enabled:Boolean,close:()->Unit,scan:()->Unit,manual:()->Unit){
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=MaterialTheme.colorScheme.background,contentColor=DctInk,shape=RoundedCornerShape(topStart=28.dp,topEnd=28.dp)){
        Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text("Add a screening",fontFamily=DctSerif,fontSize=30.sp,lineHeight=34.sp);Text("Log a theatrical viewing to your diary.",fontSize=13.sp,color=Muted)}
                TextButton(onClick=close){Text("×",fontSize=24.sp,color=DctInk)}
            }
            listOf(true,false).forEach{isScan->
                val shape=RoundedCornerShape(24.dp)
                val ink=if(isScan)Night else DctInk
                Row(Modifier.fillMaxWidth().clip(shape).background(if(isScan)DctAmber else Glass).border(1.dp,DctAmber.copy(alpha=if(isScan)0f else .25f),shape).clickable(enabled=enabled,role=Role.Button,onClick=if(isScan)scan else manual).padding(20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
                    Canvas(Modifier.size(32.dp)){val w=size.width;val h=size.height;val sw=1.8.dp.toPx();fun pt(x:Float,y:Float)=androidx.compose.ui.geometry.Offset(w*x,h*y)
                        if(isScan){for(x in listOf(.15f,.85f))for(y in listOf(.15f,.85f)){drawLine(ink,pt(x,y),pt(x+if(x<.5f).20f else -.20f,y),sw);drawLine(ink,pt(x,y),pt(x,y+if(y<.5f).20f else -.20f),sw)};drawLine(ink,pt(.15f,.5f),pt(.85f,.5f),sw)}
                        else{drawLine(DctAmber,pt(.2f,.8f),pt(.8f,.2f),sw*2);drawLine(DctAmber,pt(.2f,.9f),pt(.85f,.9f),sw)}
                    }
                    Column(Modifier.weight(1f)){Text(if(isScan)"SCAN CINEMA TICKET" else "ADD MANUALLY",fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold,color=ink);Text(if(isScan)"BookMyShow, PVR INOX, Cinepolis and more" else "Type in every detail yourself",fontSize=14.sp,lineHeight=20.sp,color=if(isScan)ink.copy(alpha=.8f)else Muted)}
                }
            }
        }
    }
}
