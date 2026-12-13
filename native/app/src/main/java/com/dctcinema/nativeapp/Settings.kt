package com.dctcinema.nativeapp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.YearMonth
import java.time.LocalDate

@Composable fun Settings(go: (String)->Unit) {
    val s=LocalStudio.current
    val j=LocalJournal.current
    val owner=j.owner
    val scope=rememberCoroutineScope()
    val avatar=rememberLauncherForActivityResult(GetContent()) { uri ->
        if(uri!=null) scope.launch {
            try {
                val src=withContext(Dispatchers.IO) { photoUri(s.app,uri,256,true) }
                s.prefer(owner,"avatar","profile",JSONObject().put("src",src).put("label","Profile").toString())
            } catch (_:Exception) {s.notify("Choose a smaller photograph.")}
        }
    }
    Page {
        Display("Settings",38)
        Panel {
            Kicker("Account")
            if (owner!=GUEST) {
                Text("Signed in to test project")
                Line("Pending changes",j.visits.count {it.state==DIRTY||it.state==DELETING}.toString())
                Line("Conflicts",j.visits.count {it.state==CONFLICT}.toString())
                Button({SyncWorker.enqueue(s.app,owner)}) {Text("Sync now")}
                OutlinedButton({s.task { s.accounts.logout() }}) {Text("Sign out on this device")}
            } else if(!s.accounts.configured) {
                Display("Local development",26)
                Note("Your journal is stored on this device. Cloud sign-in and TMDB search are disabled in this isolated build.")
            } else {
                var mode by remember {mutableStateOf("Sign in")}
                var email by remember {mutableStateOf("")}
                var password by remember {mutableStateOf("")}
                var name by remember {mutableStateOf("")}
                Choices(listOf("Sign in","Register","Reset","Resend"),mode) {mode=it}
                if(mode=="Register") Field("Name",name) {name=it}
                Field("Test account email",email) {email=it}
                if(mode=="Sign in" || mode=="Register") Field("Password",password,secret=true) {password=it}
                Button({
                    val user=email; val pass=password; val action=mode; password=""
                    s.task(if(action=="Sign in") "" else "Check the test mailbox.") {
                        when(action) {
                            "Sign in" -> s.accounts.signIn(user,pass)
                            "Register" -> s.accounts.register(name,user,pass)
                            else -> s.accounts.email(user,action=="Resend")
                        }
                    }
                }) {Text(mode)}
            }
        }
        Panel {
            Kicker("Appearance")
            Choices(listOf("Cinematic","AMOLED Black"),if(j.get("theme","appearance")=="amoled") "AMOLED Black" else "Cinematic") {
                s.prefer(owner,"theme","appearance",if(it=="Cinematic")"glass" else "amoled")
            }
            Button({ avatar.launch("image/*") }) {Text("Upload profile photo")}
            TextButton({s.prefer(owner,"avatar","profile","{}")}) {Text("Reset avatar")}
        }
        Button({go("Backup")},Modifier.fillMaxWidth()) { Text("Data & backup") }
        Panel {
            Kicker("Legal & support")
            Note("This development build uses local data unless configured with a test project. Use synthetic data only. Diary exports are readable files. Protect them from other users.")
            Note("Movie data and images provided by TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB.")
            if(owner!=GUEST) {
                var topic by remember {mutableStateOf("other")}
                var message by remember {mutableStateOf("")}
                Choices(listOf("other","account","privacy","vault"),topic) {topic=it}
                Field("Support request · no secrets",message,lines=3) {message=it.take(1500)}
                Button({s.task("Request submitted",{message=""}) {s.accounts.api(owner).support(topic,message.trim())}},
                    enabled=message.trim().length>=10) {Text("Submit test request")}
            }
        }
    }
}

fun diaryExport(rows: List<Visit>) = JSONObject().put("app","dct-cinema")
    .put("visits",JSONArray().also { arr->rows.filter {it.visible}.forEach {arr.put(it.json)} }).toString()

