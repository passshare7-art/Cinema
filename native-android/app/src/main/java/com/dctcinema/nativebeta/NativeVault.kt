package com.dctcinema.nativebeta

import android.view.WindowManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Instant
import java.util.UUID
import java.net.URLEncoder

private const val NOTICE="2026-12-12-v1"
private val Accent=Color(0xFFC8B8FF)
private val Quiet=Color(0xFFB0AEC5)
private val Providers=listOf("Cinepolis","PVR INOX","BookMyShow")
private fun JSONObject.str(k:String)=if(isNull(k))"" else optString(k,"")
private fun money(v:BigDecimal?)=v?.let{"₹"+it.stripTrailingZeros().toPlainString()}?:"—"
private fun JSONObject.dec(k:String)=str(k).toBigDecimalOrNull()
// Match the exact previously read timestamp, including legacy SQL NULL values.
internal fun vaultTimestampFilter(value:String?):String = if(value.isNullOrBlank())"is.null" else "eq."+URLEncoder.encode(value,"UTF-8")
private data class VaultCard(val id:String,val provider:String,val label:String,val number:String,val pin:String,val notes:String,val original:BigDecimal?,val balance:BigDecimal?,val expiry:String,val updated:String,val originalFields:String="{}")
private data class Opened(val cards:List<VaultCard>,val legacy:Int)
private data class Config(val accepted:Boolean,val value:JSONObject?)
private data class Setup(val config:JSONObject,val recovery:String)
private fun payload(pair:Pair<String,String>)=JSONObject().put("v",1).put("iv",pair.first).put("ct",pair.second)
private fun decrypt(key:ByteArray,p:JSONObject,aad:String):ByteArray{
    require(p.getInt("v")==1)
    return VaultCrypto.open(key,p.getString("iv"),p.getString("ct"),aad)
}
private object VaultApi{
    suspend fun config(s:Session):Config{
        val a=JSONArray(Backend.call("/rest/v1/gift_vault_acceptance?select=notice_version&user_id=eq."+s.id+"&notice_version=eq."+NOTICE,s.token))
        if(a.length()==0)return Config(false,null)
        val c=JSONArray(Backend.call("/rest/v1/gift_vault_config?select=config&user_id=eq."+s.id,s.token))
        require(c.length()<=1)
        return Config(true,if(c.length()==1)c.getJSONObject(0).getJSONObject("config") else null)
    }
    suspend fun accept(s:Session){
        Backend.call("/rest/v1/gift_vault_acceptance?on_conflict=user_id,notice_version",s.token,JSONObject().put("user_id",s.id).put("notice_version",NOTICE),prefer="resolution=ignore-duplicates,return=minimal")
    }
    suspend fun prepare(s:Session,password:String):Setup=withContext(Dispatchers.Default){
        val key=VaultCrypto.randomKey()
        val recovery=VaultCrypto.recovery()
        val salt=VaultCrypto.salt();val rsalt=VaultCrypto.salt()
        try{
            val p=VaultCrypto.derive(password,salt)
            val r=VaultCrypto.derive(recovery,rsalt)
            try{Setup(JSONObject().put("v",1).put("salt",salt).put("rsalt",rsalt)
                .put("password",payload(VaultCrypto.seal(p,key,"dct-wrap-password:"+s.id)))
                .put("recovery",payload(VaultCrypto.seal(r,key,"dct-wrap-recovery:"+s.id))),recovery)}
            finally{p.fill(0);r.fill(0)}
        }finally{key.fill(0)}
    }
    suspend fun create(s:Session,setup:Setup):JSONObject{
        val rows=JSONArray(Backend.call("/rest/v1/gift_vault_config",s.token,JSONObject().put("user_id",s.id).put("config",setup.config),prefer="return=representation"))
        require(rows.length()==1)
        return rows.getJSONObject(0).getJSONObject("config")
    }
    suspend fun unlock(s:Session,config:JSONObject,secret:String,recover:Boolean):ByteArray=withContext(Dispatchers.Default){
        require(config.getInt("v")==1)
        val label=if(recover)"recovery" else "password"
        val value=if(recover)secret.replace(Regex("[\\s-]"),"").lowercase(java.util.Locale.ROOT) else secret
        val derived=VaultCrypto.derive(value,config.getString(if(recover)"rsalt" else "salt"))
        try{decrypt(derived,config.getJSONObject(label),"dct-wrap-"+label+":"+s.id).also{if(it.size!=32){it.fill(0);error("Invalid key")}}}
        finally{derived.fill(0)}
    }
    suspend fun list(s:Session,key:ByteArray):Opened{
        val rows=JSONArray(Backend.call("/rest/v1/gift_cards?select=id,provider,original_value,balance,expiry_date,updated_at,encrypted_payload&user_id=eq."+s.id+"&order=created_at.desc&limit=1000",s.token))
        require(rows.length()<1000)
        return withContext(Dispatchers.Default){
            var legacy=0
            val cards=mutableListOf<VaultCard>()
            for(i in 0 until rows.length()){
                val r=rows.getJSONObject(i)
                val p=r.optJSONObject("encrypted_payload")
                if(p==null){legacy++;continue}
                val id=r.getString("id")
                val raw=decrypt(key,p,"dct-card-v1:"+s.id+":"+id)
                try{
                    val d=JSONObject(String(raw,Charsets.UTF_8))
                    val number=d.getString("card_number")
                    require(number.isNotBlank()&&number!="[encrypted]")
                    cards+=VaultCard(id,r.getString("provider"),d.str("label"),number,d.str("pin"),d.str("notes"),r.dec("original_value"),r.dec("balance"),r.str("expiry_date"),r.str("updated_at"),d.toString())
                }finally{raw.fill(0)}
            }
            Opened(cards,legacy)
        }
    }
    suspend fun migrateLegacy(s:Session,key:ByteArray){
        val rows=JSONArray(Backend.call("/rest/v1/gift_cards?select=id,card_number,pin,label,notes,updated_at&user_id=eq."+s.id+"&encrypted_payload=is.null&limit=1000",s.token))
        require(rows.length()<1000)
        for(i in 0 until rows.length()){
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val row=rows.getJSONObject(i);val id=row.getString("id")
            val number=row.getString("card_number");require(number.isNotBlank()&&number!="[encrypted]")
            val data=JSONObject()
            listOf("card_number","pin","label","notes").forEach{k->data.put(k,row.opt(k)?:JSONObject.NULL)}
            val raw=data.toString().toByteArray(Charsets.UTF_8)
            val encrypted=try{
                val p=payload(VaultCrypto.seal(key,raw,"dct-card-v1:"+s.id+":"+id))
                val opened=decrypt(key,p,"dct-card-v1:"+s.id+":"+id)
                try{check(raw.contentEquals(opened))}finally{opened.fill(0)}
                p
            }finally{raw.fill(0)}
            val body=JSONObject().put("card_number","[encrypted]").put("pin",JSONObject.NULL).put("label",JSONObject.NULL).put("notes",JSONObject.NULL).put("encrypted_payload",encrypted).put("updated_at",Instant.now().toString())
            val saved=JSONArray(Backend.call("/rest/v1/gift_cards?id=eq."+id+"&user_id=eq."+s.id+"&encrypted_payload=is.null&updated_at="+vaultTimestampFilter(row.str("updated_at")),s.token,body,"PATCH","return=representation"))
            require(saved.length()==1)
        }
    }
    suspend fun save(s:Session,key:ByteArray,c:VaultCard,existing:Boolean){
        val data=JSONObject(c.originalFields).put("card_number",c.number).put("pin",c.pin.ifBlank{""}.takeIf{it.isNotEmpty()}?:JSONObject.NULL)
            .put("label",c.label.takeIf{it.isNotBlank()}?:JSONObject.NULL).put("notes",c.notes.takeIf{it.isNotBlank()}?:JSONObject.NULL)
        val bytes=data.toString().toByteArray(Charsets.UTF_8)
        val encrypted=try{
            val aad="dct-card-v1:"+s.id+":"+c.id
            val envelope=payload(VaultCrypto.seal(key,bytes,aad))
            val verified=decrypt(key,envelope,aad)
            try{check(verified.contentEquals(bytes))}finally{verified.fill(0)}
            envelope
        }finally{bytes.fill(0)}
        val body=JSONObject().put("provider",c.provider).put("card_number","[encrypted]").put("pin",JSONObject.NULL)
            .put("label",JSONObject.NULL).put("notes",JSONObject.NULL).put("encrypted_payload",encrypted)
            .put("original_value",c.original?:JSONObject.NULL).put("balance",c.balance?:JSONObject.NULL)
            .put("expiry_date",c.expiry.takeIf{it.isNotBlank()}?:JSONObject.NULL).put("updated_at",Instant.now().toString())
        val rows=if(existing)Backend.call("/rest/v1/gift_cards?id=eq."+c.id+"&user_id=eq."+s.id+"&updated_at="+vaultTimestampFilter(c.updated),s.token,body,"PATCH","return=representation")
        else Backend.call("/rest/v1/gift_cards",s.token,body.put("id",c.id).put("user_id",s.id),prefer="return=representation")
        require(JSONArray(rows).length()==1)
    }
    suspend fun delete(s:Session,c:VaultCard){
        val response=Backend.call("/rest/v1/gift_cards?id=eq."+c.id+"&user_id=eq."+s.id+"&updated_at="+vaultTimestampFilter(c.updated),s.token,method="DELETE",prefer="return=representation")
        require(JSONArray(response).length()==1)
    }
}

