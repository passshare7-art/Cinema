package com.dctcinema.nativeapp

import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

private val moods=listOf("Magical","Exciting","Emotional","Mind-blown","Nostalgic","Fun","Unforgettable","Other")
private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { array ->
    (0 until array.length()).map { array.optString(it) }
}.orEmpty()
private fun JSONObject.photos() = optJSONArray("photos")?.objects().orEmpty()

private fun card(context: Context, media: Media, memory: JSONObject): Intent {
    val bitmap=Bitmap.createBitmap(1080,1350,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    canvas.drawColor(0xff171528.toInt())
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xfff6c680.toInt();textSize=32f}
    canvas.drawText("DCT  /  CINEMA MEMORIES",64f,95f,paint)
    paint.color=android.graphics.Color.WHITE
    paint.textSize=62f
    canvas.drawText(memory.optString("title").take(26),64f,208f,paint)
    paint.textSize=34f
    canvas.drawText(memory.optString("date")+"   ·   "+memory.optString("location").take(30),64f,283f,paint)
    val files=memory.photos().take(2)
    val width=if(files.size==1) 950 else 467
    files.forEachIndexed { i,p ->
        val image=BitmapFactory.decodeFile(media.file(p.getString("file")).path) ?: return@forEachIndexed
        val x=64+i*(width+16)
        val scale=maxOf(width.toFloat()/image.width,545f/image.height)
        val dx=(image.width-width/scale).toInt()/2
        val dy=(image.height-545/scale).toInt()/2
        canvas.drawBitmap(image,Rect(dx,dy,image.width-dx,image.height-dy),Rect(x,350,x+width,895),paint)
        image.recycle()
    }
    memory.optString("story").chunked(46).take(5).forEachIndexed {i,line->canvas.drawText(line,64f,981f+47*i,paint)}
    paint.color=0xffd4bcff.toInt()
    canvas.drawText(memory.strings("moods").joinToString(" · ").take(48),64f,1280f,paint)
    val folder=File(context.cacheDir,"share").apply {mkdirs()}
    val file=File.createTempFile("memory-", ".png",folder)
    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    bitmap.recycle()
    val uri=FileProvider.getUriForFile(context,context.packageName+".shares",file)
    return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type="image/png";putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    },"Share memory").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

@Composable fun Memories() {
    val j=LocalJournal.current
    val studio=LocalStudio.current
    val media=studio.media(j.owner)
    val scope=rememberCoroutineScope()
    var search by remember {mutableStateOf("")}
    var mood by remember {mutableStateOf("All")}
    var collection by remember {mutableStateOf("All")}
    var edit by remember {mutableStateOf<JSONObject?>(null)}
    var remove by remember {mutableStateOf<Memory?>(null)}
    val rows=j.memories.map {it to JSONObject(it.payload)}.sortedByDescending {it.second.optString("updatedAt")}
    Page {
        Kicker("Your scrapbook")
        Display("Cinema Memories",40)
        Button({ edit=JSONObject().put("id",UUID.randomUUID().toString()) }) {Text("＋ Save a memory")}
        Field("Search stories and places",search) {search=it}
        Choices(listOf("All")+moods,mood) {mood=it}
        if(rows.any {it.second.strings("collections").isNotEmpty()}) {
            Choices(listOf("All")+rows.flatMap {it.second.strings("collections")},collection) {collection=it}
        }
        if(rows.isEmpty()) Note("Add a photograph or write about a moment from the theatre.")
        rows.filter {(_,r)-> (mood=="All" || mood in r.strings("moods")) &&
            (collection=="All" || collection in r.strings("collections")) &&
            listOf("title","location","story").any { r.optString(it).contains(search,true) } }.forEach { (item,r)->
            Panel(tint=Lilac) {
                val photos=r.photos()
                photos.getOrNull(r.optInt("coverIndex",0))?.let {
                    AsyncImage(media.file(it.getString("file")),it.optString("caption"),Modifier.fillMaxWidth().height(210.dp),contentScale=ContentScale.Crop)
                }
                Display(r.optString("title"),28)
                Note(r.optString("date")+"  ·  "+r.optString("location"))
                j.shown.find {it.id.toString()==r.optString("movieId")}?.let {Note(it.title,Gold)}
                Text(r.optString("story"))
                Note((r.strings("moods")+r.strings("collections")).joinToString(" · "),Lilac)
                Row {
                    TextButton({edit=r}) {Text("Edit")}
                    TextButton({scope.launch {
                        try {studio.app.startActivity(withContext(Dispatchers.IO) {card(studio.app,media,r)})}
                        catch (_:Exception) {studio.notify("Sharing unavailable")}
                    }}) {Text("Share")}
                    TextButton({remove=item}) {Text("Delete")}
                }
            }
        }
    }
    edit?.let { entry -> MemoryEditor(entry) {edit=null} }
    remove?.let {item -> AlertDialog(onDismissRequest={remove=null},title={Text("Delete this local memory?")},
        confirmButton={TextButton({studio.task("Removed") {studio.db.diary().remove(item)};remove=null}) {Text("Delete")}},
        dismissButton={TextButton({remove=null}) {Text("Cancel")}}) }
}

