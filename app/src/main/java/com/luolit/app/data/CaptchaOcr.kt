package com.luolit.app.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Collections
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json

/**
 * 教务登录页的 4 位字符验证码识别。
 *
 * 模型是 ddddocr 默认模型的精简版（只保留 62 个字符 + blank，5MB），
 * 预处理和解码都按 ddddocr 的口径来：
 *
 *   等比缩放到高 64 → 灰度 → /255 → [1,1,64,W]
 *   → 逐帧 argmax → 去连续重复 → 去 blank（索引 0）
 *
 * 这份模型是 int8 量化的（图里有 ConvInteger），必须用完整版 onnxruntime-android。
 * 单张约 8~20ms；识别失败返回 null，调用方换图或退回手动。
 */
object CaptchaOcr {

    private const val MODEL = "captcha_ocr.onnx"
    private const val CHARSET = "captcha_charset.json"
    private const val HEIGHT = 64

    private val lock = Any()
    private var session: OrtSession? = null
    private var charset: List<String> = emptyList()

    fun recognize(context: Context, jpeg: ByteArray): String? = synchronized(lock) {
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
        val input = preprocess(bitmap)
        val session = ensureSession(context) ?: return null
        val env = OrtEnvironment.getEnvironment()
        val shape = longArrayOf(1, 1, HEIGHT.toLong(), input.width.toLong())
        val name = session.inputNames.iterator().next()

        // ORT 的 Java 接口按 direct buffer 读取，堆上的 FloatBuffer 在部分版本会直接抛
        val direct = ByteBuffer.allocateDirect(input.values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(input.values)
        direct.rewind()

        OnnxTensor.createTensor(env, direct, shape).use { tensor ->
            session.run(Collections.singletonMap(name, tensor)).use { result ->
                val output = result[0] as? OnnxTensor ?: return null
                return decode(output)
            }
        }
    }

    private fun ensureSession(context: Context): OrtSession? {
        session?.let { return it }
        return runCatching {
            val bytes = context.assets.open(MODEL).use { it.readBytes() }
            val text = context.assets.open(CHARSET).bufferedReader().use { it.readText() }
            charset = Json.decodeFromString<List<String>>(text)

            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            OrtEnvironment.getEnvironment().createSession(bytes, options).also { session = it }
        }.getOrNull()
    }

    private class Input(val values: FloatArray, val width: Int)

    private fun preprocess(bitmap: Bitmap): Input {
        val width = max(1, (bitmap.width * HEIGHT.toFloat() / bitmap.height).roundToInt())
        val scaled = bitmap.scale(width, HEIGHT)
        val pixels = IntArray(width * HEIGHT)
        scaled.getPixels(pixels, 0, width, 0, 0, width, HEIGHT)
        if (scaled !== bitmap) scaled.recycle()

        val values = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val gray = 0.299f * ((p shr 16) and 0xFF) +
                0.587f * ((p shr 8) and 0xFF) +
                0.114f * (p and 0xFF)
            values[i] = gray / 255f
        }
        return Input(values, width)
    }

    private fun decode(output: OnnxTensor): String? {
        val classes = charset.size
        if (classes <= 1) return null
        val buffer: FloatBuffer = output.floatBuffer
        val values = FloatArray(buffer.remaining())
        buffer.get(values)
        val frames = values.size / classes
        if (frames <= 0) return null

        val text = StringBuilder()
        var previous = -1
        for (t in 0 until frames) {
            val base = t * classes
            var best = 0
            var bestValue = values[base]
            for (c in 1 until classes) {
                val value = values[base + c]
                if (value > bestValue) {
                    bestValue = value
                    best = c
                }
            }
            if (best != 0 && best != previous) text.append(charset[best])
            previous = best
        }
        return text.toString()
    }
}
