package com.dctcinema.nativebeta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

internal object NativeTicketScanner {
    private const val MAX_BYTES=20*1024*1024L
    private const val MAX_SIDE=2200
    suspend fun read(context:Context,uri:Uri):TicketFields=withContext(Dispatchers.IO){
        val tmp=File.createTempFile("ticket_","",context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use{input->
                tmp.outputStream().use{out->
                    val buffer=ByteArray(8192);var total=0L
                    while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=MAX_BYTES);out.write(buffer,0,n)}
                }
            }?:error("File unavailable")
            val isPdf=tmp.inputStream().use{val head=ByteArray(5);it.read(head)==5&&String(head,Charsets.US_ASCII)=="%PDF-"}
            val recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try{
                val text=if(isPdf){
                    ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                        PdfRenderer(fd).use{pdf->
                            val parts=mutableListOf<String>()
                            for(i in 0 until minOf(pdf.pageCount,2)){
                                pdf.openPage(i).use{page->
                                    val scale=(MAX_SIDE.toDouble()/maxOf(page.width,page.height)).coerceAtMost(3.0)
                                    val b=Bitmap.createBitmap(maxOf(1,(page.width*scale).toInt()),maxOf(1,(page.height*scale).toInt()),Bitmap.Config.ARGB_8888)
                                    try{b.eraseColor(Color.WHITE);page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);parts+=recognizer.process(InputImage.fromBitmap(b,0)).await().text}
                                    finally{b.recycle()}
                                }
                            }
                            parts.joinToString("\n")
                        }
                    }
                }else{
                    val b=if(Build.VERSION.SDK_INT>=28)ImageDecoder.decodeBitmap(ImageDecoder.createSource(tmp)){decoder,info,_->
                        val w=info.size.width;val h=info.size.height
                        val scale=(MAX_SIDE.toDouble()/maxOf(w,h)).coerceAtMost(1.0)
                        decoder.setTargetSize(maxOf(1,(w*scale).toInt()),maxOf(1,(h*scale).toInt()))
                        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    }else{
                        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                        BitmapFactory.decodeFile(tmp.path,opts)
                        require(opts.outWidth>0&&opts.outHeight>0)
                        var sample=1
                        while(maxOf(opts.outWidth,opts.outHeight)/sample>MAX_SIDE)sample*=2
                        BitmapFactory.decodeFile(tmp.path,BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888})?:error("Image unavailable")
                    }
                    try{recognizer.process(InputImage.fromBitmap(b,0)).await().text}finally{b.recycle()}
                }
                TicketParser.parse(text)
            }finally{recognizer.close()}
        }finally{tmp.delete()}
    }
}
