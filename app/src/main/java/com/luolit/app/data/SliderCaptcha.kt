package com.luolit.app.data

import android.graphics.Bitmap
import kotlin.math.sqrt

/**
 * 滑块验证码的缺口定位。
 *
 * 两张图都是 600×360 的底图 + 110×360 的碎片图，碎片图四周有透明边，内容不在 (0,0)：
 *
 *  1. 用 alpha > 200 抠出碎片的紧包围盒，只比较这部分像素；
 *  2. 两张图先转灰度，再算梯度模长 —— 直接用灰度容易被整块色差带偏，梯度只认边缘；
 *  3. 固定 y、只搜 x：把碎片的不透明像素平移到底图上做归一化互相关（NCC），
 *     取分数最高的位移。位移就是滑块要拖到的位置。
 *
 * 纯 CPU、无模型，单次约 4~5M 次乘加，手机上几十毫秒。
 */
object SliderCaptcha {

    /** 低于这个分数基本是没对上，宁可换一张图，别把垃圾位移提交上去。 */
    private const val MIN_SCORE = 0.25

    /** 碎片透明边界的 alpha 阈值。 */
    private const val ALPHA_MIN = 200

    /**
     * @return 碎片左边缘在底图中的 x；认不出来返回 -1。
     */
    fun offsetOf(background: Bitmap, template: Bitmap): Int {
        val bgW = background.width
        val bgH = background.height
        val tW = template.width
        val tH = template.height
        if (bgW <= 0 || bgH <= 0 || tW <= 0 || tH <= 0) return -1
        if (tW > bgW || tH > bgH) return -1

        val bgPixels = IntArray(bgW * bgH)
        background.getPixels(bgPixels, 0, bgW, 0, 0, bgW, bgH)
        val tPixels = IntArray(tW * tH)
        template.getPixels(tPixels, 0, tW, 0, 0, tW, tH)

        // 碎片透明像素不参与比较；坐标要存**底图**坐标（y*bgW+x），
        // 后面平移 shift 才是同一行右移，不能拿 y*tW+x 去加。
        val bgIndices = ArrayList<Int>(tW * tH / 4)
        val pixelsOfTemplate = ArrayList<Int>(tW * tH / 4)
        for (y in 0 until tH) {
            val row = y * tW
            for (x in 0 until tW) {
                if ((tPixels[row + x] ushr 24) > ALPHA_MIN) {
                    bgIndices.add(y * bgW + x)
                    pixelsOfTemplate.add(row + x)
                }
            }
        }
        if (bgIndices.size < 16) return -1

        val bgGray = gray(bgPixels, bgW * bgH)
        val tGray = gray(tPixels, tW * tH)
        val bgGrad = gradient(bgGray, bgW, bgH)
        val tGrad = gradient(tGray, tW, tH)

        val values = FloatArray(bgIndices.size) { tGrad[pixelsOfTemplate[it]] }
        val indices = bgIndices
        var sumB = 0.0
        var sumBB = 0.0
        for (v in values) {
            sumB += v
            sumBB += v * v
        }
        val n = values.size.toDouble()
        val varB = sumBB - sumB * sumB / n

        var bestShift = -1
        var best = -2.0
        val maxShift = bgW - tW
        for (shift in 0..maxShift) {
            var sumA = 0.0
            var sumAA = 0.0
            var sumAB = 0.0
            for (i in indices.indices) {
                val index = indices[i]
                // indices 里保存的是碎片图坐标，平移后就是底图坐标
                val a = bgGrad[index + shift].toDouble()
                val b = values[i].toDouble()
                sumA += a
                sumAA += a * a
                sumAB += a * b
            }
            val varA = sumAA - sumA * sumA / n
            val cov = sumAB - sumA * sumB / n
            val den = sqrt(varA * varB)
            val score = if (den < 1e-9) -2.0 else cov / den
            if (score > best) {
                best = score
                bestShift = shift
            }
        }
        return if (best < MIN_SCORE) -1 else bestShift
    }

    private fun gray(pixels: IntArray, size: Int): FloatArray {
        val out = FloatArray(size)
        for (i in 0 until size) {
            val p = pixels[i]
            out[i] = 0.299f * ((p shr 16) and 0xFF) +
                0.587f * ((p shr 8) and 0xFF) +
                0.114f * (p and 0xFF)
        }
        return out
    }

    /** 中心差分 + 梯度模长，边界按 clamp 取邻点。 */
    private fun gradient(gray: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val up = if (y > 0) y - 1 else y
            val down = if (y < h - 1) y + 1 else y
            for (x in 0 until w) {
                val left = if (x > 0) x - 1 else x
                val right = if (x < w - 1) x + 1 else x
                val gx = gray[y * w + right] - gray[y * w + left]
                val gy = gray[down * w + x] - gray[up * w + x]
                out[y * w + x] = sqrt(gx * gx + gy * gy)
            }
        }
        return out
    }
}
