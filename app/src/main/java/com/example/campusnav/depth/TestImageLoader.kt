package com.example.campusnav.depth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

data class TestImage(val bitmap: Bitmap, val sha256: String,
    val focal35mm: Double? = null, val digitalZoom: Double? = null)

object TestImageLoader {
    fun load(context: Context, uri: Uri): TestImage {
        val bytes=context.contentResolver.openInputStream(uri)?.use { input ->
            val out=ByteArrayOutputStream();val chunk=ByteArray(8192)
            while(true){val n=input.read(chunk);if(n<0)break;require(out.size()+n<=25*1024*1024){"Gambar maksimal 25 MB."};out.write(chunk,0,n)}
            out.toByteArray()
        }?:error("Gambar tidak dapat dibuka.")
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth>0 && bounds.outHeight>0){"File bukan gambar yang didukung."}
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
        val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply { inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888 })
            ?:error("Decode gambar gagal.")
        val exif=bytes.inputStream().use { ExifInterface(it) }
        val orientation=exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)
        val focal35=exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,Double.NaN).takeIf { it.isFinite() && it>0 }
        val zoom=exif.getAttributeDouble(ExifInterface.TAG_DIGITAL_ZOOM_RATIO,Double.NaN).takeIf { it.isFinite() && it>=1 }
        val matrix=Matrix()
        when(orientation){
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL->matrix.setScale(-1f,1f)
            ExifInterface.ORIENTATION_ROTATE_180->matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL->matrix.setScale(1f,-1f)
            ExifInterface.ORIENTATION_TRANSPOSE->{matrix.setRotate(90f);matrix.postScale(-1f,1f)}
            ExifInterface.ORIENTATION_ROTATE_90->matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE->{matrix.setRotate(-90f);matrix.postScale(-1f,1f)}
            ExifInterface.ORIENTATION_ROTATE_270->matrix.setRotate(-90f)
        }
        val upright=Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
        if(upright!==bitmap)bitmap.recycle()
        val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
        return TestImage(upright,hash,focal35,zoom)
    }
}
