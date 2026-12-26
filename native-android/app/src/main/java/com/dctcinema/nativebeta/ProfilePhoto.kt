package com.dctcinema.nativebeta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import org.json.JSONObject

internal object ProfilePhoto {
    private fun prefs(c:Context)=c.getSharedPreferences("dct_profile_avatar_v1",Context.MODE_PRIVATE)
    fun load(c:Context,owner:String)=prefs(c).getString(owner,null)
    private val artworkUrl = Regex(
        """https://image\.tmdb\.org/t/p/(?:w\d+|original)/[a-zA-Z0-9_-]+\.(?:jpe?g|png|webp)""", RegexOption.IGNORE_CASE
    )
    private val embeddedImage = Regex("""data:image/(?:jpe?g|png|webp);base64,[a-zA-Z0-9+/=]+""", RegexOption.IGNORE_CASE)

    fun supported(src: String): Boolean = src.length <= 750_000 && (artworkUrl.matches(src) || embeddedImage.matches(src))

    fun tmdbImage(path: String, size: String): String? =
        "https://image.tmdb.org/t/p/$size$path".takeIf { artworkUrl.matches(it) }

    suspend fun save(context: Context, owner: String, src: String?) = withContext(Dispatchers.IO) {
        require(owner.isNotBlank() && (src == null || supported(src)))
        val edit = prefs(context).edit()
        if (src == null) edit.remove(owner) else edit.putString(owner, src)
        check(edit.commit())
    }

    suspend fun read(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 10 * 1024 * 1024)
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        } ?: error("Cannot open image")
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("Image unavailable")
            try {
                val matrix = if (bounds.outMimeType == "image/jpeg") jpegOrientation(raw) else Matrix()
                val side = minOf(decoded.width, decoded.height)
                val crop = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2,
                    side, side, matrix, true)
                try {
                    val small = Bitmap.createScaledBitmap(crop, 256, 256, true)
                    try {
                        val jpeg = ByteArrayOutputStream()
                        check(small.compress(Bitmap.CompressFormat.JPEG, 85, jpeg))
                        "data:image/jpeg;base64," + Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
                    } finally {
                        if (small !== crop) small.recycle()
                    }
                } finally {
                    if (crop !== decoded) crop.recycle()
                }
            } finally {
                decoded.recycle()
            }
        } finally {
            raw.fill(0)
        }
    }

    private fun jpegOrientation(raw: ByteArray): Matrix {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(raw)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
            }
        }
    }
}

internal data class AvatarChoice(val image: String, val label: String)
internal data class AvatarGroup(val label: String, val choices: List<AvatarChoice>)

internal fun parseProfileArtwork(response: JSONObject, title: String): List<AvatarGroup> {
    val cast = response.optJSONArray("cast")
    val people = (0 until minOf(cast?.length() ?: 0, 20)).mapNotNull { index ->
        val person = cast?.optJSONObject(index) ?: return@mapNotNull null
        val image = ProfilePhoto.tmdbImage(person.optString("profile_path"), "w185") ?: return@mapNotNull null
        val label = listOf(person.optString("character").trim(), person.optString("name").trim())
            .filter(String::isNotBlank).joinToString(" · ").ifBlank { "Cast portrait" }
        AvatarChoice(image, label)
    }
    fun images(key: String, size: String, label: String): List<AvatarChoice> {
        val array = response.optJSONArray(key)
        return (0 until minOf(array?.length() ?: 0, 20)).mapNotNull { i ->
            ProfilePhoto.tmdbImage(array?.optString(i).orEmpty(), size)?.let { AvatarChoice(it, "$title $label ${i + 1}") }
        }
    }
    return listOf(AvatarGroup("Character & cast portraits", people), AvatarGroup("Movie posters", images("posters", "w342", "poster")),
        AvatarGroup("Movie scenes", images("backdrops", "w780", "scene")))
        .map { it.copy(choices = it.choices.distinctBy(AvatarChoice::image)) }.filter { it.choices.isNotEmpty() }
}

private enum class AvatarTab(val label: String) { Diary("My movies"), Artwork("Movie artwork"), Upload("Upload") }

