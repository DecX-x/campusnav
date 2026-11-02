package com.example.campusnav.depth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.camera.core.ImageProxy
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

data class DetectionFrame(val boxes: List<ObjectBox>, val width: Int, val height: Int, val inferenceMs: Long)

/** Dedicated YOLO detector; never instantiates MobileNet or applies its [-1,1] normalization. */
class YoloDetector(context: Context) : Closeable {
    private val classes = context.assets.open("object_depth/classes.txt").bufferedReader().use { it.readLines().filter(String::isNotBlank) }
    private val interpreter = context.assets.open("object_depth/detector.tflite").use {
        val bytes = it.readBytes()
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { rewind() }
        Interpreter(buffer, Interpreter.Options().apply { setNumThreads(4) })
    }
    private val size = 640
    private val input = ByteBuffer.allocateDirect(size*size*3*4).order(ByteOrder.nativeOrder())
    private val output = ByteBuffer.allocateDirect(interpreter.getOutputTensor(0).numBytes()).order(ByteOrder.nativeOrder())
    private val anchors: Int
    private val pixels = IntArray(size*size)
    private val floats: FloatArray
    init {
        require(interpreter.getInputTensor(0).shape().contentEquals(intArrayOf(1,3,size,size))) { "Expected tested NCHW YOLO export" }
        require(interpreter.getInputTensor(0).dataType()==DataType.FLOAT32 && interpreter.getOutputTensor(0).dataType()==DataType.FLOAT32)
        val shape=interpreter.getOutputTensor(0).shape()
        require(shape.size==3 && shape[0]==1 && shape[1]==4+classes.size)
        anchors=shape[2];floats=FloatArray(shape.reduce(Int::times))
    }
    fun detect(image: ImageProxy): DetectionFrame {
        return withUprightBitmap(image) { detect(it) }
    }
    fun <T> withUprightBitmap(image: ImageProxy, block: (Bitmap) -> T): T {
        val source=image.toBitmap()
        val crop=image.cropRect
        val cropped=Bitmap.createBitmap(source,crop.left,crop.top,crop.width(),crop.height())
        val matrix=Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
        val upright=Bitmap.createBitmap(cropped,0,0,cropped.width,cropped.height,matrix,true)
        try { return block(upright) }
        finally {
            if(upright!==cropped && upright!==source)upright.recycle()
            if(cropped!==source)cropped.recycle()
            source.recycle()
        }
    }
    fun detect(bitmap: Bitmap): DetectionFrame {
        val start=android.os.SystemClock.elapsedRealtime()
        val scale=min(size.toDouble()/bitmap.width,size.toDouble()/bitmap.height)
        val newWidth=(bitmap.width*scale).roundToInt();val newHeight=(bitmap.height*scale).roundToInt()
        val padX=(size-newWidth)/2;val padY=(size-newHeight)/2
        val padded=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(padded);canvas.drawColor(Color.rgb(114,114,114))
        canvas.drawBitmap(bitmap,null,RectF(padX.toFloat(),padY.toFloat(),(padX+newWidth).toFloat(),(padY+newHeight).toFloat()),Paint(Paint.FILTER_BITMAP_FLAG))
        padded.getPixels(pixels,0,size,0,0,size,size);padded.recycle()
        input.clear()
        for(shift in listOf(16,8,0)) for(pixel in pixels) input.putFloat((pixel ushr shift and 255)/255f)
        input.rewind();output.clear();interpreter.run(input,output);output.rewind();output.asFloatBuffer().get(floats)
        val boxes=YoloBoxDecoder.decode(floats,classes,size,anchors,bitmap.width,bitmap.height,scale,padX,padY)
        return DetectionFrame(boxes,bitmap.width,bitmap.height,android.os.SystemClock.elapsedRealtime()-start)
    }
    override fun close() { interpreter.close() }
}
