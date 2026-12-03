package com.luolit.app.data

import android.graphics.BitmapFactory
import android.util.Base64
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 统一身份认证（TianAiCaptcha / `tac.min.js`）滑块验证码缺口匹配器。
 *
 * 结合「拼图主体掩膜内的亮度零均值归一化互相关（ZNCC）」与「掩膜轮廓边界对比度」，
 * 在不引入 OpenCV 的前提下对带半透明阴影、压暗挖孔和抗锯齿边缘的滑块图定位真实横向平移距离 `dx`，
 * 再按页面展示宽度折算成 `tac.min.js` 拖拽轨道所需的 CSS 像素 `moveX`。
 */
internal object CasSliderSolver {

    /** `tac.min.js` 硬编码的最大可拖动 CSS 像素距离。 */
    const val MAX_TRACK_PX = 242
    private const val ALPHA_CORE_THRESHOLD = 240
    private const val SAMPLE_STRIDE = 2

    data class SolveResult(
        val naturalDx: Int,
        val moveX: Int,
        val score: Double,
    )

    data class DiagnosticResult(
        val result: SolveResult?,
        val detail: String,
    )

    private data class BoundaryPoint(
        val tx: Int,
        val ty: Int,
        val edgeLeft: Boolean,
        val edgeRight: Boolean,
        val edgeUp: Boolean,
        val edgeDown: Boolean,
    )

    fun solveFromBase64(
        bgDataUrl: String,
        tplDataUrl: String,
        displayBgWidth: Int,
    ): SolveResult? = solveDiagnosticFromBase64(bgDataUrl, tplDataUrl, displayBgWidth).result