fun csv(rows: List<Visit>,prefix: String): String {
    fun quote(raw: String):String {
        val value=if(raw.trimStart().firstOrNull() in listOf('=','+','-','@')) "'$raw" else raw
        return "\""+value.replace("\"","\"\"")+"\""
    }
    return "\uFEFFMovie,Watch date,Cinema,Format,Original ticket value,Savings,Actual paid\r\n"+
        rows.filter { it.visible && !it.legacy && it.date.startsWith(prefix) }.joinToString("\r\n") {
            listOf(quote(it.title),quote(it.date),quote(it.cinema),quote(it.format),it.original.decimal(),
                it.saving.decimal(),it.paid.decimal()).joinToString(",")
        }
}

@Composable fun Backup() {
    val j=LocalJournal.current
    val studio=LocalStudio.current
    val scope=rememberCoroutineScope()
    var period by rememberSaveable {mutableStateOf(YearMonth.now().toString())}
    var status by remember {mutableStateOf("")}
    var preview by remember {mutableStateOf<Transfer?>(null)}
    var working by remember {mutableStateOf(false)}
    var passphrase by remember {mutableStateOf("")}
    val encrypted=rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if(uri!=null) {
            val pass=passphrase
            passphrase=""
            studio.task("Encrypted backup verified") {
                val output=Archive.pack(j,studio.media(j.owner),pass)
                requireNotNull(studio.app.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use {it.write(output)}
                check(readBounded(studio.app,uri,MAX_TRANSFER).contentEquals(output.toByteArray()))
            }
        }
    }
    val json=rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if(uri!=null) studio.task("Diary exported") {
            requireNotNull(studio.app.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use {it.write(diaryExport(j.shown))}
        }
    }
    val spreadsheet=rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        if(uri!=null) studio.task("Spending exported") {
            requireNotNull(studio.app.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use {it.write(csv(j.shown,period))}
        }
    }
    val read=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            val pass=passphrase; passphrase=""; preview=null; working=true;status="Validating file…"
            try {
                preview=withContext(Dispatchers.IO) {
                    val bytes=readBounded(studio.app,uri,MAX_TRANSFER)
                    Archive.unpack(String(bytes,Charsets.UTF_8),j.owner,studio.media(j.owner),pass)
                }
                status="Review this device’s import"
            } catch (_:Exception) {status="Unsupported, oversized or conflicting backup. No records imported."}
            finally {working=false}
        }
    }
    Page {
        Display("Data & backup")
        Panel {
            Kicker("Diary")
            Note("Plain JSON contains screening and ticket details. It excludes the separate scrapbook, vault, profile and limits.")
            Button({json.launch("dct-diary-${LocalDate.now()}.json")}) {Text("Export diary")}
        }
        Panel {
            Kicker("Encrypted local backup")
            Note("Includes visits, local memories, photographs, appearance and limits. Excludes account and vault secrets. Use a separate backup passphrase of 12+ characters for export and restore.")
            Field("Backup passphrase",passphrase,secret=true) {passphrase=it}
            Button({encrypted.launch("dct-encrypted-${LocalDate.now()}.json")}, enabled=passphrase.length>=12 && !working) {Text("Create encrypted backup")}
            Kicker("Test recovery")
            Note("Use synthetic recovery JSON or a diary file up to 16 MB. The original installation is separate. Keep it installed.")
            OutlinedButton({read.launch(arrayOf("application/json","text/plain"))},enabled=!working) { Text("Preview file") }
            Note(status)
            preview?.let { plan ->
                Text(plan.summary())
                Note("Matching IDs are skipped. Hidden IDs stay hidden. Conflicting local copies cancel the import.")
                Button({
                    working=true
                    scope.launch {
                        try {
                            val count=withContext(Dispatchers.IO) {
                                check(studio.accounts.owner.value==plan.owner)
                                Migration.apply(studio.db,plan)
                            }
                            status="Verified $count new items"
                            preview=null
                            SyncWorker.enqueue(studio.app,plan.owner)
                        } catch (_:Exception) {status="Import rolled back. Review conflicting data."}
                        finally {working=false}
                    }
                }, enabled=!working) {Text("Import into test diary")}
                TextButton({preview=null;status=""},enabled=!working) {Text("Cancel")}
            }
        }
        Panel {
            Kicker("Spending report")
            Field("Year or month · YYYY or YYYY-MM",period) {period=it}
            Button({spreadsheet.launch("dct-spending-$period.csv")},
                enabled=period.matches(Regex("\\d{4}(-(?:0[1-9]|1[0-2]))?"))) {Text("Save CSV")}
        }
    }
}
