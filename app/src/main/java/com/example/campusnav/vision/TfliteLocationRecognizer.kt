package com.example.campusnav.vision

import android.content.Context
import androidx.camera.core.ImageProxy
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.floor
import kotlin.math.roundToInt

class TfliteLocationRecognizer(
    private val context: Context,
    private val modelAssetPath: String = "vision/location_classifier.tflite",
    private val labelsAssetPath: String = "vision/labels.txt",
    private val confidenceThreshold: Float = 0.6f,
    private val numThreads: Int = 2
) : LocationRecognizer {

    val isReady: Boolean
        get() = ready

    private var interpreter: Interpreter? = null
    private var labels: List<String> = emptyList()
    private var ready = false

    private var inputWidth = 0
    private var inputHeight = 0
    private var inputType: DataType = DataType.FLOAT32
    private var outputType: DataType = DataType.FLOAT32
    private var outputScale = 1f
    private var outputZeroPoint = 0
    private var inputScale = 1f
    private var inputZeroPoint = 0
    private var classCount = 0
    private var inputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer? = null
    private var normalizedLut = Array(3) { FloatArray(256) }
    private var quantizedLut = Array(3) { IntArray(256) }
    private var sourceXMap = FloatArray(0)
    private var sourceYMap = FloatArray(0)
    private var mappedWidth = -1
    private var mappedHeight = -1
    private var mappedCropLeft = -1
    private var mappedCropTop = -1
    private var mappedCropWidth = -1
    private var mappedCropHeight = -1
    private var mappedRotation = -1

    var statusMessage: String = "Model visi belum diinisialisasi."
        private set

    override fun init(onReady: (Boolean) -> Unit) {
        if (ready) {
            onReady(true)
            return
        }

        try {
            labels = loadLabels()
            if (labels.isEmpty()) {
                statusMessage = "labels.txt kosong atau tidak ditemukan."
                onReady(false)
                return
            }

            val model = loadModelFile()
            val localInterpreter = Interpreter(model, Interpreter.Options().apply {
                setNumThreads(numThreads.coerceIn(1, 4))
            })

            val inputTensor = localInterpreter.getInputTensor(0)
            val inputShape = inputTensor.shape()
            if (inputShape.size != 4 || inputShape[0] != 1 || inputShape[3] != 3 || inputShape.any { it <= 0 }) {
                statusMessage = "Input harus NHWC [1,H,W,3], bukan ${inputShape.joinToString("x")}."
                localInterpreter.close()
                onReady(false)
                return
            }

            inputWidth = inputShape[2]
            inputHeight = inputShape[1]
            inputType = inputTensor.dataType()
            if (inputType !in setOf(DataType.FLOAT32, DataType.UINT8, DataType.INT8)) {
                statusMessage = "Tipe input model tidak didukung: $inputType."
                localInterpreter.close()
                onReady(false)
                return
            }

            val outputTensor = localInterpreter.getOutputTensor(0)
            val outputShape = outputTensor.shape()
            if (outputShape.size < 2 || outputShape.any { it <= 0 }) {
                statusMessage = "Bentuk output model tidak didukung: ${outputShape.joinToString("x")}."
                localInterpreter.close()
                onReady(false)
                return
            }
            outputType = outputTensor.dataType()
            if (outputType !in setOf(DataType.FLOAT32, DataType.UINT8, DataType.INT8)) {
                statusMessage = "Tipe output model tidak didukung: $outputType."
                localInterpreter.close()
                onReady(false)
                return
            }
            classCount = outputShape.last()

            inputScale = inputTensor.quantizationParams().scale
            inputZeroPoint = inputTensor.quantizationParams().zeroPoint
            if (inputType != DataType.FLOAT32 && inputScale <= 0f) {
                statusMessage = "Skala kuantisasi input tidak valid."
                localInterpreter.close()
                onReady(false)
                return
            }

            if (outputType == DataType.UINT8 || outputType == DataType.INT8) {
                val params = outputTensor.quantizationParams()
                outputScale = params.scale
                outputZeroPoint = params.zeroPoint
                if (outputScale <= 0f) {
                    statusMessage = "Skala kuantisasi output tidak valid."
                    localInterpreter.close()
                    onReady(false)
                    return
                }
            }

            if (classCount != labels.size) {
                statusMessage = "Jumlah label (${labels.size}) tidak cocok dengan jumlah kelas model ($classCount)."
                localInterpreter.close()
                onReady(false)
                return
            }

            interpreter = localInterpreter
            inputBuffer = ByteBuffer.allocateDirect(inputTensor.numBytes()).order(ByteOrder.nativeOrder())
            outputBuffer = ByteBuffer.allocateDirect(outputTensor.numBytes()).order(ByteOrder.nativeOrder())
            prepareInputTables()
            ready = true
            statusMessage = "Model visi siap (CPU, ${numThreads.coerceIn(1, 4)} thread, ${inputWidth}x${inputHeight}, ${classCount} kelas)."
        } catch (t: Throwable) {
            ready = false
            statusMessage = "Gagal memuat model: ${t.message ?: t.javaClass.simpleName}."
        }

        onReady(ready)
    }

    override fun recognize(rgb: IntArray, width: Int, height: Int): LocationPrediction? {
        return recognizeScores(rgb, width, height)?.bestPrediction(confidenceThreshold)
    }

    fun recognizeScores(rgb: IntArray, width: Int, height: Int): LocationScores? {
        val destination = inputBuffer ?: return null
        val rgbForModel = if (width == inputWidth && height == inputHeight) rgb else {
            val resized = ensureResizeBuffer()
            ColorMath.resizeBilinear(rgb, width, height, inputWidth, inputHeight, resized)
            resized
        }
        destination.clear()
        writeRgb(rgbForModel, destination)
        return runScores(destination)
    }

    /** Fused camera path: sample/rotate YUV directly into the model input tensor. */
    fun recognize(image: ImageProxy): LocationPrediction? {
        return recognizeScores(image)?.bestPrediction(confidenceThreshold)
    }

    fun recognizeScores(image: ImageProxy): LocationScores? {
        val destination = inputBuffer ?: return null
        if (!ready || labels.isEmpty()) return null
        destination.clear()
        fillInputFromYuv(image, destination)
        return runScores(destination)
    }

    override fun release() {
        interpreter?.close()
        interpreter = null
        ready = false
        inputBuffer = null
        outputBuffer = null
        sourceXMap = FloatArray(0)
        sourceYMap = FloatArray(0)
        mappedWidth = -1
        mappedHeight = -1
        statusMessage = "Model visi dilepas."
    }

    private fun runScores(input: ByteBuffer): LocationScores? {
        val interpreterRef = interpreter ?: return null
        val output = outputBuffer ?: return null
        input.rewind()
        output.clear()
        interpreterRef.run(input, output)
        output.rewind()

        val logits = FloatArray(classCount) { readOutput(output, it) }
        return LocationScores.fromLogits(labels, logits)
    }

    private fun writeRgb(rgb: IntArray, destination: ByteBuffer) {
        for (pixel in rgb) {
            writeChannel(destination, pixel ushr 16 and 0xFF, 0)
            writeChannel(destination, pixel ushr 8 and 0xFF, 1)
            writeChannel(destination, pixel and 0xFF, 2)
        }
    }

    private fun writeChannel(destination: ByteBuffer, value: Int, channel: Int) {
        when (inputType) {
            DataType.FLOAT32 -> destination.putFloat(normalizedLut[channel][value])
            DataType.UINT8, DataType.INT8 -> destination.put(quantizedLut[channel][value].toByte())
            else -> error("Input type $inputType belum didukung.")
        }
    }

    private fun readOutput(buffer: ByteBuffer, index: Int): Float = when (outputType) {
        DataType.FLOAT32 -> buffer.getFloat(index * Float.SIZE_BYTES)
        DataType.UINT8 -> ((buffer.get(index).toInt() and 0xFF) - outputZeroPoint) * outputScale
        DataType.INT8 -> (buffer.get(index).toInt() - outputZeroPoint) * outputScale
        else -> error("Output type $outputType belum didukung.")
    }

    private fun prepareInputTables() {
        for (channel in 0..2) {
            for (value in 0..255) {
                val normalized = value / 127.5f - 1f
                normalizedLut[channel][value] = normalized
                quantizedLut[channel][value] = when (inputType) {
                    DataType.UINT8, DataType.INT8 -> {
                        val scale = inputScale.takeIf { it > 0f } ?: 1f
                        val quantized = (normalized / scale).roundToInt() + inputZeroPoint
                        if (inputType == DataType.UINT8) quantized.coerceIn(0, 255)
                        else quantized.coerceIn(-128, 127)
                    }
                    else -> value
                }
            }
        }
    }

    private fun ensureResizeBuffer(): IntArray {
        val count = inputWidth * inputHeight
        if (resizedRgb.size != count) resizedRgb = IntArray(count)
        return resizedRgb
    }

    private var resizedRgb = IntArray(0)

    private fun fillInputFromYuv(image: ImageProxy, destination: ByteBuffer) {
        val width = image.width
        val height = image.height
        val crop = image.cropRect
        val cropWidth = crop.width().coerceAtLeast(1)
        val cropHeight = crop.height().coerceAtLeast(1)
        val rotation = ((image.imageInfo.rotationDegrees % 360) + 360) % 360
        prepareCoordinateMaps(width, height, crop.left, crop.top, cropWidth, cropHeight, rotation)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        for (i in sourceXMap.indices) {
            val sourceX = sourceXMap[i].coerceIn(0f, (width - 1).toFloat())
            val sourceY = sourceYMap[i].coerceIn(0f, (height - 1).toFloat())
            val x0 = floor(sourceX).toInt()
            val y0 = floor(sourceY).toInt()
            val x1 = (x0 + 1).coerceAtMost(width - 1)
            val y1 = (y0 + 1).coerceAtMost(height - 1)
            val xFraction = sourceX - x0
            val yFraction = sourceY - y0
            val p00 = readRgbAt(x0, y0, yPlane, uPlane, vPlane, yBuffer, uBuffer, vBuffer)
            val p01 = readRgbAt(x1, y0, yPlane, uPlane, vPlane, yBuffer, uBuffer, vBuffer)
            val p10 = readRgbAt(x0, y1, yPlane, uPlane, vPlane, yBuffer, uBuffer, vBuffer)
            val p11 = readRgbAt(x1, y1, yPlane, uPlane, vPlane, yBuffer, uBuffer, vBuffer)
            val red = ColorMath.blendChannel(
                p00 ushr 16 and 0xFF, p01 ushr 16 and 0xFF,
                p10 ushr 16 and 0xFF, p11 ushr 16 and 0xFF, xFraction, yFraction
            )
            val green = ColorMath.blendChannel(
                p00 ushr 8 and 0xFF, p01 ushr 8 and 0xFF,
                p10 ushr 8 and 0xFF, p11 ushr 8 and 0xFF, xFraction, yFraction
            )
            val blue = ColorMath.blendChannel(
                p00 and 0xFF, p01 and 0xFF, p10 and 0xFF, p11 and 0xFF, xFraction, yFraction
            )
            writeChannel(destination, red, 0)
            writeChannel(destination, green, 1)
            writeChannel(destination, blue, 2)
        }
    }

    private fun readRgbAt(
        x: Int,
        y: Int,
        yPlane: ImageProxy.PlaneProxy,
        uPlane: ImageProxy.PlaneProxy,
        vPlane: ImageProxy.PlaneProxy,
        yBuffer: ByteBuffer,
        uBuffer: ByteBuffer,
        vBuffer: ByteBuffer,
    ): Int {
        val yIndex = y * yPlane.rowStride + x * yPlane.pixelStride
        val uvX = x / 2
        val uvY = y / 2
        val uIndex = uvY * uPlane.rowStride + uvX * uPlane.pixelStride
        val vIndex = uvY * vPlane.rowStride + uvX * vPlane.pixelStride
        return ColorMath.yuvToRgb(
            readPlane(yBuffer, yIndex, 0),
            readPlane(uBuffer, uIndex, 128),
            readPlane(vBuffer, vIndex, 128),
        )
    }

    private fun prepareCoordinateMaps(
        width: Int,
        height: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotation: Int,
    ) {
        if (width == mappedWidth && height == mappedHeight && cropLeft == mappedCropLeft &&
            cropTop == mappedCropTop && cropWidth == mappedCropWidth && cropHeight == mappedCropHeight &&
            rotation == mappedRotation
        ) return

        val orientedWidth = if (rotation == 90 || rotation == 270) cropHeight else cropWidth
        val orientedHeight = if (rotation == 90 || rotation == 270) cropWidth else cropHeight
        val needed = inputWidth * inputHeight
        if (sourceXMap.size != needed) {
            sourceXMap = FloatArray(needed)
            sourceYMap = FloatArray(needed)
        }
        val xScale = (orientedWidth - 1).coerceAtLeast(0).toFloat() / (inputWidth - 1).coerceAtLeast(1)
        val yScale = (orientedHeight - 1).coerceAtLeast(0).toFloat() / (inputHeight - 1).coerceAtLeast(1)
        val mapped = FloatArray(2)
        for (row in 0 until inputHeight) {
            val orientedY = row * yScale
            for (column in 0 until inputWidth) {
                val orientedX = column * xScale
                ColorMath.mapOrientedToSource(
                    orientedX, orientedY, cropLeft, cropTop, cropWidth, cropHeight, rotation, mapped
                )
                val index = row * inputWidth + column
                sourceXMap[index] = mapped[0].coerceIn(0f, (width - 1).toFloat())
                sourceYMap[index] = mapped[1].coerceIn(0f, (height - 1).toFloat())
            }
        }
        mappedWidth = width
        mappedHeight = height
        mappedCropLeft = cropLeft
        mappedCropTop = cropTop
        mappedCropWidth = cropWidth
        mappedCropHeight = cropHeight
        mappedRotation = rotation
    }

    private fun readPlane(buffer: ByteBuffer, index: Int, fallback: Int): Int =
        if (index in 0 until buffer.limit()) buffer.get(index).toInt() and 0xFF else fallback

    private fun loadLabels(): List<String> {
        return context.assets.open(labelsAssetPath).bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }
                .map { VisionLocationLabels.displayName(it.trim()) }
                .toList()
        }
    }

    private fun loadModelFile(): MappedByteBuffer {
        return context.assets.openFd(modelAssetPath).use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { inputStream ->
                inputStream.channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    descriptor.startOffset,
                    descriptor.declaredLength
                )
            }
        }
    }
}
