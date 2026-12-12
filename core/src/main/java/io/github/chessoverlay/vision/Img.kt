package io.github.chessoverlay.vision

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * An RGB image as packed 0xRRGGBB ints, with the few operations the
 * recognizer needs. They follow Pillow (PIL), which the models were trained
 * with, closely: resize() is Pillow's BILINEAR resampling (a triangle filter
 * widened when shrinking, fixed-point arithmetic, two passes). Android's
 * Bitmap scaling does not blend when shrinking, which costs accuracy.
 * Plain Kotlin, so it runs in JVM unit tests.
 */
class Img(val w: Int, val h: Int, val px: IntArray = IntArray(w * h)) {

    operator fun get(x: Int, y: Int) = px[y * w + x]

    /** Crop (x0, y0, x1, y1); parts outside the image are black, as in PIL. */
    fun crop(x0: Int, y0: Int, x1: Int, y1: Int): Img {
        val out = Img(max(0, x1 - x0), max(0, y1 - y0))
        for (y in 0 until out.h) {
            val sy = y + y0
            if (sy < 0 || sy >= h) continue
            for (x in 0 until out.w) {
                val sx = x + x0
                if (sx in 0 until w) out.px[y * out.w + x] = px[sy * w + sx]
            }
        }
        return out
    }

    /** This image pasted at the top-left of a black side x side square. */
    fun padSquare(side: Int): Img {
        val out = Img(side, side)
        for (y in 0 until min(h, side)) System.arraycopy(px, y * w, out.px, y * side, min(w, side))
        return out
    }

    /** Pillow-compatible BILINEAR resize: a horizontal pass, then a vertical one, as Pillow's, each leaving an 8-bit image. */
    fun resize(nw: Int, nh: Int): Img {
        var img = this
        if (nw != w) img = img.resampleH(nw)
        if (nh != h) img = img.resampleV(h, nh)
        return img
    }

    /**
     * What [padSquare] of the longer side, resized to `size` x `size`,
     * gives: the image at the top-left of a black square (the input the
     * locator was taught on, a whole screen with it). The square is not
     * made: on a phone's screen that is a 23 MB picture that is mostly
     * black. The pixels are the same, to the last bit, as that of
     * `padSquare(max(w, h)).resize(size, size)`: the black takes no part in
     * a sum, and the passes and their rounding are Pillow's.
     */
    fun letterbox(size: Int): Img {
        val side = max(w, h)
        val (bounds, coeffs, ksize) = precompute(side, size)
        val half = 1 shl (PRECISION_BITS - 1)
        val wide = Img(size, h)
        // The horizontal pass over this image's rows (the square's other rows are black, and stay so).
        for (y in 0 until h) {
            val row = y * w
            for (xx in 0 until size) {
                val xmin = bounds[2 * xx]
                if (xmin >= w) break   // from here every column of the square lies in its black part
                val count = min(bounds[2 * xx + 1], w - xmin)   // the columns that lie in this image
                var r = half; var g = half; var b = half
                for (x in 0 until count) {
                    val k = coeffs[xx * ksize + x]
                    val p = px[row + xmin + x]
                    r += ((p shr 16) and 0xff) * k
                    g += ((p shr 8) and 0xff) * k
                    b += (p and 0xff) * k
                }
                wide.px[y * size + xx] = (clip8(r) shl 16) or (clip8(g) shl 8) or clip8(b)
            }
        }
        return wide.resampleV(side, size)
    }

    /**
     * One vertical pass of Pillow's ImagingResample (BILINEAR), from
     * `inH` rows to `outH`: those of this image (its first `h`), and black
     * ones beyond them, as where it lies in a square.
     */
    private fun resampleV(inH: Int, outH: Int): Img {
        val (bounds, coeffs, ksize) = precompute(inH, outH)
        val out = Img(w, outH)
        val half = 1 shl (PRECISION_BITS - 1)
        for (y in 0 until outH) {
            val ymin = bounds[2 * y]
            if (ymin >= h) break   // from here every row lies in the black part
            val count = min(bounds[2 * y + 1], h - ymin)   // the rows that lie in this image
            for (x in 0 until w) {
                var r = half; var g = half; var b = half
                for (j in 0 until count) {
                    val p = px[(ymin + j) * w + x]
                    val k = coeffs[y * ksize + j]
                    r += ((p shr 16) and 0xff) * k
                    g += ((p shr 8) and 0xff) * k
                    b += (p and 0xff) * k
                }
                out.px[y * w + x] = (clip8(r) shl 16) or (clip8(g) shl 8) or clip8(b)
            }
        }
        return out
    }

    /** One horizontal pass of Pillow's ImagingResample (BILINEAR). */
    private fun resampleH(nw: Int): Img {
        val (bounds, coeffs, ksize) = precompute(w, nw)
        val out = Img(nw, h)
        val half = 1 shl (PRECISION_BITS - 1)
        for (y in 0 until h) {
            val row = y * w
            for (xx in 0 until nw) {
                val xmin = bounds[2 * xx]
                val xmax = bounds[2 * xx + 1]
                var r = half; var g = half; var b = half
                for (x in 0 until xmax) {
                    val k = coeffs[xx * ksize + x]
                    val p = px[row + xmin + x]
                    r += ((p shr 16) and 0xff) * k
                    g += ((p shr 8) and 0xff) * k
                    b += (p and 0xff) * k
                }
                out.px[y * nw + xx] = (clip8(r) shl 16) or (clip8(g) shl 8) or clip8(b)
            }
        }
        return out
    }