    fun solveDiagnosticFromBase64(
        bgDataUrl: String,
        tplDataUrl: String,
        displayBgWidth: Int,
    ): DiagnosticResult {
        val bgBytes = decodeDataUrl(bgDataUrl) ?: return DiagnosticResult(null, "bg-base64-null")
        val tplBytes = decodeDataUrl(tplDataUrl) ?: return DiagnosticResult(null, "tpl-base64-null")
        val bgBmp = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size)
            ?: return DiagnosticResult(null, "bg-bitmap-null")
        val tplBmp = BitmapFactory.decodeByteArray(tplBytes, 0, tplBytes.size)
            ?: return DiagnosticResult(null, "tpl-bitmap-null")
        return try {
            val bgW = bgBmp.width
            val bgH = bgBmp.height
            val tplW = tplBmp.width
            val tplH = tplBmp.height
            if (bgW <= 0 || bgH <= 0 || tplW <= 0 || tplH <= 0) {
                return DiagnosticResult(null, "zero-dims(${bgW}x${bgH},${tplW}x${tplH})")
            }
            val bgPixels = IntArray(bgW * bgH)
            val tplPixels = IntArray(tplW * tplH)
            bgBmp.getPixels(bgPixels, 0, bgW, 0, 0, bgW, bgH)
            tplBmp.getPixels(tplPixels, 0, tplW, 0, 0, tplW, tplH)
            solveDiagnosticOffsetPx(bgPixels, bgW, bgH, tplPixels, tplW, tplH, displayBgWidth)
        } finally {
            bgBmp.recycle()
            tplBmp.recycle()
        }
    }

    fun solveOffsetPx(
        bgPixels: IntArray,
        bgW: Int,
        bgH: Int,
        tplPixels: IntArray,
        tplW: Int,
        tplH: Int,
        displayBgWidth: Int,
    ): SolveResult? = solveDiagnosticOffsetPx(
        bgPixels = bgPixels,
        bgW = bgW,
        bgH = bgH,
        tplPixels = tplPixels,
        tplW = tplW,
        tplH = tplH,
        displayBgWidth = displayBgWidth,
    ).result

    fun solveDiagnosticOffsetPx(
        bgPixels: IntArray,
        bgW: Int,
        bgH: Int,
        tplPixels: IntArray,
        tplW: Int,
        tplH: Int,
        displayBgWidth: Int,
    ): DiagnosticResult {
        if (bgW <= 4 || bgH <= 4 || tplW <= 4 || tplH <= 4 || displayBgWidth <= 0) {
            return DiagnosticResult(null, "bad-dims(${bgW}x${bgH},${tplW}x${tplH},disp=$displayBgWidth)")
        }
        if (bgPixels.size < bgW * bgH || tplPixels.size < tplW * tplH) {
            return DiagnosticResult(null, "short-buffer")
        }

        val matchH = minOf(bgH, tplH)
        var maxTx = -1
        val mask = BooleanArray(tplW * matchH)
        for (y in 0 until matchH) {
            val rowOff = y * tplW
            for (x in 0 until tplW) {
                val alpha = (tplPixels[rowOff + x] ushr 24) and 0xFF
                if (alpha >= ALPHA_CORE_THRESHOLD) {
                    mask[rowOff + x] = true
                    if (x > maxTx) maxTx = x
                }
            }
        }
        if (maxTx <= 0) {
            return DiagnosticResult(null, "tpl-no-core(bg=${bgW}x${bgH},tpl=${tplW}x${tplH})")
        }
        if (maxTx >= bgW - 2) {
            return DiagnosticResult(null, "tpl-wider-than-bg(maxTx=$maxTx,bgW=$bgW)")
        }

        val sampleX = ArrayList<Int>(2048)
        val sampleY = ArrayList<Int>(2048)
        val sampleLuma = ArrayList<Double>(2048)
        val boundary = ArrayList<BoundaryPoint>(512)

        for (y in 2 until matchH - 2) {
            val rowOff = y * tplW
            for (x in 2 until tplW - 2) {
                if (!mask[rowOff + x]) continue
                val fl = !mask[rowOff + x - 1]
                val fr = !mask[rowOff + x + 1]
                val fu = !mask[rowOff - tplW + x]
                val fd = !mask[rowOff + tplW + x]
                if (fl || fr || fu || fd) {
                    boundary.add(BoundaryPoint(x, y, fl, fr, fu, fd))
                } else if (x % SAMPLE_STRIDE == 0 && y % SAMPLE_STRIDE == 0) {
                    sampleX.add(x)
                    sampleY.add(y)
                    sampleLuma.add(luma(tplPixels[rowOff + x]))
                }
            }
        }
        if (sampleX.isEmpty() && boundary.isEmpty()) {
            return DiagnosticResult(null, "tpl-empty-sample")
        }

        val bgLuma = DoubleArray(bgW * matchH)
        var bgMin = Double.POSITIVE_INFINITY
        var bgMax = Double.NEGATIVE_INFINITY
        for (y in 0 until matchH) {
            val off = y * bgW
            for (x in 0 until bgW) {
                val l = luma(bgPixels[off + x])
                bgLuma[off + x] = l
                if (l < bgMin) bgMin = l
                if (l > bgMax) bgMax = l
            }
        }
        if (bgMax - bgMin < 4.0) {
            return DiagnosticResult(null, "bg-blank(${bgW}x${bgH})")
        }

        val sampleCount = sampleX.size
        var tMean = 0.0
        var tVarSq = 0.0
        if (sampleCount > 0) {
            for (i in 0 until sampleCount) tMean += sampleLuma[i]
            tMean /= sampleCount
            for (i in 0 until sampleCount) {
                val d = sampleLuma[i] - tMean
                tVarSq += d * d
            }
        }
        val tStd = sqrt(tVarSq)
        val useZncc = sampleCount > 0 && tStd > 1e-3

        var bestDx = 0
        var bestScore = Double.NEGATIVE_INFINITY
        val maxDx = bgW - maxTx - 2
        val bVals = DoubleArray(sampleCount)

        for (dx in 0..maxDx) {
            var zncc = 0.0
            if (useZncc) {
                var bMean = 0.0
                for (i in 0 until sampleCount) {
                    val v = bgLuma[sampleY[i] * bgW + dx + sampleX[i]]
                    bVals[i] = v
                    bMean += v
                }
                bMean /= sampleCount
                var cov = 0.0
                var bVarSq = 0.0
                for (i in 0 until sampleCount) {
                    val bd = bVals[i] - bMean
                    val td = sampleLuma[i] - tMean
                    cov += bd * td
                    bVarSq += bd * bd
                }
                val bStd = sqrt(bVarSq)
                if (bStd > 1e-3) {
                    zncc = cov / (bStd * tStd)
                }
            }

            var edgeSum = 0.0
            var edgeCount = 0
            for (pt in boundary) {
                val bx = dx + pt.tx
                if (bx < 2 || bx >= bgW - 2) continue
                val rowOff = pt.ty * bgW
                if (pt.edgeLeft) {
                    edgeSum += abs(bgLuma[rowOff + bx - 2] - bgLuma[rowOff + bx + 1])
                    edgeCount++
                }
                if (pt.edgeRight) {
                    edgeSum += abs(bgLuma[rowOff + bx + 2] - bgLuma[rowOff + bx - 1])
                    edgeCount++
                }
                if (pt.edgeUp) {
                    edgeSum += abs(bgLuma[(pt.ty - 2) * bgW + bx] - bgLuma[(pt.ty + 1) * bgW + bx])
                    edgeCount++
                }
                if (pt.edgeDown) {
                    edgeSum += abs(bgLuma[(pt.ty + 2) * bgW + bx] - bgLuma[(pt.ty - 1) * bgW + bx])
                    edgeCount++
                }
            }
            val edgeAvg = if (edgeCount > 0) edgeSum / edgeCount else 0.0
            val total = zncc + 0.004 * edgeAvg
            if (total > bestScore) {
                bestScore = total
                bestDx = dx
            }
        }

        val moveX = ((bestDx.toDouble() * displayBgWidth) / bgW).roundToInt().coerceIn(0, MAX_TRACK_PX)
        return DiagnosticResult(
            result = SolveResult(naturalDx = bestDx, moveX = moveX, score = bestScore),
            detail = "ok(bg=${bgW}x${bgH},tpl=${tplW}x${tplH},disp=$displayBgWidth)",
        )
    }

    private fun decodeDataUrl(raw: String): ByteArray? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val payload = clean.substringAfter(',', clean)
        return runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
    }

    private fun luma(argb: Int): Double {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b
    }
}