@Composable internal fun NativeVault(session:Session){
    val context=LocalContext.current
    val activity=VaultBiometric.activity(context)
    val bio=remember(activity,session.id){activity?.let{VaultBiometric(it,session.id)}}
    val scope=rememberCoroutineScope()
    var config by remember{mutableStateOf<Config?>(null)}
    var bioEnabled by remember{mutableStateOf(false)}
    var keyBytes by remember{mutableStateOf<ByteArray?>(null)}
    var cards by remember{mutableStateOf<List<VaultCard>>(emptyList())}
    var legacy by remember{mutableStateOf(0)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var secret by remember{mutableStateOf("")}
    var confirmation by remember{mutableStateOf("")}
    var recover by remember{mutableStateOf(false)}
    var agree by remember{mutableStateOf(false)}
    var setup by remember{mutableStateOf<Setup?>(null)}
    var savedRecovery by remember{mutableStateOf(false)}
    var epoch by remember{mutableStateOf(0)}
    var touched by remember{mutableStateOf(0)}
    var provider by remember{mutableStateOf("Cinepolis")}
    var sort by remember{mutableStateOf("All Cards")}
    var editor by remember{mutableStateOf(false)}
    var selected by remember{mutableStateOf<VaultCard?>(null)}
    var deletion by remember{mutableStateOf<VaultCard?>(null)}
    var migrationConfirm by remember{mutableStateOf(false)}
    var job by remember{mutableStateOf<Job?>(null)}
    fun lock(){
        epoch++;job?.cancel();job=null;keyBytes?.fill(0);keyBytes=null;cards=emptyList();legacy=0;secret="";confirmation="";setup=null;savedRecovery=false;editor=false;selected=null;deletion=null;migrationConfirm=false;busy=false;message=""
    }
    fun work(block:suspend (Int)->Unit){
        if(busy)return
        busy=true;message=""
        val attempt=epoch
        job=scope.launch{
            try{block(attempt)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(epoch==attempt)message="Operation could not be confirmed. Reopen the vault and retry. No reset was performed."}
            finally{if(epoch==attempt)busy=false}
        }
    }
    fun reload(){work{attempt->val c=VaultApi.config(session);if(epoch==attempt)config=c}}
    suspend fun open(c:JSONObject,value:String,recovery:Boolean,attempt:Int){
        val k=VaultApi.unlock(session,c,value,recovery)
        try{
            val data=VaultApi.list(session,k)
            if(epoch==attempt){keyBytes?.fill(0);keyBytes=k.copyOf();cards=data.cards;legacy=data.legacy;touched++}
        }finally{k.fill(0)}
    }
    DisposableEffect(activity){
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)lock()}
        activity?.lifecycle?.addObserver(observer)
        onDispose{activity?.lifecycle?.removeObserver(observer);lock();activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)}
    }
    LaunchedEffect(session.id){reload()}
    LaunchedEffect(keyBytes,touched){if(keyBytes!=null){delay(120000);lock()}}
    val cfg=config
    val unlocked=keyBytes
    val binding=cfg?.value?.let{runCatching{VaultBiometric.binding(it)}.getOrNull()}
    LaunchedEffect(binding){bioEnabled=binding!=null&&bio?.enabled(binding)==true}
    if(cfg==null){
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){Text("Gift card vault",fontSize=25.sp,fontWeight=FontWeight.Bold);if(busy)LinearProgressIndicator(Modifier.fillMaxWidth()) else Button(onClick={reload()}){Text("Retry")};if(message.isNotBlank())Text(message,color=Quiet)}
        return
    }
    if(!cfg.accepted){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("Gift Card Vault — Important Notice",fontSize=24.sp,fontWeight=FontWeight.Bold)
            Text("The Gift Card Vault is optional and provided for personal convenience. Use it at your own discretion.\n\nOnly store gift cards you legally own or are authorized to manage. Keep your original details separately in a secure place. Keep your vault password and recovery code private. If all unlock methods are lost, encrypted card details cannot be recovered by DCT Cinema.\n\nValidity, balances and redemption are governed by the issuer. DCT Cinema does not guarantee redemption or balance accuracy. Software, device or service failures may interrupt access. No system is completely risk-free.\n\nNothing in this notice excludes mandatory consumer or privacy rights or removes applicable legal obligations.",fontSize=13.sp,color=Quiet)
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=agree,onCheckedChange={agree=it},enabled=!busy);Text("I have read the notice and understand the risks of using the optional vault.",fontSize=12.sp)}
            Button(enabled=agree&&!busy,onClick={work{attempt->VaultApi.accept(session);val c=VaultApi.config(session);if(epoch==attempt)config=c}}){Text("Agree & Continue")}
            if(message.isNotBlank())Text(message,color=Quiet)
        };return
    }
    if(unlocked==null){
        val pending=setup
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(if(pending!=null)"Save your recovery code" else if(cfg.value!=null)"Unlock gift card vault" else "Protect your gift cards",fontSize=25.sp,fontWeight=FontWeight.Bold)
            if(pending!=null){
                Text("Store this privately and offline. Without your password or recovery code, encrypted cards cannot be recovered.",color=Quiet,fontSize=13.sp)
                OutlinedTextField(pending.recovery,{},readOnly=true,label={Text("Recovery code")},modifier=Modifier.fillMaxWidth())
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(savedRecovery,{savedRecovery=it},enabled=!busy);Text("I saved my recovery code somewhere safe.",fontSize=12.sp)}
                Button(enabled=savedRecovery&&!busy,onClick={work{attempt->
                    val persisted=VaultApi.create(session,pending)
                    if(epoch==attempt){config=Config(true,persisted);setup=null;open(persisted,pending.recovery,true,attempt)}
                }}){Text("Enable encryption")}
                TextButton(enabled=!busy,onClick={setup=null;savedRecovery=false}){Text("Cancel setup")}
            }else{
                Text(if(cfg.value!=null)"Use your existing vault password or recovery code." else "Create a separate vault password (at least 8 characters). Existing legacy cards can be upgraded after setup.",color=Quiet,fontSize=13.sp)
                OutlinedTextField(secret,{secret=it.take(256)},label={Text(if(recover)"Recovery code" else "Vault password")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                if(cfg.value!=null)Row(verticalAlignment=Alignment.CenterVertically){Checkbox(recover,{recover=it;secret=""},enabled=!busy);Text("Use recovery code instead")}
                else OutlinedTextField(confirmation,{confirmation=it.take(256)},label={Text("Confirm password")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                Button(enabled=!busy&&secret.isNotBlank()&&(cfg.value!=null||(secret.length>=8&&secret==confirmation)),modifier=Modifier.fillMaxWidth(),onClick={
                    val value=secret;secret="";confirmation=""
                    work{attempt->
                        if(cfg.value!=null)open(cfg.value,value,recover,attempt)
                        else{val result=VaultApi.prepare(session,value);if(epoch==attempt)setup=result}
                    }
                }){Text(if(cfg.value!=null)"Unlock vault" else "Create recovery code")}
                if(cfg.value!=null&&binding!=null&&bio!=null&&bioEnabled){
                    OutlinedButton(enabled=!busy&&bio.available(),modifier=Modifier.fillMaxWidth(),onClick={work{attempt->
                        val k=bio.unlock(binding)
                        try{val data=VaultApi.list(session,k);if(epoch==attempt){keyBytes=k.copyOf();cards=data.cards;legacy=data.legacy;touched++}}
                        finally{k.fill(0)}
                    }}){Text("Unlock with fingerprint / biometrics")}
                    TextButton(enabled=!busy,onClick={bio.disable(binding);bioEnabled=false}){Text("Disable biometric unlock")}
                }
                TextButton(enabled=!busy,onClick={reload()}){Text("Refresh vault status")}
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotBlank())Text(message,color=Quiet)
        };return
    }
    val filtered=cards.filter{it.provider==provider}.let{when(sort){"By Expiry"->it.sortedBy{c->c.expiry.ifBlank{"9999-12-31"}};"By Balance"->it.sortedBy{c->c.balance?:BigDecimal.ZERO};else->it}}
    fun update(workOnKey:suspend(ByteArray)->Unit){
        touched++
        work{attempt->
            val k=keyBytes?.copyOf()?:return@work
            try{workOnKey(k);val data=VaultApi.list(session,k);if(epoch==attempt){cards=data.cards;legacy=data.legacy;editor=false;selected=null;deletion=null;touched++}}
            finally{k.fill(0)}
        }
    }
    if(migrationConfirm)AlertDialog(onDismissRequest={if(!busy)migrationConfirm=false},title={Text("Encrypt legacy gift cards?")},text={Text("Existing unencrypted card details will be encrypted with your current vault key. Each encrypted copy is verified before replacing plaintext. No cards will be deleted. Keep your recovery code safe.")},confirmButton={TextButton(enabled=!busy,onClick={migrationConfirm=false;update{VaultApi.migrateLegacy(session,it)}}){Text("Encrypt existing cards")}},dismissButton={TextButton(enabled=!busy,onClick={migrationConfirm=false}){Text("Cancel")}})
    if(editor) VaultEditor(selected,provider,busy,message,{if(!busy){editor=false;selected=null;message="";touched++}}){card->val existing=selected!=null;update{VaultApi.save(session,it,card,existing)}}
    deletion?.let{card->
        AlertDialog(onDismissRequest={if(!busy)deletion=null},title={Text("Delete gift card?")},text={Text(if(message.isBlank())"Remove this card from your vault?" else message)},confirmButton={TextButton(enabled=!busy,onClick={update{VaultApi.delete(session,card)}}){Text("Delete")}},dismissButton={TextButton(enabled=!busy,onClick={deletion=null}){Text("Cancel")}})
    }
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=20.dp)){
        item{Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Gift card vault",fontSize=24.sp,fontWeight=FontWeight.Bold);Text("Your encrypted cinema vouchers",color=Quiet,fontSize=12.sp)};TextButton(onClick={lock()}){Text("Lock vault")}}}
        item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(enabled=!busy,onClick={touched++;editor=true;selected=null;message=""}){Text("＋ Add card")};TextButton(enabled=!busy,onClick={update{}}){Text("Refresh")}}}
        item{TextButton(onClick={openVaultLink(context,balanceLink(provider))}){Text("↗ Check balance")}}
        if(binding!=null&&bio!=null)item{
            if(bioEnabled)TextButton(enabled=!busy,onClick={bio.disable(binding);bioEnabled=false;touched++}){Text("Disable biometric unlock")}
            else OutlinedButton(enabled=!busy&&bio.available(),modifier=Modifier.fillMaxWidth(),onClick={touched++;work{attempt->
                val k=keyBytes?.copyOf()?:return@work
                try{bio.enable(binding,k);if(epoch==attempt){bioEnabled=true;touched++}}finally{k.fill(0)}
            }}){Text("Enable fingerprint / biometrics")}
            if(!bio.available())Text("Enroll a strong biometric in Android settings to use this option.",fontSize=11.sp,color=Quiet)
        }
        item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){Providers.forEach{p->FilterChip(selected=provider==p,onClick={provider=p;touched++},label={Text(if(p=="Cinepolis")"Cinépolis" else p,fontSize=10.sp)})}}}
        item{Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("All Cards","By Expiry","By Balance").forEach{v->FilterChip(selected=sort==v,onClick={sort=v;touched++},label={Text(v,fontSize=10.sp)})}}}
        item{Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surface){Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween){Column{Text("Saved cards",fontSize=11.sp,color=Quiet);Text(filtered.size.toString(),fontSize=24.sp,fontWeight=FontWeight.Bold)};Column{Text("Total remaining",fontSize=11.sp,color=Quiet);Text(money(filtered.fold(BigDecimal.ZERO){a,c->a+(c.balance?:BigDecimal.ZERO)}),fontSize=23.sp,color=Accent)}}}}
        if(legacy>0)item{Column{Text("$legacy legacy cards need encryption. They have not been deleted or modified.",color=Quiet,fontSize=12.sp);OutlinedButton(enabled=!busy,onClick={migrationConfirm=true}){Text("Upgrade legacy cards")}}}
        if(filtered.isEmpty())item{Text("No encrypted cards saved for this provider.",color=Quiet)}
        items(filtered,key={it.id}){card->VaultCardView(card,{touched++},{touched++;selected=card;editor=true;message=""},{touched++;deletion=card;message=""},busy)}
        if(busy)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        if(message.isNotBlank()&&!editor&&deletion==null)item{Text(message,color=Quiet)}
        item{Text("The vault locks after two minutes or when you leave it. Biometric unlock is optional and device-specific. Keep your recovery code safe. Legacy upgrades require confirmation in this beta.",fontSize=11.sp,color=Quiet)}
    }
}

