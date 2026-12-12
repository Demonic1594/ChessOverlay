package io.github.chessoverlay

import io.github.chessoverlay.vision.Img
import io.github.chessoverlay.vision.Recognizer
import io.github.chessoverlay.vision.RecognizerMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.abs

/**
 * The Kotlin port against chessimg2pos (Python) on the same images; the
 * expected values in src/test/resources/vision were produced with
 * chessimg2pos 0.2.0 and Pillow.
 */
class VisionTest {
    /** Test images: gzipped "W H\n" + raw RGB bytes (made from PNGs with Pillow). */
    private fun load(name: String): Img {
        return Img.fromRgb(GZIPInputStream(javaClass.getResourceAsStream("/vision/${name.removeSuffix(".png")}.rgb.gz")!!).readBytes())
    }

    @Test fun resizeMatchesPillow() {
        for ((w, h) in listOf(256 to 256, 320 to 320, 97 to 131, 700 to 500)) {
            val mine = load("sample1").resize(w, h)
            val ref = load("resize_sample1_${w}x$h")
            assertTrue("$w x $h: max channel difference ${maxDifference(mine, ref)}", maxDifference(mine, ref) <= 1)
        }
    }

    /** The input the locator is given: the screen at the top-left of a black square, 320 x 320, as chessimg2pos's letterbox makes it. */
    @Test fun letterboxMatchesPillow() {
        for (name in listOf("screen1", "screen2_flipped")) {
            val mine = load(name).letterbox(320)
            val ref = load("letterbox_${name}_320")
            assertEquals(320, mine.w)
            assertEquals(320, mine.h)
            assertTrue("$name: max channel difference ${maxDifference(mine, ref)}", maxDifference(mine, ref) <= 1)
        }
    }

    private fun maxDifference(mine: Img, ref: Img): Int {
        assertTrue("the same size", mine.w == ref.w && mine.h == ref.h)
        var maxDiff = 0
        for (i in mine.px.indices) {
            var d = 0
            for (s in intArrayOf(16, 8, 0)) d = maxOf(d, abs(((mine.px[i] shr s) and 0xff) - ((ref.px[i] shr s) and 0xff)))
            maxDiff = maxOf(maxDiff, d)
        }
        return maxDiff
    }

    /** Needs MODELS (env) = a folder with board.onnx and locator.onnx. */
    @Test fun recognitionMatchesPython() {
        val dir = System.getenv("MODELS")
        assumeTrue("set MODELS to run this test", dir != null && File(dir, "board.onnx").exists())
        val expected = JSONObject(javaClass.getResourceAsStream("/vision/expected.json")!!.bufferedReader().readText())
        Recognizer(File(dir, "board.onnx"), File(dir, "locator.onnx"), RecognizerMode(RecognizerMode.CPU, 4)).use { rec ->
            for (name in expected.keys()) {
                val e = expected.getJSONObject(name)
                // The port of chessimg2pos: with the corners as its locator gives them. (BoardEdges sharpens a
                // located board after that; BoardEdgesScreensTest says where the board really is on two of these.)
                val r = rec.recognise(load("$name.png"), sharpen = false)
                val fen = if (r.blackAtBottom) "black" else "white"
                println("$name: ${r.placement} $fen conf=${"%.3f".format(r.confidence)} corners=${r.corners.map { c -> c.map { it.toInt() } }}")
                assertEquals(name, e.getString("fen"), r.placement)
                assertEquals(name, e.getString("orientation"), fen)
                assertEquals(name, e.getDouble("confidence"), r.confidence.toDouble(), 0.02)
                val ec = e.getJSONArray("board_corners")
                for (i in 0 until 4) for (j in 0 until 2) {
                    val d = abs(ec.getJSONArray(i).getDouble(j) - r.corners[i][j])
                    assertTrue("$name corner $i: off by $d px", d <= 2.0)
                }
            }
        }
    }
}
