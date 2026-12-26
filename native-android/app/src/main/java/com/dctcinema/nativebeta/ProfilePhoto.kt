package com.dctcinema.nativebeta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

internal object ProfilePhoto {
    private fun prefs(c:Context)=c.getSharedPreferences("dct_profile_avatar_v1",Context.MODE_PRIVATE)
    fun load(c:Context,owner:String)=prefs(c).getString(owner,null)
    private val artworkUrl = Regex(
        """https://image\.tmdb\.org/t/p/(?:w\d+|original)/[a-zA-Z0-9_-]+\.(?:jpe?g|png|webp)""", RegexOption.IGNORE_CASE
    )
    private val embeddedImage = Regex("""data:image/(?:jpe?g|png|webp);base64,[a-zA-Z0-9+/=]+""", RegexOption.IGNORE_CASE)

    fun supported(src: String): Boolean = src.length <= 750_000 && (artworkUrl.matches(src) || embeddedImage.matches(src))

    suspend fun save(context: Context, owner: String, src: String?) = withContext(Dispatchers.IO) {
        require(owner.isNotBlank() && (src == null || supported(src)))
        val edit = prefs(context).edit()
        if (src == null) edit.remove(owner) else edit.putString(owner, src)
        check(edit.commit())
    }

    suspend fun read(c:Context,uri:Uri):String=withContext(Dispatchers.IO){
        val raw=c.contentResolver.openInputStream(uri)?.use{input->
            val out=ByteArrayOutputStream();val b=ByteArray(8192);var total=0
            while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=10*1024*1024);out.write(b,0,n)}
            out.toByteArray()
        }?:error("Cannot open image")
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(raw,0,raw.size,bounds)
        require(bounds.outWidth>0&&bounds.outHeight>0)
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2048)sample*=2
        val bm=BitmapFactory.decodeByteArray(raw,0,raw.size,BitmapFactory.Options().apply{inSampleSize=sample})?:error("Image unavailable")
        try{
            val side=minOf(bm.width,bm.height)
            val crop=Bitmap.createBitmap(bm,(bm.width-side)/2,(bm.height-side)/2,side,side)
            try{
                val small=Bitmap.createScaledBitmap(crop,256,256,true)
                try{
                    val out=ByteArrayOutputStream();check(small.compress(Bitmap.CompressFormat.JPEG,85,out))
                    val photo="data:image/jpeg;base64,"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)
                    photo
                }finally{if(small!==crop)small.recycle()}
            }finally{if(crop!==bm)crop.recycle()}
        }finally{bm.recycle();raw.fill(0)}
    }
}

private data class AvatarChoice(val image: String, val label: String)

@Composable
internal fun ProfilePictureEditor(
    owner: String, current: String?, diary: List<Screening>, amoled: Boolean,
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
    var upload by remember(owner) { mutableStateOf(false) }
    var busy by remember(owner) { mutableStateOf(false) }
    var status by remember(owner) { mutableStateOf("") }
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
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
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
                        listOf("My movies", "Upload").forEachIndexed { index, label ->
                            val active = upload == (index == 1)
                            Box(Modifier.weight(1f).height(42.dp).clip(CircleShape)
                                .background(if (active) DctForeground else Color.Transparent)
                                .selectable(active, enabled = !busy, role = Role.Tab) { upload = index == 1; status = "" },
                                contentAlignment = Alignment.Center) {
                                Text(label, color = if (active) MaterialTheme.colorScheme.background else DctMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
                if (upload) {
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
                } else {
                    item { Text("From your diary", color = DctForeground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    if (library.isEmpty()) item { Text("No available pictures in your diary.", color = DctMuted, fontSize = 12.sp) }
                    items(library.chunked(3)) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { entry ->
                                val selected = choice?.image == entry.image
                                val tile = RoundedCornerShape(13.dp)
                                Column(Modifier.weight(1f).clip(tile).border(1.dp, if (selected) Color(0xFFC5A7FF) else Color.Transparent, tile)
                                    .selectable(selected, enabled = !busy, role = Role.Button) { choice = entry; status = "" }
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
                item {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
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
                }
            }
        }
    }
}
@Composable internal fun ProfileAvatar(photo:String?,modifier:Modifier){
    Box(modifier.clip(CircleShape).background(Color(0xFF39304E)),contentAlignment=Alignment.Center){
        if(photo!=null)NativePosterImage(photo,"Profile picture",Modifier.fillMaxSize())
        else Text("DT",color=Color(0xFFC8B8FF),fontWeight=FontWeight.ExtraBold,fontSize=12.sp)
    }
}
