package com.dctcinema.nativeapp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@Composable fun Field(label: String, text: String, number: Boolean = false, secret: Boolean = false,
                      lines: Int = 1, edit: (String)->Unit) {
    OutlinedTextField(text,edit,Modifier.fillMaxWidth().testTag(label),label={ Text(label) },singleLine=lines==1,minLines=lines,
        visualTransformation=if(secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions=KeyboardOptions(keyboardType=when { secret-> KeyboardType.Password; number-> KeyboardType.Decimal; else -> KeyboardType.Text }))
}

@Composable fun Rating(label: String, value: Double, change: (Double)->Unit) {
    Line(label,if(value>0) "★ $value" else "Unrated",Gold)
    Choices(listOf("–")+(1..10).map { (it*.5).toString() },if(value>0)value.toString() else "–") {
        change(it.toDoubleOrNull() ?: 0.0)
    }
}

@Composable fun ScreeningForm(old: Visit?, period: YearMonth, scan: Boolean, close: ()->Unit, saved: (String)->Unit) {
    val s = LocalStudio.current
    val j = LocalJournal.current
    val row = old?.json ?: JSONObject()
    val startedAt = rememberSaveable { old?.revision ?: -1L }
    val stale = startedAt != (old?.revision ?: -1L) || old?.state == CONFLICT
    val scope = rememberCoroutineScope()
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var cinema by rememberSaveable { mutableStateOf(old?.cinema.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(old?.date ?: if (period==YearMonth.now()) LocalDate.now().toString() else period.atDay(1).toString()) }
    var time by rememberSaveable { mutableStateOf(row.stringOrEmpty("time")) }
    var seats by rememberSaveable { mutableStateOf(row.stringOrEmpty("seats")) }
    var reference by rememberSaveable { mutableStateOf(row.stringOrEmpty("bookingId")) }
    var platform by rememberSaveable { mutableStateOf(row.stringOrEmpty("ticketPlatform")) }
    var format by rememberSaveable { mutableStateOf(old?.format ?: "Standard") }
    var rating by rememberSaveable { mutableDoubleStateOf(old?.rating ?: 0.0) }
    var genre by rememberSaveable { mutableStateOf(old?.genre.orEmpty()) }
    var original by rememberSaveable { mutableStateOf(old?.original?.decimal().orEmpty()) }
    var paid by rememberSaveable { mutableStateOf(old?.paid?.decimal().orEmpty()) }
    var pinned by rememberSaveable { mutableStateOf(old?.pinned ?: false) }
    var image by remember { mutableStateOf(old?.poster.orEmpty()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var matches by remember { mutableStateOf(emptyList<JSONObject>()) }
    var chosen by remember { mutableStateOf(old?.title.orEmpty()) }
    var duplicate by remember { mutableStateOf(false) }
    val ticket = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            busy=true
            status="Reading your ticket…"
            try {
                val result=withContext(Dispatchers.IO) { scanTicket(s.app,uri) }
                with(result) {
                    if (this.title.isNotBlank()) title=this.title
                    if (this.cinema.isNotBlank()) cinema=this.cinema
                    if (this.date.isNotBlank()) date=this.date
                    if (this.time.isNotBlank()) time=this.time
                    if (this.seats.isNotBlank()) seats=this.seats
                    if (bookingId.isNotBlank()) reference=bookingId
                    if (this.original.isNotBlank()) original=this.original
                    if (this.paid.isNotBlank()) paid=this.paid
                    if (this.format.isNotBlank()) format=this.format
                    platform=this.platform
                }
                status="Check the suggested details and select the correct poster before saving."
            } catch (_: Exception) { status="Could not read this ticket. Try a clearer image or enter the details." }
            finally { busy=false }
        }
    }
    val poster = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri!=null) scope.launch {
            try { image=withContext(Dispatchers.IO) { photoUri(s.app,uri,540) } }
            catch (_: Exception) { status="Choose an image under 10 MB." }
        }
    }
    val types = arrayOf("image/*","application/pdf")
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(scan) { if(scan && !launched) {launched=true; ticket.launch(types)} }
    LaunchedEffect(title,chosen) {
        matches=emptyList()
        if(j.owner!=GUEST && title!=chosen && title.trim().length in 2..100) {
            delay(400)
            try { matches=withContext(Dispatchers.IO) {s.accounts.api(j.owner).search(title.trim())} }
            catch (_:java.io.IOException) { status="Movie service unavailable. You can still enter a film manually." }
        }
    }
    fun submit(force: Boolean) {
        if (busy || stale) return
        try {
            LocalDate.parse(date)
            if (time.isNotBlank()) LocalTime.parse(time)
            require(title.isNotBlank())
            val cost = original.toPaise()
            val amount = paid.toPaise()
            require(cost>=0 && amount>=0)
            val base=old ?: Visit(j.owner,System.currentTimeMillis(),"{}")
            val next=base.edited {
                put("title",title.trim()); put("cin",cinema.trim()); put("date",date)
                put("time",time); put("seats",seats); put("bookingId",reference); put("ticketPlatform",platform)
                put("fmt",format); put("g",genre.ifEmpty { null } ?: JSONObject.NULL)
                put("masterpiece",pinned); put("rating",if (rating==0.0) JSONObject.NULL else rating)
                put("price",amount.decimal().toBigDecimal()); put("disc",(cost-amount).decimal().toBigDecimal())
                put("img",image.ifEmpty { null } ?: JSONObject.NULL)
            }
            busy=true
            scope.launch {
                try { withContext(Dispatchers.IO) {s.save(old,next,force)}; saved(date) }
                catch (_: SimilarScreening) { duplicate=true }
                catch (_: Exception) { status="A newer revision exists or storage failed. Your original record was kept." }
                finally { busy=false }
            }
        } catch (_: Exception) { status="Enter a title, valid date, optional 24-hour time and both nonnegative prices." }
    }
    Sheet(close) {
        Display(if(old==null) "Add a screening" else "Edit screening")
        Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Artwork(image,title.ifBlank { "Cinema" },Modifier.size(84.dp,122.dp))
            Column {
                Button({ticket.launch(types)},enabled=!busy) { Text("Scan ticket / PDF") }
                OutlinedButton({poster.launch("image/*")}) { Text("Choose poster") }
            }
        }
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Field("Movie title",title) {title=it}
        val local = remember(title,chosen,j.shown) {
            if (title == chosen) emptyList() else localMatches(title,j.shown)
        }
        if (j.owner==GUEST) Note("Matching your diary offline. Connect a test account to search TMDB.")
        if (local.isNotEmpty()) Kicker("From your diary")
        for (film in local) Row(Modifier.fillMaxWidth().clickable {
            title=film.title
            chosen=film.title
            image=film.poster
            genre=film.genre
            matches=emptyList()
        },horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Artwork(film.poster,film.title,Modifier.size(42.dp,62.dp))
            Column { Text(film.title); Note("Use poster and genre") }
        }
        for (film in matches) Row(Modifier.fillMaxWidth().clickable {
            title=film.optString("title"); chosen=title; image=film.stringOrEmpty("poster_path").let { if(it.isBlank()) "" else "https://image.tmdb.org/t/p/w342$it" }
            val ids=film.optJSONArray("genre_ids") ?: JSONArray()
            genre=(0 until ids.length()).firstNotNullOfOrNull {genreIds[ids.getInt(it)]} ?: "Other"
            matches=emptyList()
        },horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Artwork(film.stringOrEmpty("poster_path"),film.optString("title"),Modifier.size(42.dp,62.dp))
            Text(film.optString("title")+" · "+film.optString("release_date").take(4))
        }
        Field("Cinema",cinema) {cinema=it}
        Choices(j.shown.map {it.cinema}.filter {it.isNotBlank()}.distinct().take(8)+listOf("PVR IMAX","Inox Luxe","Cinepolis VIP"),cinema) {cinema=it}
        Field("Date watched · YYYY-MM-DD",date) {date=it}
        Field("Show time · HH:mm",time) {time=it}
        Choices(formats,format) {format=it}
        Field("Seats",seats) {seats=it}
        Field("Booking reference",reference) {reference=it}
        Field("Ticket platform",platform) {platform=it}
        Panel(tint=Gold) {
            Kicker("Ticket receipt")
            Field("Original price ₹",original,true) {original=it}
            Field("Paid ₹",paid,true) {paid=it}
            Line("Savings",runCatching {rupees(original.toPaise()-paid.toPaise())}.getOrDefault("—"),Mint)
        }
        Kicker("Genre")
        Choices(genres,genre) {genre=it}
        Rating("Personal rating",rating) {rating=it}
        Row(verticalAlignment=Alignment.CenterVertically) {
            Switch(pinned,{pinned=it}); Text("  Masterpiece")
        }
        if(status.isNotEmpty()) Note(status,Gold)
        if(stale) Note("This visit changed. Reopen the latest version before saving.",Gold)
        Button({submit(false)},Modifier.fillMaxWidth(),enabled=!busy && !stale) {Text("Save screening")}
    }
    if(duplicate) AlertDialog(onDismissRequest={duplicate=false},title={Text("Another visit?")},
        text={Text("A similar screening already exists. Save this as a separate visit?")},
        confirmButton={TextButton({duplicate=false;submit(true)}) {Text("Save repeat visit")}},
        dismissButton={TextButton({duplicate=false}) {Text("Go back")}})
}