@Composable private fun VaultCardView(card:VaultCard,touch:()->Unit,edit:()->Unit,delete:()->Unit,busy:Boolean){
    var showNumber by remember(card.id){mutableStateOf(false)}
    var showPin by remember(card.id){mutableStateOf(false)}
    val context=LocalContext.current
    fun copy(v:String){
        val clip=ClipData.newPlainText("Gift card secret",v)
        if(android.os.Build.VERSION.SDK_INT>=24)clip.description.extras=android.os.PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip);touch()
    }
    Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surface){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(card.label.ifBlank{card.provider+" Gift Card"},fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));Text(money(card.balance),color=Accent,fontWeight=FontWeight.Bold)}
            Text(if(card.expiry.isBlank())"No expiry date saved" else "Expires "+card.expiry,fontSize=11.sp,color=Quiet)
            Text("Card code",fontSize=11.sp,color=Quiet)
            Text(if(showNumber)card.number else if(card.number.length<=4)"••••" else "•••• •••• "+card.number.takeLast(4))
            Row{TextButton(onClick={showNumber=!showNumber;touch()}){Text(if(showNumber)"Hide" else "Reveal")};TextButton(onClick={copy(card.number)}){Text("Copy code")}}
            if(card.pin.isNotBlank()){
                Text("PIN",fontSize=11.sp,color=Quiet);Text(if(showPin)card.pin else "••••")
                Row{TextButton(onClick={showPin=!showPin;touch()}){Text(if(showPin)"Hide" else "Reveal")};TextButton(onClick={copy(card.pin)}){Text("Copy PIN")}}
            }
            Text("Original value: "+money(card.original),fontSize=12.sp,color=Quiet)
            if(card.notes.isNotBlank())Text(card.notes,fontSize=12.sp,color=Quiet)
            Row{TextButton(onClick={openVaultLink(context,redeemLink(card.provider))}){Text("Redeem")};TextButton(enabled=!busy,onClick=edit){Text("Edit")};TextButton(enabled=!busy,onClick=delete){Text("Delete",color=Color(0xFFFF97AD))}}
        }
    }
}
@Composable private fun VaultEditor(existing:VaultCard?,initialProvider:String,busy:Boolean,serverError:String,close:()->Unit,save:(VaultCard)->Unit){
    val id=remember{existing?.id?:UUID.randomUUID().toString()}
    var provider by remember{mutableStateOf(existing?.provider?:initialProvider)}
    var label by remember{mutableStateOf(existing?.label.orEmpty())}
    var code by remember{mutableStateOf(existing?.number.orEmpty())}
    var pin by remember{mutableStateOf(existing?.pin.orEmpty())}
    var original by remember{mutableStateOf(existing?.original?.toPlainString().orEmpty())}
    var balance by remember{mutableStateOf(existing?.balance?.toPlainString().orEmpty())}
    var expiry by remember{mutableStateOf(existing?.expiry.orEmpty())}
    var notes by remember{mutableStateOf(existing?.notes.orEmpty())}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),title={Text(if(existing==null)"Add a gift card" else "Edit gift card")},text={
        Column(Modifier.heightIn(max=510.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Providers.forEach{p->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=provider==p,onClick={provider=p},enabled=!busy);Text(p,fontSize=12.sp)}}
            OutlinedTextField(label,{label=it.take(60)},label={Text("Card name (optional)")},enabled=!busy)
            OutlinedTextField(code,{code=it.take(160)},label={Text("Gift card number")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),enabled=!busy)
            OutlinedTextField(pin,{pin=it.take(80)},label={Text("PIN (optional)")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),enabled=!busy)
            OutlinedTextField(original,{original=it.take(14)},label={Text("Original value (₹)")},enabled=!busy)
            OutlinedTextField(balance,{balance=it.take(14)},label={Text("Remaining balance (₹)")},enabled=!busy)
            OutlinedTextField(expiry,{expiry=it.take(10)},label={Text("Expiry date (YYYY-MM-DD)")},enabled=!busy)
            OutlinedTextField(notes,{notes=it.take(500)},label={Text("Notes")},enabled=!busy)
            if(error.isNotBlank()||serverError.isNotBlank())Text(error.ifBlank{serverError},color=Color(0xFFFF97AD),fontSize=12.sp)
        }
    },confirmButton={TextButton(enabled=!busy,onClick={
        val o=original.toBigDecimalOrNull();val b=balance.toBigDecimalOrNull()
        error=when{
            code.isBlank()||code.trim()=="[encrypted]"->"Enter a card code."
            original.isNotBlank()&&(o==null||o.signum()<0||o>BigDecimal("10000000"))->"Enter a valid original value."
            balance.isNotBlank()&&(b==null||b.signum()<0||b>BigDecimal("10000000"))->"Enter a valid balance."
            expiry.isNotBlank()&&runCatching{LocalDate.parse(expiry)}.isFailure->"Enter a valid expiry date."
            else->""
        }
        if(error.isBlank())save(VaultCard(id,provider,label.trim(),code.trim(),pin.trim(),notes.trim(),o,b,expiry,existing?.updated.orEmpty(),existing?.originalFields?:"{}"))
    }){Text(if(busy)"Saving…" else "Save gift card")}},dismissButton={TextButton(enabled=!busy,onClick=close){Text("Cancel")}})
}

private fun openVaultLink(context:Context,url:String){runCatching{context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)))}}
private fun balanceLink(p:String)=when(p){"Cinepolis"->"https://www.myhubble.money/check-balance/cinepolis-gift-card";"PVR INOX"->"https://www.myhubble.money/check-balance/pvr-gift-card";else->"https://offers.myhubble.money/check-balance/bookmyshow-gift-card"}
private fun redeemLink(p:String)=when(p){"Cinepolis"->"https://cinepolisindia.com/";"PVR INOX"->"https://www.pvrcinemas.com/";else->"https://in.bookmyshow.com/"}