@Composable
internal fun ProfilePictureEditor(
    owner: String, current: String?, diary: List<Screening>, amoled: Boolean,
    searchMovies: suspend (String) -> List<MovieHit>, loadArtwork: suspend (MovieHit) -> List<AvatarGroup>,
    close: () -> Unit, saved: (String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val edge = Color.White.copy(alpha = .12f)
    val library = remember(diary) {
        diary.asSequence().filter { ProfilePhoto.supported(it.poster) }
            .distinctBy { it.poster }.take(120).map { AvatarChoice(it.poster, it.title) }.toList()
    }
    var choice by remember(owner, current) {
        mutableStateOf(current?.let { src -> library.firstOrNull { it.image == src } ?: AvatarChoice(src, "Profile picture") })
    }
    var tab by remember(owner) { mutableStateOf(AvatarTab.Diary) }
    var busy by remember(owner) { mutableStateOf(false) }
    var status by remember(owner) { mutableStateOf("") }
    var query by remember(owner) { mutableStateOf("") }
    var results by remember(owner) { mutableStateOf(emptyList<MovieHit>()) }
    var movie by remember(owner) { mutableStateOf<MovieHit?>(null) }
    var groups by remember(owner) { mutableStateOf(emptyList<AvatarGroup>()) }
    var lookup by remember(owner) { mutableStateOf<Job?>(null) }
    var loadingArt by remember(owner) { mutableStateOf(false) }
    fun cancelLookup() {
        lookup?.cancel()
        lookup = null
        loadingArt = false
        status = ""
    }
    fun requestArt(failure: String, load: suspend () -> Unit) {
        cancelLookup()
        loadingArt = true
        lookup = scope.launch {
            try {
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                status = failure
            } finally {
                if (coroutineContext[Job]?.isActive == true) loadingArt = false
            }
        }
    }
    fun search() {
        val term = query.trim()
        if (term.length < 2) {
            status = "Enter at least two letters."
            return
        }
        results = emptyList()
        requestArt("Movie search is unavailable. Try again or check Movie services in Settings.") {
            val found = searchMovies(term)
            currentCoroutineContext().ensureActive()
            results = found
            status = if (found.isEmpty()) "No movies found." else "Choose a movie to see its artwork."
        }
    }
    fun openMovie(hit: MovieHit) {
        movie = hit
        val starting = listOf(AvatarChoice(hit.poster, "${hit.title} poster"), AvatarChoice(hit.backdrop, "${hit.title} scene"))
            .filter { ProfilePhoto.supported(it.image) }
        groups = if (starting.isEmpty()) emptyList() else listOf(AvatarGroup(hit.title, starting))
        requestArt("More artwork unavailable. You can still choose a poster or upload an image.") {
            val additional = loadArtwork(hit)
            currentCoroutineContext().ensureActive()
            groups += additional
            if (groups.isEmpty()) status = "No available pictures for this movie."
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                choice = AvatarChoice(ProfilePhoto.read(context, uri), "Uploaded picture")
                status = ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "Choose a supported image under 10 MB."
            } finally {
                busy = false
            }
        }
    }
    Dialog(onDismissRequest = { if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focusManager = LocalFocusManager.current
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.BottomCenter) {
            val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            LazyColumn(
                Modifier.widthIn(max = 512.dp).fillMaxWidth().heightIn(max = maxHeight * .92f)
                    .clip(shape).background(MaterialTheme.colorScheme.background).border(1.dp, edge, shape)
                    .testTag("profile-picture-editor"),
                contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("Profile picture", color = DctForeground, fontFamily = DctSerif, fontSize = 30.sp, lineHeight = 35.sp)
                            Text("Make your cinema diary yours.", color = DctMuted, fontSize = 13.sp)
                        }
                        Box(Modifier.size(40.dp).clip(CircleShape).background(dctGlass(amoled))
                            .clickable(enabled = !busy, role = Role.Button, onClick = close)
                            .semantics { contentDescription = "Close profile picture" }, contentAlignment = Alignment.Center) {
                            Text("×", color = DctForeground, fontSize = 22.sp)
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        val preview = RoundedCornerShape(24.dp)
                        Box(Modifier.size(88.dp).clip(preview).background(Color(0xFF171722)).border(1.dp, edge, preview),
                            contentAlignment = Alignment.Center) {
                            val selected = choice
                            if (selected == null) Text("DT", color = Color(0xFFAEB9FF), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                            else NativePosterImage(selected.image, "Selected picture", Modifier.fillMaxSize())
                        }
                        Text(choice?.label ?: "DCT Cinema", color = DctForeground, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        Text("Shown on your Home logo and account", color = DctMuted, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth().clip(CircleShape).background(dctGlass(amoled)).border(1.dp, edge, CircleShape).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        AvatarTab.entries.forEach { option ->
                            val active = tab == option
                            Box(Modifier.weight(1f).height(42.dp).clip(CircleShape)
                                .background(if (active) DctForeground else Color.Transparent)
                                .selectable(active, enabled = !busy, role = Role.Tab) {
                                    if (tab != option) {
                                        cancelLookup()
                                        movie = null
                                        tab = option
                                    }
                                },
                                contentAlignment = Alignment.Center) {
                                Text(option.label, color = if (active) MaterialTheme.colorScheme.background else DctMuted, fontSize = 11.sp,
                                    textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                if (tab == AvatarTab.Upload) {
                    item {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(dctGlass(amoled))
                            .border(1.dp, edge, RoundedCornerShape(18.dp)).clickable(enabled = !busy, role = Role.Button) {
                                picker.launch(arrayOf("image/*"))
                            }.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Choose from gallery", color = DctForeground, fontWeight = FontWeight.SemiBold)
                            Text("Images are cropped to a square. Maximum 10 MB.", color = DctMuted, fontSize = 11.sp,
                                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                } else if (tab == AvatarTab.Diary) {
                    item { Text("From your diary", color = DctForeground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    if (library.isEmpty()) item { Text("No available pictures in your diary.", color = DctMuted, fontSize = 12.sp) }
                    avatarRows(library, choice, amoled, busy) { choice = it; status = "" }
                } else if (movie == null) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(query, { query = it.take(100); cancelLookup(); results = emptyList() },
                                modifier = Modifier.weight(1f).testTag("profile-artwork-search"), singleLine = true,
                                label = { Text("Search any movie", fontSize = 12.sp) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus(); search() }))
                            OutlinedButton(enabled = !busy, onClick = { focusManager.clearFocus(); search() },
                                contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Search", fontSize = 12.sp) }
                        }
                        Text("Find iconic films, characters and scenes.", color = DctMuted, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                    items(results) { hit ->
                        OutlinedButton(enabled = !busy, onClick = { openMovie(hit) }, modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)) {
                            Text(hit.title + hit.year.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty(),
                                modifier = Modifier.fillMaxWidth(), fontSize = 13.sp)
                        }
                    }
                } else {
                    item {
                        OutlinedButton(enabled = !busy, onClick = { cancelLookup(); movie = null }) { Text("‹ Back to movie search") }
                    }
                    groups.forEach { group ->
                        item { Text(group.label, color = DctForeground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                        avatarRows(group.choices, choice, amoled, busy) { choice = it; status = "" }
                    }
                }
                item {
                    if (busy || loadingArt) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (status.isNotBlank()) Text(status, color = DctMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = { choice = null; status = "Default logo selected." },
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Default logo", color = DctForeground, fontSize = 13.sp)
                        }
                        Button(enabled = !busy, onClick = {
                            val selected = choice?.image
                            busy = true
                            scope.launch {
                                try {
                                    ProfilePhoto.save(context, owner, selected)
                                    saved(selected)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    status = "Could not save your picture. Try again."
                                } finally {
                                    busy = false
                                }
                            }
                        }, modifier = Modifier.weight(1.4f), colors = ButtonDefaults.buttonColors(
                            containerColor = DctForeground, contentColor = MaterialTheme.colorScheme.background)) {
                            Text("Save picture", fontSize = 13.sp)
                        }
                    }
                    Text("Picture saved on this device.", color = DctMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 12.dp))
                    if (tab == AvatarTab.Artwork) Text("Movie artwork and cast photos provided by TMDB.",
                        color = DctMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

private fun LazyListScope.avatarRows(
    choices: List<AvatarChoice>, choice: AvatarChoice?, amoled: Boolean, busy: Boolean, select: (AvatarChoice) -> Unit
) {
    items(choices.chunked(3)) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { entry ->
                val selected = choice?.image == entry.image
                val tile = RoundedCornerShape(13.dp)
                Column(Modifier.weight(1f).clip(tile).border(1.dp, if (selected) Color(0xFFC5A7FF) else Color.Transparent, tile)
                    .selectable(selected, enabled = !busy, role = Role.Button) { select(entry) }
                    .semantics { contentDescription = "Choose ${entry.label}" }.padding(4.dp)) {
                    NativePosterImage(entry.image, "", Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                        .background(dctGlass(amoled)))
                    Text(entry.label, color = DctForeground, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
@Composable internal fun ProfileAvatar(photo:String?,modifier:Modifier){
    Box(modifier.clip(CircleShape).background(Color(0xFF39304E)),contentAlignment=Alignment.Center){
        if(photo!=null)NativePosterImage(photo,"Profile picture",Modifier.fillMaxSize())
        else Text("DT",color=Color(0xFFC8B8FF),fontWeight=FontWeight.ExtraBold,fontSize=12.sp)
    }
}
