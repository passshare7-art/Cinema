package com.dctcinema.nativebeta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

internal object ProfilePhoto {
    private fun prefs(c:Context)=c.getSharedPreferences("dct_profile_avatar_v1",Context.MODE_PRIVATE)
    fun load(c:Context,owner:String)=prefs(c).getString(owner,null)
    fun remove(c:Context,owner:String){check(prefs(c).edit().remove(owner).commit())}
    suspend fun choose(c:Context,owner:String,uri:Uri):String=withContext(Dispatchers.IO){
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
                    check(prefs(c).edit().putString(owner,photo).commit())
                    photo
                }finally{if(small!==crop)small.recycle()}
            }finally{if(crop!==bm)crop.recycle()}
        }finally{bm.recycle();raw.fill(0)}
    }
}
@Composable internal fun ProfileAvatar(photo:String?,modifier:Modifier){
    Box(modifier.clip(CircleShape).background(Color(0xFF39304E)),contentAlignment=Alignment.Center){
        if(photo!=null)NativePosterImage(photo,"Profile picture",Modifier.fillMaxSize())
        else Text("DT",color=Color(0xFFC8B8FF),fontWeight=FontWeight.ExtraBold,fontSize=12.sp)
    }
}
