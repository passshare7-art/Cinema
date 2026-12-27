package com.dctcinema.nativebeta

import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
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
            MovieHit(title,m.string("release_date").take(4),if(p.startsWith("/")&&!p.startsWith("//"))"https://image.tmdb.org/t/p/w342"+p else "",g,
                m.optLong("id").takeIf { it > 0 }, ProfilePhoto.tmdbImage(m.string("backdrop_path"), "w780").orEmpty())
        }
    }
    suspend fun profileArtwork(session: Session, movie: MovieHit): List<AvatarGroup> {
        val id = movie.tmdbId ?: return emptyList()
        val response = JSONObject(call("/functions/v1/tmdb-profile-artwork", session.token, JSONObject().put("movie_id", id)))
        check(response.isNull("error")) { "Movie artwork unavailable" }
        return parseProfileArtwork(response, movie.title)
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
        updateScreeningData(s, f, JSONObject(f.raw).put("review", review))
    }
    suspend fun saveMemory(s: Session, film: Screening, change: MemoryChange) {
        updateScreeningData(s, film, applyMemoryChange(film, change, Instant.now().toString()))
    }
    private suspend fun updateScreeningData(s: Session, f: Screening, data: JSONObject) {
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
    var period by remember { mutableStateOf(YearMonth.now(ZoneId.of("Asia/Kolkata"))) }
    var details by remember { mutableStateOf<Screening?>(null) }
    var addMenu by remember { mutableStateOf(false) }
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
    if(settingsOpen)key(current.id){NativeSettings(current,amoled,onAppearance,profilePhoto.takeIf{profileOwner==current.id},{profilePhoto=it;profileOwner=current.id},{refresh(current)},{settingsOpen=false},{settingsOpen=false;signoutConfirm=true},diary=if(loaded)films else emptyList())}
    if(signoutConfirm)AlertDialog(onDismissRequest={signoutConfirm=false},title={Text("Sign out?")},text={Text("Your cloud records remain saved. Local reminders on this device will be cancelled.")},confirmButton={TextButton(enabled=!busy&&!mutationBusy,onClick={signoutConfirm=false;settingsOpen=false;CalendarAlerts.cancelAccount(thisContext,current.id);store.clear();details=null;editor=false;deleteTarget=null;reviewTarget=null;calendarDestination=null;consumeReminder();session=null;films=emptyList();loaded=false;status="";tab="Home";scope.launch{try{Backend.logout(current.token)}catch(e:CancellationException){throw e}catch(_:Exception){}}}){Text("Sign out")}},dismissButton={TextButton(onClick={signoutConfirm=false}){Text("Cancel")}})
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
    if(editor) key(current.id, editTarget?.id ?: "new"){
        MovieEditor(current,editTarget,period,mutationBusy,mutationError,scanOnOpen,{if(!mutationBusy){editor=false;editTarget=null;mutationError=""}},{draft,id->
            val previous=editTarget
            mutate({Backend.save(current,previous,id,draft)},{editor=false;editTarget=null;period=YearMonth.from(LocalDate.parse(draft.date));tab="Home";status="Saved to your account."})
        })
    }
    if(addMenu) AddScreeningSheet(enabled=!busy&&!mutationBusy,close={addMenu=false},scan={openEditor(null,true)},manual={openEditor(null)})
    var monthPicker by remember{mutableStateOf(false)}
    if(monthPicker)MonthChooser(period,{monthPicker=false},{p->period=p;monthPicker=false})
    val header: @Composable () -> Unit = {
        CinemaHeader(
            tab, amoled, profilePhoto.takeIf { profileOwner == current.id },
            onCalendar = { tab = "Calendar" }, onVault = { tab = "Gift Cards" },
            onSettings = { settingsOpen = true }, onChooseMonth = { monthPicker = true },
            onRefresh = { refresh(current) }, refreshing = busy || mutationBusy,
            onReviews = { tab = "Reviews" }, onSpending = { tab = "Spending" }, onMemories = { tab = "Memories" }
        )
    }
    val messages: @Composable () -> Unit = {
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank())Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){Text(status,Modifier.weight(1f),color=Muted,fontSize=12.sp);TextButton(enabled=!busy,onClick={refresh(current)}){Text("Retry")}}
            if(!loaded&&!busy&&status.isBlank())TextButton(onClick={refresh(current)}){Text("Load diary")}
    }
    val selectTab: (String) -> Unit = { item -> if (item == "Add") addMenu = true else tab = item }
    CinemaPageLayout(tab, loaded, amoled, selectTab, homeKey = current.id, home = {
        Diary(films, period, now, { period = it }, { details = it }, { addMenu = true }, { tab = "Gift Cards" }) {
            header()
            messages()
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)){
            header()
            messages()
            if(loaded)Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal=16.dp)){
                key(tab){when(tab){
                    "Masterpiece"->Masterpieces(films.filter{it.masterpiece},{details=it},{tab="Home"})
                    "Gift Cards"->key(current.id){NativeVault(current)}
                    "Calendar"->key(current.id){NativeCalendar(current,films,calendarDestination){calendarDestination=null}}
                    "Reviews"->key(current.id) {
                        ReviewLibrary(films) { film ->
                            if (!busy && !mutationBusy) {
                                mutationError = ""
                                reviewTarget = film
                            }
                        }
                    }
                    "Memories" -> key(current.id) {
                        CinemaMemories(films, busy || mutationBusy, mutationError, { mutationError = "" }) { film, change, done ->
                            mutate({ Backend.saveMemory(current, film, change) }, done)
                        }
                    }
                    "Spending" -> {
                        val limits = remember(thisContext, current.id) {
                            SpendingLimits(thisContext.getSharedPreferences("dct_spending_limits", android.content.Context.MODE_PRIVATE), current.id)
                        }
                        SpendingTracker(films, period, limits, onVisit = { details = it })
                    }
                    else->Insights(films,period,{period=it})
                }}
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun AuthScreen(busy:Boolean,status:String,submit:(String,String,String,String)->Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("signin") }
    var name by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val register=mode=="register"
    val recover=mode=="recover"
    val context=LocalContext.current
    val focusManager = LocalFocusManager.current
    val production=context.packageName=="com.dctcinema"
    val bg=MaterialTheme.colorScheme.background
    val amoled=bg==Color.Black
    val ink=Color(0xFFF5F4F7)
    val quiet=Color(0xFFA5A3B0)
    val edge=Color.White.copy(alpha=.12f)
    val shape=RoundedCornerShape(28.dp)
    val scrollState = rememberScrollState()
    LaunchedEffect(mode) { scrollState.scrollTo(0) }
    fun changeMode(value: String) {
        focusManager.clearFocus()
        mode = value
        password = ""
        showPassword = false
    }
    BoxWithConstraints(Modifier.fillMaxSize().dctBackdrop(amoled).safeDrawingPadding().imePadding()){
        val viewport=maxHeight
        val compact = viewport < 640.dp
        val compactRegistration = register && compact
        val outerGap = if (compactRegistration) 12.dp else if (compact) 16.dp else 28.dp
        val cardGap = if (compactRegistration) 6.dp else 8.dp
        Column(Modifier.fillMaxWidth().verticalScroll(scrollState).heightIn(min=viewport).padding(horizontal=20.dp,vertical=outerGap),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
            CinemaEmblem(Modifier.size(if (compactRegistration) 56.dp else 64.dp))
            Spacer(Modifier.height(if (compactRegistration) 12.dp else 20.dp))
            Text("DCT Cinema",fontFamily=DctSerif,fontWeight=FontWeight.Normal,fontSize=36.sp,lineHeight=40.sp,color=ink,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text("Every film. Every memory.",fontSize=14.sp,lineHeight=20.sp,color=quiet,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(if (compactRegistration) 12.dp else if (compact) 16.dp else 32.dp))
            Column(Modifier.widthIn(max=384.dp).fillMaxWidth().clip(shape).background(dctGlass(amoled,strong=true)).border(1.dp,edge,shape).padding(horizontal = 24.dp, vertical = if (compactRegistration) 18.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(cardGap)){
                Text(if(register)"Create your account" else if(recover)"Reset your password" else "Sign in",Modifier.testTag("auth-title"),fontWeight=FontWeight.SemiBold,fontSize=18.sp,lineHeight=28.sp,color=ink)
                if(register)DctAuthField("Your name",name,{name=it.take(80)},!busy,KeyboardType.Text,"Your name")
                DctAuthField("Email",email,{email=it.take(254)},!busy,KeyboardType.Email,"")
                if(!recover){
                    DctAuthField("Password",password,{password=it},!busy,KeyboardType.Password,if(register)"At least 8 characters" else "Your password",!showPassword,showPassword,{showPassword=!showPassword})
                }
                Spacer(Modifier.height(4.dp))
                Button(onClick={
                    focusManager.clearFocus()
                    val secret = password
                    password = ""
                    showPassword = false
                    submit(email.trim(), secret, mode, name.trim())
                },
                    enabled=!busy&&email.contains("@")&&(recover||if(register)password.length>=8&&name.isNotBlank() else password.isNotEmpty()),
                    colors=ButtonDefaults.buttonColors(containerColor=ink,contentColor=Color(0xFF17151C),disabledContainerColor=ink.copy(alpha=.54f),disabledContentColor=Color(0xFF17151C).copy(alpha=.8f)),
                    shape=RoundedCornerShape(28.dp),modifier=Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("auth-submit")){
                    Text(if(busy)"Connecting securely…" else if(register)"Create account" else if(recover)"Send reset link" else "Sign in",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                }
                if(status.isNotBlank())Text(status,color=quiet,fontSize=12.sp,lineHeight=17.sp)
                if(mode=="signin"){
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled=!busy,onClick={changeMode("register")},contentPadding=PaddingValues(0.dp)){Text("Create account",fontSize=14.sp,color=quiet)}
                        TextButton(enabled=!busy,onClick={changeMode("recover")},contentPadding=PaddingValues(0.dp)){Text("Forgot password?",fontSize=14.sp,color=quiet)}
                    }
                }else TextButton(enabled=!busy,onClick={changeMode("signin")},contentPadding=PaddingValues(0.dp)){Text("Back to sign in",fontSize=14.sp,color=quiet)}
            }
            Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
            Text("Your diary, tickets and gift cards are private to your account.",Modifier.widthIn(max=384.dp).testTag("auth-privacy"),fontSize=12.sp,lineHeight=17.sp,color=quiet,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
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

internal val monthShort=DateTimeFormatter.ofPattern("MMM",Locale.ENGLISH)
internal val monthLong=DateTimeFormatter.ofPattern("MMMM",Locale.ENGLISH)
internal fun paid(rows:List<Screening>)=rows.mapNotNull{it.paid}.sum()
internal fun saved(rows:List<Screening>)=rows.mapNotNull{it.saved}.sum()
internal fun yearRows(rows:List<Screening>,year:Int)=rows.filter{it.date.startsWith(year.toString().padStart(4,'0')+"-")}
private fun readableDate(date:String)=runCatching{LocalDate.parse(date).format(DateTimeFormatter.ofPattern("d MMM yyyy",Locale.ENGLISH))}.getOrDefault(date)
internal fun compactMoney(v:Double)="₹"+NumberFormat.getNumberInstance(Locale("en","IN")).apply{maximumFractionDigits=2}.format(v)

@Composable
private fun TicketScanReview(ticket: TicketFields) {
    Column(Modifier.fillMaxWidth().testTag("ticket-scan-review"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("Detected ${ticket.fieldsCount()} details from ${ticket.platform ?: "your ticket"}",
            color = Color(0xFFB9D9C7), fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
        val original = ticket.original?.let { "Original ${compactMoney(it.toDouble())}" } ?: "Original price not detected"
        val paid = ticket.paid?.let { "Paid ${compactMoney(it.toDouble())}" } ?: "Paid amount not detected"
        Text("$original · $paid", fontSize = 11.sp, lineHeight = 15.sp)
        Text("Check the movie title and poster, then review and save.", color = Color(0xFFB9D9C7),
            fontSize = 10.sp, lineHeight = 14.sp)
    }
}

@Composable private fun GlassPanel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(23.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp,Color.White.copy(alpha=.09f),RoundedCornerShape(23.dp)).padding(16.dp),content=content)
}
@Composable internal fun Poster(f:Screening,modifier:Modifier=Modifier,corner:androidx.compose.ui.unit.Dp=11.dp){
    Box(modifier.clip(RoundedCornerShape(corner)).background(Color(0xFF30264D)),contentAlignment=Alignment.Center){
        Text("◉",fontSize=24.sp,color=Lilac)
        if(f.poster.isNotBlank())NativePosterImage(f.poster,f.title+" poster",Modifier.fillMaxSize())
    }
}
@Composable private fun Rating(f:Screening){
    f.rating?.let{Text("★ "+String.format(Locale.US,"%.1f",it),fontSize=11.sp,color=Color(0xFFF0D08A),fontWeight=FontWeight.Bold)}
}
@Composable internal fun FilmCard(f:Screening,onClick:()->Unit){
    val shape=RoundedCornerShape(16.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape).background(dctGlass(MaterialTheme.colorScheme.background==Color.Black)).border(1.dp,Color.White.copy(alpha=.12f),shape).clickable(onClick=onClick)){
        val compact=maxWidth<=328.dp
        Row(Modifier.fillMaxWidth().padding(start=10.dp,top=10.dp,end=16.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(compact)9.dp else 12.dp)){
            Poster(f,Modifier.width(56.dp).height(84.dp),corner=8.dp)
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

private sealed interface MasterpieceFilter {
    data object All : MasterpieceFilter
    data object HighestRated : MasterpieceFilter
    data class Genre(val name: String) : MasterpieceFilter
}

@Composable internal fun Masterpieces(films:List<Screening>,onDetails:(Screening)->Unit,onBrowse:()->Unit){
    var filter by remember { mutableStateOf<MasterpieceFilter>(MasterpieceFilter.All) }
    val genres = remember(films) {
        films.filter { it.genre.isNotBlank() }.groupBy { it.genre }.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<Screening>>> { it.value.size }
                .thenByDescending { paid(it.value) }).take(3)
    }
    val selectedFilter = when (val current = filter) {
        is MasterpieceFilter.Genre -> if (genres.any { it.key == current.name }) current else MasterpieceFilter.All
        else -> current
    }
    val shown = when (selectedFilter) {
        MasterpieceFilter.All -> films
        MasterpieceFilter.HighestRated -> films.sortedByDescending { it.rating ?: 0.0 }
        is MasterpieceFilter.Genre -> films.filter { it.genre == selectedFilter.name }
    }
    LazyVerticalGrid(modifier = Modifier.testTag("masterpiece-grid"), columns=GridCells.Fixed(3),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(20.dp),contentPadding=PaddingValues(bottom=24.dp)){
        item(span={GridItemSpan(maxLineSpan)}){Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)){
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
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(gold.copy(alpha=.07f)).border(1.dp,gold.copy(alpha=.27f),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){CinemaTabIcon("Masterpiece", gold, Modifier.size(25.dp))}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Total Masterpieces",fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=gold);Text("Films chosen by you",fontSize=11.sp,lineHeight=15.sp,color=Muted)}
                Text(films.size.toString(),fontFamily=DctSerif,fontSize=44.sp,lineHeight=44.sp,color=Color(0xFFF1D493))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha=.18f)).padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("Masterpiece Savings",fontSize=12.sp,color=DctInk);Text(compactMoney(saved(films))+" Saved",fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=DctSuccess)}
        }}
        item(span={GridItemSpan(maxLineSpan)}){LazyRow(modifier = Modifier.testTag("masterpiece-filters"), horizontalArrangement=Arrangement.spacedBy(6.dp),contentPadding=PaddingValues(vertical=2.dp)){
            val options = listOf(MasterpieceFilter.All to "All (${films.size})") +
                genres.map { MasterpieceFilter.Genre(it.key) to "${it.key} (${it.value.size})" } +
                (MasterpieceFilter.HighestRated to "Highest Rated")
            items(options) { (option, label) ->
                val active = selectedFilter == option
                val fill = if (active) Modifier.background(Brush.horizontalGradient(listOf(
                    Color(0xFFB76DFF), Color(0xFFDDB7FF), Color(0xFF7BD0FF)
                ))) else Modifier.background(Color(0xFFBE9DFF).copy(alpha = .105f))
                val ink = if (active) Color(0xFF490080) else DctInk
                Row(
                    Modifier.heightIn(min = 34.dp).clip(CircleShape).then(fill)
                        .border(1.dp, Color(0xFFDCC9FF).copy(alpha = .20f), CircleShape)
                        .clickable(role = Role.Button) { filter = option }
                        .semantics { selected = active }.padding(horizontal = 15.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val icon = when (option) {
                        MasterpieceFilter.All -> "✦"
                        MasterpieceFilter.HighestRated -> "★"
                        is MasterpieceFilter.Genre -> "▣"
                    }
                    Text(icon, fontSize = 14.sp, color = ink)
                    Text(label, fontSize = 12.sp, lineHeight = 16.sp, color = ink)
                }
            }
        }}
        if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            GlassPanel {
                Text("Your Masterpiece shelf is empty", fontWeight = FontWeight.Bold)
                Text("Mark a screening as a Masterpiece from your diary to add it here.", color = Muted, fontSize = 12.sp)
            }
        }
        items(shown, key = { it.id }) { film ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { onDetails(film) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(24.dp))) {
                    Poster(film, Modifier.matchParentSize(), corner = 24.dp)
                    val format = film.format.trim()
                    if (format.isNotEmpty() && !format.equals("Standard", ignoreCase = true)) {
                        Text(format.uppercase(Locale.ROOT), Modifier.align(Alignment.BottomStart).padding(5.dp)
                            .testTag("masterpiece-format-${film.id}")
                            .clip(RoundedCornerShape(7.dp)).background(Color(0xC705070E))
                            .border(1.dp, Color.White.copy(alpha = .20f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                            fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold,
                            letterSpacing = .32.sp, color = Color(0xFFFCD34D),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(film.title, fontSize = 12.sp, lineHeight = 14.4.sp,
                        fontWeight = FontWeight.Medium, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (film.genre.isNotBlank()) Text(film.genre,
                        Modifier.clip(CircleShape).background(Lilac.copy(alpha = .13f)).padding(horizontal = 5.dp, vertical = 2.dp),
                        color = Lilac, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(readableDate(film.date), fontSize = 9.sp, lineHeight = 11.sp,
                        color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Rating(film)
                }
            }
        }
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
@Composable
internal fun MovieDetails(
    f: Screening, onClose: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onReview: () -> Unit
) {
    val reviewed = remember(f.raw) {
        (writtenReview(f)?.optDouble("overall", 0.0) ?: 0.0) > 0.0
    }
    val financial = listOf(
        "Booking Paid" to compactMoney(f.paid ?: 0.0),
        "Original Ticket" to compactMoney((f.paid ?: 0.0) + (f.saved ?: 0.0))
    ) + listOfNotNull(f.saved?.takeIf { it != 0.0 }?.let { "You saved" to compactMoney(it) })
    val ticket = listOf("Show time" to f.time, "Seat(s)" to f.seats, "Platform" to f.platform, "Booking ID" to f.bookingId)
        .filter { it.second.isNotBlank() }
    val amoled = MaterialTheme.colorScheme.background == Color.Black
    val surface = if (amoled) listOf(Color(0xFF111111), Color(0xFF111111))
        else listOf(Color(0xFF232433), Color(0xFF0D111E))
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            val panelHeight = maxHeight * .85f
            val compact = maxWidth < 382.dp
            val shape = RoundedCornerShape(26.dp)
            Box(Modifier.matchParentSize().clickable(indication = null, interactionSource = null, onClick = onClose)
                .semantics { contentDescription = "Dismiss screening details" })
            Column(Modifier.widthIn(max = 552.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                .heightIn(max = panelHeight)
                .clip(shape).background(Brush.linearGradient(surface)).border(1.dp, Color.White.copy(alpha = .17f), shape)
                .pointerInput(Unit) { detectTapGestures { } }) {
                Box(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().heightIn(max = panelHeight).verticalScroll(rememberScrollState())
                        .testTag("screening-details").padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(end = 22.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top) {
                            Poster(f, Modifier.width(if (compact) 88.dp else 104.dp).height(if (compact) 132.dp else 150.dp), corner = 13.dp)
                            Column(Modifier.weight(1f).padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(f.title, color = DctInk, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                                Text(listOf(readableDate(f.date), f.cinema).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
                                if (f.genre.isNotBlank()) Text(f.genre, Modifier.clip(CircleShape)
                                    .background(Lilac.copy(alpha = .15f)).padding(horizontal = 9.dp, vertical = 4.dp),
                                    fontSize = 11.sp, lineHeight = 14.sp, color = DctInk)
                                if (f.format.isNotBlank()) Text(f.format, color = Muted, fontSize = 11.sp, lineHeight = 15.sp)
                                if (f.rating != null) {
                                    Text("★  " + String.format(Locale.US, "%.1f/5", f.rating),
                                        color = DctAmber, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                                } else Text("Not rated", color = Muted, fontSize = 12.sp)
                            }
                        }
                        ScreeningDetailFacts(financial)
                        if (ticket.isNotEmpty()) ScreeningDetailFacts(ticket)
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            DetailAction("Edit movie", DctInk, Color.White.copy(alpha = .09f), onEdit)
                            DetailAction(
                                "Manage Masterpiece",
                                Color(0xFFE5D9FF), Lilac.copy(alpha = if (f.masterpiece) .26f else .17f), onEdit
                            )
                            DetailAction(if (reviewed) "Open / edit review" else "Write a review",
                                Color(0xFFE6DCFF), Color(0xFF8369FF).copy(alpha = .24f), onReview)
                            DetailAction("Delete movie", Color(0xFFFF9CAD), Color(0xFFFF6982).copy(alpha = .12f), onDelete)
                        }
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 13.dp, end = 13.dp).size(34.dp)
                        .clip(CircleShape).background(Color.White.copy(alpha = .10f))
                        .clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close screening details" },
                        contentAlignment = Alignment.Center) {
                        Text("×", color = DctInk, fontSize = 22.sp, lineHeight = 24.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreeningDetailFacts(values: List<Pair<String, String>>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 262.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            values.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(13.dp))
                            .background(Color.White.copy(alpha = .055f)).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(label, fontSize = 10.sp, lineHeight = 14.sp, color = Muted)
                            Text(value, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = DctInk)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailAction(label: String, ink: Color, fill: Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(fill)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = ink, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun Insights(
    all: List<Screening>,
    period: YearMonth,
    onPeriod: (YearMonth) -> Unit,
    currentYear: Int = YearMonth.now(ZoneId.of("Asia/Kolkata")).year
) {
    var allTime by remember { mutableStateOf(false) }
    var yearMenu by remember { mutableStateOf(false) }
    val years = remember(all, period.year, currentYear) {
        (all.mapNotNull { it.date.take(4).toIntOrNull()?.takeIf { year -> year in 1..9999 } } +
            listOf(period.year, currentYear)).distinct().sortedDescending()
    }
    val films = remember(all, allTime, period.year) { if (allTime) all else yearRows(all, period.year) }
    fun group(key: (Screening) -> String) = films.filter { key(it).isNotBlank() }.groupBy(key).entries
        .sortedWith(compareByDescending<Map.Entry<String, List<Screening>>> { it.value.size }
            .thenByDescending { paid(it.value) })
    val genres = group { it.genre }
    val cinemas = group { it.cinema }
    val formats = group { it.format }
    val counts = IntArray(12)
    films.forEach { film ->
        val month = film.date.drop(5).take(2).toIntOrNull()
        if (month != null && month in 1..12) counts[month - 1]++
    }
    val firstYear = all.mapNotNull { it.date.take(4).toIntOrNull()?.takeIf { year -> year in 1..9999 } }.minOrNull()
    val monthsInScope = if (allTime) ((currentYear - (firstYear ?: currentYear) + 1) * 12).coerceAtLeast(1) else 12
    val monthlyAverage = String.format(Locale.ENGLISH, "Avg %.1f / mo", films.size.toDouble() / monthsInScope)
    val scopeLabel = if (allTime) "All Time" else period.year.toString()
    val statistics = listOf(
        "Screenings" to films.size.toString(), "Total paid" to compactMoney(paid(films)),
        "Total saved" to compactMoney(saved(films)),
        "Average ticket" to compactMoney(if (films.isEmpty()) 0.0 else paid(films) / films.size)
    )
    LazyColumn(
        Modifier.testTag("insights-list"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CinemaTabIcon("Insights", Lilac, Modifier.size(20.dp))
                    Text("YOUR CINEMA, IN NUMBERS", fontSize = 10.sp, lineHeight = 14.sp, color = Muted, letterSpacing = .7.sp)
                }
                Row(Modifier.clip(CircleShape).background(dctGlass(MaterialTheme.colorScheme.background == Color.Black, true)).padding(4.dp)) {
                    listOf(period.year.toString(), "All Time").forEachIndexed { index, label ->
                        val selectedScope = allTime == (index == 1)
                        Box(Modifier.clip(CircleShape).background(if (selectedScope) Color.White.copy(alpha = .12f) else Color.Transparent)
                            .clickable(role = Role.Tab) { allTime = index == 1 }.semantics { selected = selectedScope }
                            .padding(horizontal = 11.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                            Text(label, fontSize = 12.sp, lineHeight = 16.sp, color = if (selectedScope) DctInk else Muted)
                        }
                    }
                }
            }
        }
        item {
            Text("Insights", fontFamily = DctSerif, fontSize = 36.sp, lineHeight = 37.44.sp,
                letterSpacing = (-.75).sp, fontWeight = FontWeight.Normal)
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Viewing year", fontSize = 12.sp, color = Muted)
                Box {
                    val shape = RoundedCornerShape(12.dp)
                    Box(Modifier.heightIn(min = 36.dp).widthIn(min = 92.dp).clip(shape)
                        .background(dctGlass(MaterialTheme.colorScheme.background == Color.Black))
                        .border(1.dp, Color.White.copy(alpha = .12f), shape)
                        .clickable(role = Role.Button) { yearMenu = true }.testTag("insights-year")
                        .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text("${period.year} ▾", fontSize = 13.sp, color = DctInk)
                    }
                    DropdownMenu(expanded = yearMenu, onDismissRequest = { yearMenu = false }) {
                        years.forEach { year ->
                            DropdownMenuItem(text = { Text(year.toString()) }, onClick = {
                                onPeriod(period.withYear(year))
                                allTime = false
                                yearMenu = false
                            })
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                statistics.chunked(2).forEach { row ->
                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (label, value) -> MiniStat(label, value, Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
            }
        }
        if (films.isEmpty()) {
            item {
                GlassPanel {
                    Text("No insights yet", fontWeight = FontWeight.Bold)
                    Text("Log screenings to see your cinema habits and spending breakdown.", fontSize = 13.sp, color = Muted)
                }
            }
        } else {
            item {
                val top = genres.firstOrNull()
                val count = top?.value?.size ?: 0
                val progress = count.toFloat() / films.size
                GlassPanel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("TOP GENRE ${scopeLabel.uppercase(Locale.ROOT)}", fontSize = 10.sp, color = Lilac,
                            fontWeight = FontWeight.Bold, letterSpacing = .5.sp)
                        Text("Peak Craving", Modifier.clip(CircleShape).background(DctAmber.copy(alpha = .15f))
                            .padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 10.sp, color = DctAmber)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        Text(top?.key ?: "No genre", Modifier.weight(1f), fontFamily = DctSerif,
                            fontSize = 34.sp, lineHeight = 38.sp, color = Lilac)
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${kotlin.math.floor(progress * 100.0 + .5).toInt()}%", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("of total films", fontSize = 10.sp, color = Muted)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("$count of ${films.size} screenings in your diary", fontSize = 12.sp, lineHeight = 16.sp, color = Muted)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = .08f))) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight()
                            .background(Brush.horizontalGradient(listOf(Lilac, DctSuccess))))
                    }
                }
            }
            item { InsightsMonthChart(counts, monthlyAverage) }
            listOf(
                Triple("Genres Breakdown", "${genres.size} Genres Logged", genres),
                Triple("Cinemas", "${films.size} Visits Total", cinemas),
                Triple("Formats", "Screening Mix", formats)
            ).forEach { (title, subtitle, groups) ->
                if (groups.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InsightsSectionHeading(title, subtitle)
                        GlassPanel {
                            groups.forEachIndexed { index, (name, rows) ->
                                if (index > 0) Spacer(Modifier.height(12.dp))
                                val count = rows.size
                                val percent = (100 * count.toDouble() / films.size + .5).toInt()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(name, Modifier.weight(1f), fontSize = 12.sp)
                                    Text("$count · $percent% · ${compactMoney(paid(rows))}", fontSize = 10.sp, color = Muted)
                                }
                                LinearProgressIndicator(progress = { count.toFloat() / groups.first().value.size },
                                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp).height(5.dp).clip(CircleShape),
                                    color = Lilac, trackColor = Color.White.copy(alpha = .08f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightsSectionHeading(label: String, subtitle: String, subtitleColor: Color = Muted) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label.uppercase(Locale.ROOT), Modifier.weight(1f), fontSize = 11.sp, lineHeight = 15.sp,
            letterSpacing = .6.sp, color = Muted)
        Text(subtitle, color = subtitleColor, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun InsightsMonthChart(counts: IntArray, average: String) {
    val maximum = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InsightsSectionHeading("Movies Per Month", average, DctSuccess)
        GlassPanel {
            Row(Modifier.fillMaxWidth().heightIn(min = 108.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom) {
                counts.forEachIndexed { index, count ->
                    val month = java.time.Month.of(index + 1).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
                    val screenings = if (count == 1) "1 screening" else "$count screenings"
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {
                        contentDescription = "$month, $screenings"
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(count.toString(), fontSize = 10.sp, lineHeight = 12.sp, color = Muted)
                        Spacer(Modifier.height(4.dp))
                        val barHeight = if (count == 0) 3.dp else (76f * count / maximum).coerceAtLeast(5f).dp
                        val fill = if (count == 0) Modifier.background(Color.White.copy(alpha = .10f))
                            else Modifier.background(Brush.verticalGradient(listOf(DctAmber, Color(0xFFCA8100))))
                        Box(Modifier.widthIn(max = 18.dp).fillMaxWidth().height(barHeight)
                            .clip(RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp)).then(fill))
                        Spacer(Modifier.height(8.dp))
                        Text("JFMAMJJASOND"[index].toString(), fontSize = 10.sp, lineHeight = 12.sp, color = Muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier) {
    val shape = RoundedCornerShape(23.dp)
    Column(modifier.clip(shape).background(dctGlass(MaterialTheme.colorScheme.background == Color.Black))
        .border(1.dp, Color.White.copy(alpha = .12f), shape).padding(15.dp).testTag("insights-stat-$label")) {
        Text(label, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = DctInk, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
    }
}

internal data class MovieHit(val title:String,val year:String,val poster:String,val genre:String,
    val tmdbId:Long? = null,val backdrop:String = "")
internal data class MovieDraft(val title:String,val date:String,val cinema:String,val format:String,val poster:String,val posterChanged:Boolean,val genre:String,val rating:Double?,val masterpiece:Boolean,val original:BigDecimal,val paid:BigDecimal,val time:String,val seats:String,val bookingId:String,val platform:String)
private val formatsList=listOf("Standard","IMAX","Premium","4DX","Dolby","Recliner")
private val genresList=listOf("Action","Adventure","Animation","Comedy","Crime","Drama","Fantasy","Horror","Romance","Sci-Fi","Thriller","Biopic","Other")
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MovieEditor(
    session: Session, previous: Screening?, period: YearMonth, busy: Boolean, serverError: String,
    scanOnOpen: Boolean, onClose: () -> Unit, onSave: (MovieDraft, Long) -> Unit,
    searchMovies: suspend (Session, String) -> List<MovieHit> = Backend::search
) {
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
    var scanMessage by remember { mutableStateOf("") }
    var scanResult by remember { mutableStateOf<TicketFields?>(null) }
    var scanned by remember{mutableStateOf(false)}
    fun findMovies(query: String, fromScan: Boolean) {
        searching = true
        hits = emptyList()
        searchMessage = ""
        scope.launch {
            try {
                val result = searchMovies(session, query)
                if (title.trim() == query) {
                    hits = result
                    searchMessage = when {
                        result.isEmpty() && fromScan -> "No poster matches."
                        result.isEmpty() -> "No movie matches. Enter details manually."
                        fromScan -> "Choose the correct film and poster."
                        else -> "Choose the correct film."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (title.trim() == query) searchMessage = "Poster search unavailable. You can still enter details manually."
            } finally {
                searching = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy && !scanning && !posterLoading && !searching) {
            scanning = true
            scanResult = null
            error = ""
            scanMessage = "Reading ticket on your device…"
            scope.launch {
                val ticket = try {
                    NativeTicketScanner.read(context, uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    scanMessage = "Could not scan this file. Try a clear image or a PDF under 20 MB."
                    return@launch
                } finally {
                    scanning = false
                }
                if (ticket.fieldsCount() == 0) {
                    scanMessage = "No reliable ticket fields found. Try a clearer file or enter the details manually."
                    return@launch
                }
                scanned = true
                ticket.title?.let {
                    if (!it.equals(title, true)) {
                        poster = ""
                        posterChanged = true
                        posterMessage = ""
                        genre = ""
                    }
                    title = it.take(80)
                }
                ticket.cinema?.let { cinema = it.take(80) }
                ticket.format?.let { format = it }
                ticket.date?.let { date = it }
                ticket.time?.let { time = it }
                ticket.seats?.let { seats = it.take(80) }
                ticket.bookingId?.let { booking = it.take(100) }
                ticket.platform?.let { platform = it }
                ticket.original?.let { originalText = it.toPlainString() }
                ticket.paid?.let { paidText = it.toPlainString() }
                scanMessage = ""
                scanResult = ticket
                if (ticket.title != null) findMovies(title.trim(), fromScan = true)
            }
        }
    }
    fun pickTicket() = picker.launch(arrayOf("image/*", "application/pdf"))
    LaunchedEffect(Unit) { if (scanOnOpen) pickTicket() }
    val o=originalText.toBigDecimalOrNull()
    val p=paidText.ifBlank{"0"}.toBigDecimalOrNull()
    val scroll = rememberScrollState()
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 380
    val inset = if (compact) 13.dp else 20.dp
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val fieldsLocked = busy || scanning
    val controlsLocked = fieldsLocked || posterLoading
    val saving by rememberUpdatedState(busy)
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !saving || it != SheetValue.Hidden }),
        sheetMaxWidth = 512.dp,
        containerColor = Color(0xFF251C19),
        contentColor = DctInk,
        scrimColor = Night.copy(alpha = .60f),
        shape = shape,
        dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().border(1.dp, Color(0xFFF6CE83).copy(alpha = .22f), shape)
            .padding(start = inset, top = 10.dp, end = inset)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp)
                .clip(CircleShape).background(DctInk.copy(alpha = .20f)))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (previous == null) "Add a screening" else "Edit screening", Modifier.weight(1f),
                    fontFamily = DctSerif, fontSize = 24.sp, lineHeight = 30.sp)
                Box(Modifier.size(36.dp).clip(CircleShape).background(DctInk.copy(alpha = .10f))
                    .clickable(enabled = !busy, role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = "Close screening editor" }, contentAlignment = Alignment.Center) {
                    Text("×", fontSize = 22.sp, lineHeight = 26.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 560.dp)
                .verticalScroll(scroll).testTag("screening-editor-fields"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("MOVIE TITLE", fontSize = 10.sp, color = DctAmber, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
                EditorField("Movie title", title, { title = it.take(80); hits = emptyList(); searchMessage = "" }, fieldsLocked)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 11.dp)) {
                    EditorToolPanel(Modifier.weight(.9f).fillMaxHeight()) {
                        Text("OFFICIAL ARTWORK", color = DctAmber, fontSize = 9.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                        val posterLayout = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 100.dp).fillMaxWidth()
                            .aspectRatio(100f / 145f).clip(RoundedCornerShape(13.dp))
                        if (poster.isNotBlank()) NativePosterImage(poster, "Selected poster", posterLayout)
                        else Box(posterLayout.background(Night.copy(alpha = .65f)).border(1.dp, DctInk.copy(alpha = .15f), RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center) { Text("◉", fontSize = 28.sp, color = DctAmber) }
                        EditorToolButton(if (posterLoading) "Loading…" else "Choose Poster", !controlsLocked) {
                            posterPicker.launch(arrayOf("image/*"))
                        }
                        if (poster.isNotBlank()) EditorToolButton("Remove Poster", !controlsLocked) {
                            poster = ""; posterChanged = true; posterMessage = "Poster cleared."
                        }
                    }
                    EditorToolPanel(Modifier.weight(1.1f).fillMaxHeight()) {
                        ScreeningChoiceIcon(true, DctAmber)
                        Text("SCANNER", color = DctInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Upload a ticket image or PDF to automatically fill your screening details.",
                            fontSize = 11.sp, lineHeight = 15.sp, color = Muted)
                        EditorToolButton(if (scanning) "Scanning…" else "Upload Ticket / Scan Now",
                            !controlsLocked && !searching, accent = Lilac) {
                            pickTicket()
                        }
                        val ticket = scanResult
                        if (ticket != null) TicketScanReview(ticket)
                        else Text(scanMessage.ifBlank { "Supports ticket screenshots, photos and PDFs" },
                            fontSize = 10.sp, lineHeight = 14.sp, color = Muted)
                        EditorToolButton(if (searching) "Searching…" else "Find movie / poster", !controlsLocked && !searching && title.trim().length >= 2) {
                            findMovies(title.trim(), fromScan = false)
                        }
                    }
                }
                if(posterMessage.isNotBlank())Text(posterMessage,fontSize=11.sp,color=Muted)
                if(searchMessage.isNotBlank())Text(searchMessage,fontSize=11.sp,color=Muted)
                hits.forEach{hit->Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface).clickable(enabled=!controlsLocked){title=hit.title;poster=hit.poster;posterChanged=true;if(hit.genre.isNotBlank())genre=hit.genre;hits=emptyList();searchMessage=""}.padding(7.dp),verticalAlignment=Alignment.CenterVertically){
                    if(hit.poster.isNotBlank())AsyncImage(model=hit.poster,contentDescription=null,modifier=Modifier.width(34.dp).height(51.dp),contentScale=ContentScale.Crop)
                    Column(Modifier.padding(start=8.dp)){Text(hit.title,fontSize=13.sp);Text(hit.year,fontSize=11.sp,color=Muted)}
                }}
                ProjectionFormatGrid(format, fieldsLocked) { format = it }
                EditorField("Cinema auditorium",cinema,{cinema=it.take(80)},fieldsLocked)
                LazyRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){items(listOf("PVR IMAX","Inox Luxe","Cinepolis VIP")){v->AssistChip(enabled=!fieldsLocked,onClick={cinema=v},label={Text(v,fontSize=10.sp)})}}
                EditorField("Date watched (YYYY-MM-DD)",date,{date=it.take(10)},fieldsLocked)
                EditorField("Show time (HH:mm)",time,{time=it.take(5)},fieldsLocked)
                EditorField("Seat(s)",seats,{seats=it.take(80)},fieldsLocked)
                EditorField("Booking ID / Reference",booking,{booking=it.take(100)},fieldsLocked)
                EditorField("Ticket platform",platform,{platform=it.take(60)},fieldsLocked)
                ScreeningReceipt(
                    originalText, paidText, if (o != null && p != null) o.subtract(p) else null, fieldsLocked,
                    onOriginal = { originalText = it.take(14) }, onPaid = { paidText = it.take(14) }
                )
                ScreeningGenre(genre, fieldsLocked) { genre = it }
                ScreeningRating(rating, busy) { rating = it }
                ScreeningMasterpiece(masterpiece, busy) { masterpiece = it }
                Text("Beta: changes are saved directly to your signed-in cloud account. No offline write queue.",fontSize=10.sp,color=Muted)
            }
            Spacer(Modifier.height(8.dp))
            if (error.isNotBlank() || serverError.isNotBlank()) {
                Text(error.ifBlank { serverError }, color = DctDestructive, fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            Button(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save-screening"),
                enabled = !controlsLocked,
                colors = ButtonDefaults.buttonColors(containerColor = DctInk, contentColor = Night),
                onClick = {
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
                }
            ) {
                Text(if (busy) "Saving…" else if (previous == null) "Log & Add Movie" else "Save Changes")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ProjectionFormatGrid(format: String, busy: Boolean, onFormat: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Projection Format", fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        Text("Choose the presentation you watched", fontSize = 11.sp, lineHeight = 15.sp, color = Muted)
        Column(Modifier.fillMaxWidth().testTag("projection-formats"),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (formatsList + format).distinct().chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { value ->
                        val chosen = value == format
                        val pill = CircleShape
                        val fill by androidx.compose.animation.animateColorAsState(
                            if (chosen) Color(0xFFFFBE5C).copy(alpha = .20f) else Color.White.copy(alpha = .055f),
                            animationSpec = androidx.compose.animation.core.tween(180), label = "format background"
                        )
                        val outline by androidx.compose.animation.animateColorAsState(
                            if (chosen) Color(0xFFFFC771).copy(alpha = .62f) else Color.White.copy(alpha = .14f),
                            animationSpec = androidx.compose.animation.core.tween(180), label = "format outline"
                        )
                        Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(pill)
                            .background(fill).border(1.dp, outline, pill)
                            .clickable(enabled = !busy, role = Role.RadioButton) { onFormat(value) }
                            .semantics { selected = chosen }.padding(horizontal = 4.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center) {
                            Text(if (value == "Standard") "Digital" else value,
                                fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                                color = if (chosen) Color(0xFFFFDDA7) else DctInk.copy(alpha = .80f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ScreeningReceipt(
    original: String, paid: String, difference: BigDecimal?, busy: Boolean,
    onOriginal: (String) -> Unit, onPaid: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth().testTag("screening-receipt"),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("SCREENING RECEIPT", fontSize = 9.sp, lineHeight = 12.sp, color = DctAmber,
                letterSpacing = 1.35.sp, fontWeight = FontWeight.Bold)
            Text("Ticket Economics", fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
        }
        BoxWithConstraints {
            val compact = maxWidth < 224.dp
            val fields: @Composable (Modifier, String, String, (String) -> Unit) -> Unit = { field, label, value, update ->
                Column(field, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, color = DctInk)
                    OutlinedTextField(value, update, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth()
                        .semantics { contentDescription = label },
                        prefix = { Text("₹", color = DctAmber) }, placeholder = { Text("0.00", color = Muted) },
                        shape = CircleShape, textStyle = MaterialTheme.typography.bodyMedium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.White.copy(alpha = .055f),
                            unfocusedContainerColor = Color.White.copy(alpha = .055f),
                            focusedBorderColor = Color(0xFFFFC174).copy(alpha = .55f),
                            unfocusedBorderColor = Color.White.copy(alpha = .16f)
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
            if (compact) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                fields(Modifier.fillMaxWidth(), "Original ticket price", original, onOriginal)
                fields(Modifier.fillMaxWidth(), "Actual paid", paid, onPaid)
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                fields(Modifier.weight(1f), "Original ticket price", original, onOriginal)
                fields(Modifier.weight(1f), "Actual paid", paid, onPaid)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val center = size.height / 2
            drawLine(Color.White.copy(alpha = .22f), androidx.compose.ui.geometry.Offset(0f, center),
                androidx.compose.ui.geometry.Offset(size.width, center), strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx())))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("YOUR SAVINGS", fontSize = 10.sp, color = Muted, letterSpacing = .9.sp, fontWeight = FontWeight.Bold)
            Text(difference?.let { compactMoney(it.toDouble()) } ?: "—", fontSize = 16.sp,
                fontWeight = FontWeight.Bold, color = if (difference != null && difference.signum() >= 0) DctSuccess else Muted)
        }
    }
}

@Composable
private fun ScreeningGenre(genre: String, busy: Boolean, onGenre: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("GENRE", fontSize = 10.sp, lineHeight = 14.sp, color = DctAmber,
            letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
                .background(Color.White.copy(alpha = .06f))
                .border(1.dp, Color.White.copy(alpha = .16f), shape)
                .clickable(enabled = !busy, role = Role.Button) { expanded = true }.testTag("screening-genre")
                .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(genre.ifBlank { "Auto-detect category" }, Modifier.weight(1f), fontSize = 14.sp)
                Text("⌄", color = DctAmber)
            }
            DropdownMenu(expanded = expanded && !busy, onDismissRequest = { expanded = false }) {
                (listOf("") + genresList + genre).distinct().forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choice.ifBlank { "Auto-detect category" }) },
                        modifier = Modifier.semantics { selected = genre == choice },
                        onClick = { expanded = false; onGenre(choice) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ScreeningRating(rating: Double?, busy: Boolean, onRating: (Double?) -> Unit) {
    val shape = RoundedCornerShape(19.dp)
    Column(Modifier.fillMaxWidth().testTag("screening-rating").clip(shape)
        .border(1.dp, Color.White.copy(alpha = .085f), shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("PERSONAL RATING", Modifier.weight(1f), fontSize = 11.sp, lineHeight = 16.sp,
                fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
            Text(rating?.let { String.format(Locale.US, "%.1f / 5.0", it) } ?: "Not rated",
                Modifier.clip(CircleShape).background(DctAmber.copy(alpha = .13f))
                    .border(1.dp, DctAmber.copy(alpha = .25f), CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = DctAmber)
        }
        DctRatingStars(rating, busy, { onRating(it) })
        if (rating != null) TextButton(enabled = !busy, onClick = { onRating(null) },
            modifier = Modifier.align(Alignment.End), contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("Clear rating", color = if (busy) Muted else DctAmber, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun DctRatingStars(
    rating: Double?, busy: Boolean, onRating: (Double) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
    tagPrefix: String = "rating-star", accessibilityLabel: String = "Rate", iconSize: androidx.compose.ui.unit.Dp = 28.dp,
    selectedColor: Color = DctAmber
) {
    val updateRating by rememberUpdatedState(onRating)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        (1..5).forEach { star ->
            val coverage = ((rating ?: 0.0) - (star - 1)).coerceIn(0.0, 1.0).toFloat()
            val fill by animateFloatAsState(coverage, animationSpec = androidx.compose.animation.core.tween(160),
                label = "personal rating")
            Box(Modifier.weight(1f).heightIn(min = 48.dp).testTag("$tagPrefix-$star")
                .pointerInput(star, busy) {
                    if (!busy) detectTapGestures { point ->
                        updateRating(if (point.x < size.width / 2f) star - .5 else star.toDouble())
                    }
                }.semantics {
                    role = Role.Button
                    contentDescription = "$accessibilityLabel $star stars"
                    stateDescription = when {
                        coverage >= 1f -> "Filled"
                        coverage > 0f -> "Half filled"
                        else -> "Empty"
                    }
                    if (busy) disabled() else {
                        onClick { updateRating(star.toDouble()); true }
                        customActions = listOf(CustomAccessibilityAction("Rate ${star - .5} stars") {
                            updateRating(star - .5)
                            true
                        })
                    }
                }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(iconSize)) {
                    val path = androidx.compose.ui.graphics.Path()
                    val radius = size.minDimension / 2
                    repeat(10) { index ->
                        val angle = index * Math.PI / 5 - Math.PI / 2
                        val distance = if (index % 2 == 0) radius else radius * .44f
                        val x = center.x + kotlin.math.cos(angle).toFloat() * distance
                        val y = center.y + kotlin.math.sin(angle).toFloat() * distance
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(path, Color.White.copy(alpha = .27f))
                    if (fill > 0f) clipRect(right = size.width * fill) { drawPath(path, selectedColor) }
                }
            }
        }
    }
}
 
@Composable
private fun ScreeningMasterpiece(masterpiece: Boolean, busy: Boolean, onMasterpiece: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(DctAmber.copy(alpha = .055f))
        .border(1.dp, DctAmber.copy(alpha = .20f), shape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(DctAmber.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
            CinemaTabIcon("Masterpiece", DctAmber, Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Masterpiece Vault", fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
            Text("Pin this film to your all-time collection", fontSize = 10.sp, lineHeight = 13.sp, color = Muted)
        }
        Switch(checked = masterpiece, onCheckedChange = onMasterpiece, enabled = !busy,
            modifier = Modifier.semantics { contentDescription = "Masterpiece Vault" },
            colors = SwitchDefaults.colors(checkedTrackColor = DctAmber, checkedThumbColor = Night))
    }
}

@Composable
private fun EditorToolPanel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.clip(shape).background(DctInk.copy(alpha = .05f))
        .border(1.dp, DctInk.copy(alpha = .12f), shape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun EditorToolButton(label: String, enabled: Boolean, accent: Color = DctAmber, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(shape)
        .background(accent.copy(alpha = .14f)).border(1.dp, accent.copy(alpha = .36f), shape)
        .clickable(role = Role.Button, enabled = enabled, onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
            color = if (enabled) accent else Muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun EditorField(label: String, value: String, onChange: (String) -> Unit, busy: Boolean, numeric: Boolean = false) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, enabled = !busy,
        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = DctInk.copy(alpha = .06f),
            unfocusedContainerColor = DctInk.copy(alpha = .06f),
            focusedBorderColor = DctAmber,
            unfocusedBorderColor = DctInk.copy(alpha = .18f)
        ),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text))
}

@Composable internal fun CinemaEmblem(modifier:Modifier){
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
@Composable internal fun CinemaSettingsIcon(color:Color,modifier:Modifier){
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
private val cinemaTabs = listOf("Home", "Add", "Masterpiece", "Insights")
private val tabTransition = tween<Float>(200, easing = CubicBezierEasing(0f, 0f, .58f, 1f))

internal class TabIndicator(positionState: State<Float>, visibility: State<Float>) {
    val position by positionState
    val opacity by visibility
}

@Composable
internal fun rememberTabIndicator(tab: String): TabIndicator {
    val index = cinemaTabs.indexOf(tab)
    val position = animateFloatAsState(index.coerceAtLeast(0).toFloat(), tabTransition, label = "Tab position")
    val visibility = animateFloatAsState(if (index < 0) 0f else 1f, tabTransition, label = "Tab visibility")
    return remember(position, visibility) { TabIndicator(position, visibility) }
}

@Composable
internal fun CinemaPageLayout(
    tab: String, loaded: Boolean, amoled: Boolean, onTab: (String) -> Unit,
    homeKey: String, home: @Composable () -> Unit, content: @Composable (PaddingValues) -> Unit
) {
    // Home draws over a recorded diary layer. Keep motion above both layouts so switching
    // between that layer and Scaffold doesn't restart the indicator at its destination.
    val indicator = rememberTabIndicator(tab)
    if (loaded && tab == "Home") {
        key(homeKey) { HomeSurface(amoled, onTab, indicator, home) }
    } else {
        Scaffold(modifier = Modifier.dctBackdrop(amoled), containerColor = Color.Transparent, contentColor = DctInk,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = { CinemaTabBar(tab, amoled, indicator = indicator, onTab = onTab) },
            content = content)
    }
}

@Composable
internal fun CinemaTabBar(
    tab: String, amoled: Boolean, backdrop: Modifier = Modifier,
    indicator: TabIndicator = rememberTabIndicator(tab), onTab: (String) -> Unit
) {
    val bottom = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).union(WindowInsets(bottom = 12.dp))
    Box(Modifier.fillMaxWidth().windowInsetsPadding(bottom).padding(start=16.dp,end=16.dp,top=12.dp),contentAlignment=Alignment.Center){
        BoxWithConstraints(Modifier.widthIn(max=384.dp).fillMaxWidth().height(64.dp).testTag("bottom-navigation").clip(RoundedCornerShape(32.dp))
            .border(1.dp,Color.White.copy(alpha=.12f),RoundedCornerShape(32.dp))){
            Box(Modifier.matchParentSize().then(backdrop))
            Box(Modifier.matchParentSize().background(dctGlass(amoled,strong=true)))
            val compact=maxWidth<=328.dp
            // The website's 6px inset starts inside the 1px outer stroke.
            val inset = 7.dp
            val cell = (maxWidth - inset * 2) / cinemaTabs.size
            val shape = RoundedCornerShape(26.dp)
            Box(Modifier.padding(start = inset, top = inset, bottom = inset)
                .offset(x = cell * indicator.position).width(cell).fillMaxHeight()
                .testTag("navigation-indicator").clip(shape)
                .background(Color.White.copy(alpha = .12f * indicator.opacity))
                .border(1.dp, Color.White.copy(alpha = .10f * indicator.opacity), shape))
            Row(Modifier.fillMaxSize().padding(inset),verticalAlignment=Alignment.CenterVertically){
                cinemaTabs.forEach{item->
                    val color=if(tab==item)DctInk else Muted
                    Column(Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .clickable(role = if (item == "Add") Role.Button else Role.Tab, onClick = { onTab(item) })
                        .semantics {
                            contentDescription = if (item == "Add") "Add movie" else item
                            if (item != "Add") selected = tab == item
                        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if(item=="Add"){Box(Modifier.size(32.dp).clip(RoundedCornerShape(16.dp)).background(DctAmber),contentAlignment=Alignment.Center){CinemaTabIcon(item,DctGoldInk,Modifier.size(20.dp))}}
                        else{CinemaTabIcon(item,color,Modifier.size(20.dp));Spacer(Modifier.height(2.dp));Text(item,fontSize=if(compact)10.sp else 11.sp,lineHeight=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis,color=color)}
                    }
                }
            }
        }
    }
}
@Composable internal fun CinemaTabIcon(name:String,color:Color,modifier:Modifier){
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
@Composable
internal fun AddScreeningSheet(enabled: Boolean, close: () -> Unit, scan: () -> Unit, manual: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val warmSurface = Color(0xFF251C19)
    val amberEdge = Color(0xFFF6CE83).copy(alpha = .22f)
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 360
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 512.dp,
        containerColor = warmSurface,
        contentColor = DctInk,
        scrimColor = Night.copy(alpha = .60f),
        shape = shape,
        dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().border(1.dp, amberEdge, shape)
            .verticalScroll(rememberScrollState()).padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 20.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 40.dp, height = 4.dp)
                .clip(CircleShape).background(DctInk.copy(alpha = .20f)))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("Add a screening", fontFamily = DctSerif, fontSize = 24.sp, lineHeight = 30.sp)
                    Spacer(Modifier.height(2.dp))
                    Text("Log a theatrical viewing to your diary.", fontSize = 14.sp, lineHeight = 20.sp, color = Muted)
                }
                Box(Modifier.size(36.dp).clip(CircleShape).background(DctInk.copy(alpha = .10f))
                    .clickable(role = Role.Button, onClick = close)
                    .semantics { contentDescription = "Close add screening" }, contentAlignment = Alignment.Center) {
                    Text("×", fontSize = 22.sp, lineHeight = 26.sp, color = DctInk)
                }
            }
            Spacer(Modifier.height(16.dp))
            ScreeningChoice(scan = true, enabled = enabled, compact = compact, onClick = scan)
            Spacer(Modifier.height(12.dp))
            ScreeningChoice(scan = false, enabled = enabled, compact = compact, onClick = manual)
        }
    }
}

@Composable
private fun ScreeningChoice(scan: Boolean, enabled: Boolean, compact: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    val foreground = if (scan) Color(0xFF1B1207) else DctInk
    val body = if (scan) foreground.copy(alpha = .8f) else Muted
    val background = if (scan) DctAmber else DctInk.copy(alpha = .05f)
    val border = if (scan) Modifier else Modifier.border(1.dp, DctAmber.copy(alpha = .25f), shape)
    Row(Modifier.fillMaxWidth().clip(shape).background(background).then(border)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(if (compact) 16.dp else 20.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreeningChoiceIcon(scan, if (scan) foreground else DctAmber)
        Column(Modifier.weight(1f)) {
            Text(if (scan) "SCAN CINEMA TICKET" else "ADD MANUALLY",
                fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = .4.sp,
                fontWeight = if (scan) FontWeight.Bold else FontWeight.SemiBold, color = foreground)
            Text(if (scan) "BookMyShow, PVR INOX, Cinepolis and more" else "Type in every detail yourself",
                fontSize = 14.sp, lineHeight = 20.sp, color = body)
        }
    }
}

@Composable
private fun ScreeningChoiceIcon(scan: Boolean, color: Color) {
    Canvas(Modifier.size(if (scan) 32.dp else 28.dp)) {
        val unit = size.width / 24f
        val stroke = Stroke(1.8f * unit, cap = androidx.compose.ui.graphics.StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round)
        val path = androidx.compose.ui.graphics.Path()
        fun line(vararg points: Pair<Int, Int>) {
            points.forEachIndexed { index, (x, y) ->
                if (index == 0) path.moveTo(x * unit, y * unit) else path.lineTo(x * unit, y * unit)
            }
        }
        if (scan) {
            line(4 to 7, 4 to 4, 7 to 4)
            line(17 to 4, 20 to 4, 20 to 7)
            line(20 to 17, 20 to 20, 17 to 20)
            line(7 to 20, 4 to 20, 4 to 17)
            line(4 to 12, 20 to 12)
        } else {
            line(13 to 5, 19 to 11)
            line(4 to 20, 9 to 19, 21 to 7, 16 to 2, 4 to 14, 4 to 20)
            line(3 to 22, 21 to 22)
        }
        drawPath(path, color, style = stroke)
    }
}

