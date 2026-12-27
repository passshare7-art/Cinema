package com.dctcinema.nativebeta

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.time.LocalDate

@Composable internal fun NativeSettings(session:Session,amoled:Boolean,onAppearance:(Boolean)->Unit,profilePhoto:String?,onPhoto:(String?)->Unit,onImported:()->Unit,close:()->Unit,signOut:()->Unit,diary:List<Screening> = emptyList(), backupImporter: BackupImporter = BackupImporter.Default){
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    var section by remember{mutableStateOf("Account")}
    var profileEditor by remember(session.id) { mutableStateOf(false) }
    var working by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    var category by remember{mutableStateOf("other")}
    var message by remember{mutableStateOf("")}
    var apiKey by remember{mutableStateOf("")}
    var showRemove by remember{mutableStateOf(false)}
    var importPreview by remember(session.id){mutableStateOf<BackupPreview?>(null)}
    val now=java.time.YearMonth.now(java.time.ZoneId.of("Asia/Kolkata"))
    var reportYearly by remember{mutableStateOf(false)}
    var reportMonth by remember{mutableStateOf(now.toString())}
    var reportYear by remember{mutableStateOf(now.year.toString())}
    var reportRequest by remember{mutableStateOf<String?>(null)}
    val reportPeriod=SpendingReport.period(if(reportYearly)reportYear else reportMonth,reportYearly)
    val topics=linkedMapOf("vault" to "Gift card vault","privacy" to "Privacy / data / account deletion","account" to "Account access","other" to "Other")
    fun work(block:suspend ()->String){
        if(working)return
        working=true;status=""
        scope.launch{try{status=block()}catch(e:CancellationException){throw e}catch(e:Exception){status="Operation could not be confirmed. Please retry."}finally{working=false}}
    }
    if (profileEditor) key(session.id) {
        ProfilePictureEditor(session.id, profilePhoto, diary, amoled,
            searchMovies = { query -> Backend.search(session, query) },
            loadArtwork = { movie -> Backend.profileArtwork(session, movie) },
            close = { profileEditor = false }) { photo ->
            onPhoto(photo)
            profileEditor = false
            status = "Profile picture saved on this device."
        }
    }
    val importPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)work{val file=DiaryBackup.read(context,uri);importPreview=backupImporter.preview(session,file);"Backup checked against your cloud diary."}}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        if(uri!=null)work{
            // A failed or stale screen load is not a trustworthy backup source.
            val currentDiary=Backend.movies(session)
            val a=JSONArray()
            currentDiary.forEach{a.put(JSONObject(it.raw).put("id",it.id.toLong()))}
            val bytes=JSONObject().put("app","dct-cinema").put("visits",a).toString(2).toByteArray(Charsets.UTF_8)
            withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri,"wt")?.use{it.write(bytes)}?:error("File unavailable")}
            "Diary backup saved: "+currentDiary.size+" screenings. Gift cards and device-only data are not included."
        }
    }
    val spendingExport=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")){uri->
        val requested=reportRequest
        reportRequest=null
        if(uri!=null&&requested!=null)work{
            val currentDiary=Backend.movies(session)
            val report=SpendingReport.generate(currentDiary,requested)
            withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri,"wt")?.use{it.write(report.csv.toByteArray(Charsets.UTF_8))}?:error("File unavailable")}
            "Spending report saved: "+report.count+" screenings."
        }
    }
    importPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = { if (!working) importPreview = null },
            title = { Text("Import diary backup?") },
            text = {
                Column(Modifier.heightIn(max = 350.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Account: " + session.email)
                    Text("New screenings: " + preview.plan.eligible.size)
                    Text("Already present (skip): " + preview.plan.existing)
                    Text("Previously deleted (skip): " + preview.plan.deleted)
                    Text("Duplicate entries (skip): " + preview.file.duplicates)
                    Text("Invalid entries (skip): " + preview.file.invalid)
                    Text("Only import your own backup. Existing screenings stay unchanged and deleted entries stay deleted.", fontSize = 12.sp)
                    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = !working && preview.plan.eligible.isNotEmpty(), onClick = {
                    work {
                        val result = backupImporter.apply(session, preview)
                        importPreview = null
                        onImported()
                        if (result.interrupted)
                            "Import stopped. Added: ${result.inserted}. Skipped: ${result.skipped}. Unconfirmed: ${result.unconfirmed}. Preview the file again before retrying."
                        else "Imported ${result.inserted} new ${if (result.inserted == 1) "screening" else "screenings"}. ${result.skipped} skipped during import."
                    }
                }) { Text("Import missing records") }
            },
            dismissButton = { TextButton(enabled = !working, onClick = { importPreview = null }) { Text("Cancel") } }
        )
    }
    if(showRemove)AlertDialog(onDismissRequest={showRemove=false},title={Text("Use shared movie connection?")},text={Text("Remove your personal TMDB key from your account. This also affects the website.")},confirmButton={TextButton(onClick={showRemove=false;work{Backend.call("/rest/v1/tmdb_settings?user_id=eq."+session.id,session.token,method="DELETE",prefer="return=minimal");"App connection selected."}}){Text("Remove personal key")}},dismissButton={TextButton(onClick={showRemove=false}){Text("Cancel")}})
    androidx.compose.ui.window.Dialog(onDismissRequest={if(!working)close()},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        CompositionLocalProvider(LocalContentColor provides DctForeground) {
        Column(Modifier.fillMaxSize().dctBackdrop(amoled).safeDrawingPadding().padding(horizontal=18.dp,vertical=20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("Settings",Modifier.weight(1f),fontFamily=DctSerif,fontSize=34.sp,lineHeight=38.sp);TextButton(enabled=!working,onClick=close){Text("×",fontSize=24.sp)}}
            LazyRow(modifier = Modifier.testTag("settings-sections"), horizontalArrangement=Arrangement.spacedBy(4.dp)){items(listOf("Account","Appearance","Movie services","Data","Legal & support")){item->FilterChip(selected=section==item,enabled=!working,onClick={section=item;status=""},label={Text(item,fontSize=11.sp)})}}
            when(section){
                "Account"->{
                    Column(Modifier.fillMaxWidth().padding(vertical=16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Box(Modifier.size(64.dp).clickable(enabled=!working){profileEditor=true},contentAlignment=Alignment.Center){
                            ProfileAvatar(profilePhoto,Modifier.size(64.dp))
                            Box(Modifier.align(Alignment.BottomEnd).size(23.dp).background(DctForeground,androidx.compose.foundation.shape.CircleShape).border(2.dp,MaterialTheme.colorScheme.background,androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center){Text("✎",fontSize=13.sp,color=MaterialTheme.colorScheme.background)}
                        }
                        Text("Your account",fontFamily=DctSerif,fontSize=34.sp,lineHeight=38.sp,color=DctForeground)
                        Text(session.email,fontSize=14.sp,color=DctMuted,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    OutlinedButton(enabled = !working, onClick = { profileEditor = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("Profile picture", color = DctForeground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Choose from your diary or upload a picture", color = DctMuted, fontSize = 11.sp)
                        }
                    }
                    OutlinedButton(enabled=!working,onClick=signOut,modifier=Modifier.fillMaxWidth().height(44.dp),shape=androidx.compose.foundation.shape.RoundedCornerShape(99.dp)){Text("Sign out",fontSize=14.sp,color=DctForeground)}
                }
                "Appearance"->{
                    Text("Choose your appearance",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Row(verticalAlignment=Alignment.CenterVertically){RadioButton(!amoled,{onAppearance(false)});Column{Text("Liquid Glass");Text("Original deep-violet surfaces",fontSize=11.sp)}}
                    Row(verticalAlignment=Alignment.CenterVertically){RadioButton(amoled,{onAppearance(true)});Column{Text("AMOLED");Text("True black background and neutral panels",fontSize=11.sp)}}
                    Text("Theme saved on this device.",fontSize=11.sp)
                }
                "Movie services"->{
                    Text("TMDB connection",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Text("Movie searches, posters and release information use TMDB. A personal v3 API key is optional.",fontSize=12.sp)
                    OutlinedButton(enabled=!working,onClick={work{val r=JSONArray(Backend.call("/rest/v1/tmdb_settings?select=updated_at&user_id=eq."+session.id,session.token));if(r.length()>0)"Personal key selected." else "App connection selected."}}){Text("Check connection preference")}
                    OutlinedButton(enabled=!working,onClick={work{val result=Backend.search(session,"The Matrix");if(result.isEmpty())error("No result");"TMDB search returned results."}}){Text("Test movie search")}
                    OutlinedTextField(apiKey,{apiKey=it.take(256)},label={Text("Optional TMDB v3 API key")},singleLine=true,enabled=!working,visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
                    Button(enabled=!working&&apiKey.isNotBlank(),onClick={val key=apiKey.trim();apiKey="";work{Backend.call("/rest/v1/tmdb_settings?on_conflict=user_id",session.token,JSONObject().put("user_id",session.id).put("api_key",key).put("updated_at",java.time.Instant.now().toString()),prefer="resolution=merge-duplicates,return=minimal");"Personal key saved. Test the connection."}}){Text("Save personal key")}
                    TextButton(enabled=!working,onClick={showRemove=true}){Text("Use app connection")}
                    Text("This product uses the TMDB API but is not endorsed or certified by TMDB.",fontSize=11.sp)
                    TextButton(onClick={context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.themoviedb.org/")))}){Text("About TMDB")}
                }
                "Data"->{
                    Text("Diary data & backup",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Text("Fetch your current synced diary and export it in the existing DCT Cinema JSON format. No gift card codes, PINs or vault secrets are included.",fontSize=12.sp)
                    Button(enabled=!working,onClick={export.launch("dct-cinema-backup-"+LocalDate.now()+".json")}){Text("Export diary backup")}
                    OutlinedButton(enabled=!working,onClick={importPicker.launch(arrayOf("application/json","text/plain","application/octet-stream"))}){Text("Import diary backup")}
                    Text("Import previews missing records, checks cloud deletion markers and preserves newer cloud records. Up to 1,000 screenings / 30 MB per file.",fontSize=12.sp)
                    HorizontalDivider()
                    Text("Spending report",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        FilterChip(selected=!reportYearly,enabled=!working,onClick={reportYearly=false},label={Text("Month")})
                        FilterChip(selected=reportYearly,enabled=!working,onClick={reportYearly=true},label={Text("Year")})
                    }
                    OutlinedTextField(if(reportYearly)reportYear else reportMonth,{value->if(reportYearly)reportYear=value.take(4) else reportMonth=value.take(7)},label={Text(if(reportYearly)"Year (YYYY)" else "Month (YYYY-MM)")},singleLine=true,enabled=!working,isError=reportPeriod==null,modifier=Modifier.fillMaxWidth())
                    OutlinedButton(enabled=!working&&reportPeriod!=null,onClick={
                        val period=reportPeriod?:return@OutlinedButton
                        reportRequest=period
                        spendingExport.launch("DCT-Cinema-Spending-"+period+".csv")
                    }){Text("Export spending report")}
                    Text("CSV for spreadsheets, using the latest synced screenings for the selected period. Unrecorded ticket amounts are treated as zero, as on the website. Keep exported files private.",fontSize=11.sp)
                }
                else->{
                    Text("Legal & Support",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Text("Policy version: 12 December 2026.",fontSize=11.sp)
                    Text("Your account email and ID, diary, preferences, uploaded content and optional gift card details are used to provide app features. Supabase provides authentication and cloud storage. Some preferences are stored on your device.",fontSize=12.sp)
                    Text("After vault encryption is enabled, card codes, PINs, names and notes are encrypted on your device. Provider, balance and expiry remain readable by the server. DCT Cinema does not collect fingerprint templates. Ticket OCR takes place on-device. Movie search and poster requests use TMDB.",fontSize=12.sp)
                    Text("Use the app lawfully with information you are entitled to manage. Gift card validity, redemption and issuer terms apply. No software is completely risk-free. Applicable privacy and consumer rights are not waived.",fontSize=12.sp)
                    TextButton(onClick={context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://dct-cinema.github.io/")))}){Text("Full privacy policy and terms (web app)")}
                    HorizontalDivider()
                    Text("Contact & Support",fontSize=16.sp,fontWeight=FontWeight.Bold)
                    Text("For privacy, access, correction or account deletion, submit a private request to the administrator. Do not include passwords, card numbers, PINs or recovery codes. Response time is not guaranteed.",fontSize=12.sp)
                    topics.forEach{(key,label)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=category==key,onClick={category=key},enabled=!working);Text(label,fontSize=12.sp)}}
                    OutlinedTextField(message,{message=it.take(1500)},label={Text("Describe your issue (no secrets)")},minLines=3,enabled=!working)
                    Button(enabled=!working&&message.trim().length>=10,onClick={val value=message.trim();val topic=category;work{Backend.call("/rest/v1/dct_support_requests",session.token,JSONObject().put("user_id",session.id).put("category",topic).put("message",value),prefer="return=minimal");message="";"Your private request has been submitted."}}){Text("Submit private request")}
                }
            }
            if(working)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank())Text(status,fontSize=12.sp,color=Color(0xFFC8B8FF))
        }
        }
    }
}