@Composable fun Details(item: Visit, close: ()->Unit, action: (String)->Unit) {
    val studio=LocalStudio.current
    var deleting by remember {mutableStateOf(false)}
    Sheet(close) {
        Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Artwork(item.poster,item.title,Modifier.size(100.dp,148.dp))
            Column { Display(item.title); Note(item.date); Note(item.cinema); Note("${item.format} · ${item.genre}",Lilac) }
        }
        Panel {
            Line("Paid",rupees(item.paid));Line("Original",rupees(item.original));Line("Saved",rupees(item.saving),Mint)
            for ((k,l) in listOf("time" to "Show time","seats" to "Seats","bookingId" to "Booking ID","ticketPlatform" to "Booked with")) {
                if(item.json.stringOrEmpty(k).isNotBlank()) Line(l,item.json.getString(k))
            }
            if (item.rating>0) Line("Personal rating","★ ${item.rating} / 5",Gold)
        }
        if(item.state==CONFLICT) {
            val other=JSONObject(requireNotNull(item.remote))
            Note("A different cloud version was found. Local edits are protected.",Gold)
            Text("Cloud copy · ${other.optString("title")} · ${other.optString("date")}")
            Note("Both copies are retained. Resolve from the original device before more edits.")
        } else {
            Button({ action("Edit") },Modifier.fillMaxWidth()) {Text("Edit screening")}
            OutlinedButton({studio.change(item) {put("masterpiece",!item.pinned)}},Modifier.fillMaxWidth()) {
                Text(if(item.pinned) "Remove from Masterpiece" else "Mark as Masterpiece")
            }
            OutlinedButton({action("Review")},Modifier.fillMaxWidth()) {Text("Personal review")}
            TextButton({deleting=true}) {Text("Delete screening",color=MaterialTheme.colorScheme.error)}
        }
    }
    if(deleting) AlertDialog(onDismissRequest={deleting=false},title={Text("Delete this screening?")},
        text={Text(if(item.owner==GUEST)"It will be hidden from this local diary." else "Deletion will sync to your test account.")},
        confirmButton={TextButton({studio.delete(item);close()}) {Text("Delete")}},
        dismissButton={TextButton({deleting=false}) {Text("Cancel")}})
}
