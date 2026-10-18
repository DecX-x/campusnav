package com.example.campusnav.depth

import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TestImageLoaderDeviceTest {
    @Test fun photoLoaderAppliesExifRotationBeforeAspectAndGeometryChecks() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File.createTempFile("exif-test-",".jpg",context.cacheDir)
        try {
            val bitmap=Bitmap.createBitmap(32,48,Bitmap.Config.ARGB_8888)
            file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,95,it)};bitmap.recycle()
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_ROTATE_90.toString());saveAttributes()
            }
            val loaded=TestImageLoader.load(context,Uri.fromFile(file))
            assertEquals(48,loaded.bitmap.width);assertEquals(32,loaded.bitmap.height)
            assertEquals(64,loaded.sha256.length);loaded.bitmap.recycle()
        } finally { file.delete() }
    }
    @Test fun nonImageInputIsRejectedInsteadOfProducingAValidPhotoResult() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File.createTempFile("invalid-image-",".txt",context.cacheDir)
        try {
            file.writeText("not an image")
            var rejected=false
            try { TestImageLoader.load(context,Uri.fromFile(file)) } catch(_:IllegalArgumentException){rejected=true}
            assertTrue(rejected)
        } finally { file.delete() }
    }
}
