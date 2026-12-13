package com.dctcinema.nativebeta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

internal object NativePoster{
    suspend fun read(c:Context,uri:Uri):String=withContext(Dispatchers.IO){
        val tmp=File.createTempFile("poster_","",c.cacheDir)
        try{
            c.contentResolver.openInputStream(uri)?.use{input->tmp.outputStream().use{out->val b=ByteArray(8192);var total=0L;while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=10*1024*1024);out.write(b,0,n)}}}?:error("Image missing")
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(tmp.path,bounds)
            require(bounds.outWidth>0&&bounds.outHeight>0)
            var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1500)sample*=2
            val bitmap=BitmapFactory.decodeFile(tmp.path,BitmapFactory.Options().apply{inSampleSize=sample})?:error("Image missing")
            try{
                val height=(180.0*bitmap.height/bitmap.width).toInt().coerceIn(1,1200)
                val scaled=Bitmap.createScaledBitmap(bitmap,180,height,true)
                try{
                    val out=ByteArrayOutputStream();check(scaled.compress(Bitmap.CompressFormat.JPEG,72,out))
                    "data:image/jpeg;base64,"+Base64.getEncoder().encodeToString(out.toByteArray())
                }finally{if(scaled!==bitmap)scaled.recycle()}
            }finally{bitmap.recycle()}
        }finally{tmp.delete()}
    }
}
@Composable internal fun NativePosterImage(url:String,description:String,modifier:Modifier){
    val model by produceState<Any?>(initialValue=if(url.startsWith("data:"))null else url,key1=url){
        value=if(!url.startsWith("data:"))url else withContext(Dispatchers.IO){
            runCatching{
                require(url.length<=750000)
                val raw=Base64.getDecoder().decode(url.substringAfter(','))
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(raw,0,raw.size,bounds)
                require(bounds.outWidth in 1..4000&&bounds.outHeight in 1..4000)
                var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1000)sample*=2
                BitmapFactory.decodeByteArray(raw,0,raw.size,BitmapFactory.Options().apply{inSampleSize=sample})
            }.getOrNull()
        }
    }
    AsyncImage(model=model,contentDescription=description,modifier=modifier,contentScale=ContentScale.Crop)
}
