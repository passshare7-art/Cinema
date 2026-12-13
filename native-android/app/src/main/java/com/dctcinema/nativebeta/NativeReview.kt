package com.dctcinema.nativebeta

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.Instant

@Composable internal fun NativeReview(f:Screening,busy:Boolean,serverError:String,close:()->Unit,save:(JSONObject)->Unit){
    val previous=remember(f.id){JSONObject(f.raw).optJSONObject("review")?:JSONObject()}
    val labels=linkedMapOf("story" to "Story","visualEffects" to "Visual effects","sound" to "Sound & score","cinematography" to "Cinematography","overall" to "Overall experience")
    val ratings=remember(f.id){mutableStateMapOf<String,Double>().apply{labels.keys.forEach{key->put(key,previous.optDouble(key,0.0).takeIf{it.isFinite()&&it in 0.0..5.0}?:0.0)}}}
    var text by remember{mutableStateOf(previous.optString("text",""))}
    var highlight by remember{mutableStateOf(previous.optString("highlight",""))}
    var spoilers by remember{mutableStateOf(previous.optBoolean("spoilers"))}
    var rewatch by remember{mutableStateOf(previous.optString("rewatch",""))}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Column{Text("YOUR PERSONAL REVIEW",fontSize=10.sp,color=Color(0xFFC8B8FF));Text(f.title,fontWeight=FontWeight.Bold)}},text={
        Column(Modifier.heightIn(max=540.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(f.date, fontSize=12.sp)
            Text("How did this film make you feel? Your overall score is required; these scores do not overwrite the diary rating.",fontSize=12.sp)
            labels.forEach{(k,label)->
                val rating=ratings[k]?:0.0
                Text(label+" · "+if(rating>0)"$rating / 5" else "Not rated",fontWeight=FontWeight.Bold,fontSize=12.sp)
                LazyRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){items((0..10).toList()){n->val value=n/2.0;FilterChip(selected=rating==value,enabled=!busy,onClick={ratings[k]=value},label={Text(if(n==0)"None" else value.toString(),fontSize=10.sp)})}}
            }
            OutlinedTextField(text,{text=it.take(1800)},label={Text("Your review")},modifier=Modifier.fillMaxWidth(),minLines=4,enabled=!busy)
            Text(text.length.toString()+" / 1800",fontSize=10.sp)
            OutlinedTextField(highlight,{highlight=it.take(180)},label={Text("Favourite moment / highlight")},modifier=Modifier.fillMaxWidth(),enabled=!busy)
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(spoilers,{spoilers=it},enabled=!busy);Text("Contains spoilers")}
            Text("Would you watch it again?",fontWeight=FontWeight.Bold,fontSize=12.sp)
            listOf("" to "Not decided","yes" to "Absolutely","maybe" to "Maybe","no" to "Probably not").forEach{(k,v)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(rewatch==k,{rewatch=k},enabled=!busy);Text(v,fontSize=12.sp)}}
            if(error.isNotBlank()||serverError.isNotBlank())Text(error.ifBlank{serverError},color=Color(0xFFFF97AD),fontSize=12.sp)
        }
    },confirmButton={TextButton(enabled=!busy,onClick={
        if((ratings["overall"]?:0.0)<=0)error="Please choose your overall rating before saving."
        else{val r=JSONObject();labels.keys.forEach{r.put(it,ratings[it]?:0.0)};r.put("text",text.trim()).put("highlight",highlight.trim()).put("spoilers",spoilers).put("rewatch",rewatch).put("updatedAt",Instant.now().toString());save(r)}
    }){Text(if(busy)"Saving…" else "Save review")}},dismissButton={TextButton(enabled=!busy,onClick=close){Text("Cancel")}})
}