    /** Pillow's perspective transform (BILINEAR) onto a size x size square.
     *  coeffs map output (x, y) to input coordinates. */
    fun perspective(size: Int, c: DoubleArray): Img {
        val out = Img(size, size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val xo = x + 0.5; val yo = y + 0.5
                val d = c[6] * xo + c[7] * yo + 1
                val xi = (c[0] * xo + c[1] * yo + c[2]) / d - 0.5
                val yi = (c[3] * xo + c[4] * yo + c[5]) / d - 0.5
                out.px[y * size + x] = sampleBilinear(xi, yi)
            }
        }
        return out
    }

    private fun sampleBilinear(xi: Double, yi: Double): Int {
        val x0 = floor(xi).toInt(); val y0 = floor(yi).toInt()
        val dx = xi - x0; val dy = yi - y0
        if (x0 < -1 || y0 < -1 || x0 >= w || y0 >= h) return 0
        fun at(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) px[y * w + x] else 0
        val a = at(x0, y0); val b = at(x0 + 1, y0); val c = at(x0, y0 + 1); val d = at(x0 + 1, y0 + 1)
        fun mixed(shift: Int): Int {
            val va = (a shr shift) and 0xff; val vb = (b shr shift) and 0xff
            val vc = (c shr shift) and 0xff; val vd = (d shr shift) and 0xff
            val top = va + (vb - va) * dx
            val bot = vc + (vd - vc) * dx
            return (top + (bot - top) * dy + 0.5).toInt().coerceIn(0, 255)
        }
        return (mixed(16) shl 16) or (mixed(8) shl 8) or mixed(0)
    }

    /** CHW float32, scaled to 0..1 and ImageNet-normalised (writes into `out` at `offset`). */
    fun toTensor(out: FloatArray, offset: Int = 0) {
        val n = w * h
        for (i in 0 until n) {
            val p = px[i]
            out[offset + i] = (((p shr 16) and 0xff) / 255f - MEAN[0]) / STD[0]
            out[offset + n + i] = (((p shr 8) and 0xff) / 255f - MEAN[1]) / STD[1]
            out[offset + 2 * n + i] = ((p and 0xff) / 255f - MEAN[2]) / STD[2]
        }
    }

    companion object {
        private const val PRECISION_BITS = 32 - 8 - 2
        private val WHITESPACE = Regex("\\s+")
        val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        /** An image from "w h" and a newline, then w x h pixels as RGB bytes (the test images' format). */
        fun fromRgb(bytes: ByteArray): Img {
            val end = bytes.indexOf('\n'.code.toByte())
            require(end > 0) { "no size line" }
            val (w, h) = String(bytes, 0, end).trim().split(WHITESPACE).map { it.toInt() }
            require(w > 0 && h > 0 && bytes.size >= end + 1 + 3 * w * h) { "the image is shorter than $w x $h" }
            val img = Img(w, h)
            for (i in 0 until w * h) {
                val o = end + 1 + 3 * i
                img.px[i] = ((bytes[o].toInt() and 0xff) shl 16) or ((bytes[o + 1].toInt() and 0xff) shl 8) or (bytes[o + 2].toInt() and 0xff)
            }
            return img
        }

        private fun clip8(v: Int): Int {
            val s = v shr PRECISION_BITS
            return if (s < 0) 0 else if (s > 255) 255 else s
        }

        /** Pillow's precompute_coeffs + normalize_coeffs_8bpc for BILINEAR. */
        private fun precompute(inSize: Int, outSize: Int): Triple<IntArray, IntArray, Int> {
            val scale = inSize.toDouble() / outSize
            val filterscale = max(scale, 1.0)
            val support = 1.0 * filterscale
            val ksize = ceil(support).toInt() * 2 + 1
            val bounds = IntArray(outSize * 2)
            val kk = IntArray(outSize * ksize)
            val pre = DoubleArray(ksize)
            for (xx in 0 until outSize) {
                val center = (xx + 0.5) * scale
                val ss = 1.0 / filterscale
                var xmin = (center - support + 0.5).toInt()
                if (xmin < 0) xmin = 0
                var xmax = (center + support + 0.5).toInt()
                if (xmax > inSize) xmax = inSize
                xmax -= xmin
                var ww = 0.0
                for (x in 0 until xmax) {
                    val t = (x + xmin - center + 0.5) * ss
                    val v = if (t > -1.0 && t < 1.0) 1.0 - kotlin.math.abs(t) else 0.0
                    pre[x] = v
                    ww += v
                }
                for (x in 0 until xmax) {
                    val v = if (ww != 0.0) pre[x] / ww else pre[x]
                    kk[xx * ksize + x] = (v * (1 shl PRECISION_BITS) + if (v < 0) -0.5 else 0.5).toInt()
                }
                bounds[2 * xx] = xmin
                bounds[2 * xx + 1] = xmax
            }
            return Triple(bounds, kk, ksize)
        }
    }
}