@Composable private fun MemoryEditor(entry: JSONObject,close: ()->Unit) {
    val j=LocalJournal.current
    val studio=LocalStudio.current
    val media=studio.media(j.owner)
    val scope=rememberCoroutineScope()
    var title by remember {mutableStateOf(entry.optString("title"))}
    var story by remember {mutableStateOf(entry.optString("story"))}
    var date by remember {mutableStateOf(entry.optString("date",LocalDate.now().toString()))}
    var place by remember {mutableStateOf(entry.optString("location"))}
    var selected by remember {mutableStateOf(entry.strings("moods"))}
    var collection by remember {mutableStateOf(entry.strings("collections").joinToString(", "))}
    var movie by remember {mutableStateOf(entry.stringOrEmpty("movieId"))}
    val photos=remember {entry.photos().map {JSONObject(it.toString())}.toMutableStateList()}
    var cover by remember {mutableStateOf(photos.getOrNull(entry.optInt("coverIndex",0)))}
    var busy by remember {mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(GetMultipleContents()) {uris ->
        scope.launch {
            busy=true
            try {
                for(uri in uris) {
                    val key=withContext(Dispatchers.IO) {media.put(photoUri(studio.app,uri,1400))}
                    photos+=JSONObject().put("file",key).put("caption","")
                }
            } catch (_:Exception) {studio.notify("Could not open a photograph")}
            finally {busy=false}
        }
    }
    Sheet(close) {
        Display("Save a moment")
        Field("Title",title) {title=it}
        Field("Date",date) {date=it}
        Field("Location",place) {place=it}
        Field("Your story",story,lines=4) {story=it}
        Field("Collections, separated by commas",collection) {collection=it}
        Kicker("Connect a screening")
        val movies=j.shown.filterNot {it.legacy}.associate { "${it.title} · ${it.date} #${it.id}" to it.id.toString() }
        Choices(listOf("None")+movies.keys,movies.entries.find {it.value==movie}?.key ?: "None") {movie=movies[it].orEmpty()}
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            moods.forEach { mood -> FilterChip(mood in selected,{selected=if(mood in selected) selected-mood else selected+mood},{Text(mood)}) }
        }
        photos.toList().forEachIndexed { i,item ->
            key(item) {
                var caption by remember {mutableStateOf(item.optString("caption"))}
                AsyncImage(media.file(item.getString("file")),caption,Modifier.fillMaxWidth().height(150.dp))
                Field("Caption",caption) {caption=it;item.put("caption",it)}
                Row {
                    TextButton({cover=item}) { Text(if((cover ?: photos.firstOrNull())==item)"★ Cover" else "Set cover") }
                    TextButton({photos.add(i-1,photos.removeAt(i))},enabled=i>0) {Text("Earlier")}
                    TextButton({photos.removeAt(i);if(cover==item) cover=null}) {Text("Remove")}
                }
            }
        }
        OutlinedButton({picker.launch("image/*")},enabled=!busy) {Text("Add photos")}
        Button({
            if(runCatching {LocalDate.parse(date)}.isFailure) {studio.notify("Use YYYY-MM-DD");return@Button}
            val now=Instant.now().toString()
            val doc=JSONObject(entry.toString()).put("title",title.ifBlank {"Untitled memory"}).put("story",story)
                .put("date",date).put("location",place).put("moods",JSONArray(selected))
                .put("movieId",movie.ifBlank {null} ?: JSONObject.NULL)
                .put("photos",JSONArray(photos)).put("coverIndex",photos.indexOf(cover).coerceAtLeast(0))
                .put("createdAt",entry.optString("createdAt",now)).put("updatedAt",now)
                .put("collections",JSONArray(collection.split(",").map {it.trim()}.filter {it.isNotBlank()}))
            studio.task("Saved on this device",close) {
                studio.db.diary().save(Memory(j.owner,doc.getString("id"),doc.toString()))
            }
        },enabled=!busy && (story.isNotBlank() || title.isNotBlank() || photos.isNotEmpty())) {Text("Save memory")}
    }
}
